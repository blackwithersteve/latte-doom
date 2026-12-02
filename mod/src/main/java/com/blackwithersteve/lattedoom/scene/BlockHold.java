package com.blackwithersteve.lattedoom.scene;

public final class BlockHold {
    // latte_host.c's box classes: a floor within a 24-unit step, a ceiling above 48 units
    static final double STEP = 24 * FreeCamera.STRETCH / FreeCamera.UNITS_PER_BLOCK, HEAD = 48 * FreeCamera.STRETCH / FreeCamera.UNITS_PER_BLOCK;
    private static final double EPSILON = 1.0E-7;
    private boolean held, stood;

    public void down() {
        stood = false;
        held = false;
    }

    public boolean held() {
        return held;
    }

    /** boxes: minX, minY, minZ, maxX, maxY, maxZ in the world; (x, y, z) the feet. */
    public boolean[] stand(double[][] boxes, double x, double y, double z, double half, boolean marine) {
        final boolean[] keep = new boolean[boxes.length];
        boolean in = false;
        for (int i = 0; i < boxes.length; i++) {
            final double[] b = boxes[i];
            keep[i] = true;
            in |= wall(b, y) && b[0] < x + half - EPSILON && b[3] > x - half + EPSILON && b[2] < z + half - EPSILON && b[5] > z - half + EPSILON;
        }
        if (!marine) {
            down();
            return keep;
        }
        held = in && (held || !stood);
        stood = true;
        if (held) {
            for (int i = 0; i < boxes.length; i++) {
                keep[i] = !wall(boxes[i], y);
            }
        }
        return keep;
    }

    private static boolean wall(double[] b, double feet) {
        return b[4] > feet + STEP && b[1] < feet + HEAD - EPSILON;
    }
}
