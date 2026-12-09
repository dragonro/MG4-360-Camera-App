package com.drivehub.kamera.birdseye;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.TextureView;
import android.view.View;

import java.util.concurrent.atomic.AtomicBoolean;

/** EGL output that can be composited and clipped with the floating overlay's other children. */
final class BirdseyeTexture extends TextureView implements BirdseyeOutput, TextureView.SurfaceTextureListener {
    private final BirdseyeRenderer renderer;
    private final BirdseyeSurface.Listener listener;
    private RenderLoop loop;
    private Runnable poseUpdate, imageChanged;
    private boolean resumed, continuous;
    private volatile long presentedAt;
    private volatile int presentedGeneration, presentedMask;

    BirdseyeTexture(Context context, BirdseyeRenderer renderer, BirdseyeSurface.Listener listener) {
        super(context);
        this.renderer = renderer;
        this.listener = listener;
        setSurfaceTextureListener(this);
    }

    @Override public View view() { return this; }
    @Override public void setOnImageChanged(Runnable callback) { imageChanged = callback; }
    @Override public void setPoseUpdate(Runnable update) { poseUpdate = update; }

    @Override public void setContinuousRendering(boolean enabled) {
        if (enabled == continuous) return;
        continuous = enabled;
        syncSchedule();
    }

    @Override public void requestRender() {
        if (loop != null) loop.request(0);
    }

    @Override public void onResume() {
        resumed = true;
        syncSchedule();
    }

    @Override public void onPause() {
        resumed = false;
        presentedAt = 0;
        syncSchedule();
        renderer.invalidateFrames();
    }

    @Override public int presentedMask() {
        return resumed && loop != null && renderer.isCurrentGeneration(presentedGeneration)
                && SystemClock.elapsedRealtime() - presentedAt <= BirdseyeFrameHealth.DISPLAY_HOLD_US / 1000
                ? presentedMask : 0;
    }

    @Override public long presentationDelayMs() {
        return presentedAt == 0 ? -1 : SystemClock.elapsedRealtime() - presentedAt;
    }

    private final Runnable poseTick = new Runnable() {
        @Override public void run() {
            if (!resumed || !continuous || loop == null || poseUpdate == null) return;
            poseUpdate.run();
            postOnAnimation(this);
        }
    };

    private void syncSchedule() {
        removeCallbacks(poseTick);
        if (loop == null) return;
        loop.active = resumed;
        loop.continuous = continuous;
        if (resumed) {
            loop.request(0);
            if (continuous && poseUpdate != null) postOnAnimation(poseTick);
        }
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        loop = new RenderLoop(texture, width, height);
        listener.available(true);
        syncSchedule();
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
        if (loop != null) {
            loop.width = width;
            loop.height = height;
            loop.request(0);
        }
    }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        RenderLoop old = loop;
        loop = null;
        presentedAt = 0;
        removeCallbacks(poseTick);
        renderer.invalidateFrames();
        listener.available(false);
        if (old == null) return true;
        old.close();
        return false; // The EGL worker releases the SurfaceTexture after it detaches.
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}

    private final class RenderLoop {
        final SurfaceTexture texture;
        final HandlerThread thread = new HandlerThread("Camera-overlay-EGL");
        final Handler handler;
        final AtomicBoolean pending = new AtomicBoolean();
        volatile int width, height;
        volatile boolean active, continuous, closed, failed;
        private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        private EGLContext context = EGL14.EGL_NO_CONTEXT;
        private EGLSurface surface = EGL14.EGL_NO_SURFACE;
        private int drawnWidth, drawnHeight;

        RenderLoop(SurfaceTexture texture, int width, int height) {
            this.texture = texture;
            this.width = width;
            this.height = height;
            thread.start();
            handler = new Handler(thread.getLooper());
        }

        void request(long delayMs) {
            if (active && !closed && !failed && pending.compareAndSet(false, true)) {
                handler.postDelayed(draw, delayMs);
            }
        }

        private final Runnable draw = () -> drawFrame();

        private void drawFrame() {
            pending.set(false);
            if (!active || closed) return;
            try {
                if (surface == EGL14.EGL_NO_SURFACE) initialize();
                int w = width, h = height;
                if (w != drawnWidth || h != drawnHeight) {
                    renderer.onSurfaceChanged(null, w, h);
                    drawnWidth = w;
                    drawnHeight = h;
                }
                long before = renderer.renderedFrames;
                renderer.onDrawFrame(null);
                require(EGL14.eglSwapBuffers(display, surface), "swap");
                if (!active || closed) return;
                int generation = renderer.drawnGeneration();
                int mask = before == renderer.renderedFrames ? 0 : renderer.displayMask;
                boolean changed = generation != presentedGeneration || mask != presentedMask;
                presentedGeneration = generation;
                presentedMask = mask;
                presentedAt = SystemClock.elapsedRealtime();
                if (changed) post(() -> {
                    if (loop == this && imageChanged != null) imageChanged.run();
                });
                if (continuous) request(32);
            } catch (RuntimeException failure) {
                failed = true;
                post(() -> {
                    if (loop == this && resumed) renderer.error = failure.toString();
                });
            }
        }

        private void initialize() {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            require(display != EGL14.EGL_NO_DISPLAY, "display");
            require(EGL14.eglInitialize(display, new int[2], 0, new int[2], 0), "initialize");
            EGLConfig[] configurations = new EGLConfig[1];
            int[] count = new int[1];
            for (int depth : new int[]{16, 0}) {
                int[] attributes = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                        EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_DEPTH_SIZE, depth,
                        EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                        EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_NONE};
                if (EGL14.eglChooseConfig(display, attributes, 0, configurations, 0, 1, count, 0)
                        && count[0] > 0) break;
            }
            EGLConfig config = configurations[0];
            require(config != null, "configuration");
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            require(context != EGL14.EGL_NO_CONTEXT, "context");
            surface = EGL14.eglCreateWindowSurface(display, config, texture, new int[]{EGL14.EGL_NONE}, 0);
            require(surface != EGL14.EGL_NO_SURFACE, "window surface");
            require(EGL14.eglMakeCurrent(display, surface, surface, context), "make current");
            renderer.onSurfaceCreated(null, null);
        }

        private void require(boolean valid, String operation) {
            if (!valid) throw new IllegalStateException("Camera EGL " + operation + ": " + EGL14.eglGetError());
        }

        void close() {
            closed = true;
            handler.removeCallbacks(draw);
            handler.post(() -> {
                if (display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
                    if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
                    EGL14.eglTerminate(display);
                    EGL14.eglReleaseThread();
                }
                texture.release();
                thread.quitSafely();
            });
        }
    }
}
