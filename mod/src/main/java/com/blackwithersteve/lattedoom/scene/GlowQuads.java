package com.blackwithersteve.lattedoom.scene;

import java.nio.ByteBuffer;

public final class GlowQuads {
    public static final int VERTICES = 6;
    private static final int[][] CORNERS = {{-1, -1}, {1, -1}, {1, 1}, {-1, -1}, {1, 1}, {-1, 1}};

    private GlowQuads() {
    }

    public static int fill(float[] glows, double x, double y, double z, ByteBuffer out) {
        int n = 0;
        for (int g = 0; g + 7 <= glows.length && out.remaining() >= VERTICES * GpuScene.VERTEX_BYTES; g += 7) {
            final float r = glows[g + 3];
            final byte red = channel(glows[g + 4]), green = channel(glows[g + 5]), blue = channel(glows[g + 6]);
            for (int[] c : CORNERS) {
                out.putFloat((float) (glows[g] - x)).putFloat((float) (glows[g + 1] - y)).putFloat((float) (glows[g + 2] - z));
                out.putFloat(c[0] * r).putFloat(c[1] * r);
                out.put(red).put(green).put(blue).put((byte) -1);
            }
            n += VERTICES;
        }
        return n;
    }

    public static float scale(double x, double y, double z) {
        return (float) (1 / Math.sqrt(x * x + y * y + z * z * FreeCamera.STRETCH * FreeCamera.STRETCH));
    }

    private static byte channel(float v) {
        return (byte) Math.round(Math.max(0, Math.min(1, v)) * 255);
    }
}
