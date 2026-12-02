package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.FrameMeter;
import com.blackwithersteve.lattedoom.engine.GpuTimes;
import com.blackwithersteve.lattedoom.engine.HudFont;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.mixin.GuiStateAccess;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

final class MeterHud {
    private static final int MARGIN = 6, LINE = 11, WIDTH = 150, INSET = 4, ROW_TOP = 3, PANEL_EXTRA = 5, SPACE = 3, GRAPH = 48,
        CAPTION = 13, DASH = 2, DASH_STEP = 3, GUIDE_INSET = 5, HEADROOM = 5, TAG_HALF = 5;
    private static final int PANEL = 0x8C000000, GUIDE = 0xAAFFFFFF, BAR = 0xE6000000, TAG = 0xC8000000;
    static final double SMALLEST = 0.25, LARGEST = 2;
    private static final int GREEN = 0, YELLOW = 1, RED = 2, WHITE = 3, LABEL = 4, DIM = 5;
    private static final int[] STEVE = {0x55FF55, 0xFFFF55, 0xFF5555, 0xFFFFFF, 0xAAAAAA, 0x787878};
    private static final int[] RANGES = {HudFont.CR_GREEN, HudFont.CR_YELLOW, HudFont.CR_RED, HudFont.CR_WHITE, HudFont.CR_GRAY};
    private static final int[] ATLAS_ROW = {0, 1, 2, 3, 4, 4};
    private static final int FACE = 176, FIRST = '!', LAST = ']';
    private static final double FALLBACK_TOP_MS = 40;
    private static final Identifier ATLAS = Identifier.fromNamespaceAndPath("lattedoom", "meter_font");

    private record Row(String label, String value, int role) {
    }

    private record Run(String text, int x, int y, int role, boolean shadow) {
    }

    private static final FrameMeter METER = new FrameMeter();
    private static final long[] TIMES = new long[FrameMeter.MOST];
    private static long[] columns = new long[0];
    private static int level, screenW;
    private static float unit = 1;
    private static double scale = Launch.meterScale();
    private static WeakReference<GuiGraphicsExtractor> sampled = new WeakReference<>(null);
    private static WeakReference<WorldPass> scenePass = new WeakReference<>(null);
    private static long sceneSeen, sceneSum;
    private static List<Row> stats = List.of(), parts = List.of();
    private static String lineFps = "", lineMs = "";
    private static int lineRole;
    private static final long[] GPU_SEEN = new long[5];
    private static final double[] GPU_MS = new double[4];
    private static boolean gpuShown;
    private static final String[] PARTS = {"SCENE BUILD", "SCENE UPLOAD", "SCENE LIGHTS", "SCENE SETUP", "SCENE DRAWS"};
    private static final long[] PARTS_SEEN = new long[6];
    private static final double[] PARTS_MS = new double[5];
    private static double passesShown;

    private static HudFont atlasFont;
    private static DynamicTexture atlas;
    private static int cellW, cellH, atlasW, atlasH, advance;
    private static final int[] BARS = new int[3];
    // one element each: Minecraft tests each GUI element against all before it
    private static final Quads SHAPES = new Quads(4), GLYPHS = new Quads(8);
    private static final List<Run> RUNS = new ArrayList<>();

    private MeterHud() {
    }

    static String set(String arg) {
        final int want = arg.isEmpty() ? (level == 0 ? 1 : 0)
            : arg.length() == 1 && arg.charAt(0) >= '0' && arg.charAt(0) <= '4' ? arg.charAt(0) - '0' : -1;
        if (want < 0) {
            return null;
        }
        if (level == 0) {
            METER.restart();
        }
        level = want;
        WorldPass.timeGpu = level == 4;
        gpuShown = false;
        return "showfps " + level;
    }

    static String scale(String arg) {
        if (arg.isEmpty()) {
            return "showfps_scale " + plain(scale);
        }
        final double want;
        try {
            want = Double.parseDouble(arg);
        } catch (NumberFormatException e) {
            return null;
        }
        if (!(want >= SMALLEST && want <= LARGEST)) {
            return null;
        }
        scale = want;
        Launch.saveMeterScale(want);
        return "showfps_scale " + plain(want);
    }

    private static String plain(double v) {
        return v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v);
    }

    static void hud(GuiGraphicsExtractor g) {
        if (level == 0 || hidden()) {
            return;
        }
        sample(g);
        if (!(Minecraft.getInstance().gui.screen() instanceof WoofScreen)) {
            draw(g, null);
        }
    }

    static void marine(GuiGraphicsExtractor g, WoofEngine engine) {
        if (level == 0 || hidden()) {
            return;
        }
        sample(g);
        final HudFont font = engine.hudFont();
        draw(g, atlas(font) ? font : null);
    }

    private static boolean hidden() {
        return Minecraft.getInstance().gui.hud.isHidden();
    }

    private static void sample(GuiGraphicsExtractor g) {
        if (sampled.get() == g) {
            return;
        }
        sampled = new WeakReference<>(g);
        if (METER.frame(System.nanoTime(), sceneSum())) {
            refresh(METER.numbers());
        }
    }

    private static long sceneSum() {
        final WorldPass p = LatteDoomClient.worldPass();
        if (p != null) {
            if (scenePass.get() != p) {
                scenePass = new WeakReference<>(p);
                sceneSeen = 0;
            }
            sceneSum += p.sceneNanos() - sceneSeen;
            sceneSeen = p.sceneNanos();
        }
        return sceneSum;
    }

    private static void refresh(FrameMeter.Numbers n) {
        lineFps = whole(n.fps()) + " FPS";
        lineMs = "  " + millis(n.frameMillis());
        lineRole = rate(n.fps());
        stats = List.of(new Row("FPS", whole(n.fps()), rate(n.fps())), new Row("AVG", whole(n.avg()), rate(n.avg())),
            new Row("1% LOW", whole(n.low1()), rate(n.low1())), new Row("0.1% LOW", whole(n.low01()), rate(n.low01())),
            new Row("FRAME", millis(n.frameMillis()), WHITE),
            new Row("MIN / MAX", String.format(Locale.ROOT, "%.1f / %.1f ms", n.min() / 1e6, n.max() / 1e6), WHITE));
        parts = parts(n);
    }

    private static List<Row> parts(FrameMeter.Numbers n) {
        final WoofEngine e = LatteDoomClient.engine();
        if (e == null || !e.running()) {
            return List.of();
        }
        final WorldPass pass = LatteDoomClient.worldPass();
        final WorldPass.Counts c = pass == null ? null : pass.counts();
        final boolean ours = e.ownView() && pass != null && pass.failure() == null;
        final List<Row> rows = new ArrayList<>();
        if (ours) {
            rows.add(new Row("SCENE", millis(n.sceneMillis()), WHITE));
            if (level == 4) {
                sceneParts(pass.sceneParts(), n.since(), rows);
                gpu(pass.gpuTimes(), rows);
            }
        }
        rows.add(new Row("WOOF TIC", millis(e.ticMillis()), WHITE));
        rows.add(new Row("MINECRAFT", millis(n.minecraftMillis()), WHITE));
        if (ours) {
            rows.add(new Row("TRIANGLES", grouped(c == null ? 0 : c.triangles()), LABEL));
            rows.add(new Row("DRAW CALLS", grouped(c == null ? 0 : c.calls()), LABEL));
            rows.add(new Row("SPRITES", grouped(c == null ? 0 : c.sprites()) + " / " + grouped(c == null ? 0 : c.things()), LABEL));
            rows.add(new Row("VIEW", "Hardware" + (c == null ? "" : ", " + c.width() + "x" + c.height()), LABEL));
        } else {
            final WoofEngine.Frame f = e.frame();
            rows.add(new Row("VIEW", "Software" + (f == null ? "" : ", " + f.width() + "x" + f.height()), LABEL));
        }
        return rows;
    }

    private static void sceneParts(long[] now, int frames, List<Row> rows) {
        final long passes = now[0] - PARTS_SEEN[0];
        if (passes > 0 && frames > 0) {
            for (int i = 0; i < PARTS_MS.length; i++) {
                PARTS_MS[i] = (now[i + 1] - PARTS_SEEN[i + 1]) / 1e6 / frames;
            }
            passesShown = passes / (double) frames;
        }
        System.arraycopy(now, 0, PARTS_SEEN, 0, now.length);
        for (int i = 0; i < PARTS_MS.length; i++) {
            if (i != 2 || WorldPass.lights > 0) {
                rows.add(new Row(PARTS[i], millis(PARTS_MS[i]), LABEL));
            }
        }
        rows.add(new Row("SCENE PASSES", String.format(Locale.ROOT, "%.2f a frame", passesShown), LABEL));
    }

    private static void gpu(GpuTimes t, List<Row> rows) {
        final long[] now = {t.frames(), t.total(), t.scene(), t.occlusion(), t.bloom()};
        final long frames = now[0] - GPU_SEEN[0];
        if (frames > 0) {
            final float period = RenderSystem.getDevice().getDeviceInfo().timestampPeriod();
            final double k = (period > 0 ? period : 1) / 1e6 / frames;
            for (int i = 0; i < GPU_MS.length; i++) {
                GPU_MS[i] = (now[i + 1] - GPU_SEEN[i + 1]) * k;
            }
            gpuShown = true;
        }
        System.arraycopy(now, 0, GPU_SEEN, 0, now.length);
        if (!gpuShown) {
            return;
        }
        rows.add(new Row("GPU", millis(GPU_MS[0]), WHITE));
        rows.add(new Row("GPU SCENE", millis(GPU_MS[1]), LABEL));
        if (WorldPass.ao > 0) {
            rows.add(new Row("GPU OCCLUSION", millis(GPU_MS[2]), LABEL));
        }
        if (WorldPass.bloom > 0) {
            rows.add(new Row("GPU BLOOM", millis(GPU_MS[3]), LABEL));
        }
    }

    private static String whole(double v) {
        return String.format(Locale.ROOT, "%,d", Math.round(v));
    }

    private static String grouped(int v) {
        return String.format(Locale.ROOT, "%,d", v);
    }

    private static String millis(double ms) {
        return String.format(Locale.ROOT, "%.1f ms", ms);
    }

    private static int rate(double perSecond) {
        final long shown = Math.round(perSecond);
        return shown >= 60 ? GREEN : shown >= 30 ? YELLOW : RED;
    }

    private static void draw(GuiGraphicsExtractor g, HudFont dig) {
        if (METER.numbers() == null) {
            return;
        }
        final int gs = Minecraft.getInstance().getWindow().getGuiScale();
        unit = (float) Math.max(1, gs * scale);
        screenW = (int) (g.guiWidth() * gs / unit);
        SHAPES.clear();
        GLYPHS.clear();
        RUNS.clear();
        if (level == 1) {
            final int x = screenW - MARGIN - width(dig, lineFps) - width(dig, lineMs);
            RUNS.add(new Run(lineFps, x, MARGIN, lineRole, true));
            RUNS.add(new Run(lineMs, x + width(dig, lineFps), MARGIN, LABEL, true));
        } else {
            final int bottom = panel(dig, stats, MARGIN);
            if (level >= 3) {
                final int below = graph(dig, bottom + SPACE);
                if (!parts.isEmpty()) {
                    panel(dig, parts, below + SPACE);
                }
            }
        }
        g.pose().pushMatrix();
        g.pose().scale(unit / gs, unit / gs);
        SHAPES.submit(g, RenderPipelines.GUI, TextureSetup.noTexture());
        if (dig == null) {
            for (Run r : RUNS) {
                g.text(Minecraft.getInstance().font, r.text(), r.x(), r.y(), 0xFF000000 | STEVE[r.role()], r.shadow());
            }
        } else {
            for (Run r : RUNS) {
                glyphs(dig, r);
            }
            GLYPHS.submit(g, RenderPipelines.GUI_TEXTURED, TextureSetup.singleTexture(atlas.getTextureView(), atlas.getSampler()));
        }
        g.pose().popMatrix();
    }

    private static int panel(HudFont dig, List<Row> rows, int top) {
        final int right = screenW - MARGIN, left = right - WIDTH, bottom = top + PANEL_EXTRA + LINE * rows.size();
        SHAPES.rect(left, top, right, bottom, PANEL);
        for (int i = 0; i < rows.size(); i++) {
            final Row r = rows.get(i);
            final int y = top + ROW_TOP + LINE * i;
            RUNS.add(new Run(r.label(), left + INSET, y, LABEL, true));
            RUNS.add(new Run(r.value(), right - INSET - width(dig, r.value()), y, r.role(), true));
        }
        return bottom;
    }

    private static int graph(HudFont dig, int top) {
        final int right = screenW - MARGIN, left = right - WIDTH, base = top + GRAPH;
        SHAPES.rect(left, top, right, base + CAPTION, PANEL);
        final double avg = METER.numbers().avg();
        final double topMs = avg > 0 ? 2000 / avg : FALLBACK_TOP_MS, perMs = (GRAPH - HEADROOM) / topMs;
        final int x0 = left + INSET, cols = Math.round((WIDTH - 2 * INSET) * unit);
        final float step = 1.0f / unit;
        if (columns.length != cols) {
            columns = new long[cols];
        }
        Arrays.fill(columns, 0);
        final int n = METER.graph(TIMES);
        for (int i = 0; i < n; i++) {
            final int c = (int) ((long) i * cols / n);
            columns[c] = Math.max(columns[c], TIMES[i]);
        }
        for (int c = 0; c < cols; c++) {
            if (columns[c] > 0) {
                final int h = Math.max(1, (int) Math.round(Math.min(columns[c] / 1e6, topMs) * perMs * unit));
                final int role = rate(1e9 / columns[c]);
                SHAPES.rect(x0 + c * step, base - h * step, x0 + (c + 1) * step, base, BAR | (dig == null ? STEVE[role] : BARS[role]));
            }
        }
        final double[] guides = {topMs, topMs / 2};
        for (double ms : guides) {
            final float y = base - (int) Math.round(ms * perMs * unit) * step;
            for (int x = left + INSET; x < right - INSET; x += DASH_STEP) {
                SHAPES.rect(x, y, x + DASH, y + step, GUIDE);
            }
        }
        for (double ms : guides) {
            final String label = whole(1000 / ms) + " FPS";
            final int y = base - (int) Math.round(ms * perMs), x = right - GUIDE_INSET - width(dig, label);
            SHAPES.rect(x - 2, y - TAG_HALF, right - GUIDE_INSET + 1, y + TAG_HALF, TAG);
            RUNS.add(new Run(label, x, y - 4, LABEL, false));
        }
        RUNS.add(new Run("FRAME TIME", left + INSET, base + 3, DIM, true));
        return base + CAPTION;
    }

    private static void glyphs(HudFont dig, Run r) {
        final int row = ATLAS_ROW[r.role()];
        final String d = r.text().replace(",", "");
        for (int i = 0; i < d.length(); i++) {
            final char c = Character.toUpperCase(d.charAt(i));
            final HudFont.Glyph gl = c >= FIRST && c <= LAST ? dig.dig()[c] : null;
            if (gl != null) {
                final int x = r.x() + i * advance, y = r.y() + 1, u = (c - FIRST) * cellW, v = row * cellH;
                GLYPHS.glyph(x, y, x + gl.width(), y + gl.height(), (float) u / atlasW, (float) v / atlasH,
                    (float) (u + gl.width()) / atlasW, (float) (v + gl.height()) / atlasH);
            }
        }
    }

    private static int width(HudFont dig, String s) {
        return dig == null ? Minecraft.getInstance().font.width(s) : s.replace(",", "").length() * advance;
    }

    private static boolean atlas(HudFont font) {
        if (font == null || font.palette() == null || font.dig()['0'] == null) {
            return false;
        }
        if (font == atlasFont) {
            return true;
        }
        cellW = cellH = 0;
        for (int c = FIRST; c <= LAST; c++) {
            final HudFont.Glyph gl = font.dig()[c];
            if (gl != null) {
                cellW = Math.max(cellW, gl.width());
                cellH = Math.max(cellH, gl.height());
            }
        }
        atlasW = (LAST - FIRST + 1) * cellW;
        atlasH = RANGES.length * cellH;
        final int[] abgr = new int[atlasW * atlasH];
        for (int r = 0; r < RANGES.length; r++) {
            final byte[] range = font.ranges()[RANGES[r]];
            for (int c = FIRST; c <= LAST; c++) {
                final HudFont.Glyph gl = font.dig()[c];
                for (int at = 0; gl != null && at < gl.width() * gl.height(); at++) {
                    if (gl.mask()[at] != 0) {
                        final int index = gl.pixels()[at] & 0xFF;
                        final int rgb = font.palette()[index == 0 ? 0 : mapped(range, index)];
                        abgr[(r * cellH + at / gl.width()) * atlasW + (c - FIRST) * cellW + at % gl.width()] =
                            0xFF000000 | (rgb & 0xFF) << 16 | (rgb & 0xFF00) | (rgb >> 16 & 0xFF);
                    }
                }
            }
            if (r < BARS.length) {
                BARS[r] = font.palette()[mapped(range, FACE)];
            }
        }
        if (atlas != null) {
            atlas.close();
        }
        atlas = new DynamicTexture("latte-doom meter font", atlasW, atlasH, true);
        Minecraft.getInstance().getTextureManager().register(ATLAS, atlas);
        final NativeImage pixels = atlas.getPixels();
        if (pixels != null) {
            final MemorySegment dst = MemorySegment.ofAddress(pixels.getPointer()).reinterpret((long) abgr.length * 4);
            MemorySegment.copy(abgr, 0, dst, ValueLayout.JAVA_INT_UNALIGNED, 0, abgr.length);
            atlas.upload();
        }
        advance = font.dig()['0'].width();
        atlasFont = font;
        return true;
    }

    private static int mapped(byte[] range, int index) {
        return range == null ? index : range[index] & 0xFF;
    }

    private static final class Quads {
        private final int stride;
        private float[] at;
        private int[] colors = new int[256];
        private int count;
        private float minX, minY, maxX, maxY;

        Quads(int stride) {
            this.stride = stride;
            at = new float[colors.length * stride];
        }

        void clear() {
            count = 0;
            minX = minY = Float.MAX_VALUE;
            maxX = maxY = -Float.MAX_VALUE;
        }

        void glyph(float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1) {
            final int k = rect(x0, y0, x1, y1, -1);
            at[k + 4] = u0;
            at[k + 5] = v0;
            at[k + 6] = u1;
            at[k + 7] = v1;
        }

        int rect(float x0, float y0, float x1, float y1, int color) {
            if (count == colors.length) {
                colors = Arrays.copyOf(colors, count * 2);
                at = Arrays.copyOf(at, count * 2 * stride);
            }
            final int k = count * stride;
            at[k] = x0;
            at[k + 1] = y0;
            at[k + 2] = x1;
            at[k + 3] = y1;
            colors[count++] = color;
            minX = Math.min(minX, x0);
            minY = Math.min(minY, y0);
            maxX = Math.max(maxX, x1);
            maxY = Math.max(maxY, y1);
            return k;
        }

        void submit(GuiGraphicsExtractor g, RenderPipeline pipeline, TextureSetup textures) {
            if (count == 0) {
                return;
            }
            final Matrix3x2f pose = new Matrix3x2f(g.pose());
            final int x = (int) Math.floor(minX), y = (int) Math.floor(minY);
            final ScreenRectangle bounds = new ScreenRectangle(x, y, (int) Math.ceil(maxX) - x, (int) Math.ceil(maxY) - y)
                .transformMaxBounds(pose);
            ((GuiStateAccess) g).lattedoom$guiRenderState().addGuiElement(new Element(pipeline, textures, pose,
                Arrays.copyOf(at, count * stride), Arrays.copyOf(colors, count), stride, bounds));
        }
    }

    private record Element(RenderPipeline pipeline, TextureSetup textureSetup, Matrix3x2fc pose, float[] at, int[] colors, int stride,
                           ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer v) {
            for (int i = 0, k = 0; i < colors.length; i++, k += stride) {
                final float x0 = at[k], y0 = at[k + 1], x1 = at[k + 2], y1 = at[k + 3];
                final int c = colors[i];
                if (stride == 4) {
                    v.addVertexWith2DPose(pose, x0, y0).setColor(c);
                    v.addVertexWith2DPose(pose, x0, y1).setColor(c);
                    v.addVertexWith2DPose(pose, x1, y1).setColor(c);
                    v.addVertexWith2DPose(pose, x1, y0).setColor(c);
                } else {
                    v.addVertexWith2DPose(pose, x0, y0).setUv(at[k + 4], at[k + 5]).setColor(c);
                    v.addVertexWith2DPose(pose, x0, y1).setUv(at[k + 4], at[k + 7]).setColor(c);
                    v.addVertexWith2DPose(pose, x1, y1).setUv(at[k + 6], at[k + 7]).setColor(c);
                    v.addVertexWith2DPose(pose, x1, y0).setUv(at[k + 6], at[k + 5]).setColor(c);
                }
            }
        }

        @Override
        public ScreenRectangle scissorArea() {
            return null;
        }
    }
}
