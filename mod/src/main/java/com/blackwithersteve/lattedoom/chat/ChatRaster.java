package com.blackwithersteve.lattedoom.chat;

import com.blackwithersteve.lattedoom.engine.HudFont;
import com.blackwithersteve.lattedoom.engine.WoofNative;

import java.util.List;

public final class ChatRaster {
    public record Layer(int width, int rows, short[] px) {
    }

    private static final int BOTTOM = 168;

    private ChatRaster() {
    }

    public static Layer draw(HudFont font, List<DoomChat.Line> lines, String typed, boolean cursor, int[] hud, boolean inLevel) {
        final int width = hud[WoofNative.HUD_UNSCALEDW];
        final int x0 = Math.max(0, hud[WoofNative.HUD_DELTAW] - hud[WoofNative.HUD_WIDE_SHIFT]);
        final int lh = Math.max(1, hud[WoofNative.HUD_LINE_HEIGHT]);
        final int wrapAt = Math.max(64, width - 2 * x0);
        final short[] px = new short[width * BOTTOM];
        java.util.Arrays.fill(px, (short) -1);
        int y = inLevel ? hud[WoofNative.HUD_MESSAGE_ROWS] : 0;
        for (DoomChat.Line l : lines) {
            for (String part : DoomChat.wrap(l.text(), wrapAt, c -> font.advance((char) c))) {
                if (y + lh > BOTTOM) {
                    break;
                }
                text(font, px, width, part, x0, y, range(font, l.tone()));
                y += lh;
            }
        }
        if (typed != null) {
            final List<String> parts = DoomChat.wrap(typed + (cursor ? "_" : " "), wrapAt, c -> font.advance((char) c));
            for (int i = Math.max(0, parts.size() - (BOTTOM - y) / lh); i < parts.size() && y + lh <= BOTTOM; i++) {
                text(font, px, width, parts.get(i), x0, y, font.ranges()[HudFont.CR_GOLD]);
                y += lh;
            }
        }
        return new Layer(width, Math.min(BOTTOM, y + 8), px);
    }

    private static byte[] range(HudFont font, DoomChat.Tone tone) {
        return switch (tone) {
            case MESSAGE -> null;
            case PLAYER -> font.ranges()[HudFont.CR_GREEN];
            case GREY -> font.ranges()[HudFont.CR_GRAY];
            case GOLD -> font.ranges()[HudFont.CR_GOLD];
            case WARNING -> font.ranges()[HudFont.CR_RED];
        };
    }

    private static void text(HudFont font, short[] px, int width, String s, int x, int y, byte[] range) {
        int cx = x;
        for (int i = 0; i < s.length(); i++) {
            final HudFont.Glyph g = font.glyph(s.charAt(i));
            if (g == null) {
                cx += 4;
                continue;
            }
            for (int gy = 0; gy < g.height(); gy++) {
                final int py = y - g.top() + gy;
                if (py < 0 || py >= BOTTOM) {
                    continue;
                }
                for (int gx = 0; gx < g.width(); gx++) {
                    final int at = gy * g.width() + gx;
                    final int pxx = cx - g.left() + gx;
                    if (g.mask()[at] == 0 || pxx < 0 || pxx >= width) {
                        continue;
                    }
                    final int index = g.pixels()[at] & 0xFF;
                    px[py * width + pxx] = (short) (range == null ? index : range[index] & 0xFF);
                }
            }
            cx += g.width();
        }
    }

    public static void stamp(Layer layer, int[] frame, int fw, int fh, int[] abgr) {
        final long xstep = ((long) layer.width() << 16) / fw + 1, ystep = (200L << 16) / fh + 1;
        for (int fy = 0; fy < fh; fy++) {
            final int vy = (int) ((fy * ystep) >> 16);
            if (vy >= layer.rows()) {
                break;
            }
            for (int fx = 0; fx < fw; fx++) {
                final int vx = (int) ((fx * xstep) >> 16);
                if (vx >= layer.width()) {
                    break;
                }
                final short index = layer.px()[vy * layer.width() + vx];
                if (index >= 0) {
                    frame[fy * fw + fx] = abgr[index];
                }
            }
        }
    }
}
