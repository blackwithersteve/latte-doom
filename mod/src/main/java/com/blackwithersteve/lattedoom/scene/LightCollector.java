package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.SpriteTable;

import java.util.Arrays;

public final class LightCollector {
    public static final int MOST = 64;
    private static final int FF_FRAMEMASK = 0x7FFF;
    private static final double FAR = 1536;
    private static final double FADE = 96;

    public final float[] place = new float[MOST * 4], colour = new float[MOST * 4];
    /** x, y, z each; shadows trace from these, not from place. */
    public final double[] where = new double[MOST * 3];
    /** Minecraft's light blocks: x, y, z, reach, red, green, blue each, map units. */
    public static volatile float[] minecraft = new float[0];
    /** Their glows: x, y, z, radius, red, green, blue each. */
    public static volatile float[] glows = new float[0];
    /** Their shapes' boxes: low x, y, z, then high. */
    public static volatile float[] shapes = new float[0];
    public int count;

    private final LevelData level;
    private final SpriteTable sprites;
    private final Art art;
    private final LightTable.Light[] bySprite;
    private final float[][] wallColour, flatColour;
    private final float[] wallGlow, flatGlow;
    private final double[] sectorX, sectorY, sectorSize;
    private final int[] sideFirst, sideList;
    private int[] near = new int[1024];
    private double[] found = new double[11 * 256];
    private int foundCount;

    public LightCollector(LevelData level, SpriteTable sprites, Art art) {
        this.level = level;
        this.sprites = sprites;
        this.art = art;
        bySprite = new LightTable.Light[level.spriteNames.length];
        for (int s = 0; s < bySprite.length; s++) {
            bySprite[s] = LightTable.thing(level.spriteNames[s]);
        }
        wallColour = new float[level.textureNames.length][];
        flatColour = new float[level.flatNames.length][];
        wallGlow = new float[level.textureNames.length];
        for (int i = 0; i < wallGlow.length; i++) {
            wallGlow[i] = Glow.wall(level.textureNames[i]);
        }
        flatGlow = new float[level.flatNames.length];
        for (int i = 0; i < flatGlow.length; i++) {
            flatGlow[i] = Glow.flatLight(level.flatNames[i]);
        }
        final double[] box = new double[level.numSectors * 4];
        for (int s = 0; s < level.numSectors; s++) {
            box[s * 4] = box[s * 4 + 1] = Double.POSITIVE_INFINITY;
            box[s * 4 + 2] = box[s * 4 + 3] = Double.NEGATIVE_INFINITY;
        }
        sideFirst = new int[level.numSectors + 1];
        for (int l = 0; l < level.numLines; l++) {
            for (int side = 0; side < 2; side++) {
                final int s = sector(l, side);
                if (s < 0) {
                    continue;
                }
                for (int v : new int[]{level.lineV1(l), level.lineV2(l)}) {
                    final double x = level.vertexX(v) / 65536.0, y = level.vertexY(v) / 65536.0;
                    box[s * 4] = Math.min(box[s * 4], x);
                    box[s * 4 + 1] = Math.min(box[s * 4 + 1], y);
                    box[s * 4 + 2] = Math.max(box[s * 4 + 2], x);
                    box[s * 4 + 3] = Math.max(box[s * 4 + 3], y);
                }
                if (level.lineSide(l, side) >= 0) {
                    sideFirst[s + 1]++;
                }
            }
        }
        for (int s = 0; s < level.numSectors; s++) {
            sideFirst[s + 1] += sideFirst[s];
        }
        sideList = new int[sideFirst[level.numSectors]];
        final int[] next = Arrays.copyOf(sideFirst, level.numSectors);
        for (int l = 0; l < level.numLines; l++) {
            for (int side = 0; side < 2; side++) {
                final int s = sector(l, side);
                if (s >= 0 && level.lineSide(l, side) >= 0) {
                    sideList[next[s]++] = l * 2 + side;
                }
            }
        }
        sectorX = new double[level.numSectors];
        sectorY = new double[level.numSectors];
        sectorSize = new double[level.numSectors];
        for (int s = 0; s < level.numSectors; s++) {
            sectorX[s] = (box[s * 4] + box[s * 4 + 2]) / 2;
            sectorY[s] = (box[s * 4 + 1] + box[s * 4 + 3]) / 2;
            sectorSize[s] = Math.max(box[s * 4 + 2] - box[s * 4], box[s * 4 + 3] - box[s * 4 + 1]);
        }
    }

    public void collect(Snapshot snap, int frac, View view, SceneBuilder builder, byte[] palette) {
        foundCount = 0;
        for (int i = 0; i < snap.numMobjs; i++) {
            final int sprite = snap.mobjSprite(i);
            final LightTable.Light light = sprite >= 0 && sprite < bySprite.length ? bySprite[sprite] : null;
            final int frame = snap.mobjFrame(i) & FF_FRAMEMASK;
            if (light == null || !light.lights(frame) || frame >= sprites.frames(sprite)) {
                continue;
            }
            final int lump = sprites.lump(sprite, frame, 0);
            final double top = lump >= 0 && lump < sprites.numLumps ? sprites.topOffset(lump) / 65536.0 : 32;
            add(snap.mobjXAt(i, frac) / 65536.0, snap.mobjYAt(i, frac) / 65536.0, snap.mobjZAt(i, frac) / 65536.0 + top * light.up(),
                light.reach(), light.r(), light.g(), light.b(), view);
        }
        final float[] mc = minecraft;
        for (int k = 0; k + 7 <= mc.length; k += 7) {
            add(mc[k], mc[k + 1], mc[k + 2], mc[k + 3], mc[k + 4], mc[k + 5], mc[k + 6], view);
        }
        // in index order, so lights equally near keep their order
        final int sectors = builder.visibleCount();
        int n = 0;
        for (int k = 0; k < sectors; k++) {
            final int s = builder.visibleSector(k);
            final int count = sideFirst[s + 1] - sideFirst[s];
            if (n + count > near.length) {
                near = Arrays.copyOf(near, Math.max(near.length * 2, n + count));
            }
            System.arraycopy(sideList, sideFirst[s], near, n, count);
            n += count;
        }
        Arrays.sort(near, 0, n);
        for (int k = 0; k < n; k++) {
            final int l = near[k] >> 1, side = near[k] & 1;
            final int s = sector(l, side);
            final int sd = level.lineSide(l, side);
            final int other = sector(l, side ^ 1);
            final double floor = snap.sectorFloorAt(s, frac) / 65536.0, ceiling = snap.sectorCeilingAt(s, frac) / 65536.0;
            final double oFloor = other < 0 ? ceiling : snap.sectorFloorAt(other, frac) / 65536.0;
            final double oCeiling = other < 0 ? floor : snap.sectorCeilingAt(other, frac) / 65536.0;
            wallLight(l, side, snap.sideMid(sd), other < 0 ? floor : Math.max(floor, oFloor), other < 0 ? ceiling : Math.min(ceiling, oCeiling), view,
                palette);
            if (other >= 0) {
                wallLight(l, side, snap.sideTop(sd), Math.max(oCeiling, floor), ceiling, view, palette);
                wallLight(l, side, snap.sideBottom(sd), floor, Math.min(oFloor, ceiling), view, palette);
            }
        }
        if (sectors > near.length) {
            near = Arrays.copyOf(near, sectors);
        }
        for (int k = 0; k < sectors; k++) {
            near[k] = builder.visibleSector(k);
        }
        Arrays.sort(near, 0, sectors);
        for (int k = 0; k < sectors; k++) {
            final int s = near[k];
            final double floor = snap.sectorFloorAt(s, frac) / 65536.0, ceiling = snap.sectorCeilingAt(s, frac) / 65536.0;
            final double reach = Math.max(128, Math.min(384, sectorSize[s] * 0.6));
            flatLight(snap.sectorFloorPic(s), sectorX[s], sectorY[s], Math.min(floor + 24, (floor + ceiling) / 2), reach, view, palette);
            flatLight(snap.sectorCeilingPic(s), sectorX[s], sectorY[s], Math.max(ceiling - 24, (floor + ceiling) / 2), reach, view, palette);
        }
        final Integer[] order = new Integer[foundCount];
        for (int k = 0; k < foundCount; k++) {
            order[k] = k;
        }
        Arrays.sort(order, (a, b) -> Double.compare(found[a * 11 + 7], found[b * 11 + 7]));
        count = Math.min(MOST, foundCount);
        final double cut = foundCount > MOST ? Math.min(FAR, found[order[MOST] * 11 + 7]) : FAR;
        for (int k = 0; k < count; k++) {
            final int at = order[k] * 11;
            final double fade = Math.max(0, Math.min(1, (cut - found[at + 7]) / FADE));
            place[k * 4] = (float) found[at];
            place[k * 4 + 1] = (float) found[at + 1];
            place[k * 4 + 2] = (float) found[at + 2];
            place[k * 4 + 3] = (float) found[at + 3];
            colour[k * 4] = (float) (found[at + 4] * fade);
            colour[k * 4 + 1] = (float) (found[at + 5] * fade);
            colour[k * 4 + 2] = (float) (found[at + 6] * fade);
            colour[k * 4 + 3] = 1;
            where[k * 3] = found[at + 8];
            where[k * 3 + 1] = found[at + 9];
            where[k * 3 + 2] = found[at + 10];
        }
    }

    private int sector(int line, int side) {
        return side == 0 ? level.lineFrontSector(line) : level.lineBackSector(line);
    }

    private void wallLight(int line, int side, int tex, double bottom, double top, View view, byte[] palette) {
        if (tex <= 0 || tex >= wallColour.length || top <= bottom) {
            return;
        }
        final float glow = wallGlow[tex];
        if (glow <= 0) {
            return;
        }
        final float[] c = colourOf(wallColour, tex, true, palette);
        if (c == null) {
            return;
        }
        final double x1 = level.vertexX(level.lineV1(line)) / 65536.0, y1 = level.vertexY(level.lineV1(line)) / 65536.0;
        final double x2 = level.vertexX(level.lineV2(line)) / 65536.0, y2 = level.vertexY(level.lineV2(line)) / 65536.0;
        final double len = Math.hypot(x2 - x1, y2 - y1);
        if (len < 1) {
            return;
        }
        final double sign = side == 0 ? 1 : -1, nx = (y2 - y1) / len * sign, ny = -(x2 - x1) / len * sign;
        add((x1 + x2) / 2 + nx * 16, (y1 + y2) / 2 + ny * 16, (bottom + top) / 2, Math.max(96, Math.min(256, len * 0.6 + 48)),
            c[0] * glow, c[1] * glow, c[2] * glow, view);
    }

    private void flatLight(int pic, double x, double y, double z, double reach, View view, byte[] palette) {
        if (pic < 0 || pic >= flatColour.length) {
            return;
        }
        final float glow = flatGlow[pic];
        if (glow <= 0) {
            return;
        }
        final float[] c = colourOf(flatColour, pic, false, palette);
        if (c != null) {
            add(x, y, z, reach, c[0] * glow, c[1] * glow, c[2] * glow, view);
        }
    }

    private void add(double x, double y, double z, double reach, double r, double g, double b, View view) {
        final double dx = x - view.x, dy = y - view.y, dz = z - view.z, far = Math.sqrt(dx * dx + dy * dy + dz * dz) - reach;
        if (far > FAR) {
            return;
        }
        if (foundCount * 11 + 11 > found.length) {
            found = Arrays.copyOf(found, found.length * 2);
        }
        final int at = foundCount++ * 11;
        found[at] = dx;
        found[at + 1] = dy;
        found[at + 2] = dz;
        found[at + 3] = reach;
        found[at + 4] = r;
        found[at + 5] = g;
        found[at + 6] = b;
        found[at + 7] = far;
        found[at + 8] = x;
        found[at + 9] = y;
        found[at + 10] = z;
    }

    private float[] colourOf(float[][] cache, int id, boolean wall, byte[] palette) {
        if (cache[id] != null) {
            return cache[id][0] < 0 ? null : cache[id];
        }
        final Art.Texture t = wall ? art.wall(id) : art.flat(id);
        // the palette with no flash: a colour cached in a damage flash would stay red
        final byte[] base = art.basePalette();
        if (base != null) {
            palette = base;
        }
        if (t == null) {
            if (!art.busy()) {
                cache[id] = new float[]{-1, 0, 0};
            }
            return null;
        }
        final int n = t.width() * t.height();
        final int[] rgb = new int[n];
        final int[] bright = new int[n];
        int drawn = 0;
        for (int i = 0; i < n; i++) {
            if (t.mask() != null && t.mask()[i] == 0) {
                continue;
            }
            final int p = t.pixels()[i] & 0xFF;
            final int r = palette[p * 3] & 0xFF, g = palette[p * 3 + 1] & 0xFF, b = palette[p * 3 + 2] & 0xFF;
            rgb[drawn] = r << 16 | g << 8 | b;
            bright[drawn++] = Math.max(r, Math.max(g, b)) << 23 | drawn - 1;
        }
        if (drawn == 0) {
            cache[id] = new float[]{-1, 0, 0};
            return null;
        }
        Arrays.sort(bright, 0, drawn);
        double r = 0, g = 0, b = 0;
        final int from = drawn - Math.max(1, drawn / 4);
        for (int k = from; k < drawn; k++) {
            final int c = rgb[bright[k] & 0x7FFFFF];
            r += c >> 16 & 0xFF;
            g += c >> 8 & 0xFF;
            b += c & 0xFF;
        }
        final double most = Math.max(1, Math.max(r, Math.max(g, b)));
        cache[id] = new float[]{(float) (r / most), (float) (g / most), (float) (b / most)};
        return cache[id];
    }
}
