package com.blackwithersteve.lattedoom.run;

import com.blackwithersteve.lattedoom.picker.DoomPatch;
import com.blackwithersteve.lattedoom.picker.PickerArt;

import java.util.Locale;

final class DoomCanvas {
    static final int W = 320, H = 200;
    static final int[] GOLD = {255, 215, 80}, GREEN = {128, 255, 32}, GRAY = {190, 190, 190}, WHITE = {255, 255, 255}, DIM = {90, 90, 90};
    static final int[] RED = {255, 70, 60};

    final PickerArt art;
    final int[] out;

    DoomCanvas(PickerArt art, int[] out) {
        this.art = art;
        this.out = out;
    }

    void flat(byte[] f, double amount) {
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                out[y * W + x] = 0xFF000000 | art.palette[f[(y % 64) * 64 + (x % 64)] & 0xFF];
            }
        }
        shade(0, 0, W, H, amount);
    }

    void shade(int x0, int y0, int x1, int y1, double amount) {
        for (int y = Math.max(0, y0); y < Math.min(H, y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(W, x1); x++) {
                final int c = out[y * W + x];
                final int r = Math.min(255, (int) (((c >> 16) & 0xFF) * amount)), g = Math.min(255, (int) (((c >> 8) & 0xFF) * amount));
                final int b = Math.min(255, (int) ((c & 0xFF) * amount));
                out[y * W + x] = 0xFF000000 | r << 16 | g << 8 | b;
            }
        }
    }

    void fill(int x0, int y0, int x1, int y1, int[] rgb) {
        for (int y = Math.max(0, y0); y < Math.min(H, y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(W, x1); x++) {
                out[y * W + x] = 0xFF000000 | rgb[0] << 16 | rgb[1] << 8 | rgb[2];
            }
        }
    }

    void patch(DoomPatch d, int x, int y, int[] tint) {
        if (d == null) {
            return;
        }
        for (int cy = 0; cy < d.height(); cy++) {
            for (int cx = 0; cx < d.width(); cx++) {
                final int idx = d.at(cx, cy), px = x + cx, py = y + cy;
                if (idx < 0 || px < 0 || px >= W || py < 0 || py >= H) {
                    continue;
                }
                int c = art.palette[idx];
                if (tint != null) {
                    final double v = Math.max((c >> 16) & 0xFF, Math.max((c >> 8) & 0xFF, c & 0xFF)) / 255.0;
                    c = (int) (tint[0] * v) << 16 | (int) (tint[1] * v) << 8 | (int) (tint[2] * v);
                }
                out[py * W + px] = 0xFF000000 | c;
            }
        }
    }

    void scaled(DoomPatch d, int x, int y, double k) {
        if (d == null) {
            return;
        }
        final int w = (int) (d.width() * k), h = (int) (d.height() * k);
        for (int cy = 0; cy < h; cy++) {
            for (int cx = 0; cx < w; cx++) {
                final int idx = d.at(Math.min(d.width() - 1, (int) (cx / k)), Math.min(d.height() - 1, (int) (cy / k)));
                final int px = x + cx, py = y + cy;
                if (idx >= 0 && px >= 0 && px < W && py >= 0 && py < H) {
                    out[py * W + px] = 0xFF000000 | art.palette[idx];
                }
            }
        }
    }

    private DoomPatch glyph(int ch) {
        return ch == ' ' ? null : art.glyphs.get(ch);
    }

    int text(String s, int x, int y, int[] tint) {
        final String u = s.toUpperCase(Locale.ROOT);
        for (int i = 0; i < u.length(); i++) {
            final char ch = u.charAt(i);
            final DoomPatch g = glyph(ch);
            if (g == null) {
                x += 4;
                continue;
            }
            patch(g, x, y + (".,_".indexOf(ch) >= 0 ? 7 - g.height() : ch == '-' && g.height() < 7 ? 3 : 0), tint);
            x += g.width();
        }
        return x;
    }

    int width(String s) {
        final String u = s.toUpperCase(Locale.ROOT);
        int total = 0;
        for (int i = 0; i < u.length(); i++) {
            final DoomPatch g = glyph(u.charAt(i));
            total += g == null ? 4 : g.width();
        }
        return total;
    }

    String fit(String s, int most) {
        while (width(s) > most && s.length() > 1) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    String shorten(String s, int most) {
        final String[] words = s.split(" ");
        for (int i = words.length - 1; i >= 0 && width(String.join(" ", words)) > most; i--) {
            if (words[i].length() > 5) {
                words[i] = words[i].substring(0, 4) + ".";
            }
        }
        return fit(String.join(" ", words), most);
    }

    void centred(String s, int x0, int x1, int y, int[] tint) {
        text(s, x0 + Math.floorDiv(x1 - x0 - width(s), 2), y, tint);
    }

    void right(String s, int x1, int y, int[] tint) {
        text(s, x1 - width(s), y, tint);
    }

    void button(String label, int x0, int x1, int y, int[] tint) {
        shade(x0, y, x1, y + 15, 0.3);
        centred(label, x0, x1, y + 4, tint);
    }

    void scrollbar(int x, int y0, int y1, int total, int first, int rows) {
        if (total <= rows) {
            return;
        }
        final int span = y1 - y0;
        shade(x, y0, x + 1, y1, 0.55);
        for (int y = y0 + span * first / total; y < y0 + span * (first + rows) / total; y++) {
            fill(x - 1, y, x + 1, y + 1, GRAY);
        }
    }

    static String roman(int n) {
        final String[] r = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return n >= 0 && n < r.length ? r[n] : Integer.toString(n);
    }
}
