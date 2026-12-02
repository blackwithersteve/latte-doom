package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.Snapshot;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class LayerPack {
    private LayerPack() {
    }

    public static int texels(int w) {
        return (w + 3) / 4;
    }

    public static ByteBuffer pack(byte[] fb, int w, int h, ByteBuffer reuse) {
        final int row = texels(w) * 4;
        ByteBuffer out = reuse != null && reuse.capacity() >= row * h ? reuse : ByteBuffer.allocateDirect(row * h).order(ByteOrder.nativeOrder());
        out.clear();
        if (row == w) {
            out.put(fb, 0, w * h);
        } else {
            for (int y = 0; y < h; y++) {
                out.put(fb, y * w, w);
                for (int k = w; k < row; k++) {
                    out.put((byte) 0);
                }
            }
        }
        out.flip();
        return out;
    }

    public static float[] params(Snapshot s, int w, int h, int sentinelIndex, boolean viewCleared) {
        final float[] p = new float[16];
        if (viewCleared && s != null && s.gamestate == Snapshot.GS_LEVEL && s.videoWidth == w && s.videoHeight == h) {
            p[0] = Math.max(0, s.viewWindowX);
            p[1] = Math.max(0, s.viewWindowY);
            p[2] = Math.min(w, s.viewWindowX + s.viewWidth);
            p[3] = Math.min(h, s.viewWindowY + s.viewHeight);
        }
        p[4] = sentinelIndex;
        return p;
    }

    public static ByteBuffer palette(byte[] pal, ByteBuffer reuse) {
        final ByteBuffer out = reuse != null ? reuse : ByteBuffer.allocateDirect(1024).order(ByteOrder.nativeOrder());
        out.clear();
        for (int i = 0; i < 256; i++) {
            out.put(pal[i * 3]).put(pal[i * 3 + 1]).put(pal[i * 3 + 2]).put((byte) 0xFF);
        }
        out.flip();
        return out;
    }
}
