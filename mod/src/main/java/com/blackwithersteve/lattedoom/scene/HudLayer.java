package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.Snapshot;

public final class HudLayer {
    public static final int MENU_SHADE_FILL = 0x9C000000;

    public static int punchHole(byte[] fb, int w, int h, Snapshot s, int sentinelIndex, boolean viewCleared, int[] out) {
        if (!viewCleared || s == null || s.gamestate != Snapshot.GS_LEVEL || s.videoWidth != w || s.videoHeight != h) {
            return 0;
        }
        final byte sentinel = (byte) sentinelIndex;
        final int x1 = Math.min(w, s.viewWindowX + s.viewWidth), y1 = Math.min(h, s.viewWindowY + s.viewHeight);
        int opened = 0;
        for (int y = Math.max(0, s.viewWindowY); y < y1; y++) {
            for (int x = Math.max(0, s.viewWindowX), at = y * w + x; x < x1; x++, at++) {
                if (fb[at] == sentinel) {
                    out[at] = 0;
                    opened++;
                }
            }
        }
        return opened;
    }

    public static boolean fullShade(int[] shades, int i, int w, int h) {
        return shades[i * 4] <= 0 && shades[i * 4 + 1] <= 0 && shades[i * 4] + shades[i * 4 + 2] >= w && shades[i * 4 + 1] + shades[i * 4 + 3] >= h;
    }

    public static int fullShades(int[] shades, int w, int h) {
        int n = 0;
        for (int i = 0; shades != null && i * 4 + 3 < shades.length; i++) {
            n += fullShade(shades, i, w, h) ? 1 : 0;
        }
        return n;
    }

    public static void convertHoles(byte[] fb, byte[] pal, int w, int h, Snapshot s, int sentinelIndex, boolean viewCleared, boolean anywhere,
                                    int[] out) {
        final int[] abgr = abgr(pal);
        final byte sentinel = (byte) sentinelIndex;
        final int vx0 = Math.max(0, s.viewWindowX), vy0 = Math.max(0, s.viewWindowY);
        final int vx1 = Math.min(w, s.viewWindowX + s.viewWidth), vy1 = Math.min(h, s.viewWindowY + s.viewHeight);
        for (int y = 0, at = 0; y < h; y++) {
            final boolean viewRow = y >= vy0 && y < vy1;
            for (int x = 0; x < w; x++, at++) {
                out[at] = viewCleared && fb[at] == sentinel && (anywhere || viewRow && x >= vx0 && x < vx1) ? 0 : abgr[fb[at] & 0xFF];
            }
        }
    }

    public static void convertWhole(byte[] fb, byte[] pal, int w, int h, int[] out) {
        final int[] abgr = abgr(pal);
        for (int i = 0; i < w * h; i++) {
            out[i] = abgr[fb[i] & 0xFF];
        }
    }

    private static int[] abgr(byte[] pal) {
        final int[] abgr = new int[256];
        for (int i = 0; i < 256; i++) {
            abgr[i] = 0xFF000000 | ((pal[i * 3 + 2] & 0xFF) << 16) | ((pal[i * 3 + 1] & 0xFF) << 8) | (pal[i * 3] & 0xFF);
        }
        return abgr;
    }

    private HudLayer() {
    }
}
