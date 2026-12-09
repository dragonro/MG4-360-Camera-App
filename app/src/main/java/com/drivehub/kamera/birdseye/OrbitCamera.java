package com.drivehub.kamera.birdseye;
/** UI-writable bounded orbit. Eye starts above the rear-right quarter; world Z points down. */
public final class OrbitCamera {
    private static final float DEFAULT_YAW = 35f;
    private float yaw=DEFAULT_YAW,pitch=55,distance=11000;
    private float orientationOffset;

    /** Steering angles and signal yaw are positive to the right. NaN means no live steering. */
    public synchronized void orient(float signalYaw, float wheelAngle, float blend) {
        float targetYaw = signalYaw == 0 ? DEFAULT_YAW : signalYaw;
        if (Float.isFinite(wheelAngle)) {
            float steeringYaw = Math.max(-65f, Math.min(65f, wheelAngle * 2f));
            float steeringWeight = Math.min(1f, Math.abs(wheelAngle) / 8f);
            targetYaw = signalYaw + (steeringYaw - signalYaw) * steeringWeight;
        }
        orientationOffset += (targetYaw - DEFAULT_YAW - orientationOffset) * blend;
    }
    public synchronized void rotate(float dx,float dy) { yaw=(yaw+dx*.35f)%360;pitch=Math.max(25,Math.min(80,pitch+dy*.25f)); }
    public synchronized void zoom(float factor) { if(Float.isFinite(factor)&&factor>0)distance=Math.max(5000,Math.min(16000,distance/factor)); }
    public synchronized void reset() {yaw=DEFAULT_YAW;pitch=55;distance=11000;}
    public synchronized float[] values() {return new float[]{yaw+orientationOffset,pitch,distance};}
}
