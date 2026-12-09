package com.drivehub.kamera.camera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

import com.drivehub.kamera.R;

/** The projected right tile has separate horizontal and vertical corner radii. */
final class CameraOverlayCard extends FrameLayout {
    private final Paint erase = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path corners = new Path();
    private boolean rightTile;

    CameraOverlayCard(Context context) {
        super(context);
        setWillNotDraw(false);
        setBackgroundResource(R.drawable.bg_overlay_tile);
        erase.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        setClipToOutline(true);
    }

    void setRightTile(boolean enabled) {
        if (enabled == rightTile) return;
        rightTile = enabled;
        if (enabled) setBackgroundColor(getContext().getColor(R.color.overlay_tile_surface));
        else setBackgroundResource(R.drawable.bg_overlay_tile);
        setClipToOutline(!enabled);
        invalidate();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        corners.reset();
        corners.setFillType(Path.FillType.EVEN_ODD);
        corners.addRect(0, 0, width, height, Path.Direction.CW);
        corners.addRoundRect(0, 0, width, height, AndroidAutoTile.CORNER_X,
                AndroidAutoTile.CORNER_Y, Path.Direction.CW);
    }

    @Override public void draw(Canvas canvas) {
        if (!rightTile) {
            super.draw(canvas);
            return;
        }
        // Texture-backed camera children participate in this layer, including their corners.
        int layer = canvas.saveLayer(0, 0, getWidth(), getHeight(), null);
        super.draw(canvas);
        canvas.drawPath(corners, erase);
        canvas.restoreToCount(layer);
    }
}
