package com.blackwithersteve.lattedoom.scene;

import com.blackwithersteve.lattedoom.engine.Brightmaps;
import com.blackwithersteve.lattedoom.engine.Lerp;
import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.SpriteTable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public final class SceneBuilder {
    private static final int ML_DONTPEGTOP = 8, ML_DONTPEGBOTTOM = 16;
    private static final double SKY_REACH = 16384;
    private static final int SKY_ATTR = SceneBuffer.attr(SceneBuffer.SKY, 255, 0, false);
    private static final int[][] CHECK = { // r_bsp.c checkcoord
        {3, 0, 2, 1}, {3, 0, 2, 0}, {3, 1, 2, 0}, {0, 0, 0, 0}, {2, 0, 2, 1}, {0, 0, 0, 0}, {3, 1, 3, 0}, {0, 0, 0, 0},
        {2, 0, 3, 1}, {2, 1, 3, 1}, {2, 1, 3, 0}};

    private static final int MF_SPECIAL = 1, MF_SHOOTABLE = 4, MF_NOSECTOR = 8, MF_NOGRAVITY = 0x200, MF_SHADOW = 0x40000,
        MF_NOBLOOD = 0x80000, MF_CORPSE = 0x100000, MF_COUNTKILL = 0x400000, FF_FULLBRIGHT = 0x8000, FF_FRAMEMASK = 0x7FFF;
    private static final double MINZ = 4, MAXZ = 8192;
    private static final double LIFT_MOST = 10;   // GZDoom's gl_sclipthreshold
    public static final int WOOFS = 0, SMART = 1;
    public static volatile boolean spritesFaceEye;
    public static volatile int spriteClipping;
    public static volatile boolean hideViewer;
    // a bit each, for players whose body Minecraft draws
    public int elsewhere;

    private final LevelData level;
    private final SpriteTable spriteTable;
    private final Art art;
    private final float[][] plans;
    private final double[] px, py;
    private final double[][] leafEdges;
    private final Clipper clipper = new Clipper();
    private final int[] seen, visible;
    private int stamp, visibleCount, spritesDrawn;
    private boolean smart;

    private Snapshot snap;
    public Brightmaps brightmaps = Brightmaps.NONE;
    private boolean brightOn;
    private int frac;
    private View view;
    private SceneBuffer out;

    private static final int MOST_CUTS = 48;
    private static final int SLICE_SHIFT = 20, SLICES = 1 << (32 - SLICE_SHIFT);
    private final double[] sliceDepth = new double[SLICES];
    private final int[] sliceStamp = new int[SLICES];
    private static final int LINE_SHIFT = 22, LINE_SLICES = 1 << (32 - LINE_SHIFT);
    private final int[] lineHead = new int[LINE_SLICES], lineHeadStamp = new int[LINE_SLICES];
    private int[] lineNext = new int[4096], lineOf = new int[4096];
    private int lineEntries;
    // walkers run on helper threads: each owns its scratch, the frame is read only
    private static final int HELPERS = Math.max(0, Math.min(7, Runtime.getRuntime().availableProcessors() - 2));
    private static final ExecutorService POOL = HELPERS == 0 ? null : Executors.newFixedThreadPool(HELPERS, r -> {
        final Thread t = new Thread(r, "Latte Doom sprite walks");
        t.setDaemon(true);
        return t;
    });
    private static final int SHARED_FROM = 64, CHUNK = 8;
    private final Walker[] walkers = new Walker[HELPERS + 1];
    private Job[] jobs = new Job[256];
    private int jobCount;
    private final double[] partition;
    private final Fake fkFront = new Fake(), fkBack = new Fake(), fkPlane = new Fake(), fkThing = new Fake();
    private final Fake fkOpenF = new Fake(), fkOpenB = new Fake();
    private int viewHeightSec = -1;
    private int tint = -1;
    private static final double ONE = 1 / 65536.0;

    public SceneBuilder(LevelData level, FlatMesher.Result mesh, SpriteTable spriteTable, Art art) {
        this.level = level;
        this.spriteTable = spriteTable;
        this.art = art;
        plans = mesh.tris();
        px = new double[level.numVertices];
        py = new double[level.numVertices];
        for (int i = 0; i < px.length; i++) {
            px[i] = level.vertexX(i) / 65536.0;
            py[i] = level.vertexY(i) / 65536.0;
        }
        seen = new int[level.numSectors];
        visible = new int[level.numSectors];
        partition = new double[level.numNodes * 4];
        for (int n = 0; n < level.numNodes; n++) {
            partition[n * 4] = level.nodeX(n) / 65536.0;
            partition[n * 4 + 1] = level.nodeY(n) / 65536.0;
            partition[n * 4 + 2] = level.nodeDx(n) / 65536.0;
            partition[n * 4 + 3] = level.nodeDy(n) / 65536.0;
        }
        leafEdges = leafEdges(mesh);
    }

    private double[][] leafEdges(FlatMesher.Result mesh) {
        final List<List<Double>> per = new ArrayList<>();
        for (int i = 0; i < level.numSubsectors; i++) {
            per.add(null);
        }
        for (int s = 0; s < level.numSectors; s++) {
            if (!mesh.carved()[s]) {
                continue;
            }
            final float[] t = mesh.tris()[s];
            double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
            for (int i = 0; i + 1 < t.length; i += 2) {
                x0 = Math.min(x0, t[i]);
                x1 = Math.max(x1, t[i]);
                y0 = Math.min(y0, t[i + 1]);
                y1 = Math.max(y1, t[i + 1]);
            }
            final List<Integer> near = new ArrayList<>();
            for (int l = 0; l < level.numLines; l++) {
                final double ax = px[level.lineV1(l)], ay = py[level.lineV1(l)], bx = px[level.lineV2(l)], by = py[level.lineV2(l)];
                if (Math.max(ax, bx) >= x0 - 1 && Math.min(ax, bx) <= x1 + 1 && Math.max(ay, by) >= y0 - 1 && Math.min(ay, by) <= y1 + 1) {
                    near.add(l);
                }
            }
            for (int i = 0; i + 5 < t.length; i += 6) {
                for (int k = 0; k < 3; k++) {
                    final int k2 = (k + 1) % 3;
                    stretches(mesh, s, near, t[i + 2 * k], t[i + 2 * k + 1], t[i + 2 * k2], t[i + 2 * k2 + 1], per);
                }
            }
        }
        final double[][] out = new double[level.numSubsectors][];
        for (int i = 0; i < out.length; i++) {
            final List<Double> e = per.get(i);
            out[i] = new double[e == null ? 0 : e.size()];
            for (int k = 0; k < out[i].length; k++) {
                out[i][k] = e.get(k);
            }
        }
        return out;
    }

    private void stretches(FlatMesher.Result mesh, int s, List<Integer> near, double ax, double ay, double bx, double by,
                           List<List<Double>> per) {
        final double len = Math.hypot(bx - ax, by - ay);
        if (len < 1e-6) {
            return;
        }
        final int steps = Math.max(8, (int) Math.ceil(len / 4));
        double u0 = 0;
        long c0 = beyond(s, near, ax, ay, bx, by, len, 0.5 / steps);
        for (int i = 1; i <= steps; i++) {
            final double um = (i + 0.5) / steps;
            final long c = i == steps ? Long.MIN_VALUE : beyond(s, near, ax, ay, bx, by, len, um);
            if (c == c0) {
                continue;
            }
            double lo = (i - 0.5) / steps, hi = Math.min(1, um);
            if (c != Long.MIN_VALUE) {
                for (int it = 0; it < 30; it++) {
                    final double mid = (lo + hi) / 2;
                    if (beyond(s, near, ax, ay, bx, by, len, mid) == c0) {
                        lo = mid;
                    } else {
                        hi = mid;
                    }
                }
            } else {
                hi = 1;
            }
            if (c0 >= 0 && hi - u0 > 1e-9) {
                final int in = (int) (c0 & 0xFFFFFFFFL), outLeaf = (int) (c0 >>> 32), other = level.subsectorSector(outLeaf);
                final double x1 = ax + hi * (bx - ax), y1 = ay + hi * (by - ay), x2 = ax + u0 * (bx - ax), y2 = ay + u0 * (by - ay);
                add(per, in, x1, y1, x2, y2, s, other);
                if (!mesh.carved()[other]) {
                    add(per, outLeaf, x2, y2, x1, y1, other, s);
                }
            }
            u0 = hi;
            c0 = c;
        }
    }

    private static void add(List<List<Double>> per, int ss, double x1, double y1, double x2, double y2, int front, int back) {
        List<Double> e = per.get(ss);
        if (e == null) {
            e = new ArrayList<>();
            per.set(ss, e);
        }
        e.add(x1);
        e.add(y1);
        e.add(x2);
        e.add(y2);
        e.add((double) front);
        e.add((double) back);
    }

    private long beyond(int s, List<Integer> near, double ax, double ay, double bx, double by, double len, double u) {
        final double x = ax + u * (bx - ax), y = ay + u * (by - ay);
        for (int l : near) {
            final double x1 = px[level.lineV1(l)], y1 = py[level.lineV1(l)], x2 = px[level.lineV2(l)], y2 = py[level.lineV2(l)];
            final double lx = x2 - x1, ly = y2 - y1, ll = lx * lx + ly * ly;
            if (ll == 0) {
                continue;
            }
            final double f = ((x - x1) * lx + (y - y1) * ly) / ll;
            if (f >= -1e-6 && f <= 1 + 1e-6 && Math.abs((x - x1) * ly - (y - y1) * lx) / Math.sqrt(ll) < 0.01) {
                return -2;
            }
        }
        final double nx = (by - ay) / len * 0.02, ny = -(bx - ax) / len * 0.02;
        final int outLeaf = pointLeaf(x + nx, y + ny), inLeaf = pointLeaf(x - nx, y - ny);
        if (level.subsectorSector(outLeaf) == s) {
            return -1;
        }
        return (long) outLeaf << 32 | inLeaf;
    }

    private int root() {
        return level.numNodes == 0 ? LevelData.SUBSECTOR_FLAG : level.numNodes - 1;
    }

    private static int leaf(int n) {
        return n == -1 ? 0 : n & ~LevelData.SUBSECTOR_FLAG;
    }

    private int pointLeaf(double x, double y) {
        int n = root();
        while ((n & LevelData.SUBSECTOR_FLAG) == 0) {
            n = level.nodeChild(n, side(n, x, y));
        }
        return leaf(n);
    }

    private int side(int n, double x, double y) {
        final double nx = partition[n * 4], ny = partition[n * 4 + 1], dx = partition[n * 4 + 2], dy = partition[n * 4 + 3];
        if (dx == 0) {
            return x <= nx ? (dy > 0 ? 1 : 0) : (dy < 0 ? 1 : 0);
        }
        if (dy == 0) {
            return y <= ny ? (dx < 0 ? 1 : 0) : (dx > 0 ? 1 : 0);
        }
        return sideOf(x, y, nx, ny, dx, dy);
    }

    private int sideOf(int n, double x, double y) {
        return sideOf(x, y, partition[n * 4], partition[n * 4 + 1], partition[n * 4 + 2], partition[n * 4 + 3]);
    }

    private static int sideOf(double x, double y, double nx, double ny, double dx, double dy) {
        return (y - ny) * dx < dy * (x - nx) ? 0 : 1;
    }

    private void openBleeds(int ss) {
        final double[] e = leafEdges[ss];
        for (int i = 0; i + 5 < e.length; i += 6) {
            final double x1 = e[i], y1 = e[i + 1], x2 = e[i + 2], y2 = e[i + 3];
            final int front = (int) e[i + 4], back = (int) e[i + 5];
            final int a1 = view.angleTo(x1, y1), a2 = view.angleTo(x2, y2);
            if (a1 == a2 || Integer.compareUnsigned(a1 - a2, 0x80000000) >= 0 || !clipper.open(a2, a1)) {
                continue;
            }
            final Fake fs = fake(front, false, fkOpenF), fb = fake(back, true, fkOpenB);
            final double ff = fs.floor, fc = fs.ceiling, bf = fb.floor, bc = fb.ceiling;
            final boolean bothSky = level.isSkyPic(fs.ceilingPicRaw) && level.isSkyPic(fb.ceilingPicRaw);
            if (bf > ff) {
                bleed(back, x1, y1, x2, y2, false, ff);
            }
            if (bc < fc && !bothSky) {
                bleed(back, x1, y1, x2, y2, true, fc);
            }
        }
    }

    public void build(Snapshot snapshot, int fraction, View camera, SceneBuffer buffer) {
        snap = snapshot;
        brightOn = snapshot.brightmapsOn;
        frac = fraction;
        view = camera;
        out = buffer;
        out.begin();
        clipper.clear();
        stamp++;
        lineEntries = 0;
        visibleCount = 0;
        spritesDrawn = 0;
        smart = spriteClipping == SMART;
        final int pm = snap.playerMobj(snap.displayPlayer);
        final int ps = view.free ? FreeCamera.sectorAt(level, view.x, view.y, false)
            : pm >= 0 && pm < snap.numMobjs ? snap.mobjSector(pm) : -1;
        viewHeightSec = ps >= 0 && ps < level.numSectors ? level.sectorHeightSec(ps) : -1;
        eyeColormap = view.free ? FreeCamera.colormap(level, snap, ps, view.z) : snap.viewColormap;
        final int half = view.halfFov();
        if (half != 0) {
            if (!smart) {
                slices(view.angle + half, view.angle - half, 0, true);
            }
            clipper.close(view.angle + half, view.angle - half);
        }
        node(root());
        for (int i = 0; i < visibleCount; i++) {
            planes(visible[i]);
        }
        if (spriteTable != null) {
            final int self = hideViewer ? pm : -1;
            jobCount = 0;
            for (int i = 0; i < snap.numMobjs; i++) {
                if (i != self && shows(i) && (elsewhere == 0 || snap.mobjPlayer(i) < 0 || (elsewhere >> snap.mobjPlayer(i) & 1) == 0)) {
                    thing(i);
                }
            }
            if (smart) {
                for (int k = 0; k < jobCount; k++) {
                    jobs[k].whole();
                }
            } else {
                walkAll();
            }
            for (int k = 0; k < jobCount; k++) {
                emit(jobs[k]);
            }
        }
        out.sortGlass();
    }

    private boolean shows(int i) {
        final int sector = snap.mobjSector(i);
        if (sector < 0 || sector >= seen.length || (snap.mobjFlags(i) & MF_NOSECTOR) != 0) {
            return false;
        }
        if (seen[sector] == stamp) {
            return true;
        }
        for (int k = 0; snap.nearbyThings && k < 4; k++) {
            final int reach = snap.mobjReach(i, k);
            if (reach < 0 || reach >= seen.length) {
                break;
            }
            if (seen[reach] == stamp) {
                return true;
            }
        }
        return false;
    }

    private boolean woofRejects(int fx, int fy) {
        final int trX = fx - (int) Math.round(view.x * 65536), trY = fy - (int) Math.round(view.y * 65536);
        final int sin = FineSine.sin(view.angle), cos = FineSine.cos(view.angle);
        final int tz = Lerp.fixedMul(trX, cos) + Lerp.fixedMul(trY, sin);
        final int tx = -(Lerp.fixedMul(trY, cos) - Lerp.fixedMul(trX, sin));
        final boolean near = tz < (int) MINZ << 16 || tz > (int) MAXZ << 16;
        final boolean aside = !near && Math.abs(tx) / view.projectSlope > tz;
        return near || aside;
    }

    private void thing(int i) {
        final int fx = snap.mobjXAt(i, frac), fy = snap.mobjYAt(i, frac);
        final double x = fx / 65536.0, y = fy / 65536.0, z = snap.mobjZAt(i, frac) / 65536.0;
        final double depth = (x - view.x) * view.cos + (y - view.y) * view.sin;
        if (view.free ? depth < MINZ || depth > MAXZ : woofRejects(fx, fy)) {
            return;
        }
        final int sprite = snap.mobjSprite(i), frame = snap.mobjFrame(i) & FF_FRAMEMASK;
        if (frame >= spriteTable.frames(sprite)) {
            return;
        }
        final boolean mirrored = snap.mobjMirrored(i);
        int rotation = 0;
        if (spriteTable.rotates(sprite, frame)) {
            rotation = (view.angleTo(x, y) - snap.mobjAngleAt(i, frac) + 0x90000000) >>> 29;
            if (mirrored) {
                rotation = (8 - rotation) & 7;
            }
        }
        final int lump = spriteTable.lump(sprite, frame, rotation);
        if (lump < 0 || lump >= spriteTable.numLumps) {
            return;
        }
        final boolean flip = mirrored ^ spriteTable.flipped(sprite, frame, rotation);
        final int art0 = spriteTable.firstLump + lump, translation = snap.mobjTranslation(i);
        final Art.Texture t = art.sprite(art0, translation);
        if (t == null) {
            return;
        }
        final double width = spriteTable.width(lump) / 65536.0, offset = spriteTable.leftOffset(lump) / 65536.0;
        final double left = flip ? width - offset : offset;
        final boolean upright = !spritesFaceEye;
        final double sp = upright ? 0 : Math.sin(view.pitch), cp = upright ? 1 : Math.cos(view.pitch);
        final double rx = view.sin, ry = -view.cos;
        final double ux = -view.stretch * sp * view.cos, uy = -view.stretch * sp * view.sin, uz = cp;
        final double s1 = -left, s2 = width - left;
        final double ht = spriteTable.topOffset(lump) / 65536.0, hb = ht - t.height();
        final int sector = snap.mobjSector(i);
        final double lift = smart ? smartLift(snap.mobjFlags(i), snap.mobjType(i) == 0, snap.sectorFloorAt(sector, frac) / 65536.0 - z - hb) : 0;
        final double bx = x - view.x, by = y - view.y, bz = z + lift - view.z;

        final int hs = level.sectorHeightSec(sector);
        if (hs >= 0) {
            final double gzt = z + ht, hsFloor = snap.sectorFloor(hs) / 65536.0, hsCeiling = snap.sectorCeiling(hs) / 65536.0;
            final int phs = viewHeightSec;
            if ((phs >= 0 && view.z < snap.sectorFloor(phs) / 65536.0) ? z >= hsFloor : gzt < hsFloor) {
                return;
            }
            if ((phs >= 0 && view.z > snap.sectorCeiling(phs) / 65536.0) ? gzt < hsCeiling && view.z >= hsCeiling : z >= hsCeiling) {
                return;
            }
        }
        final int row = DoomLight.wallRow(thingLight(sector) >> 4, 0, snap.playerExtraLight(snap.displayPlayer) + snap.extraBrightness, depth);
        final int attr = SceneBuffer.attr(SceneBuffer.SPRITE, row << 4, 0, true)
            | ((snap.mobjFrame(i) & FF_FULLBRIGHT) != 0 ? SceneBuffer.FULLBRIGHT : 0) | SceneBuffer.tint(thingTint(i, sector))
            | SceneBuffer.bright(snap.mobjBright(i));
        final int id = SceneBuffer.spriteId(art0, translation);
        final int through = (snap.mobjFlags(i) & MF_SHADOW) != 0 ? SceneBuffer.FUZZ : snap.mobjTranmap(i);
        final double zt = bz + uz * ht, zb = bz + uz * hb;
        final double floor = snap.sectorFloorAt(sector, frac) / 65536.0 - view.z, ceiling = snap.sectorCeilingAt(sector, frac) / 65536.0 - view.z;
        final boolean skyFloor = level.isSkyPic(snap.sectorFloorPicRaw(sector));
        final boolean skyCeiling = level.isSkyPic(snap.sectorCeilingPicRaw(sector));
        final double low = floor < 0 && floor > zb && !skyFloor ? Math.min(floor, zt) : zb;
        final double high = ceiling > 0 && ceiling < zt && !skyCeiling ? Math.max(Math.max(ceiling, zb), low) : zt;
        final double hair = 1 - 1.0 / 1024 - 1 / (8 * (depth + 64));
        final float ua = flip ? 1 : 0, ub = flip ? 0 : 1;
        final boolean pullLow = !smart && zb < low && planeRuns(bx + rx * s1 + ux * hb, by + ry * s1 + uy * hb, bx + rx * s2 + ux * hb,
            by + ry * s2 + uy * hb, floor * hair / zb, floor, false);
        final boolean pullHigh = !smart && high < zt && planeRuns(bx + rx * s1 + ux * ht, by + ry * s1 + uy * ht, bx + rx * s2 + ux * ht,
            by + ry * s2 + uy * ht, ceiling * hair / zt, ceiling, true);
        final Job j = nextJob();
        j.id = id;
        j.through = through;
        j.depth = depth;
        j.attr = attr;
        j.hb = hb;
        j.ht = ht;
        j.hLow = pullLow ? (low - bz) / uz : hb;
        j.hHigh = pullHigh ? (high - bz) / uz : ht;
        j.floorPlane = floor * hair;
        j.ceilingPlane = ceiling * hair;
        j.s1 = s1;
        j.s2 = s2;
        j.ua = ua;
        j.ub = ub;
        final double[] q = j.q;
        q[0] = bx;
        q[1] = by;
        q[2] = bz;
        q[3] = rx;
        q[4] = ry;
        q[5] = ux;
        q[6] = uy;
        q[7] = uz;
        q[8] = s1;
        q[9] = s2;
        q[10] = ht;
        q[11] = t.height();
        jobCount++;
    }

    public static double smartLift(int flags, boolean player, double sunk) {
        final boolean monster = !player && ((flags & MF_COUNTKILL) != 0 || (flags & (MF_SHOOTABLE | MF_NOBLOOD)) == MF_SHOOTABLE);
        if ((flags & MF_CORPSE) != 0 || !(player || monster || (flags & MF_SPECIAL) != 0) || sunk <= 0) {
            return 0;
        }
        return sunk >= LIFT_MOST && (!monster || (flags & MF_NOGRAVITY) != 0 || sunk > LIFT_MOST * 1.8) ? 0 : sunk;
    }

    private Job nextJob() {
        if (jobCount == jobs.length) {
            jobs = Arrays.copyOf(jobs, jobs.length * 2);
        }
        return jobs[jobCount] != null ? jobs[jobCount] : (jobs[jobCount] = new Job());
    }

    private Walker walker(int k) {
        return walkers[k] != null ? walkers[k] : (walkers[k] = new Walker());
    }

    private void walkAll() {
        if (POOL == null || jobCount < SHARED_FROM) {
            final Walker w = walker(0);
            for (int k = 0; k < jobCount; k++) {
                w.work(jobs[k]);
            }
            return;
        }
        final AtomicInteger next = new AtomicInteger();
        final int helpers = Math.min(HELPERS, (jobCount - 1) / CHUNK);
        final CountDownLatch done = new CountDownLatch(helpers);
        final Throwable[] failed = new Throwable[helpers];
        for (int h = 0; h < helpers; h++) {
            final Walker w = walker(h + 1);
            final int slot = h;
            POOL.execute(() -> {
                try {
                    walk(w, next);
                } catch (Throwable e) {
                    failed[slot] = e;
                } finally {
                    done.countDown();
                }
            });
        }
        walk(walker(0), next);
        boolean interrupted = false;
        while (true) {
            try {
                done.await();
                break;
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        for (Throwable e : failed) {
            if (e != null) {
                throw new IllegalStateException("a sprite walk failed", e);
            }
        }
    }

    private void walk(Walker w, AtomicInteger next) {
        for (int k; (k = next.getAndAdd(CHUNK)) < jobCount; ) {
            for (int end = Math.min(jobCount, k + CHUNK); k < end; k++) {
                w.work(jobs[k]);
            }
        }
    }

    private void emit(Job j) {
        final SceneBuffer.Batch b = j.through != 0 ? out.glass(SceneBuffer.SPRITE, j.id, j.through, j.depth) : out.batch(SceneBuffer.SPRITE, j.id);
        final int had = b.vertices;
        final double[] q = j.q, d = j.bandData;
        for (int k = 0; k < j.bandCount; k++) {
            final double from = d[k * 5 + 2], to = d[k * 5 + 3];
            q[8] = from;
            q[9] = to;
            band(b, q, d[k * 5], d[k * 5 + 1], (float) (j.ua + (j.ub - j.ua) * (from - j.s1) / (j.s2 - j.s1)),
                (float) (j.ua + (j.ub - j.ua) * (to - j.s1) / (j.s2 - j.s1)), j.attr, d[k * 5 + 4]);
        }
        if (b.vertices > had) {
            spritesDrawn++;
        }
    }

    public int spritesDrawn() {
        return spritesDrawn;
    }

    private final class Walker {
        private int cuts;
        private final double[] cut = new double[4 * MOST_CUTS], edges = new double[2 * MOST_CUTS + 4], active = new double[2 * MOST_CUTS];
        private final double[] wedge = new double[6];
        private final long[] lineCut = new long[level.numLines];
        private final Fake[] fakes = new Fake[level.numSectors * 2];
        private final int[] fakeStamp = new int[level.numSectors * 2];
        private long walkStamp;
        private double wedgeMinX, wedgeMaxX, wedgeMinY, wedgeMaxY;

        void work(Job j) {
            final double[] q = j.q;
            cuts = 0;
            if (hidden(j)) {
                j.bandCount = 0;
                return;
            }
            findCuts(q, j.hb, j.ht, j.depth);
            j.bandCount = 0;
            int n = 0;
            edges[n++] = j.hb;
            edges[n++] = j.ht;
            edges[n++] = j.hLow;
            edges[n++] = j.hHigh;
            for (int c = 0; c < cuts; c++) {
                edges[n++] = cut[c * 4 + 2];
                edges[n++] = cut[c * 4 + 3];
            }
            Arrays.sort(edges, 0, n);
            for (int e = 0; e + 1 < n; e++) {
                final double top = edges[e + 1], bottom = edges[e];
                if (top - bottom < 1e-6) {
                    continue;
                }
                final double plane = top <= j.hLow + 1e-9 ? j.floorPlane : bottom >= j.hHigh - 1e-9 ? j.ceilingPlane : 0;
                int m = 0;
                for (int c = 0; c < cuts; c++) {
                    if (cut[c * 4 + 2] <= bottom + 1e-9 && cut[c * 4 + 3] >= top - 1e-9) {
                        int k = m++;
                        while (k > 0 && active[(k - 1) * 2] > cut[c * 4]) {
                            active[k * 2] = active[(k - 1) * 2];
                            active[k * 2 + 1] = active[(k - 1) * 2 + 1];
                            k--;
                        }
                        active[k * 2] = cut[c * 4];
                        active[k * 2 + 1] = cut[c * 4 + 1];
                    }
                }
                double from = j.s1;
                for (int k = 0; k <= m; k++) {
                    final double to = k < m ? Math.min(active[k * 2], j.s2) : j.s2;
                    if (to > from) {
                        j.addBand(top, bottom, from, to, plane);
                    }
                    if (k < m) {
                        from = Math.max(from, active[k * 2 + 1]);
                    }
                }
            }
        }

        private void findCuts(double[] q, double hb, double ht, double depth) {
            wedge[0] = view.x;
            wedge[1] = view.y;
            wedge[2] = q[0] + q[3] * q[8] + view.x;
            wedge[3] = q[1] + q[4] * q[8] + view.y;
            wedge[4] = q[0] + q[3] * q[9] + view.x;
            wedge[5] = q[1] + q[4] * q[9] + view.y;
            wedgeMinX = Math.min(wedge[0], Math.min(wedge[2], wedge[4])) - 1;
            wedgeMaxX = Math.max(wedge[0], Math.max(wedge[2], wedge[4])) + 1;
            wedgeMinY = Math.min(wedge[1], Math.min(wedge[3], wedge[5])) - 1;
            wedgeMaxY = Math.max(wedge[1], Math.max(wedge[3], wedge[5])) + 1;
            walkStamp++;
            drawnCuts(q, hb, ht, depth);
        }

        private void cutBy(int line, double[] q, double hb, double ht, double depth) {
            final double ex = wedge[0], ey = wedge[1], ax = wedge[2], ay = wedge[3], bx = wedge[4], by = wedge[5];
            final double x1 = px[level.lineV1(line)], y1 = py[level.lineV1(line)], x2 = px[level.lineV2(line)], y2 = py[level.lineV2(line)];
            if (Math.max(x1, x2) < wedgeMinX || Math.min(x1, x2) > wedgeMaxX || Math.max(y1, y2) < wedgeMinY
                || Math.min(y1, y2) > wedgeMaxY) {
                return;
            }
            if (lineCut[line] == walkStamp) {
                return;
            }
            lineCut[line] = walkStamp;
            final double d1 = (x1 - ex) * view.cos + (y1 - ey) * view.sin, d2 = (x2 - ex) * view.cos + (y2 - ey) * view.sin;
            if (Math.min(d1, d2) > depth || !inWedge(ex, ey, ax, ay, bx, by, x1, y1, x2, y2)) {
                return;
            }
            final double eyeSide = (x2 - x1) * (ey - y1) - (y2 - y1) * (ex - x1);
            final double midSide = (x2 - x1) * (q[1] + ey - y1) - (y2 - y1) * (q[0] + ex - x1);
            if ((Math.max(d1, d2) > depth && eyeSide * midSide > 0) || (level.lineBackSector(line) < 0 && eyeSide >= 0)) {
                return;
            }
            final double lat0 = q[0] * view.sin - q[1] * view.cos;
            final double e1 = onQuad(x1, y1, x2, y2, depth) - lat0, e2 = onQuad(x2, y2, x1, y1, depth) - lat0;
            final double sFrom = Math.max(q[8], Math.min(e1, e2)), sTo = Math.min(q[9], Math.max(e1, e2));
            if (sTo <= sFrom) {
                return;
            }
            final int fr = eyeSide < 0 ? level.lineFrontSector(line) : level.lineBackSector(line);
            final int bk = eyeSide < 0 ? level.lineBackSector(line) : level.lineFrontSector(line);
            if (fr < 0 || bk < 0) {
                addCut(line, sFrom, sTo, hb, ht);
                return;
            }
            final Fake ffr = fakeOf(fr, false), fbk = fakeOf(bk, true);
            final double frontFloor = ffr.floor - view.z, frontCeil = ffr.ceiling - view.z;
            final double backFloor = fbk.floor - view.z, backCeil = fbk.ceiling - view.z;
            if (backCeil <= frontFloor || backFloor >= frontCeil) {
                addCut(line, sFrom, sTo, hb, ht);
                return;
            }
            final int sd0 = level.lineSide(line, 0), sd1 = level.lineSide(line, 1);
            if (frontFloor == backFloor && frontCeil == backCeil && (sd0 < 0 || level.sideMid(sd0) == 0) && (sd1 < 0 || level.sideMid(sd1) == 0)) {
                return;
            }
            final double gz = q[2], gzt = q[2] + q[7] * ht;
            final boolean bottom = frontFloor > backFloor ? gz < frontFloor : backFloor > 0;
            final boolean hack = level.isSkyPic(ffr.ceilingPicRaw) && level.isSkyPic(fbk.ceilingPicRaw);
            final boolean top = (frontCeil < backCeil ? gzt > frontCeil : backCeil < 0)
                && (!hack || marksCeiling(ffr, fbk, fbk.ceiling, true));
            if (!bottom && !top) {
                return;
            }
            final double clipTop = hack ? backCeil : Math.min(frontCeil, backCeil);
            final int steps = 4;
            for (int k = 0; k < steps && cuts + 2 <= MOST_CUTS; k++) {
                final double sa = sFrom + (sTo - sFrom) * k / steps, sb = sFrom + (sTo - sFrom) * (k + 1) / steps;
                final double gx = q[0] + q[3] * (sa + sb) / 2 + ex, gy = q[1] + q[4] * (sa + sb) / 2 + ey;
                final double den = (gx - ex) * (y2 - y1) - (gy - ey) * (x2 - x1);
                if (Math.abs(den) < 1e-9) {
                    continue;
                }
                final double t = ((x1 - ex) * (y2 - y1) - (y1 - ey) * (x2 - x1)) / den;
                if (t <= 1e-6) {
                    continue;
                }
                if (bottom) {
                    addCut(line, sa, sb, hb, Math.min(ht, (Math.max(frontFloor, backFloor) / t - q[2]) / q[7]));
                }
                if (top) {
                    addCut(line, sa, sb, Math.max(hb, (clipTop / t - q[2]) / q[7]), ht);
                }
            }
        }

        private void drawnCuts(double[] q, double hb, double ht, double depth) {
            final int a = view.angleTo(wedge[2], wedge[3]), b = view.angleTo(wedge[4], wedge[5]);
            final boolean ab = Integer.compareUnsigned(b - a, 0x80000000) < 0;
            final int last = (ab ? b : a) >>> LINE_SHIFT;
            for (int s = (ab ? a : b) >>> LINE_SHIFT; ; s = (s + 1) & (LINE_SLICES - 1)) {
                if (lineHeadStamp[s] == stamp) {
                    for (int e = lineHead[s]; e >= 0 && cuts < MOST_CUTS; e = lineNext[e]) {
                        cutBy(lineOf[e], q, hb, ht, depth);
                    }
                }
                if (s == last) {
                    return;
                }
            }
        }

        private void addCut(int line, double sFrom, double sTo, double hFrom, double hTo) {
            if (hTo > hFrom && cuts < MOST_CUTS) {
                cut[cuts * 4] = sFrom;
                cut[cuts * 4 + 1] = sTo;
                cut[cuts * 4 + 2] = hFrom;
                cut[cuts * 4 + 3] = hTo;
                lineCut[line] = walkStamp;
                cuts++;
            }
        }

        private Fake fakeOf(int sec, boolean back) {
            final int k = sec * 2 + (back ? 1 : 0);
            if (fakeStamp[k] != stamp) {
                fakeStamp[k] = stamp;
                fake(sec, back, fakes[k] == null ? fakes[k] = new Fake() : fakes[k]);
            }
            return fakes[k];
        }
    }

    private static final class Job {
        final double[] q = new double[12];
        double depth, hb, ht, hLow, hHigh, floorPlane, ceilingPlane, s1, s2;
        float ua, ub;
        int id, through, attr, bandCount;
        double[] bandData = new double[40];

        void whole() {
            bandCount = 0;
            addBand(ht, hb, s1, s2, 0);
        }

        void addBand(double top, double bottom, double from, double to, double plane) {
            if (bandCount * 5 + 5 > bandData.length) {
                bandData = Arrays.copyOf(bandData, bandData.length * 2);
            }
            final int at = bandCount++ * 5;
            bandData[at] = top;
            bandData[at + 1] = bottom;
            bandData[at + 2] = from;
            bandData[at + 3] = to;
            bandData[at + 4] = plane;
        }
    }

    private static boolean inWedge(double ex, double ey, double ax, double ay, double bx, double by, double x1, double y1, double x2, double y2) {
        return inside(ex, ey, ax, ay, bx, by, x1, y1) || inside(ex, ey, ax, ay, bx, by, x2, y2)
            || crosses(ex, ey, ax, ay, x1, y1, x2, y2) || crosses(ax, ay, bx, by, x1, y1, x2, y2) || crosses(bx, by, ex, ey, x1, y1, x2, y2);
    }

    private static boolean inside(double ex, double ey, double ax, double ay, double bx, double by, double x, double y) {
        final double s1 = (ax - ex) * (y - ey) - (ay - ey) * (x - ex), s2 = (bx - ax) * (y - ay) - (by - ay) * (x - ax);
        final double s3 = (ex - bx) * (y - by) - (ey - by) * (x - bx);
        return (s1 >= 0 && s2 >= 0 && s3 >= 0) || (s1 <= 0 && s2 <= 0 && s3 <= 0);
    }

    private double onQuad(double x, double y, double ox, double oy, double depth) {
        final double fwd = (x - view.x) * view.cos + (y - view.y) * view.sin, lat = (x - view.x) * view.sin - (y - view.y) * view.cos;
        if (fwd > 1e-6) {
            return lat * depth / fwd;
        }
        final double ofwd = (ox - view.x) * view.cos + (oy - view.y) * view.sin, olat = (ox - view.x) * view.sin - (oy - view.y) * view.cos;
        final double t = ofwd - fwd > 1e-9 ? (1e-6 - fwd) / (ofwd - fwd) : 0;
        return lat + t * (olat - lat) > 0 ? 1e9 : -1e9;
    }

    private boolean planeRuns(double x1, double y1, double x2, double y2, double t, double height, boolean ceiling) {
        final double h = height + view.z;
        return runs(root(), x1 * t + view.x, y1 * t + view.y, x1 + view.x, y1 + view.y, h, ceiling)
            && runs(root(), x2 * t + view.x, y2 * t + view.y, x2 + view.x, y2 + view.y, h, ceiling)
            && runs(root(), (x1 + x2) / 2 * t + view.x, (y1 + y2) / 2 * t + view.y, (x1 + x2) / 2 + view.x, (y1 + y2) / 2 + view.y, h, ceiling);
    }

    private boolean runs(int n, double ax, double ay, double bx, double by, double h, boolean ceiling) {
        while ((n & LevelData.SUBSECTOR_FLAG) == 0) {
            final int sideA = sideOf(n, ax, ay), sideB = sideOf(n, bx, by);
            if (sideA != sideB && !runs(level.nodeChild(n, sideA), ax, ay, bx, by, h, ceiling)) {
                return false;
            }
            n = level.nodeChild(n, sideB);
        }
        final int ss = leaf(n);
        final int first = level.subsectorFirstLine(ss), count = level.subsectorNumLines(ss);
        for (int i = first; i < first + count; i++) {
            final int line = level.segLine(i);
            if (line < 0 || !crosses(ax, ay, bx, by, px[level.lineV1(line)], py[level.lineV1(line)], px[level.lineV2(line)], py[level.lineV2(line)])) {
                continue;
            }
            final int f = level.lineFrontSector(line), b = level.lineBackSector(line);
            if (f < 0 || b < 0 || breaks(f, h, ceiling) || breaks(b, h, ceiling)) {
                return false;
            }
        }
        return true;
    }

    private boolean breaks(int sector, double h, boolean ceiling) {
        final double floor = snap.sectorFloorAt(sector, frac) / 65536.0, top = snap.sectorCeilingAt(sector, frac) / 65536.0;
        return ceiling ? top < h - 0.01 || floor >= h - 0.01 : floor > h + 0.01 || top <= h + 0.01;
    }

    private static boolean crosses(double ax, double ay, double bx, double by, double cx, double cy, double dx, double dy) {
        final double d1 = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax), d2 = (bx - ax) * (dy - ay) - (by - ay) * (dx - ax);
        final double d3 = (dx - cx) * (ay - cy) - (dy - cy) * (ax - cx), d4 = (dx - cx) * (by - cy) - (dy - cy) * (bx - cx);
        return d1 * d2 <= 0 && d3 * d4 <= 0;
    }

    private static void band(SceneBuffer.Batch b, double[] q, double ha, double hb, float ua, float ub, int attr, double plane) {
        final double za = q[2] + q[7] * ha, zb = q[2] + q[7] * hb;
        final double ta = plane != 0 ? plane / za : 1, tb = plane != 0 ? plane / zb : 1;
        final float va = (float) ((q[10] - ha) / q[11]), vb = (float) ((q[10] - hb) / q[11]);
        final float ax1 = (float) ((q[0] + q[3] * q[8] + q[5] * ha) * ta), ay1 = (float) ((q[1] + q[4] * q[8] + q[6] * ha) * ta);
        final float ax2 = (float) ((q[0] + q[3] * q[9] + q[5] * ha) * ta), ay2 = (float) ((q[1] + q[4] * q[9] + q[6] * ha) * ta);
        final float bx1 = (float) ((q[0] + q[3] * q[8] + q[5] * hb) * tb), by1 = (float) ((q[1] + q[4] * q[8] + q[6] * hb) * tb);
        final float bx2 = (float) ((q[0] + q[3] * q[9] + q[5] * hb) * tb), by2 = (float) ((q[1] + q[4] * q[9] + q[6] * hb) * tb);
        final float zza = (float) (za * ta), zzb = (float) (zb * tb);
        b.vertex(ax1, ay1, zza, ua, va, attr);
        b.vertex(bx1, by1, zzb, ua, vb, attr);
        b.vertex(bx2, by2, zzb, ub, vb, attr);
        b.vertex(ax1, ay1, zza, ua, va, attr);
        b.vertex(bx2, by2, zzb, ub, vb, attr);
        b.vertex(ax2, ay2, zza, ub, va, attr);
    }

    private int eyeColormap;

    public int eyeColormap() {
        return eyeColormap;
    }

    public int visibleCount() {
        return visibleCount;
    }

    public int visibleSector(int k) {
        return visible[k];
    }

    private void node(int n) {
        while ((n & LevelData.SUBSECTOR_FLAG) == 0) {
            final int side = side(n, view.x, view.y);
            node(level.nodeChild(n, side));
            if (clipper.allClosed() || !boxOpen(n, side ^ 1)) {
                return;
            }
            n = level.nodeChild(n, side ^ 1);
        }
        subsector(leaf(n));
    }

    private void drawnLine(int from, int to, int line) {
        final int first = from >>> LINE_SHIFT, last = to >>> LINE_SHIFT;
        for (int s = first; ; s = (s + 1) & (LINE_SLICES - 1)) {
            if (lineEntries == lineOf.length) {
                lineOf = Arrays.copyOf(lineOf, lineOf.length * 2);
                lineNext = Arrays.copyOf(lineNext, lineNext.length * 2);
            }
            if (lineHeadStamp[s] != stamp) {
                lineHeadStamp[s] = stamp;
                lineHead[s] = -1;
            }
            lineOf[lineEntries] = line;
            lineNext[lineEntries] = lineHead[s];
            lineHead[s] = lineEntries++;
            if (s == last) {
                return;
            }
        }
    }

    private double depthOf(int v) {
        return (px[v] - view.x) * view.cos + (py[v] - view.y) * view.sin;
    }

    private void slices(int from, int to, double depth, boolean twoSided) {
        final int first = from >>> SLICE_SHIFT, last = to >>> SLICE_SHIFT;
        for (int s = first; ; s = (s + 1) & (SLICES - 1)) {
            final int lo = s == first ? from : s << SLICE_SHIFT, hi = s == last ? to : (s << SLICE_SHIFT) + (1 << SLICE_SHIFT) - 1;
            if (clipper.open(lo, hi)) {
                if (twoSided) {
                    sliceStamp[s] = -stamp;
                } else if (sliceStamp[s] != -stamp) {
                    sliceDepth[s] = sliceStamp[s] == stamp ? Math.max(sliceDepth[s], depth) : depth;
                    sliceStamp[s] = stamp;
                }
            }
            if (s == last) {
                return;
            }
        }
    }

    private boolean hidden(Job j) {
        final double[] q = j.q;
        final int a = view.angleTo(q[0] + q[3] * q[8] + view.x, q[1] + q[4] * q[8] + view.y);
        final int b = view.angleTo(q[0] + q[3] * q[9] + view.x, q[1] + q[4] * q[9] + view.y);
        final boolean ab = Integer.compareUnsigned(b - a, 0x80000000) < 0;
        final int last = (ab ? b : a) >>> SLICE_SHIFT;
        for (int s = (ab ? a : b) >>> SLICE_SHIFT; ; s = (s + 1) & (SLICES - 1)) {
            if (sliceStamp[s] != stamp || sliceDepth[s] >= j.depth
                || clipper.open(s << SLICE_SHIFT, (s << SLICE_SHIFT) + (1 << SLICE_SHIFT) - 1)) {
                return false;
            }
            if (s == last) {
                return true;
            }
        }
    }

    private boolean boxOpen(int n, int child) {
        final double top = level.nodeBBox(n, child, 0) / 65536.0, bottom = level.nodeBBox(n, child, 1) / 65536.0;
        final double left = level.nodeBBox(n, child, 2) / 65536.0, right = level.nodeBBox(n, child, 3) / 65536.0;
        final int bx = view.x <= left ? 0 : view.x < right ? 1 : 2;
        final int by = view.y >= top ? 0 : view.y > bottom ? 1 : 2;
        final int pos = (by << 2) + bx;
        if (pos == 5) {
            return true;
        }
        final int[] c = CHECK[pos];
        final int a1 = view.angleTo(level.nodeBBox(n, child, c[0]) / 65536.0, level.nodeBBox(n, child, c[1]) / 65536.0);
        final int a2 = view.angleTo(level.nodeBBox(n, child, c[2]) / 65536.0, level.nodeBBox(n, child, c[3]) / 65536.0);
        return Integer.compareUnsigned(a1 - a2, 0x80000000) >= 0 || clipper.open(a2, a1);
    }

    private void subsector(int ss) {
        final int sector = level.subsectorSector(ss);
        if (sector >= 0 && seen[sector] != stamp) {
            seen[sector] = stamp;
            visible[visibleCount++] = sector;
        }
        final int first = level.subsectorFirstLine(ss);
        for (int i = 0; i < level.subsectorNumLines(ss); i++) {
            if (level.segLine(first + i) >= 0) {
                seg(first + i, sector);
            }
        }
        if (leafEdges[ss].length > 0) {
            openBleeds(ss);
        }
    }

    // R_Subsector's frontsector, not the sidedef's, for self-referencing sectors
    private void seg(int g, int sector) {
        final int v1 = level.segV1(g), v2 = level.segV2(g);
        final int a1 = view.angleTo(px[v1], py[v1]), a2 = view.angleTo(px[v2], py[v2]);
        if (a1 == a2 || Integer.compareUnsigned(a1 - a2, 0x80000000) >= 0 || !clipper.open(a2, a1)) {
            return;
        }
        final int side = level.segSide(g), front = sector, back = level.segBackSector(g);
        if (side < 0 || front < 0) {
            return;
        }
        if (!smart) {
            drawnLine(a2, a1, level.segLine(g));
        }
        final int flags = level.lineFlags(level.segLine(g));
        final Fake fs = fake(front, false, fkFront), fb = back < 0 ? null : fake(back, true, fkBack);
        final double ff = fs.floor, fc = fs.ceiling;
        final double length = Math.hypot(px[v2] - px[v1], py[v2] - py[v1]);
        final double u0 = (snap.sideXOffsetAt(side, frac) + level.segOffset(g)) / 65536.0;
        final double row = snap.sideYOffsetAt(side, frac) / 65536.0;
        final int light = fs.light + snap.sideLight(side), contrast = level.segFakeContrast(g);
        tint = level.sideTint(side) >= 0 ? level.sideTint(side) : sectorTint(level.segFrontSector(g));

        final boolean skyAbove = level.isSkyPic(fs.ceilingPicRaw);
        final boolean skyBelow = level.isSkyPic(fs.floorPicRaw);

        if (back < 0) {
            if (skyAbove) {
                skyWall(level.sectorCeilingSky(front), v1, v2, fc, fc + SKY_REACH, false);
            }
            if (skyBelow) {
                skyWall(level.sectorFloorSky(front), v1, v2, ff - SKY_REACH, ff, false);
            }
            final int tex = snap.sideMid(side);
            final Art.Texture t = tex > 0 ? art.wall(tex) : null;
            if (t != null) {
                final double row0 = ((flags & ML_DONTPEGBOTTOM) != 0 ? ff + t.height() : fc) + row + snap.sideOffsetYMid(side) / 65536.0;
                wall(tex, t, false, v1, v2, fc, ff, u0 + snap.sideOffsetXMid(side) / 65536.0, length, row0, light, contrast);
            }
            if (!smart) {
                final int whole = level.segLine(g);
                slices(a2, a1, Math.max(depthOf(level.lineV1(whole)), depthOf(level.lineV2(whole))), false);
            }
            clipper.close(a2, a1);
            return;
        }

        final double bf = fb.floor, bc = fb.ceiling;
        final boolean bothSky = skyAbove && level.isSkyPic(fb.ceilingPicRaw);
        final double top = bothSky ? bc : fc; // r_segs.c: "hack to allow height changes in outdoor areas"
        final int upper = snap.sideTop(side), lower = snap.sideBottom(side), mid = snap.sideMid(side);

        if (bc < top) {
            final Art.Texture t = upper > 0 ? art.wall(upper) : null;
            if (t != null) {
                final double row0 = ((flags & ML_DONTPEGTOP) != 0 ? top : bc + t.height()) + row + snap.sideOffsetYTop(side) / 65536.0;
                wall(upper, t, false, v1, v2, top, Math.max(bc, ff), u0 + snap.sideOffsetXTop(side) / 65536.0, length, row0, light, contrast);
            }
        }
        if (bf > ff) {
            final Art.Texture t = lower > 0 ? art.wall(lower) : null;
            if (t != null) {
                final double row0 = ((flags & ML_DONTPEGBOTTOM) != 0 ? top : bf) + row + snap.sideOffsetYBottom(side) / 65536.0;
                wall(lower, t, false, v1, v2, Math.min(bf, top), ff, u0 + snap.sideOffsetXBottom(side) / 65536.0, length, row0, light, contrast);
            }
        }
        if (mid > 0) {
            final Art.Texture t = art.wall(mid);
            final boolean markFloor = marksFloor(fs, fb, fc), markCeiling = marksCeiling(fs, fb, top, skyAbove);
            final double open = bc < top && upper != 0 ? bc : markCeiling ? top : Double.POSITIVE_INFINITY;
            final double shut = bf > ff && lower != 0 ? bf : markFloor ? ff : Double.NEGATIVE_INFINITY;
            if (t != null && open > shut) {
                // pegged to curline's true sectors, not the faked ones
                final int sf = level.segFrontSector(g);
                final double pegTop = Math.min(snap.sectorCeilingAt(sf, frac), snap.sectorCeilingAt(back, frac)) / 65536.0;
                final double pegBottom = Math.max(snap.sectorFloorAt(sf, frac), snap.sectorFloorAt(back, frac)) / 65536.0;
                final double row0 = ((flags & ML_DONTPEGBOTTOM) != 0 ? pegBottom + t.height() : pegTop) + row + snap.sideOffsetYMid(side) / 65536.0;
                final double zt = Math.min(open, row0), zb = Math.max(shut, row0 - t.height());
                if (zt > zb) {
                    through = level.lineTranmap(level.segLine(g));
                    padBits = padBits(g);
                    wall(mid, t, true, v1, v2, zt, zb, u0 + Math.floor(snap.sideOffsetXMid(side) / 65536.0), length, row0, light, contrast);
                    through = 0;
                }
            }
        }

        if (bf > ff && lower == 0) {
            bleed(back, v1, v2, false, ff);
        }
        if (bc < top && upper == 0) {
            bleed(back, v1, v2, true, top);
        }

        final boolean shutDoor = bc <= ff || bf >= fc;
        final boolean doorClosed = bc <= bf && (bc >= fc || upper != 0) && (bf <= ff || lower != 0)
            && !bothSky;
        if (shutDoor || doorClosed) {
            if (!smart) {
                slices(a2, a1, 0, true);
            }
            clipper.close(a2, a1);
        }
        if (skyAbove && (!bothSky || shutDoor)) {
            skyWall(level.sectorCeilingSky(front), v1, v2, top, top + SKY_REACH, false);
        } else if (skyAbove && marksCeiling(fs, fb, top, true)) {
            skyWall(level.sectorCeilingSky(front), v1, v2, top, top + SKY_REACH, true);
        }
        if (skyBelow && (!level.isSkyPic(fb.floorPicRaw) || shutDoor)) {
            skyWall(level.sectorFloorSky(front), v1, v2, ff - SKY_REACH, ff, false);
        } else if (skyBelow && marksFloor(fs, fb, fc)) {
            skyWall(level.sectorFloorSky(front), v1, v2, ff - SKY_REACH, ff, true);
        }
        if (bothSky && fc > bc) {
            skyWall(level.sectorCeilingSky(front), v1, v2, bc + SKY_REACH, fc + SKY_REACH, false);
        }
    }

    private boolean marksFloor(Fake fs, Fake fb, double fc) {
        final boolean shut = fb.ceiling <= fs.floor || fb.floor >= fc;
        final int hs = level.sectorHeightSec(fs.sector);
        final boolean mark = fb.floor != fs.floor || fb.floorPicRaw != fs.floorPicRaw || fb.light != fs.light
            || fb.floorXo != fs.floorXo || fb.floorYo != fs.floorYo || fb.floorRot != fs.floorRot || hs >= 0
            || level.sectorFloorLightSec(fb.sector) != level.sectorFloorLightSec(fs.sector)
            || snap.sectorSpecial(fb.sector) != snap.sectorSpecial(fs.sector) || sectorTint(fb.sector) != sectorTint(fs.sector)
            || shut;
        return mark && !(hs < 0 && fs.floor >= view.z);
    }

    private boolean marksCeiling(Fake fs, Fake fb, double top, boolean skyAbove) {
        final boolean shut = fb.ceiling <= fs.floor || fb.floor >= fs.ceiling;
        final int hs = level.sectorHeightSec(fs.sector);
        final boolean mark = fb.ceiling != top || fb.ceilingPicRaw != fs.ceilingPicRaw || fb.light != fs.light
            || fb.ceilingXo != fs.ceilingXo || fb.ceilingYo != fs.ceilingYo || fb.ceilingRot != fs.ceilingRot || hs >= 0 && !skyAbove
            || level.sectorCeilingLightSec(fb.sector) != level.sectorCeilingLightSec(fs.sector)
            || sectorTint(fb.sector) != sectorTint(fs.sector) || shut;
        return mark && !(hs < 0 && fs.ceiling <= view.z && !skyAbove);
    }

    private static int skyId(int sky) {
        return (sky & LevelData.SKY_FLAT_FLAG) != 0 ? sky & ~LevelData.SKY_FLAT_FLAG : 0;
    }

    private void skyWall(int sky, int v1, int v2, double zBottom, double zTop, boolean painted) {
        final int id = skyId(sky);
        quad(painted ? out.paint(id) : out.batch(SceneBuffer.SKY, id), v1, v2, zTop, zBottom, 0, 0, 0, 0, SKY_ATTR);
    }

    private void quad(SceneBuffer.Batch b, int v1, int v2, double zTop, double zBottom, float ua, float ub, float vt, float vb, int a) {
        final float x1 = (float) (px[v1] - view.x), y1 = (float) (py[v1] - view.y);
        final float x2 = (float) (px[v2] - view.x), y2 = (float) (py[v2] - view.y);
        final float top = (float) (zTop - view.z), bottom = (float) (zBottom - view.z);
        b.vertex(x1, y1, top, ua, vt, a);
        b.vertex(x1, y1, bottom, ua, vb, a);
        b.vertex(x2, y2, bottom, ub, vb, a);
        b.vertex(x1, y1, top, ua, vt, a);
        b.vertex(x2, y2, bottom, ub, vb, a);
        b.vertex(x2, y2, top, ub, vt, a);
    }

    private int through, padBits;

    private int padBits(int g) {
        if (Integer.compareUnsigned(view.angle - level.segRenderAngle(g) - 0x40000000, 1 << 10) >= 0) {
            return 0;
        }
        final int v1 = level.segV1(g), v2 = level.segV2(g);
        final long x1 = level.vertexX(v1), y1 = level.vertexY(v1), ex = (long) level.vertexX(v2) - x1, ey = (long) level.vertexY(v2) - y1;
        final long len = (long) (Math.sqrt((double) ex * ex + (double) ey * ey) / 2);
        final long dx1 = (Math.round(view.x * 65536) - x1) >> 1, dy1 = (Math.round(view.y * 65536) - y1) >> 1;
        final long dist = len > 0 ? ((ey >> 1) * dx1 - (ex >> 1) * dy1) / len << 1 : 0;
        if (dist <= 0) {
            return 0;
        }
        final double s0 = view.focal * 65536 * 65536 / dist, f = s0 - Math.floor(s0), lift = 2 * s0 / dist;
        return f + lift >= 1 || s0 > 64 * 65536 ? 0 : SceneBuffer.PADS | (f >= 0.5 ? SceneBuffer.PADS_DOWN : 0);
    }

    private void wall(int tex, Art.Texture t, boolean masked, int v1, int v2, double zTop, double zBottom, double u0,
                      double length, double row0, int light, int contrast) {
        if (zTop <= zBottom) {
            return;
        }
        final SceneBuffer.Batch b = through > 0
            ? out.glass(SceneBuffer.WALL, tex, through, ((px[v1] + px[v2]) / 2 - view.x) * view.cos + ((py[v1] + py[v2]) / 2 - view.y) * view.sin)
            : out.batch(SceneBuffer.WALL, tex, masked);
        final int a = SceneBuffer.attr(SceneBuffer.WALL, light, contrast, masked) | SceneBuffer.tint(tint)
            | (brightOn ? SceneBuffer.bright(brightmaps.textureId(tex)) : 0) | (masked ? padBits : 0);
        final double uBase = Math.floor(u0 / t.width()) * t.width(), vBase = Math.floor((row0 - zTop) / t.height()) * t.height();
        final float ua = (float) ((u0 - uBase) / t.width()), ub = (float) ((u0 - uBase + length) / t.width());
        final float vt = (float) ((row0 - zTop - vBase) / t.height()), vb = (float) ((row0 - zBottom - vBase) / t.height());
        quad(b, v1, v2, zTop, zBottom, ua, ub, vt, vb, a);
    }

    private void planes(int s) {
        final float[] plan = plans[s];
        if (plan.length == 0) {
            return;
        }
        final Fake ff = fake(s, false, fkPlane);
        final int hs = level.sectorHeightSec(s);
        if ((ff.floor < view.z || (hs >= 0 && level.isSkyPic(snap.sectorCeilingPicRaw(hs)))) && !level.isSkyPic(ff.floorPicRaw)) {
            tint = planeTint(s, false);
            plane(plan, ff.floorPic, ff.floor, ff.floorLight, ff.floorXo, ff.floorYo, ff.floorRot);
        }
        if (level.isSkyPic(ff.floorPicRaw)) {
            lid(plan, level.sectorFloorSky(s), ff.floor - SKY_REACH);
        }
        if ((ff.ceiling > view.z || (hs >= 0 && level.isSkyPic(snap.sectorFloorPicRaw(hs)))) && !level.isSkyPic(ff.ceilingPicRaw)) {
            tint = planeTint(s, true);
            plane(plan, ff.ceilingPic, ff.ceiling, ff.ceilingLight, ff.ceilingXo, ff.ceilingYo, ff.ceilingRot);
        }
        if (level.isSkyPic(ff.ceilingPicRaw)) {
            lid(plan, level.sectorCeilingSky(s), ff.ceiling + SKY_REACH);
        }
    }

    private void lid(float[] plan, int sky, double height) {
        final SceneBuffer.Batch b = out.batch(SceneBuffer.SKY, skyId(sky));
        final float z = (float) (height - view.z);
        for (int i = 0; i < plan.length; i += 2) {
            b.vertex((float) (plan[i] - view.x), (float) (plan[i + 1] - view.y), z, 0, 0, SKY_ATTR);
        }
    }

    private void bleed(int from, int v1, int v2, boolean ceiling, double own) {
        bleed(from, px[v1], py[v1], px[v2], py[v2], ceiling, own);
    }

    private void bleed(int from, double x1, double y1, double x2, double y2, boolean ceiling, double own) {
        final Fake fk = fake(from, false, fkPlane);
        final double h = ceiling ? fk.ceiling : fk.floor;
        final int raw = ceiling ? fk.ceilingPicRaw : fk.floorPicRaw;
        if ((ceiling ? h <= view.z : h >= view.z) || level.isSkyPic(raw)) {
            return;
        }
        final int shown = ceiling ? fk.ceilingPic : fk.floorPic, pic = Snapshot.flatOf(shown);
        if (pic < 0 || art.flat(pic) == null) {
            return;
        }
        final double ex = x2 - x1, ey = y2 - y1, len = Math.hypot(ex, ey);
        if (len == 0) {
            return;
        }
        final int attr = flatAttr(ceiling ? fk.ceilingLight : fk.floorLight, planeTint(from, ceiling), shown, pic);
        turn(ceiling ? fk.ceilingRot : fk.floorRot, ceiling ? fk.ceilingXo : fk.floorXo, ceiling ? fk.ceilingYo : fk.floorYo);
        final double top = ceiling ? own : h, bottom = ceiling ? h : own, hz = h - view.z;
        if (top <= bottom) {
            return;
        }
        final SceneBuffer.Batch wallBatch = out.bleed(pic, h, hz);
        final double[] cx = {x1, x1, x2, x1, x2, x2}, cy = {y1, y1, y2, y1, y2, y2};
        final double[] cz = {top, bottom, bottom, top, bottom, top};
        for (int k = 0; k < 6; k++) {
            final double wx = cx[k] - view.x, wy = cy[k] - view.y, wz = cz[k] - view.z, s = hz / wz;
            flatVertex(wallBatch, (float) wx, (float) wy, (float) wz, view.x + wx * s, view.y + wy * s, attr);
        }
    }

    private static final class Fake {
        int sector;
        double floor, ceiling;
        int floorPicRaw, ceilingPicRaw, floorPic, ceilingPic;
        double floorXo, floorYo, ceilingXo, ceilingYo;
        int floorRot, ceilingRot, light, floorLight, ceilingLight;
    }

    // r_bsp.c R_FakeFlat
    private Fake fake(int sec, boolean back, Fake f) {
        f.sector = sec;
        f.floor = snap.sectorFloorAt(sec, frac) / 65536.0;
        f.ceiling = snap.sectorCeilingAt(sec, frac) / 65536.0;
        floorFrom(f, sec);
        ceilingFrom(f, sec);
        lightFrom(f, sec);
        final int s = level.sectorHeightSec(sec);
        if (s < 0) {
            return f;
        }
        final int phs = viewHeightSec;
        final boolean underwater = phs >= 0 && view.z <= snap.sectorFloor(phs) / 65536.0;
        f.floor = snap.sectorFloorAt(s, frac) / 65536.0;
        f.ceiling = snap.sectorCeilingAt(s, frac) / 65536.0;
        if (underwater) {
            f.floor = snap.sectorFloorAt(sec, frac) / 65536.0;
            f.ceiling = snap.sectorFloorAt(s, frac) / 65536.0 - ONE;
        }
        if (underwater && !back) {
            floorFrom(f, s);
            if (level.isSkyPic(snap.sectorCeilingPicRaw(s))) {
                f.floor = f.ceiling + ONE;
                f.ceilingPicRaw = f.floorPicRaw;
                f.ceilingPic = f.floorPic;
                f.ceilingXo = f.floorXo;
                f.ceilingYo = f.floorYo;
                // ceiling rotation stays: Woof assigns it to itself here
            } else {
                ceilingFrom(f, s);
            }
            lightFrom(f, s);
        } else if (phs >= 0 && view.z >= snap.sectorCeiling(phs) / 65536.0 && snap.sectorCeiling(sec) > snap.sectorCeiling(s)) {
            f.ceiling = snap.sectorCeilingAt(s, frac) / 65536.0;
            f.floor = f.ceiling + ONE;
            f.floorPicRaw = f.ceilingPicRaw = snap.sectorCeilingPicRaw(s);
            f.floorPic = f.ceilingPic = snap.sectorCeilingPic(s);
            f.floorXo = f.ceilingXo = ceilingOffs(s, false);
            f.floorYo = f.ceilingYo = ceilingOffs(s, true);
            f.floorRot = f.ceilingRot = snap.sectorCeilingRotation(s);
            if (!level.isSkyPic(snap.sectorFloorPicRaw(s))) {
                f.ceiling = snap.sectorCeilingAt(sec, frac) / 65536.0;
                floorFrom(f, s);
            }
            lightFrom(f, s);
        }
        return f;
    }

    private void floorFrom(Fake f, int s) {
        f.floorPicRaw = snap.sectorFloorPicRaw(s);
        f.floorPic = snap.sectorFloorPic(s);
        f.floorXo = floorOffs(s, false);
        f.floorYo = floorOffs(s, true);
        f.floorRot = snap.sectorFloorRotation(s);
    }

    private void ceilingFrom(Fake f, int s) {
        f.ceilingPicRaw = snap.sectorCeilingPicRaw(s);
        f.ceilingPic = snap.sectorCeilingPic(s);
        f.ceilingXo = ceilingOffs(s, false);
        f.ceilingYo = ceilingOffs(s, true);
        f.ceilingRot = snap.sectorCeilingRotation(s);
    }

    private void lightFrom(Fake f, int s) {
        f.light = snap.sectorLight(s);
        f.floorLight = planeLight(s, false);
        f.ceilingLight = planeLight(s, true);
    }

    private double floorOffs(int s, boolean y) {
        final int now = y ? snap.sectorFloorYOffs(s) : snap.sectorFloorXOffs(s);
        final int old = y ? snap.sectorFloorYOffsOld(s) : snap.sectorFloorXOffsOld(s);
        return (snap.sectorFloorOffsLerp(s) ? Lerp.fixed(old, now, frac) : now) / 65536.0;
    }

    private double ceilingOffs(int s, boolean y) {
        final int now = y ? snap.sectorCeilingYOffs(s) : snap.sectorCeilingXOffs(s);
        final int old = y ? snap.sectorCeilingYOffsOld(s) : snap.sectorCeilingXOffsOld(s);
        return (snap.sectorCeilingOffsLerp(s) ? Lerp.fixed(old, now, frac) : now) / 65536.0;
    }

    private int planeLight(int s, boolean ceiling) {
        final int from = ceiling ? level.sectorCeilingLightSec(s) : level.sectorFloorLightSec(s);
        return snap.sectorLight(from >= 0 ? from : s);
    }

    private int sectorTint(int s) {
        return snap.sectorTint(s);
    }

    private int planeTint(int s, boolean ceiling) {
        final int from = ceiling ? level.sectorCeilingLightSec(s) : level.sectorFloorLightSec(s);
        return sectorTint(from >= 0 ? from : s);
    }

    private int thingTint(int i, int sector) {
        final int own = snap.mobjTint(i);
        return own >= 0 ? own : planeTint(sector, false);
    }

    public int thingLight(int s) {
        if (snap.thingsLitByPlanes) {
            final Fake fk = fake(s, false, fkThing);
            return (fk.floorLight + fk.ceilingLight) / 2;
        }
        return snap.sectorLight(s);
    }

    public int thingColormap(int s) {
        return planeTint(s, false);
    }

    private double turnCos = 1, turnSin, turnXo, turnYo, uBase, vBase;

    // r_plane.c flat rotation: fine-table sine and cosine
    private void turn(int rotation, double xoffs, double yoffs) {
        if (rotation == 0) {
            turnCos = 1;
            turnSin = 0;
        } else {
            final double angle = ((rotation >>> 19) + 0.5) * (2 * Math.PI / 8192);
            turnCos = Math.round(Math.cos(angle) * 65536) / 65536.0;
            turnSin = Math.round(Math.sin(angle) * 65536) / 65536.0;
        }
        turnXo = xoffs;
        turnYo = yoffs;
        uBase = Math.floor((view.x * turnCos - view.y * turnSin + xoffs) / 64);
        vBase = Math.floor((yoffs - (view.x * turnSin + view.y * turnCos)) / 64);
    }

    private void flatVertex(SceneBuffer.Batch b, float x, float y, float z, double mapX, double mapY, int attr) {
        b.vertex(x, y, z, (float) ((mapX * turnCos - mapY * turnSin + turnXo) / 64 - uBase),
            (float) ((turnYo - (mapX * turnSin + mapY * turnCos)) / 64 - vBase), attr);
    }

    private void plane(float[] plan, int shown, double height, int light, double xoffs, double yoffs, int rotation) {
        final int pic = Snapshot.flatOf(shown);
        if (pic < 0 || art.flat(pic) == null) {
            return;
        }
        final SceneBuffer.Batch b = out.batch(SceneBuffer.FLAT, pic);
        final int a = flatAttr(light, tint, shown, pic);
        turn(rotation, xoffs, yoffs);
        final float z = (float) (height - view.z);
        for (int i = 0; i < plan.length; i += 2) {
            final double x = plan[i], y = plan[i + 1];
            flatVertex(b, (float) (x - view.x), (float) (y - view.y), z, x, y, a);
        }
    }

    private int flatAttr(int light, int colormap, int shown, int pic) {
        return SceneBuffer.attr(SceneBuffer.FLAT, light, 0, false) | SceneBuffer.tint(colormap) | (Snapshot.swirls(shown) ? SceneBuffer.SWIRL : 0)
            | (brightOn ? SceneBuffer.bright(brightmaps.flatId(pic)) : 0);
    }
}
