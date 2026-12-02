package com.blackwithersteve.lattedoom.scene;

public final class BlockBoxes {
    public static final int INTS = 6;

    public static void map(FreeCamera.Anchor a, double minX, double minY, double minZ, double maxX, double maxY, double maxZ, int[] out,
                           int at) {
        out[at] = down(a.mapX(minX));
        out[at + 1] = down(a.mapY(maxZ));
        out[at + 2] = up(a.mapX(maxX));
        out[at + 3] = up(a.mapY(minZ));
        out[at + 4] = down(a.mapZ(minY));
        out[at + 5] = up(a.mapZ(maxY));
    }

    private static int down(double units) {
        return (int) Math.floor(units * 65536);
    }

    private static int up(double units) {
        return (int) Math.ceil(units * 65536);
    }

    private BlockBoxes() {
    }
}
