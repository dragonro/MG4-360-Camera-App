package com.drivehub.kamera.birdseye;

import com.drivehub.kamera.rivela.Bowl;
import com.drivehub.kamera.rivela.FisheyeCamera;

/** Calibrated UVs for a finite cylinder around the car, unrolled into azimuth and elevation. */
final class CylindricalTurnMesh {
    private static final int COLUMNS = 181;
    private static final int ROWS = 33;
    private static final double RADIUS_MM = 3500;
    private static final double EYE_Z_MM = -1050;

    final float[] vertices = new float[COLUMNS * ROWS * Bowl.STRIDE];
    final short[] indices = new short[(COLUMNS - 1) * (ROWS - 1) * 6];

    CylindricalTurnMesh(RivelaScene scene) {
        double[] image = new double[3];
        int vertex = 0;
        for (int row = 0; row < ROWS; row++) {
            double elevation = -40 + 60.0 * row / (ROWS - 1);
            double z = EYE_Z_MM - RADIUS_MM * Math.tan(Math.toRadians(elevation));
            for (int column = 0; column < COLUMNS; column++, vertex += Bowl.STRIDE) {
                double yaw = -180 + 360.0 * column / (COLUMNS - 1);
                double radians = Math.toRadians(yaw);
                double x = scene.car.centerX + RADIUS_MM * Math.sin(radians);
                double y = scene.car.centerY - RADIUS_MM * Math.cos(radians);
                vertices[vertex] = (float) yaw;
                vertices[vertex + 1] = (float) elevation;
                double total = 0;
                for (int cameraIndex = 0; cameraIndex < 4; cameraIndex++) {
                    FisheyeCamera camera = scene.camera(cameraIndex);
                    camera.projectWorld(x, y, z, image);
                    // Strong lens-centre preference limits the width of cross-fades near seams.
                    double cosine = Math.max(0.0, Math.cos(Math.toRadians(image[2])));
                    double weight = camera.validity(image, Bowl.MAX_THETA_DEG) * (0.002 + Math.pow(cosine, 6));
                    vertices[vertex + 3 + cameraIndex * 2] = (float) (image[0] / camera.imgW);
                    vertices[vertex + 4 + cameraIndex * 2] = (float) (image[1] / camera.imgH);
                    vertices[vertex + 11 + cameraIndex] = (float) weight;
                    total += weight;
                }
                if (total > 0) {
                    for (int index = 11; index < Bowl.STRIDE; index++) vertices[vertex + index] /= (float) total;
                }
            }
        }
        int index = 0;
        for (int row = 0; row < ROWS - 1; row++) {
            for (int column = 0; column < COLUMNS - 1; column++) {
                int a = row * COLUMNS + column, below = a + COLUMNS;
                indices[index++] = (short) a;
                indices[index++] = (short) below;
                indices[index++] = (short) (a + 1);
                indices[index++] = (short) (a + 1);
                indices[index++] = (short) below;
                indices[index++] = (short) (below + 1);
            }
        }
        for (float value : vertices) {
            if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid cylindrical calibration");
        }
    }

    static boolean hasFreshTurnFrames(float yaw, int mask) {
        int side = yaw < 0 ? 1 << Bowl.LEFT : 1 << Bowl.RIGHT;
        int required = (1 << Bowl.FRONT) | side;
        return (mask & required) == required;
    }
}
