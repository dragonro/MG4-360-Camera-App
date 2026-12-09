package com.drivehub.kamera.signal;

import com.drivehub.kamera.steering.SteeringSnapshot;
import com.drivehub.kamera.steering.VehicleMotionSnapshot;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class TurnViewPolicyTest {
    private final TurnViewPolicy policy = new TurnViewPolicy();
    private long now = 1000;

    private float update(TurnSignal signal, int gear, float speed, float angle) {
        now += 50;
        return policy.update(true, signal, VehicleMotionSnapshot.value(speed, gear, now),
                SteeringSnapshot.value(angle, 0, now, 0), now);
    }

    @Test
    public void indicatorsSelectAnAngleWithoutSteeringAndReverseCancelsImmediately() {
        assertEquals(-35f, update(TurnSignal.LEFT, 4, 25, Float.NaN), 0.001f);
        assertTrue(Float.isNaN(update(TurnSignal.LEFT, 2, 1, 200)));
        assertEquals(35f, update(TurnSignal.RIGHT, 4, 25, Float.NaN), 0.001f);
        assertTrue(Float.isNaN(update(TurnSignal.HAZARD, 4, 1, 0)));
    }

    @Test
    public void steeringRequiresSlowSpeedAndHasSeparateEnterAndExitAngles() {
        assertTrue(Float.isNaN(update(TurnSignal.OFF, 4, 16, 95)));
        assertTrue(Float.isNaN(update(TurnSignal.OFF, 4, 15, 89)));
        assertTrue(update(TurnSignal.OFF, 4, 15, 90) < 0);
        assertTrue(update(TurnSignal.OFF, 4, 15, 65) < 0);
        assertTrue(Float.isNaN(update(TurnSignal.OFF, 4, 15, 64)));
        assertTrue(update(TurnSignal.OFF, 4, 2, -95) > 0);
        assertTrue(Float.isNaN(update(TurnSignal.OFF, 4, 16, -95)));
    }

    @Test
    public void staleInputsAndNonForwardGearsReturnTheNormalView() {
        assertTrue(update(TurnSignal.OFF, 4, 3, 100) < 0);
        assertTrue(Float.isNaN(policy.update(true, TurnSignal.OFF, VehicleMotionSnapshot.value(3, 4, now),
                SteeringSnapshot.value(100, 0, now - 501, 0), now)));
        assertTrue(Float.isNaN(policy.update(true, TurnSignal.LEFT, VehicleMotionSnapshot.value(3, 4, now - 501),
                SteeringSnapshot.EMPTY, now)));
        assertTrue(Float.isNaN(update(TurnSignal.RIGHT, 1, 0, -100)));
    }
}
