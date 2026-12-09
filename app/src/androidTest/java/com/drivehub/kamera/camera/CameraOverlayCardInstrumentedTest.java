package com.drivehub.kamera.camera;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.TextureView;
import android.widget.FrameLayout;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.drivehub.kamera.MainActivity;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class CameraOverlayCardInstrumentedTest {
    @Test
    public void actualTextureIsClippedToTheMeasuredEllipticalCorners() throws Exception {
        CountDownLatch frame = new CountDownLatch(1);
        AtomicReference<CameraOverlayCard> popup = new AtomicReference<>();
        Bitmap pixels = Bitmap.createBitmap(AndroidAutoTile.WIDTH, AndroidAutoTile.HEIGHT, Bitmap.Config.ARGB_8888);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                FrameLayout scene = new FrameLayout(activity);
                scene.setBackgroundColor(Color.RED);
                activity.addContentView(scene, new FrameLayout.LayoutParams(-1, -1));
                CameraOverlayCard card = new CameraOverlayCard(activity);
                popup.set(card);
                card.setRightTile(true);
                TextureView camera = new TextureView(activity);
                camera.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
                        Canvas canvas = camera.lockCanvas();
                        canvas.drawColor(Color.GREEN);
                        camera.unlockCanvasAndPost(canvas);
                    }
                    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {}
                    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) { return true; }
                    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) { frame.countDown(); }
                });
                card.addView(camera, new FrameLayout.LayoutParams(-1, -1));
                FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(AndroidAutoTile.WIDTH, AndroidAutoTile.HEIGHT);
                position.leftMargin = 40;
                position.topMargin = 36;
                scene.addView(card, position);
            });
            assertTrue("Texture did not present a frame", frame.await(8, TimeUnit.SECONDS));

            CountDownLatch copied = new CountDownLatch(1);
            AtomicInteger result = new AtomicInteger(-1);
            scenario.onActivity(activity -> {
                int[] location = new int[2];
                popup.get().getLocationInWindow(location);
                Rect area = new Rect(location[0], location[1], location[0] + AndroidAutoTile.WIDTH,
                        location[1] + AndroidAutoTile.HEIGHT);
                PixelCopy.request(activity.getWindow(), area, pixels, code -> {
                    result.set(code);
                    copied.countDown();
                }, new Handler(Looper.getMainLooper()));
            });
            assertTrue("PixelCopy did not complete", copied.await(5, TimeUnit.SECONDS));
            assertEquals(PixelCopy.SUCCESS, result.get());
            assertEquals(Color.GREEN, pixels.getPixel(306, 180));
            assertEquals(Color.RED, pixels.getPixel(0, 0));
            assertEquals(Color.RED, pixels.getPixel(612, 363));
            assertEquals(Color.RED, pixels.getPixel(12, 1));
            assertEquals(Color.GREEN, pixels.getPixel(37, 1));
            assertEquals(Color.GREEN, pixels.getPixel(1, 21));
        } finally {
            pixels.recycle();
        }
    }
}
