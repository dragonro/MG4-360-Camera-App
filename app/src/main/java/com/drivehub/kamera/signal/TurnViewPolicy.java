package com.drivehub.kamera.signal;

import com.drivehub.kamera.steering.SteeringModel;
import com.drivehub.kamera.steering.SteeringSnapshot;
import com.drivehub.kamera.steering.VehicleMotionSnapshot;

/** Selects an outward-looking panorama only with fresh forward gear and speed. */
public final class TurnViewPolicy {
    private static final float MAX_STEERING_SPEED_KMH = 15f;
    private static final float ENTER_STEERING_DEGREES = 90f;
    private static final float EXIT_STEERING_DEGREES = 65f;
    private static final float SIGNAL_YAW_DEGREES = 35f;
    private static final double LOOK_AHEAD_MM = 6000;
    private static final float MAX_YAW_DEGREES = 65f;

    private final SteeringModel model = new SteeringModel();
    private boolean steeringTriggered;
    private float yaw;
    private long previousMs = -1;

    /** NaN means the caller should restore the normal view. Positive yaw looks right. */
    public float update(boolean enabled, TurnSignal signal, VehicleMotionSnapshot motion,
                        SteeringSnapshot steering, long nowMs) {
        if (!enabled || motion.direction(nowMs) != 1) return reset();

        boolean hasSteering = steering.fresh(nowMs);
        float angle = hasSteering ? Math.abs(steering.rawDegrees) : 0f;
        steeringTriggered = hasSteering && motion.speedKmh <= MAX_STEERING_SPEED_KMH
                && angle >= (steeringTriggered ? EXIT_STEERING_DEGREES : ENTER_STEERING_DEGREES);

        float signalYaw = signal == TurnSignal.LEFT ? -SIGNAL_YAW_DEGREES
                : signal == TurnSignal.RIGHT ? SIGNAL_YAW_DEGREES : 0f;
        if (signalYaw == 0f && !steeringTriggered) return reset();

        float target = signalYaw;
        if (steeringTriggered) {
            double curvature = model.solve(steering.rawDegrees).curvaturePerMm;
            float bearing = (float) Math.toDegrees(curvature * LOOK_AHEAD_MM);
            target = Math.signum(bearing) == Math.signum(signalYaw)
                    ? Math.copySign(Math.max(Math.abs(bearing), Math.abs(signalYaw)), bearing)
                    : bearing;
        }
        target = Math.max(-MAX_YAW_DEGREES, Math.min(MAX_YAW_DEGREES, target));
        if (previousMs < 0) yaw = target;
        else yaw += (target - yaw) * (1f - (float) Math.exp(-Math.max(0, nowMs - previousMs) / 160f));
        previousMs = nowMs;
        return yaw;
    }

    private float reset() {
        steeringTriggered = false;
        previousMs = -1;
        return Float.NaN;
    }
}
