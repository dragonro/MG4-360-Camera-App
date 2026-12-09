package com.drivehub.kamera.birdseye;

import android.opengl.GLES20;
import android.opengl.Matrix;

import com.drivehub.kamera.rivela.Bowl;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/** Draws an angular window into the stitched cylinder using the existing GPU camera textures. */
final class CylindricalTurnPass {
    private final int program = GlPrograms.link(RivelaBowlPass.groundVertex(), RivelaBowlPass.packedFragment());
    private final int[] buffers = new int[2];
    private final float[] projection = new float[16];
    private CylindricalTurnMesh uploaded;

    CylindricalTurnPass() {
        GLES20.glGenBuffers(buffers.length, buffers, 0);
    }

    void draw(CylindricalTurnMesh mesh, int width, int height, float yaw, int[] textures, int mask) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffers[0]);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, buffers[1]);
        if (mesh != uploaded) {
            FloatBuffer vertices = ByteBuffer.allocateDirect(mesh.vertices.length * Float.BYTES)
                    .order(ByteOrder.nativeOrder()).asFloatBuffer();
            vertices.put(mesh.vertices).flip();
            ShortBuffer indices = ByteBuffer.allocateDirect(mesh.indices.length * Short.BYTES)
                    .order(ByteOrder.nativeOrder()).asShortBuffer();
            indices.put(mesh.indices).flip();
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vertices.remaining() * Float.BYTES, vertices, GLES20.GL_STATIC_DRAW);
            GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, indices.remaining() * Short.BYTES, indices, GLES20.GL_STATIC_DRAW);
            uploaded = mesh;
        }

        float aspect = width / (float) Math.max(1, height);
        float halfWidth = Math.max(19f, Math.min(53f, 19f * aspect));
        Matrix.orthoM(projection, 0, yaw - halfWidth, yaw + halfWidth, -32f, 6f, -1f, 1f);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDisable(GLES20.GL_BLEND);
        RivelaBowlPass.disableAttributes();
        GLES20.glUseProgram(program);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uMvp"), 1, false, projection, 0);
        GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "uFresh"),
                mask & 1, (mask >> 1) & 1, (mask >> 2) & 1, (mask >> 3) & 1);
        RivelaBowlPass.bindCameras(program, textures);
        RivelaBowlPass.groundAttributes(program);
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, mesh.indices.length, GLES20.GL_UNSIGNED_SHORT, 0);
        RivelaBowlPass.disableAttributes();
        GlPrograms.check();
    }

    void close() {
        GLES20.glDeleteProgram(program);
        GLES20.glDeleteBuffers(buffers.length, buffers, 0);
    }
}
