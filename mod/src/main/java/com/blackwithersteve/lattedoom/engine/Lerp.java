package com.blackwithersteve.lattedoom.engine;

// r_main.h LerpFixed and LerpAngle, bit for bit
public final class Lerp {
    public static final int FRACUNIT = 1 << 16;
    private static final long ANG270 = 0xC0000000L;

    public static int fixedMul(int a, int b) {
        return (int) (((long) a * b) >> 16);
    }

    public static int fixed(int oldValue, int newValue, int frac) {
        final int r = oldValue + fixedMul(newValue - oldValue, frac);
        return r;
    }

    public static int angle(int oldAngle, int newAngle, int frac) {
        if (newAngle == oldAngle) {
            return newAngle;
        }
        final long o = oldAngle & 0xFFFFFFFFL, n = newAngle & 0xFFFFFFFFL;
        final double f = frac / 65536.0;
        final long r;
        if (n > o) {
            if (n - o < ANG270) {
                r = o + (long) ((n - o) * f);
            } else {
                r = o - (long) (((o - n) & 0xFFFFFFFFL) * f);
            }
        } else {
            if (o - n < ANG270) {
                r = o - (long) ((o - n) * f);
            } else {
                r = o + (long) (((n - o) & 0xFFFFFFFFL) * f);
            }
        }
        return (int) r;
    }

    public static double angleToDegrees(int angle) {
        return (angle & 0xFFFFFFFFL) * (360.0 / 4294967296.0);
    }

    private Lerp() {
    }
}
