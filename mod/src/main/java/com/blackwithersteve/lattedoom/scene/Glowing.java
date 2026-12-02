package com.blackwithersteve.lattedoom.scene;

import java.nio.ByteBuffer;
import java.util.Arrays;

public final class Glowing {
    public static final int MOST = 64, BYTES = 16 + MOST * 32;

    private Glowing() {
    }

    public static void fill(float[] shapes, double x, double y, double z, ByteBuffer out) {
        final int n = shapes.length / 6;
        final long[] keys = new long[n];
        for (int i = 0; i < n; i++) {
            final double mx = (shapes[i * 6] + shapes[i * 6 + 3]) / 2 - x, my = (shapes[i * 6 + 1] + shapes[i * 6 + 4]) / 2 - y;
            final double mz = (shapes[i * 6 + 2] + shapes[i * 6 + 5]) / 2 - z;
            keys[i] = (long) Float.floatToIntBits((float) (mx * mx + my * my + mz * mz)) << 32 | i;
        }
        Arrays.sort(keys);
        final int count = Math.min(MOST, n);
        out.clear();
        out.putFloat(count).putFloat(0).putFloat(0).putFloat(0);
        for (int side = 0; side < 6; side += 3) {
            for (int k = 0; k < MOST; k++) {
                final int i = k < count ? (int) keys[k] * 6 + side : -1;
                out.putFloat(i < 0 ? 0 : (float) (shapes[i] - x)).putFloat(i < 0 ? 0 : (float) (shapes[i + 1] - y));
                out.putFloat(i < 0 ? 0 : (float) (shapes[i + 2] - z)).putFloat(0);
            }
        }
        out.flip();
    }
}
