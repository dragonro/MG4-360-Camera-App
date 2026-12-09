package com.drivehub.kamera.camera;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;

import java.util.List;

/** Right card measured from the MG4 EH32 projection at 1920 × 720. */
final class AndroidAutoTile {
    static final int WIDTH = 613;
    static final int HEIGHT = 364;
    static final int LEFT = 1293;
    static final int TOP = 218;
    static final float CORNER_X = 36f;
    static final float CORNER_Y = 20f;

    private static final String PACKAGE = "com.allgo.app.androidauto";
    private static final String ACTIVITY = PACKAGE + ".ProjectionActivity";

    private AndroidAutoTile() {}

    static boolean supportsDisplay(int width, int height) {
        return width == 1920 && height == 720;
    }

    static boolean isProjectionActivity(String packageName, String activityName) {
        return PACKAGE.equals(packageName) && ACTIVITY.equals(activityName);
    }

    @SuppressWarnings("deprecation") // The platform-signed app already uses REAL_GET_TASKS on the MG4.
    static boolean isProjectionForeground(Context context) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) return false;
        try {
            List<ActivityManager.RunningTaskInfo> tasks = manager.getRunningTasks(1);
            if (tasks == null || tasks.isEmpty()) return false;
            ComponentName top = tasks.get(0).topActivity;
            return top != null && isProjectionActivity(top.getPackageName(), top.getClassName());
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
}
