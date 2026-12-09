package com.drivehub.kamera.birdseye;

import android.view.View;

/** A display surface for the shared surround renderer. */
interface BirdseyeOutput {
    View view();
    void setOnImageChanged(Runnable listener);
    void setPoseUpdate(Runnable update);
    void setContinuousRendering(boolean enabled);
    void requestRender();
    void onResume();
    void onPause();
    int presentedMask();
    long presentationDelayMs();
}
