package com.blackwithersteve.lattedoom.console;

import com.blackwithersteve.lattedoom.engine.HudFont;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;

public final class ConsoleView {
    private static final int INPUT = 0xFFEFEFEF, OUTPUT = 0xFFB7B7B7, WARNING = 0xFFCB0000, PLAYER = 0xFFEBDB57, TYPED = 0xFFFFFFFF,
        STAMP = 0xFF78703C, GHOST = 0xFF6E6E6E;

    private ConsoleView() {
    }

    public static void draw(GuiGraphicsExtractor g, Console c, boolean glass, String ghost, HudFont hudFont) {
        if (!c.shown() || c.height() <= 0) {
            return;
        }
        final Minecraft mc = Minecraft.getInstance();
        final Font font = mc.font;
        final int winW = mc.getWindow().getWidth(), winH = mc.getWindow().getHeight();
        final float gs = (float) mc.getWindow().getGuiScale();
        final double s = winH / 720.0;
        final int h = (int) Math.round(c.height() / (double) Console.FULL * px(351, s));
        g.pose().pushMatrix();
        g.pose().scale(1.0f / gs, 1.0f / gs);
        final GpuTextureView view = ConsoleGlass.view();
        if (glass && view != null && !ConsoleGlass.broken()) {
            g.blit(view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR), 0, 0, winW, h, 0.0f, 1.0f, 1.0f,
                1.0f - (float) h / winH);
        } else {
            g.fill(0, 0, winW, h, 0xE00F1700);
        }
        final int shadowRows = px(7, s);
        for (int i = 0; i < shadowRows; i++) {
            final double keep = 0.55 + 0.065 * (i * 7.0 / Math.max(1, shadowRows));
            g.fill(0, h + i, winW, h + i + 1, (int) Math.round((1 - keep) * 255) << 24);
        }
        final int e1 = px(1, s), e5 = px(5, s), fs = Math.max(1, px(2, s));
        g.fill(0, h - e5, winW, h - e1, 0x96FF0000);
        g.fill(0, h - e1, winW, h, 0xFFB30000);
        tab(g, font, hudFont, winW, h, fs, s);
        final int pitch = px(25, s), x0 = px(18, s), inputY = h - px(32.8, s), scrollX = winW - x0 - px(9, s);
        final int room = scrollX - x0 - px(8, s), above = inputY - px(6, s);
        final List<Row> rows = rows(c.lines(), font, room / fs);
        final int visible = Math.max(1, above / pitch + 1);
        final int first = Math.max(0, rows.size() - c.scroll() - 1);
        int y = above - pitch;
        for (int i = first; i >= 0 && y > -pitch; i--, y -= pitch) {
            final Row r = rows.get(i);
            switch (r.kind) {
                case DIVIDER -> g.fill(x0, y + pitch / 2 - px(1, s), scrollX, y + pitch / 2 + px(1, s), 0x806B6B6B);
                case HEADER -> {
                    g.fill(x0 - px(6, s), y - px(2, s), x0 + font.width(r.text) * fs + px(8, s), y + pitch - px(9, s), 0xE6B30000);
                    text(g, font, r.text, x0, y + px(1, s), fs, 0xFFFFFFFF, false);
                }
                case ROW -> {
                    text(g, font, r.text, x0, y, fs, INPUT, true);
                    text(g, font, r.detail, x0 + COLUMN * fs, y, fs, OUTPUT, true);
                }
                default -> {
                    text(g, font, r.text, x0, y, fs, colour(r.kind), true);
                    if (r.stamp != null) {
                        text(g, font, r.stamp, winW - x0 - px(16, s) - font.width(r.stamp) * fs, y, fs, STAMP, false);
                    }
                }
            }
        }
        if (rows.size() > visible) {
            final int top = px(12, s), bottom = h - px(40, s), w = px(8, s);
            g.fill(scrollX, top, scrollX + w, bottom, 0x6E6B6B6B);
            final int track = Math.max(1, bottom - top), face = Math.max(px(11, s), track * visible / rows.size());
            final int faceBottom = bottom - (int) ((long) (track - face) * c.scroll() / Math.max(1, rows.size() - visible));
            g.fill(scrollX, Math.max(top, faceBottom - face), scrollX + w, faceBottom, 0xFF838383);
        }
        typed(g, font, c, ghost, x0, inputY, fs, room, s);
        g.pose().popMatrix();
    }

    private record Row(Console.Kind kind, String text, String stamp, String detail) {
    }

    private static final int COLUMN = 120;

    private static List<Row> rows(List<Console.Entry> lines, Font font, int width) {
        final List<Row> out = new ArrayList<>();
        for (Console.Entry e : lines) {
            if (e.kind() == Console.Kind.DIVIDER || e.kind() == Console.Kind.HEADER) {
                out.add(new Row(e.kind(), e.kind() == Console.Kind.HEADER ? e.text() : "", null, null));
            } else if (e.kind() == Console.Kind.ROW) {
                final String detail = e.detail() == null ? "" : e.detail();
                boolean firstRow = true;
                if (font.width(e.text()) > COLUMN - 6) {
                    out.add(new Row(e.kind(), e.text(), null, ""));
                    firstRow = false;
                }
                for (String part : wrap(font, detail, width - COLUMN)) {
                    out.add(new Row(e.kind(), firstRow ? e.text() : "", null, part));
                    firstRow = false;
                }
            } else {
                boolean firstRow = true;
                for (String part : wrap(font, e.shown(), e.stamp() == null ? width : width - font.width(e.stamp()) - 12)) {
                    out.add(new Row(e.kind(), part, firstRow ? e.stamp() : null, null));
                    firstRow = false;
                }
            }
        }
        return out;
    }

    private static List<String> wrap(Font font, String rest, int room) {
        if (rest.isEmpty()) {
            return List.of("");
        }
        final List<String> parts = new ArrayList<>();
        do {
            String part = font.plainSubstrByWidth(rest, Math.max(8, room));
            if (part.isEmpty()) {
                part = rest.substring(0, 1);
            } else if (part.length() < rest.length()) {
                final int space = part.lastIndexOf(' ');
                if (space > 0) {
                    part = part.substring(0, space);
                }
            }
            parts.add(part);
            rest = rest.substring(part.length()).stripLeading();
        } while (!rest.isEmpty());
        return parts;
    }

    private static int colour(Console.Kind k) {
        return switch (k) {
            case INPUT -> INPUT;
            case WARNING -> WARNING;
            case PLAYER -> PLAYER;
            default -> OUTPUT;
        };
    }

    private static void text(GuiGraphicsExtractor g, Font font, String s, int x, int y, int fs, int argb, boolean shadow) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(fs, fs);
        g.text(font, s, 0, 0, argb, shadow);
        g.pose().popMatrix();
    }

    private static void typed(GuiGraphicsExtractor g, Font font, Console c, String ghost, int x0, int y, int fs, int room, double s) {
        final String in = c.input();
        int from = 0;
        while (from < c.caret() && font.width(in.substring(from, c.caret())) * fs > room) {
            from++;
        }
        final String shown = font.plainSubstrByWidth(in.substring(from), room / fs);
        final int[] sel = c.selection();
        if (sel != null) {
            final int a = Math.max(from, sel[0]), b = Math.min(from + shown.length(), sel[1]);
            if (b > a) {
                final int ax = x0 + font.width(in.substring(from, a)) * fs, bx = x0 + font.width(in.substring(from, b)) * fs;
                g.fill(ax, y - fs, bx, y + 9 * fs, 0xFF6B6B6B);
            }
        }
        text(g, font, shown, x0, y, fs, TYPED, true);
        final int caretX = x0 + font.width(in.substring(from, Math.min(c.caret(), from + shown.length()))) * fs;
        if (!ghost.isEmpty()) {
            text(g, font, ghost, caretX, y, fs, GHOST, false);
        }
        if ((System.nanoTime() / 400_000_000L) % 2 == 0) {
            g.fill(caretX + 1, y - px(2, s), caretX + 1 + Math.max(1, px(1, s)), y + 9 * fs, 0xFFFFFFFF);
        }
    }

    private static final int[] WHITE_RAMP = {4, 80, 81, 82, 83, 84, 85, 86, 87, 88, 89, 90, 91, 92, 93, 94};

    private static void tab(GuiGraphicsExtractor g, Font font, HudFont hud, int winW, int h, int fs, double s) {
        final int w = px(236, s), th = px(30, s), slant = px(14, s);
        final int x0 = winW - px(30, s) - w, y0 = h - px(1, s);
        for (int yy = 0; yy < th; yy++) {
            final int left = x0 + (int) Math.round(slant * (1.0 - yy / (double) th));
            g.fill(left, y0 + yy, x0 + w, y0 + yy + 1, 0xFFB30000);
        }
        for (int k = 0; k < 3; k++) {
            g.fill(x0 + px(20 + 6 * k, s), y0 + px(7, s), x0 + px(22 + 6 * k, s), y0 + px(23, s), 0xFFFFFFFF);
        }
        final String name = "LATTE DOOM";
        final int cy = y0 + px(8, s);
        int cx = x0 + px(46, s);
        if (hud == null) {
            text(g, font, name, cx, cy, fs, 0xFFFFFFFF, false);
            return;
        }
        for (int i = 0; i < name.length(); i++) {
            final HudFont.Glyph gl = hud.glyph(name.charAt(i));
            if (gl == null) {
                cx += 4 * fs;
                continue;
            }
            for (int gy = 0; gy < gl.height(); gy++) {
                for (int gx = 0; gx < gl.width(); gx++) {
                    final int at = gy * gl.width() + gx;
                    if (gl.mask()[at] != 0) {
                        final int index = gl.pixels()[at] & 0xFF;
                        final int mapped = index >= 176 && index <= 191 ? WHITE_RAMP[index - 176] : index;
                        final int rgb = hud.palette() == null ? 0xFFFFFF : hud.palette()[mapped];
                        final int x = cx + (gx - gl.left()) * fs, yy = cy + (gy - gl.top()) * fs;
                        g.fill(x, yy, x + fs, yy + fs, 0xFF000000 | rgb);
                    }
                }
            }
            cx += gl.width() * fs;
        }
    }

    private static int px(double k, double s) {
        return (int) Math.round(k * s);
    }
}
