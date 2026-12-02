package com.blackwithersteve.lattedoom.scene;

public final class FineSine {
    // index, then id's offset from the formula (tables.c finesine)
    private static final int[] OFF = {455, 1, 1080, 1, 2268, -1, 3212, 1, 3324, 1, 3640, 1, 3822, -1, 4147, -1, 4551, -1,
        4959, 1, 5174, 1, 6722, 1, 7111, -1, 7140, 1, 7170, 1, 7328, 1, 7396, 1, 7420, -1, 7947, 1, 8077, 1, 8140, -1, 8262, 1,
        8306, -1, 8821, 1, 8823, 1, 8963, 1, 9055, -1, 9259, 1, 9272, 1, 9325, -1, 9451, 1, 9465, 1, 10019, -1};
    private static final int[] TABLE = new int[10240];

    static {
        for (int i = 0; i < TABLE.length; i++) {
            TABLE[i] = (int) (StrictMath.sin((i + 0.5) * 2 * Math.PI / 8192) * 65536);
        }
        for (int k = 0; k < OFF.length; k += 2) {
            TABLE[OFF[k]] += OFF[k + 1];
        }
    }

    public static int sin(int angle) {
        return TABLE[angle >>> 19];
    }

    public static int cos(int angle) {
        return TABLE[(angle >>> 19) + 2048];
    }

    private FineSine() {
    }
}
