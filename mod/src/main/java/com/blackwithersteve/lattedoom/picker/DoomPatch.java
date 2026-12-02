package com.blackwithersteve.lattedoom.picker;

public record DoomPatch(int width, int height, short[] pixels) {

    public int at(int x, int y) {
        return pixels[y * width + x];
    }

    public static DoomPatch decode(byte[] d) {
        if (d == null || d.length < 8) {
            return null;
        }
        final int w = u16(d, 0), h = u16(d, 2);
        if (w <= 0 || h <= 0 || w > 4096 || h > 4096 || 8L + 4L * w > d.length) {
            return null;
        }
        final short[] px = new short[w * h];
        java.util.Arrays.fill(px, (short) -1);
        for (int x = 0; x < w; x++) {
            int o = (int) Math.min(Integer.MAX_VALUE, u32(d, 8 + 4 * x));
            int last = -1;
            while (o >= 0 && o < d.length) {
                int post = d[o] & 0xFF;
                if (post == 0xFF) {
                    break;
                }
                if (o + 1 >= d.length) {
                    return null;
                }
                if (post <= last) {
                    post += last;
                }
                final int count = d[o + 1] & 0xFF;
                if (o + 3 + count > d.length) {
                    return null;
                }
                for (int k = 0; k < count; k++) {
                    final int y = post + k;
                    if (y < h) {
                        px[y * w + x] = (short) (d[o + 3 + k] & 0xFF);
                    }
                }
                last = post;
                o += count + 4;
            }
        }
        return new DoomPatch(w, h, px);
    }

    private static int u16(byte[] d, int at) {
        return (d[at] & 0xFF) | (d[at + 1] & 0xFF) << 8;
    }

    private static long u32(byte[] d, int at) {
        return (d[at] & 0xFFL) | (d[at + 1] & 0xFFL) << 8 | (d[at + 2] & 0xFFL) << 16 | (d[at + 3] & 0xFFL) << 24;
    }
}
