package com.blackwithersteve.lattedoom.scene;

public final class DoomLight {
    private static final int[][] WALL = new int[16][48];

    static {
        for (int level = 0; level < 16; level++) {
            final int startmap = (15 - level) * 2 * 32 / 16;
            for (int rung = 0; rung < 48; rung++) {
                WALL[level][rung] = Math.max(0, Math.min(31, startmap - rung / 2));
            }
        }
    }

    public static int wallRow(int light16, int contrast, int extra, double depth) {
        final int level = Math.max(0, Math.min(15, light16 + extra + contrast));
        final int rung = depth <= 0 ? 47 : (int) Math.max(0, Math.min(47, Math.floor(2560.0 / depth)));
        return WALL[level][rung];
    }

    private DoomLight() {
    }
}
