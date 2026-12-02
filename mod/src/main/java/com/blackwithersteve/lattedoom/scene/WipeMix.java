package com.blackwithersteve.lattedoom.scene;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class WipeMix {
    public record Tables(byte[] rgb32k, byte[] base) {
    }

    private WipeMix() {
    }

    public static float[] params(WipeCut cut, int sentinel, int marker, int fw, int fh, int tw, int th) {
        final int[] or = cut.oldRect(), nr = cut.newRect();
        return new float[]{cut.kind(), cut.fade(), sentinel, marker, or[0], or[1], or[2], or[3], nr[0], nr[1], nr[2], nr[3], fw, fh, tw, th};
    }

    public static float[] which(boolean steve, boolean old, boolean nu, int flipHeight, int oldX, int oldY) {
        return new float[]{steve ? 1 : 0, old ? 1 : 0, nu ? 1 : 0, flipHeight, oldX, oldY, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
    }

    public static ByteBuffer dropTexels(WipeCut cut, int w, int shift) {
        final int[] drop = new int[w];
        java.util.Arrays.fill(drop, -1);
        for (WipeCut.Piece p : cut.pieces()) {
            for (int x = Math.max(0, p.x0()); x < Math.min(w, p.x1()); x++) {
                drop[x] = p.y0() - p.srcY0() + shift;
            }
        }
        final ByteBuffer out = ByteBuffer.allocateDirect(w * 4).order(ByteOrder.nativeOrder());
        for (int d : drop) {
            final int v = Math.max(0, d + 1);
            out.put((byte) v).put((byte) (v >> 8)).put((byte) 0).put((byte) 0xFF);
        }
        out.flip();
        return out;
    }

    public static ByteBuffer tableTexels(Tables t) {
        final ByteBuffer out = ByteBuffer.allocateDirect(1024 * 33 * 4).order(ByteOrder.nativeOrder());
        for (int k = 0; k < 32768; k++) {
            out.put(t.rgb32k()[k]).put((byte) 0).put((byte) 0).put((byte) 0xFF);
        }
        for (int i = 0; i < 1024; i++) {
            if (i < 256) {
                out.put(t.base()[i * 3]).put(t.base()[i * 3 + 1]).put(t.base()[i * 3 + 2]).put((byte) 0xFF);
            } else {
                out.putInt(0);
            }
        }
        out.flip();
        return out;
    }
}
