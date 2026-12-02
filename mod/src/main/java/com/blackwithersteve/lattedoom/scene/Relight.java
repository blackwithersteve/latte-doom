package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.LevelData;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class Relight {
    public static final int WIDTH = 1024;
    private static final int NODE = 6;

    private Relight() {
    }

    public static int headRows(LevelData level) {
        return Math.max(1, (NODE * level.numNodes + level.numSubsectors + WIDTH - 1) / WIDTH);
    }

    public static int sectorRows(LevelData level) {
        return Math.max(1, (level.numSectors + WIDTH - 1) / WIDTH);
    }

    public static ByteBuffer head(LevelData level) {
        final ByteBuffer b = ByteBuffer.allocateDirect(headRows(level) * WIDTH * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int n = 0; n < level.numNodes; n++) {
            b.putInt(level.nodeX(n)).putInt(level.nodeY(n)).putInt(level.nodeDx(n)).putInt(level.nodeDy(n))
                .putInt(level.nodeChild(n, 0)).putInt(level.nodeChild(n, 1));
        }
        for (int ss = 0; ss < level.numSubsectors; ss++) {
            b.putInt(level.subsectorSector(ss));
        }
        b.position(b.capacity()).flip();
        return b;
    }

    public static ByteBuffer sectors(LevelData level, int[] light, int[] base, ByteBuffer into) {
        final int bytes = sectorRows(level) * WIDTH * 4;
        final ByteBuffer b = into != null && into.capacity() == bytes ? into.clear()
            : ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int s = 0; s < level.numSectors; s++) {
            b.putInt(Math.max(0, Math.min(255, light[s])) | (base[s] & 0xFFFF) << 8);
        }
        b.position(b.capacity()).flip();
        return b;
    }

    public static int white(byte[] palette) {
        int best = 0;
        for (int i = 1; i < 256; i++) {
            if (brightness(palette, i) > brightness(palette, best)) {
                best = i;
            }
        }
        return best;
    }

    private static int brightness(byte[] palette, int i) {
        return (palette[i * 3] & 0xFF) + (palette[i * 3 + 1] & 0xFF) + (palette[i * 3 + 2] & 0xFF);
    }

    public static float[] params(float[] world, double eyeX, double eyeY, LevelData level, int white, boolean hand, int handRow,
                                 int handBase, int height, boolean zeroToOne, boolean marine) {
        final float[] p = new float[16];
        System.arraycopy(world, 0, p, 0, 4);
        p[4] = (float) eyeX;
        p[5] = (float) eyeY;
        p[6] = level.numNodes;
        p[7] = marine ? 1 : 0;
        p[8] = NODE * level.numNodes;
        p[9] = headRows(level);
        p[10] = white;
        p[11] = hand ? 1 : 0;
        p[12] = handRow;
        p[13] = handBase;
        p[14] = height;
        p[15] = zeroToOne ? 1 : 0;
        return p;
    }
}
