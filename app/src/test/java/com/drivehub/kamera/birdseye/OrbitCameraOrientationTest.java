package com.drivehub.kamera.birdseye;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class OrbitCameraOrientationTest {
    @Test
    public void liveSteeringTakesOverFromSignalThenReturnsToItWhenUnavailable() {
        OrbitCamera camera = new OrbitCamera();
        camera.orient(-65f, Float.NaN, 1f);
        assertEquals(-65f, camera.values()[0], 0.001f);

        camera.orient(-65f, 20f, 1f);
        assertEquals(40f, camera.values()[0], 0.001f);

        camera.orient(-65f, Float.NaN, 1f);
        assertEquals(-65f, camera.values()[0], 0.001f);
    }

    @Test
    public void steeringKeepsManualOrbitAndBlendsBackToDefaultWhenDisabled() {
        OrbitCamera camera = new OrbitCamera();
        camera.rotate(20f, 0f);
        camera.orient(0f, -40f, 1f);
        assertEquals(-58f, camera.values()[0], 0.001f);

        camera.orient(0f, Float.NaN, 0.5f);
        assertEquals(-8f, camera.values()[0], 0.001f);

        camera.orient(0f, Float.NaN, 1f);
        assertEquals(42f, camera.values()[0], 0.001f);
    }
}
