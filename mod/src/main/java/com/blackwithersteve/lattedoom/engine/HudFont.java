package com.blackwithersteve.lattedoom.engine;

import java.util.Locale;

public record HudFont(Glyph[] glyphs, Glyph[] dig, byte[][] ranges, int[] palette) {
    public static final int CR_GRAY = 2, CR_GREEN = 3, CR_GOLD = 5, CR_RED = 6, CR_YELLOW = 9, CR_WHITE = 13;

    public record Glyph(int width, int height, int left, int top, byte[] pixels, byte[] mask) {
    }

    public Glyph glyph(char c) {
        final char u = c >= 'a' && c <= 'z' ? (char) (c - 32) : c;
        return u < glyphs.length ? glyphs[u] : null;
    }

    // engine thread, or under the engine lock
    public static HudFont read(WoofNative n) {
        final Glyph[] glyphs = new Glyph[128], dig = new Glyph[128];
        for (int c = '!'; c < 128; c++) {
            glyphs[c] = patch(n, String.format(Locale.ROOT, "STCFN%03d", c));
            if (c <= ']') {
                dig[c] = patch(n, String.format(Locale.ROOT, "DIG%03d", c));
            }
        }
        final byte[][] ranges = new byte[14][];
        for (int cr = 0; cr < 14; cr++) {
            ranges[cr] = n.colorRangeRead(cr);
        }
        final int pp = n.lumpNum("PLAYPAL");
        final byte[] raw = pp < 0 ? null : n.lump(pp);
        int[] palette = null;
        if (raw != null && raw.length >= 768) {
            palette = new int[256];
            for (int i = 0; i < 256; i++) {
                palette[i] = (raw[i * 3] & 0xFF) << 16 | (raw[i * 3 + 1] & 0xFF) << 8 | (raw[i * 3 + 2] & 0xFF);
            }
        }
        return new HudFont(glyphs, dig, ranges, palette);
    }

    private static Glyph patch(WoofNative n, String name) {
        final int num = n.lumpNum(name);
        final int[] size = num < 0 ? null : n.patchSize(num);
        if (size == null || size[0] <= 0 || size[1] <= 0) {
            return null;
        }
        final byte[] px = new byte[size[0] * size[1]], mask = new byte[size[0] * size[1]];
        return n.patchRead(num, px, mask) ? new Glyph(size[0], size[1], size[2], size[3], px, mask) : null;
    }

    public int advance(char c) {
        final Glyph g = glyph(c);
        return g == null ? 4 : g.width();
    }
}
