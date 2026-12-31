package com.blackwithersteve.lattedoom.engine;

import com.blackwithersteve.lattedoom.scene.Art;
import com.blackwithersteve.lattedoom.scene.FlatMesher;
import com.blackwithersteve.lattedoom.scene.SeamShift;
import com.blackwithersteve.lattedoom.scene.SteveClip;
import com.blackwithersteve.lattedoom.scene.WipeMix;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class WoofEngine {
    public static final long TIC_NANOS = 1_000_000_000L / 35;
    private volatile double speed = 1;
    private boolean skipping;

    public record Scene(LevelData level, FlatMesher.Result mesh) {
    }

    private final WoofNative n;
    private final ReentrantLock lock = new ReentrantLock();
    private final Art art;
    private volatile Scene scene;
    private volatile boolean ownView;
    private volatile int sentinel;
    // published as one, so a snapshot never pairs with another tic's clock
    private record Published(Snapshot snap, long ticEndNanos) {
    }

    private final AtomicReference<Published> latest = new AtomicReference<>();
    private volatile LevelData level;
    private volatile SpriteTable spriteTable;
    private volatile byte[][] colormaps;
    private final ColormapSet colourSet = new ColormapSet();
    private volatile byte[] swirlTerms;
    private volatile Brightmaps brightmaps;
    private volatile HudFont hudFont;
    private volatile List<String> consoleNames;
    private volatile boolean running;
    private volatile int endCode;
    private volatile String endMessage = "";
    private volatile Thread thread;
    private int[] dynBuf = new int[1 << 16];
    private final AtomicReference<Frame> latestFrame = new AtomicReference<>();
    private int lastFrameSerial = -1;
    private final Frame[] ring = new Frame[4];
    private int ringAt;
    private volatile int displayHz;
    private volatile boolean onRequest;
    private final AtomicInteger asked = new AtomicInteger();
    private int answered;
    private volatile int video;
    private volatile int bareBase;
    private int bareApplied;
    private volatile int replayLost;
    private volatile boolean hostDriveWanted;
    private boolean hostDriveApplied;
    private record Boxes(int epoch, int[] boxes) {}
    private volatile Boxes blockBoxes;
    private Boxes blockBoxesApplied;
    private record BlockOp(int epoch, int x, int y, int z, int flags, int[] boxes) {}
    private final ConcurrentLinkedQueue<BlockOp> blockOps = new ConcurrentLinkedQueue<>();
    private final AtomicReference<int[]> hostResult = new AtomicReference<>();
    private final AtomicReference<int[]> runState = new AtomicReference<>(new int[WoofNative.RUN_INTS]);
    private Path iwad;
    private final ConcurrentLinkedQueue<int[]> hostEvents = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<WoofNative.SaveNote> saveNotes = new ConcurrentLinkedQueue<>();
    private int notesSeen;
    private final ConcurrentHashMap<Integer, int[]> things = new ConcurrentHashMap<>();
    private boolean exportedThisTic;
    private long lastWipeNanos;
    private volatile boolean markOldView;
    private volatile int marker, markerApplied;
    private final Object teleLock = new Object();
    private final ArrayDeque<int[]> teleports = new ArrayDeque<>();
    private int teleGen, teleFloor;
    private static final int TELE_KEEP = 64;

    public record Frame(int width, int height, byte[] pixels, byte[] palette, int serial, int[] fuzz, int[] hud, int[] wipe, int[] shades,
                        int shadesBaked, boolean viewCleared) {}

    public record WipeScreens(int serial, int width, int height, byte[] start, byte[] end) {}

    private volatile WipeScreens wipeScreens;
    private volatile WipeMix.Tables wipeTables;

    private final FrameRate frameRate = new FrameRate();
    private final long[] ticEnd = new long[64], ticNanos = new long[64];
    private int ticAt, ticKept;
    private volatile long ticMean;

    public WoofEngine(Path library) {
        n = new WoofNative(library);
        art = new Art(n, lock);
        n.setFrameHook(this::wipeFrame);
    }

    private record CoopIn(boolean game, byte[] bytes) {}
    // sets a step at the most, for one who comes from behind
    private static final int COOP_MANY = 100, COOP_HASH = 35, COOP_EASE = 35;
    private CoopLink coop;
    private final ConcurrentLinkedQueue<CoopIn> coopIn = new ConcurrentLinkedQueue<>();
    private CoopIn coopHeld;
    private boolean coopBehind, coopTaken;
    private int coopHashed, coopSpare, coopSteps;
    private volatile boolean coopThere;
    private volatile int coopLevel;

    // before init. settings: null when it starts the game
    public void coop(int me, byte[] settings, CoopLink link) {
        coop = link;
        coopBehind = settings != null;
        n.coopBegin(me, settings == null ? 1 << me : me == 0 ? 2 : 1, settings);
    }

    public byte[] coopSettings() {
        return n.coopSettings();
    }

    // in the server's order
    public void coopHear(boolean game, byte[] bytes) {
        coopIn.add(new CoopIn(game, bytes));
    }

    public boolean coopThere() {
        return coop == null || coopThere;
    }

    // the same number in all its engines
    public int coopLevel() {
        return coopLevel;
    }

    // a set always lying ready is a tic too many between hand and game: then two
    private void coopFeed() {
        final int most = coopBehind ? COOP_MANY : coopSteps >= COOP_EASE && coopSpare > 0 ? Math.min(coopSpare + 1, 8) : 1;
        if (coopSteps >= COOP_EASE) {
            coopSteps = 0;
            coopSpare = Integer.MAX_VALUE;
        }
        for (int i = 0; i < most; i++) {
            final CoopIn in = coopHeld != null ? coopHeld : coopIn.poll();
            coopHeld = null;
            if (in == null) {
                break;
            }
            if (in.game()) {
                n.coopLoad(in.bytes());
                coopBehind = coopTaken = true;
                break;
            }
            if (n.coopPut(in.bytes()) == 1) {
                coopHeld = in;
                break;
            }
        }
        coopSteps++;
        coopSpare = Math.min(coopSpare, coopIn.size());
    }

    private void coopTell() {
        for (byte[] r; (r = n.coopTake()) != null; ) {
            coop.record(r);
        }
        final byte[] game = n.coopSaved();
        if (game != null) {
            coop.saved(game);
        }
        final int[] s = n.coopState();
        coopLevel = s[3];
        coopThere = s[1] != 0 && s[0] > 0;
        if (coopBehind && coopTaken && coopHeld == null && coopIn.isEmpty() && s[0] == s[2]) {
            coopBehind = coopTaken = false;
            coop.caughtUp();
        }
        final int at = (s[0] - 1) / COOP_HASH * COOP_HASH;
        if (at != coopHashed && at > 0) {
            coopHashed = at;
            final long h = n.coopHash(at);
            if (h != -1) {
                coop.hash(at, h);
            }
        }
    }

    private void coopFarewell() {
        final byte[] game = coop == null ? null : n.coopSaved();
        if (game != null && game.length > 0) {
            coop.saved(game);
        }
    }

    // first: runs before the first tic
    public int init(List<String> args, Path baseDir, int displayW, int displayH, Consumer<WoofNative> first) {
        final int at = args.indexOf("-iwad");
        iwad = at >= 0 && at + 1 < args.size() ? Path.of(args.get(at + 1)) : null;
        n.setDisplay(displayW, displayH);
        final int rc = n.init(args, baseDir);
        if (rc == 0) {
            if (first != null) {
                first.accept(n);
            }
            wipeTables = n.wipeTables();
            teleGen = teleFloor = n.get(WoofNative.TELEPORT_GEN);
            video = n.get(WoofNative.VIDEO);
            step();
        }
        return rc;
    }

    public int step() {
        return locked(() -> {
            final long t0 = System.nanoTime();
            final int rc = stepLocked();
            ticDone(t0, System.nanoTime());
            return rc;
        });
    }

    private void ticDone(long start, long end) {
        ticEnd[ticAt] = end;
        ticNanos[ticAt] = end - start;
        ticAt = (ticAt + 1) % ticEnd.length;
        ticKept = Math.min(ticKept + 1, ticEnd.length);
        long sum = 0;
        int n = 0;
        for (int i = 0; i < ticKept; i++) {
            if (end - ticEnd[i] < 1_000_000_000L) {
                sum += ticNanos[i];
                n++;
            }
        }
        ticMean = sum / n;
    }

    public double ticMillis() {
        return ticMean / 1e6;
    }

    private <T> T locked(Supplier<T> work) {
        lock.lock();
        try {
            return work.get();
        } finally {
            lock.unlock();
        }
    }

    private void lockedIfRunning(Runnable work) {
        lock.lock();
        try {
            if (running) {
                work.run();
            }
        } finally {
            lock.unlock();
        }
    }

    private int stepLocked() {
        applyBare();
        if (hostDriveWanted != hostDriveApplied) {
            n.setHostDrive(hostDriveWanted);
            hostDriveApplied = hostDriveWanted;
        }
        final Boxes boxes = blockBoxes;
        if (boxes != blockBoxesApplied) {
            n.setBlockBoxes(boxes.epoch(), boxes.boxes());
            blockBoxesApplied = boxes;
        }
        for (BlockOp op; (op = blockOps.poll()) != null; ) {
            if (op.boxes() == null) {
                n.clearBlocks(op.epoch());
            } else {
                n.setBlock(op.epoch(), op.x(), op.y(), op.z(), op.flags(), op.boxes());
            }
        }
        if (coop != null) {
            coopFeed();
        }
        exportedThisTic = false;
        final int rc = n.tick();
        if (rc != 0) {
            end(rc);
            return rc;
        }
        if (coop != null) {
            coopTell();
        }
        if (hostDriveApplied) {
            hostResult.set(n.hostResult());
            final int[] ev = n.hostEvents();
            if (ev.length > 0) {
                hostEvents.add(ev);
            }
        }
        runState.set(n.runState());
        video = n.get(WoofNative.VIDEO);
        skipping = n.get(WoofNative.DEMO_SKIPPING) != 0 || coopBehind && (coopHeld != null || !coopIn.isEmpty());
        replayLost = n.get(WoofNative.REPLAY_LOST);
        publishTeleports();
        if (!exportedThisTic) {
            // a step may find no tic to run: the picture stays at the end of the last one
            final Published had = latest.get();
            final boolean ran = coop == null || had == null || had.snap().gametic != n.get(WoofNative.GAMETIC);
            exportSnapshot(ran ? 0 : had.ticEndNanos());
        }
        publishFrame();
        return 0;
    }

    private void end(int rc) {
        endCode = rc;
        endMessage = n.lastError();
        running = false;
        coopFarewell();
    }

    private void exportSnapshot(long ticEnd) {
        exportedThisTic = true;
        int need = n.exportDynamic(dynBuf);
        while (need > dynBuf.length) {
            dynBuf = new int[need + need / 4];
            need = n.exportDynamic(dynBuf);
        }
        final Snapshot s = new Snapshot(Arrays.copyOf(dynBuf, need));
        // a load's note before any picture of its level
        final int notes = n.get(WoofNative.SAVE_NOTES);
        for (WoofNative.SaveNote note; notes != notesSeen && (note = n.saveNote(notesSeen)) != null; ) {
            notesSeen = note.seq();
            saveNotes.add(note);
        }
        final LevelData lv = level;
        if (lv == null || lv.epoch != s.epoch) {
            final LevelData fresh = new LevelData(n.exportStatic(), n.exportNames());
            level = fresh;
            if (spriteTable == null) {
                spriteTable = new SpriteTable(n.exportSprites());
            }
            scene = new Scene(fresh, FlatMesher.mesh(fresh));
        }
        colormaps = colourSet.follow(n);
        latest.set(new Published(s, ticEnd != 0 ? ticEnd : System.nanoTime()));
    }

    private void sizeFollows() {
        final Published p = latest.get();
        if (p != null && (p.snap().videoWidth != n.videoWidth() || p.snap().videoHeight != n.videoHeight())) {
            exportSnapshot(p.ticEndNanos());
        }
    }

    private void wipeFrame() {
        try {
            // frame first: no reader sees the new level before the wipe begins
            publishFrame();
            if (!exportedThisTic) {
                exportSnapshot(0);
            }
            if (!running || lock.getHoldCount() != 1) {
                return;
            }
            final int hz = redrawHz();
            final long due = lastWipeNanos + (hz > 0 ? 1_000_000_000L / hz : TIC_NANOS);
            lock.unlock();
            try {
                for (long now = System.nanoTime(); now < due; now = System.nanoTime()) {
                    LockSupport.parkNanos(due - now);
                }
                if (lock.hasQueuedThreads()) {
                    LockSupport.parkNanos(200_000L);
                }
            } finally {
                lock.lock();
                lastWipeNanos = System.nanoTime();
            }
        } catch (Throwable t) {
            // nothing may leave an upcall
        }
    }

    private void publishFrame() {
        final int serial = n.frameSerial();
        if (serial == lastFrameSerial) {
            return;
        }
        final int[] wipe = n.wipeInfo();
        final int w = n.videoWidth(), h = n.videoHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        final int screens = wipe != null && wipe.length > 11 ? wipe[11] : 0;
        final WipeScreens had = wipeScreens;
        if (screens != 0 && (had == null || had.serial() != screens)) {
            // before the frame: no reader sees a crossfade without its screens
            final byte[] a = new byte[w * h], b = new byte[w * h];
            final int got = n.wipeScreens(a, b);
            if (got != 0) {
                wipeScreens = new WipeScreens(got, w, h, a, b);
            }
        }
        Frame f = ring[ringAt];
        if (f == null || f.width() != w || f.height() != h) {
            f = new Frame(w, h, new byte[w * h], new byte[768], 0, null, null, null, new int[0], 0, false);
        }
        n.framebuffer(f.pixels());
        n.palette(f.palette());
        lastFrameSerial = serial;
        final Frame out = new Frame(w, h, f.pixels(), f.palette(), serial, ownView ? n.fuzzRuns() : null, n.hudText(), wipe,
            n.shadeRects(), n.get(WoofNative.SHADES_BAKED), n.get(WoofNative.VIEW_CLEARED) != 0);
        ring[ringAt] = out;
        ringAt = (ringAt + 1) % ring.length;
        latestFrame.set(out);
    }

    public void setBlockBoxes(int epoch, int[] boxes) {
        blockBoxes = new Boxes(epoch, boxes);
    }

    public void setBlock(int epoch, int x, int y, int z, int flags, int[] boxes) {
        blockOps.add(new BlockOp(epoch, x, y, z, flags, boxes));
    }

    public void clearBlocks(int epoch) {
        blockOps.add(new BlockOp(epoch, 0, 0, 0, 0, null));
    }

    public void setHostDrive(boolean on) {
        hostDriveWanted = on;
        hostResult.set(null); // an earlier drive's answer is not this one's
    }

    public int[] hostResult() {
        return hostResult.get();
    }

    // 1 + the first tic out of step with the recording, 0 in step
    public int replayLost() {
        return replayLost;
    }

    public Path iwad() {
        return iwad;
    }

    public int[] runState() {
        return runState.get();
    }

    public WoofNative.SaveNote takeSaveNote() {
        return saveNotes.poll();
    }

    public int[] takeHostEvents() {
        int[] all = new int[0];
        for (int[] ev; (ev = hostEvents.poll()) != null; ) {
            final int[] joined = Arrays.copyOf(all, all.length + ev.length);
            System.arraycopy(ev, 0, joined, all.length, ev.length);
            all = joined;
        }
        return all;
    }

    private void publishTeleports() {
        final int gen = n.get(WoofNative.TELEPORT_GEN);
        if (gen == teleGen) {
            return; // the engine thread alone writes teleGen
        }
        final int[][] got = readTeleports(n, teleGen);
        synchronized (teleLock) {
            if (got != null) {
                for (int[] r : got) {
                    teleports.addLast(r);
                    teleGen = r[WoofNative.TELE_GEN];
                }
                while (teleports.size() > TELE_KEEP) {
                    teleFloor = teleports.removeFirst()[WoofNative.TELE_GEN];
                }
            }
            if (teleGen != gen) {
                teleports.clear();
                teleGen = teleFloor = gen;
            }
        }
    }

    public static int[][] readTeleports(WoofNative n, int after) {
        final int[] got = n.hostTeleports(after);
        if (got == null) {
            return null;
        }
        final int count = got.length / WoofNative.TELE_INTS;
        final int[][] out = new int[count][];
        if (count == 0) {
            return out;
        }
        final int x = n.get(WoofNative.PLAYER_X), y = n.get(WoofNative.PLAYER_Y), z = n.get(WoofNative.PLAYER_Z);
        final int angle = n.get(WoofNative.PLAYER_ANGLE);
        for (int i = 0; i < count; i++) {
            final int[] r = Arrays.copyOf(Arrays.copyOfRange(got, i * WoofNative.TELE_INTS,
                (i + 1) * WoofNative.TELE_INTS), SeamShift.INTS);
            r[SeamShift.END_X] = x;
            r[SeamShift.END_Y] = y;
            r[SeamShift.END_Z] = z;
            r[SeamShift.END_ANGLE] = angle;
            out[i] = r;
        }
        return out;
    }

    public int[][] takeTeleports(int after) {
        synchronized (teleLock) {
            if (after >= teleGen) {
                return new int[0][];
            }
            if (after < teleFloor) {
                return null;
            }
            final List<int[]> out = new ArrayList<>();
            for (int[] r : teleports) {
                if (r[WoofNative.TELE_GEN] > after) {
                    out.add(r.clone());
                }
            }
            return out.toArray(new int[0][]);
        }
    }

    public int teleportFloor() {
        synchronized (teleLock) {
            return teleFloor;
        }
    }

    public int[] clip(int x, int y, int z, int dx, int dy) {
        return locked(() -> running ? n.hostClip(x, y, z, dx, dy) : null);
    }

    public int[] steveTarget(int angle, int pitch, int eye, int range) {
        return locked(() -> running ? n.steveTarget(angle, pitch, eye, range) : null);
    }

    @FunctionalInterface
    public interface ClipWork<T> {
        T apply(SteveClip.Clipper clipper, Snapshot snap, int[] push);
    }

    public <T> T clipping(ClipWork<T> f) {
        return locked(() -> {
            final int[] push = running ? n.hostTakeCarry() : new int[3];
            return f.apply((x, y, z, dx, dy) -> running ? n.hostClip(x, y, z, dx, dy) : null, snapshot(), push);
        });
    }

    // false: an engine tic is taking longer than that
    public boolean hold(long nanos) {
        try {
            return lock.tryLock(nanos, TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public void release() {
        lock.unlock();
    }

    public void setBareBase(int bits) {
        bareBase = bits & 14;
    }

    private void applyBare() {
        final int b = bareBase;
        if (b != bareApplied) {
            n.setBareView(b);
            bareApplied = b;
        }
        final int m = markOldView && ownView ? marker : 0;
        if (m != markerApplied) {
            n.setOldViewMarker(m);
            markerApplied = m;
        }
    }

    public WipeScreens wipeScreens(int serial) {
        final WipeScreens s = wipeScreens;
        return s != null && serial != 0 && s.serial() == serial ? s : null;
    }

    public WipeMix.Tables wipeTables() {
        return wipeTables;
    }

    public void setMarkOldView(boolean on) {
        markOldView = on;
    }

    public int oldViewMarker() {
        return markerApplied;
    }

    public static int marker(byte[] pal, int sentinel) {
        for (int i = 255; i > 0; i--) {
            if (i == sentinel) {
                continue;
            }
            for (int j = 0; j < i; j++) {
                if (pal[i * 3] == pal[j * 3] && pal[i * 3 + 1] == pal[j * 3 + 1] && pal[i * 3 + 2] == pal[j * 3 + 2]) {
                    return i;
                }
            }
        }
        return 0;
    }

    public void setDisplayHz(int hz) {
        displayHz = Math.max(0, hz);
        onRequest = false;
    }

    public void wantFrame() {
        onRequest = true;
        asked.incrementAndGet();
        final Thread t = thread;
        if (t != null) {
            LockSupport.unpark(t);
        }
    }

    public int video() {
        return video;
    }

    public int redrawHz() {
        final int want = displayHz;
        if (want <= 0 || (video & WoofNative.VIDEO_UNCAPPED) == 0) {
            return 0;
        }
        final int limit = targetFps();
        return limit > 0 ? limit : want;
    }

    private int targetFps() {
        final int limit = (video >> 5) & 1023;
        return limit >= 35 ? limit : 0;
    }

    public static int shownFrac(Snapshot s, int frac) {
        return s == null || s.uncapped ? frac : Lerp.FRACUNIT;
    }

    public Frame frame() {
        return latestFrame.get();
    }

    public void presented(boolean fresh, Frame shown) {
        final Frame f = shown != null ? shown : latestFrame.get();
        if (running && f != null) {
            frameRate.present(n, fresh, f.serial(), System.nanoTime());
        }
    }

    public void levelShown(long lastWorkNanos, int rows) {
        if (running) {
            frameRate.levelShown(n, lastWorkNanos, rows);
        }
    }

    public void setRefresh(int hz) {
        if (running) {
            n.setRefresh(hz);
        }
    }

    public void start() {
        running = true;
        thread = new Thread(this::loop, "latte-doom engine");
        thread.setDaemon(true);
        thread.start();
    }

    public void setSpeed(double times) {
        speed = Math.max(0.25, times);
    }

    private long ticNanos() {
        return (long) (TIC_NANOS / speed);
    }

    private void loop() {
        long next = System.nanoTime() + ticNanos();
        long slot = 0;
        boolean ticked = false;
        while (running) {
            long now = System.nanoTime();
            if (now < next) {
                final int hz = redrawHz();
                if (hz <= 0) {
                    slot = 0;
                    LockSupport.parkNanos(next - now);
                    continue;
                }
                if (onRequest && asked.get() == answered) {
                    LockSupport.parkNanos(next - now);
                    continue;
                }
                final int rate = onRequest ? targetFps() : hz;
                if (rate > 0) {
                    final long period = 1_000_000_000L / rate;
                    if (slot == 0 || now - slot > period) {
                        slot = now;
                    }
                    if (now < slot) {
                        LockSupport.parkNanos(Math.min(next, slot) - now);
                        continue;
                    }
                    slot += period;
                    if (ticked) {
                        ticked = false;
                        continue;
                    }
                }
                answered = asked.get();
                final int rc;
                lock.lock();
                try {
                    applyBare();
                    rc = n.display(frac());
                    if (rc == 0) {
                        sizeFollows();
                    }
                } finally {
                    lock.unlock();
                }
                if (rc != 0) {
                    end(rc);
                    break;
                }
                publishFrame();
                continue;
            }
            int catchUp = 0;
            while (running && now >= next && catchUp < 4) {
                step();
                ticked = true;
                next = skipping ? System.nanoTime() : next + ticNanos();
                catchUp++;
                now = System.nanoTime();
            }
            answered = asked.get();
            if (now >= next && !skipping) {
                next = now + ticNanos();
            }
        }
    }

    public void stop() {
        halt();
        coopFarewell();
        n.close();
    }

    // empty: between two levels
    public byte[] handOver() {
        n.coopHandOver();
        halt();
        final byte[] game = n.coopSaved();
        n.close();
        return game == null ? new byte[0] : game;
    }

    private void halt() {
        running = false;
        if (thread != null) {
            try {
                thread.join(2000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        n.shutdown();
    }

    public Snapshot snapshot() {
        final Published p = latest.get();
        return p == null ? null : p.snap();
    }

    // hand: Snapshot.viewAt's, null when the view goes by the tics
    public record Pin(Snapshot snap, int frac, int[] hand) {
    }

    public Pin pin() {
        final Published p = latest.get();
        return p == null ? null : new Pin(p.snap(), shownFrac(p.snap(), fracSince(p.ticEndNanos())),
            running && p.snap().handLeads() ? new int[] {n.get(WoofNative.LOOK_ANGLE), n.get(WoofNative.LOOK_PITCH)} : null);
    }

    public Scene scene() {
        return scene;
    }

    public SpriteTable spriteTable() {
        return spriteTable;
    }

    public Art art() {
        return art;
    }

    private volatile byte[] basePalette;
    private volatile long basePaletteAt;

    public byte[] basePalette() {
        final long now = System.nanoTime();
        byte[] p = basePalette;
        if (p == null || now - basePaletteAt > 500_000_000L) {
            final byte[] fresh = new byte[768];
            final boolean got = locked(() -> {
                if (running) {
                    n.basePalette(fresh);
                }
                return running;
            });
            if (got) {
                basePalette = p = fresh;
                basePaletteAt = now;
            }
        }
        return p;
    }

    public byte[][] colormaps() {
        final byte[][] maps = colormaps;
        return maps != null ? maps : locked(() -> colormaps = n.colormaps());
    }

    public byte[] swirlTerms() {
        final byte[] t = swirlTerms;
        return t != null ? t : locked(() -> swirlTerms = n.swirlTerms());
    }

    public Brightmaps brightmaps() {
        final Brightmaps b = brightmaps;
        return b != null ? b : locked(() -> brightmaps = n.brightmaps());
    }

    public HudFont hudFont() {
        final HudFont f = hudFont;
        return f != null ? f : locked(() -> hudFont = HudFont.read(n));
    }

    public List<String> consoleNames() {
        final List<String> names = consoleNames;
        return names != null ? names : locked(() -> consoleNames = running ? n.consoleNames() : List.of());
    }

    public void menuSound(boolean open) {
        lockedIfRunning(() -> n.menuSound(open));
    }

    public void chatSound() {
        lockedIfRunning(n::chatSound);
    }

    public byte[] wadLump(String name) {
        return locked(() -> {
            final int num = running ? n.lumpNum(name) : -1;
            return num < 0 ? null : n.lump(num);
        });
    }

    // editor number, spawn health, the sprite's four letters; null: no such type
    public int[] thingInfo(int type) {
        final int[] kept = things.get(type);
        if (kept != null) {
            return kept;
        }
        final int[] got = locked(() -> running ? n.thingInfo(type) : null);
        if (got != null) {
            things.put(type, got);
        }
        return got;
    }

    public void setOwnView(boolean ours, int sentinelIndex) {
        ownView = ours;
        sentinel = sentinelIndex & 0xFF;
        final Frame f = latestFrame.get();
        marker = f == null ? 0 : marker(f.palette(), sentinel);
        n.setViewSentinel(sentinel);
        n.setRenderView(!ours);
    }

    public boolean ownView() {
        return ownView;
    }

    public int sentinel() {
        return sentinel;
    }

    public int frac() {
        final Published p = latest.get();
        return p == null ? 0 : shownFrac(p.snap(), fracSince(p.ticEndNanos()));
    }

    private int fracSince(long ticEnd) {
        final long f = (System.nanoTime() - ticEnd) * 65536L / ticNanos();
        return (int) Math.max(0, Math.min(65535, f));
    }

    public boolean running() {
        return running;
    }

    public int endCode() {
        return endCode;
    }

    public String endMessage() {
        return endMessage;
    }

    public WoofNative nativeApi() {
        return n;
    }
}
