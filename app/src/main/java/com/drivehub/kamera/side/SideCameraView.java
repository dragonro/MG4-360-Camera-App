package com.drivehub.kamera.side;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.content.SharedPreferences;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;

import com.drivehub.kamera.camera.CameraHandoffController;
import com.drivehub.kamera.camera.CameraIndex;
import com.drivehub.kamera.settings.UiPrefs;
import com.drivehub.kamera.dev.DevRuntimeLog;

import java.util.function.IntConsumer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Two native window outputs using the same RGBA frames as the main camera preview. */
public final class SideCameraView extends ViewGroup {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final View[] previews = new View[2];
    private final Surface[] surfaces = new Surface[2];
    // Native side outputs are process-wide. Serialize old-window cleanup before a new attach.
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(job -> new Thread(job, "Side-preview"));
    private static SideCameraView owner; // UI thread, only while resumed
    private final SidePoll[] polls = {new SidePoll(), new SidePoll()};

    private static final class SidePoll {
        volatile boolean cancelled;
        long lastAttempt; // Worker only
        boolean pending; // UI thread below
        long postedAt = -1;
        long handoff = -1;
    }
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!active) return;
            refresh();
            handler.postDelayed(this, 200);
        }
    };
    private boolean active, yielded;
    private int lastMask = -1;
    private IntConsumer listener;
    private final int singleSide;
    private AdvancedWheelProjection overlayProjection;

    public static SideCameraView forOverlay(Context context, CameraIndex camera, boolean roundedTile) {
        if (!camera.isSide()) throw new IllegalArgumentException("Expected a side camera");
        return new SideCameraView(context, null, camera == CameraIndex.LEFT ? 0 : 1, roundedTile);
    }

    public void startOverlay() {
        if (singleSide < 0 || overlayProjection != null) return;
        SharedPreferences prefs = UiPrefs.getPrefs(getContext());
        yieldToOem(UiPrefs.isOemCameraAccessBlocked(prefs));
        resumeDisplay();
        SideCameraNative.setWheelsMode(false);
        SideCameraNative.setSideCorrection(true);
        overlayProjection = AdvancedWheelProjection.forView(getContext());
        overlayProjection.setActive(true);
    }

    public void stopOverlay() {
        if (overlayProjection == null) return;
        overlayProjection.close();
        overlayProjection = null;
        pauseDisplay();
    }

    @Override protected void onDetachedFromWindow() {
        stopOverlay();
        super.onDetachedFromWindow();
    }

    public SideCameraView(Context context, AttributeSet attrs) {
        this(context, attrs, -1, false);
    }

    private SideCameraView(Context context, AttributeSet attrs, int singleSide, boolean textureOutput) {
        super(context, attrs);
        this.singleSide = singleSide;
        for (int side = 0; side < 2; side++) {
            if (singleSide >= 0 && side != singleSide) continue;
            previews[side] = textureOutput ? createTexturePreview(context, side) : createSurfacePreview(context, side);
            addView(previews[side]);
        }
    }

    private SurfaceView createSurfacePreview(Context context, int index) {
        SurfaceView view = new SurfaceView(context);
        view.getHolder().setFixedSize(SideCameraGeometry.TILE_WIDTH, SideCameraGeometry.SIDE_HEIGHT);
        view.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder holder) {
                previewAvailable(index, holder.getSurface());
            }

            @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

            @Override public void surfaceDestroyed(SurfaceHolder holder) {
                previewDestroyed(index);
            }
        });
        return view;
    }

    private TextureView createTexturePreview(Context context, int index) {
        TextureView view = new TextureView(context);
        view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
                texture.setDefaultBufferSize(SideCameraGeometry.TILE_WIDTH, SideCameraGeometry.SIDE_HEIGHT);
                previewAvailable(index, new Surface(texture));
            }

            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {}
            @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}

            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                Surface surface = surfaces[index];
                previewDestroyed(index);
                IO.execute(() -> {
                    if (surface != null) surface.release();
                    texture.release();
                });
                return false;
            }
        });
        return view;
    }

    private void previewAvailable(int index, Surface surface) {
        surfaces[index] = surface;
        if (active && !yielded) refresh();
    }

    private void previewDestroyed(int index) {
        surfaces[index] = null;
        resetPoll(index);
        if (owner != this) return;
        CameraHandoffController.demand("side-" + index, false);
        IO.execute(() -> SideCameraNative.detachPreview(index));
        publishState(Math.max(0, lastMask) & ~(1 << index));
    }

    public void setListener(IntConsumer value) {
        listener = value;
    }

    void setWheelsMode(boolean value) {
        SideCameraNative.setWheelsMode(value);
    }

    void resumeDisplay() {
        if (owner != null && owner != this) {
            if (owner.singleSide >= 0) owner.stopOverlay();
            else owner.pauseDisplay();
        }
        owner = this;
        active = true;
        if (!yielded) IO.execute(SideCameraNative::enablePreviews);
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    void yieldToOem(boolean value) {
        // A second unblocked notification can follow release of the native gate.
        if (yielded == value && (value || !active)) return;
        yielded = value;
        if (!active) return;
        resetPoll(0);
        resetPoll(1);
        if (value) {
            IO.execute(SideCameraNative::detachPreviews);
            publishState(0);
        } else {
            IO.execute(SideCameraNative::enablePreviews);
            refresh();
        }
    }

    void pauseDisplay() {
        if (!active) return;
        active = false;
        owner = null;
        resetPoll(0);
        resetPoll(1);
        CameraHandoffController.demand("side-0", false);
        CameraHandoffController.demand("side-1", false);
        handler.removeCallbacks(tick);
        IO.execute(SideCameraNative::detachPreviews);
    }

    private void resetPoll(int side) {
        polls[side].cancelled = true;
        polls[side] = new SidePoll();
    }

    private void refresh() {
        long handoff = CameraHandoffController.generation();
        long now = SystemClock.elapsedRealtime();
        int mask = 0;
        for (int side = 0; side < 2; side++) {
            if (previews[side] == null) continue;
            Surface surface = surfaces[side];
            boolean needed = surface != null && surface.isValid();
            String key = "side-" + side;
            CameraHandoffController.demand(key, needed);
            SidePoll poll = polls[side];
            boolean fresh = needed && !yielded && poll.handoff == handoff
                    && poll.postedAt >= 0 && now - poll.postedAt <= 500;
            if (fresh) mask |= 1 << side;
            CameraHandoffController.ready(key, fresh, handoff);
            if (needed && !yielded && !poll.pending) {
                poll.pending = true;
                int index = side;
                IO.execute(() -> pollSide(index, surface, poll, handoff));
            }
        }
        publishState(mask);
    }

    private void pollSide(int side, Surface surface, SidePoll poll, long handoff) {
        long postedAt = -1;
        try {
            if (poll.cancelled || handoff != CameraHandoffController.generation() || !surface.isValid()) return;
            long age = SideCameraNative.previewAgeMs(side);
            long now = SystemClock.elapsedRealtime();
            if (age >= 0) postedAt = now - age;
            if ((age < 0 || age >= 1500) && (poll.lastAttempt == 0 || now - poll.lastAttempt >= 2000)
                    && !poll.cancelled && handoff == CameraHandoffController.generation()) {
                boolean firstAttempt = poll.lastAttempt == 0;
                poll.lastAttempt = now;
                boolean ok = SideCameraNative.attachPreview(side, surface, SideCameraGeometry.previewCrops(side == 0));
                long duration = SystemClock.elapsedRealtime() - now;
                if (firstAttempt || duration >= 250) {
                    String timing = "side " + side + " attach " + (ok ? "ready" : "failed") + " in " + duration + " ms";
                    Log.i("PreviewStartup", timing);
                    DevRuntimeLog.add("Side preview", timing);
                }
            }
        } catch (RuntimeException failure) {
            Log.w("SidePreview", "Cannot update side " + side, failure);
        } finally {
            long frameTime = postedAt;
            handler.post(() -> {
                if (poll.cancelled) return;
                poll.pending = false;
                poll.handoff = handoff;
                poll.postedAt = frameTime;
            });
        }
    }

    private void publishState(int mask) {
        if (lastMask == mask) return;
        lastMask = mask;
        if (active && listener != null) listener.accept(mask);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(width, height);
        if (singleSide >= 0) {
            View preview = previews[singleSide];
            int contentWidth = preview instanceof TextureView
                    ? Math.min(width, Math.round(height * SideCameraGeometry.TILE_WIDTH
                    / (float) SideCameraGeometry.SIDE_HEIGHT)) : width;
            preview.measure(MeasureSpec.makeMeasureSpec(contentWidth, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            return;
        }
        for (View view : previews) {
            view.measure(MeasureSpec.makeMeasureSpec(Math.round(254 * width / 540f), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(Math.round(456 * height / 640f), MeasureSpec.EXACTLY));
        }
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (singleSide >= 0) {
            View preview = previews[singleSide];
            int left = (r - l - preview.getMeasuredWidth()) / 2;
            preview.layout(left, 0, left + preview.getMeasuredWidth(), b - t);
            return;
        }
        for (int side = 0; side < 2; side++) {
            View view = previews[side];
            int x = Math.round((12 + side * 262) * (r - l) / 540f);
            int y = Math.round(76 * (b - t) / 640f);
            view.layout(x, y, x + view.getMeasuredWidth(), y + view.getMeasuredHeight());
        }
    }
}
