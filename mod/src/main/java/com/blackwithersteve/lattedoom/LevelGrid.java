package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.scene.BlockBoxes;
import com.blackwithersteve.lattedoom.scene.BlockRule;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrierBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class LevelGrid {
    private static final int[] NONE = new int[0];
    private static final int MONSTER = LevelShots.SOLID | LevelShots.SHOOTABLE;

    private record Sent(int flags, int[] boxes) {
    }

    private record Note(long at, BlockState state) {
    }

    private record Stand(WoofEngine engine, FreeCamera.Anchor anchor, int epoch) {
    }

    // client thread
    private static final Long2ObjectOpenHashMap<Sent> MIRROR = new Long2ObjectOpenHashMap<>();
    private static final List<Note> NOTES = new ArrayList<>();
    private static final LongOpenHashSet GONE = new LongOpenHashSet();
    private static WoofEngine engine;
    private static FreeCamera.Anchor anchor;
    private static int epoch, chunkX0, chunkX1, chunkZ0, chunkZ1;
    private static boolean clearPending, playing;
    // read by the integrated server's thread too
    private static volatile Stand stand;

    private LevelGrid() {
    }

    static void listen() {
        ClientChunkEvents.CHUNK_LOAD.register(LevelGrid::chunkLoaded);
        LevelPlacing.use(LevelGrid::refuses);
    }

    static void clearing() {
        clearPending = true;
        stop(Woof.engine());
    }

    static void cleared(long[] gone) {
        clearPending = false;
        for (long p : gone) {
            GONE.add(p);
        }
    }

    public static void blockChanged(ClientLevel level, BlockPos pos, BlockState state) {
        if (engine != null && level == Minecraft.getInstance().level && level.dimension().equals(LevelWorld.KEY)) {
            NOTES.add(new Note(pos.asLong(), state));
        }
    }

    private static void chunkLoaded(ClientLevel level, LevelChunk chunk) {
        if (engine != null && level == Minecraft.getInstance().level && level.dimension().equals(LevelWorld.KEY)) {
            NOTES.add(new Note(chunk.getPos().pack(), null));
        }
    }

    static void tick(Minecraft mc) {
        final WoofEngine eng = Woof.engine();
        if (eng == null || !eng.running()) {
            forget();
            clearPending = playing = false;
            GONE.clear();
            return;
        }
        if (clearPending) {
            stop(eng);
            return;
        }
        final ClientLevel level = mc.level;
        if (level != null) {
            for (LongIterator it = GONE.iterator(); it.hasNext(); ) {
                if (level.getBlockState(BlockPos.of(it.nextLong())).isAir()) {
                    it.remove();
                }
            }
        }
        final FreeCamera.Anchor a = Steve.anchor();
        final Snapshot s = eng.snapshot();
        final WoofEngine.Scene scene = eng.scene();
        // ReplayView removes a replay's blocks later in its last tick: wait a tick
        final boolean ended = playing && s != null && !s.demoPlayback;
        playing = s != null && s.demoPlayback;
        if (a == null || s == null || s.gamestate != Snapshot.GS_LEVEL || s.demoPlayback || ended || s.epoch != Steve.anchorEpoch()
            || level == null || !LevelWorld.is(mc.level) || !BlockRule.blocksStand(Woof.hardware(), eng.ownView())
            || scene == null || scene.level().epoch != s.epoch) {
            stop(eng);
            return;
        }
        if (eng != engine || s.epoch != epoch || !a.equals(anchor)) {
            resync(level, eng, a, s.epoch, scene.level());
        }
        for (Note n : NOTES) {
            if (n.state() == null) {
                final int cx = ChunkPos.getX(n.at()), cz = ChunkPos.getZ(n.at());
                if (covers(cx, cz) && level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk) {
                    rescan(level, chunk);
                }
                continue;
            }
            if (n.state().isAir()) {
                GONE.remove(n.at());
            }
            if (covers(BlockPos.getX(n.at()) >> 4, BlockPos.getZ(n.at()) >> 4)) {
                put(level, BlockPos.of(n.at()), n.state());
            }
        }
        NOTES.clear();
    }

    private static void stop(WoofEngine eng) {
        if (engine != null && engine == eng) {
            final Snapshot s = eng.snapshot();
            eng.clearBlocks(s != null ? s.epoch : epoch);
        }
        forget();
    }

    private static void forget() {
        engine = null;
        anchor = null;
        stand = null;
        MIRROR.clear();
        NOTES.clear();
    }

    private static void resync(ClientLevel level, WoofEngine eng, FreeCamera.Anchor a, int levelEpoch, LevelData data) {
        MIRROR.clear();
        engine = eng;
        anchor = a;
        epoch = levelEpoch;
        eng.clearBlocks(epoch);
        double x0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, z0 = Double.MAX_VALUE, z1 = -Double.MAX_VALUE;
        for (int v = 0; v < data.numVertices; v++) {
            final double wx = a.worldX(data.vertexX(v) / 65536.0), wz = a.worldZ(data.vertexY(v) / 65536.0);
            x0 = Math.min(x0, wx);
            x1 = Math.max(x1, wx);
            z0 = Math.min(z0, wz);
            z1 = Math.max(z1, wz);
        }
        chunkX0 = (int) Math.floor(x0 / 16) - 1;
        chunkX1 = (int) Math.floor(x1 / 16) + 1;
        chunkZ0 = (int) Math.floor(z0 / 16) - 1;
        chunkZ1 = (int) Math.floor(z1 / 16) + 1;
        for (int cx = chunkX0; cx <= chunkX1; cx++) {
            for (int cz = chunkZ0; cz <= chunkZ1; cz++) {
                if (level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk) {
                    scan(level, chunk);
                }
            }
        }
        stand = new Stand(eng, a, epoch);
    }

    private static boolean covers(int cx, int cz) {
        return cx >= chunkX0 && cx <= chunkX1 && cz >= chunkZ0 && cz <= chunkZ1;
    }

    private static void rescan(ClientLevel level, LevelChunk chunk) {
        final ChunkPos cp = chunk.getPos();
        final LongArrayList had = new LongArrayList();
        for (LongIterator it = MIRROR.keySet().iterator(); it.hasNext(); ) {
            final long key = it.nextLong();
            if (BlockPos.getX(key) >> 4 == cp.x() && BlockPos.getZ(key) >> 4 == cp.z()) {
                had.add(key);
            }
        }
        for (int i = 0; i < had.size(); i++) {
            final BlockPos pos = BlockPos.of(had.getLong(i));
            put(level, pos, level.getBlockState(pos));
        }
        scan(level, chunk);
    }

    private static void scan(ClientLevel level, LevelChunk chunk) {
        final ChunkPos cp = chunk.getPos();
        final LevelChunkSection[] sections = chunk.getSections();
        final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < sections.length; i++) {
            if (sections[i].hasOnlyAir()) {
                continue;
            }
            final int y0 = level.getSectionYFromSectionIndex(i) * 16;
            for (int by = 0; by < 16; by++) {
                for (int bz = 0; bz < 16; bz++) {
                    for (int bx = 0; bx < 16; bx++) {
                        final BlockState state = sections[i].getBlockState(bx, by, bz);
                        if (!state.isAir()) {
                            put(level, at.set(cp.getMinBlockX() + bx, y0 + by, cp.getMinBlockZ() + bz), state);
                        }
                    }
                }
            }
        }
    }

    private static void put(BlockGetter level, BlockPos pos, BlockState state) {
        final long key = pos.asLong();
        if (GONE.contains(key)) {
            return;
        }
        final int[] boxes = boxes(anchor, level, pos, state);
        if (boxes.length == 0) {
            if (MIRROR.remove(key) != null) {
                engine.setBlock(epoch, pos.getX(), pos.getY(), pos.getZ(), 0, NONE);
            }
            return;
        }
        final int flags = seeThrough(state.getBlock()) ? 0 : WoofNative.BLOCK_HIDES;
        final Sent had = MIRROR.get(key);
        if (had == null || had.flags() != flags || !Arrays.equals(had.boxes(), boxes)) {
            MIRROR.put(key, new Sent(flags, boxes));
            engine.setBlock(epoch, pos.getX(), pos.getY(), pos.getZ(), flags, boxes);
        }
    }

    private static int[] boxes(FreeCamera.Anchor a, BlockGetter level, BlockPos pos, BlockState state) {
        final VoxelShape shape = state.getCollisionShape(level, pos, CollisionContext.empty());
        if (shape.isEmpty()) {
            return NONE;
        }
        final List<AABB> all = shape.toAabbs();
        final List<AABB> parts = all.size() > WoofNative.BLOCK_BOXES ? List.of(shape.bounds()) : all;
        final int[] out = new int[parts.size() * BlockBoxes.INTS];
        for (int i = 0; i < parts.size(); i++) {
            final AABB b = parts.get(i).move(pos);
            BlockBoxes.map(a, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ, out, i * BlockBoxes.INTS);
        }
        return out;
    }

    private static boolean seeThrough(Block b) {
        return b instanceof HalfTransparentBlock || b instanceof IronBarsBlock || b instanceof BarrierBlock;
    }

    private static boolean refuses(Level level, BlockPos pos, BlockState state) {
        final Stand st = stand;
        final Snapshot s = st == null ? null : st.engine().snapshot();
        if (s == null || s.epoch != st.epoch() || s.gamestate != Snapshot.GS_LEVEL || s.demoPlayback) {
            return false;
        }
        final int[] b = boxes(st.anchor(), level, pos, state);
        final int body = s.playerMobj(s.displayPlayer);
        for (int i = 0; i < s.numMobjs; i++) {
            if (i == body || (s.mobjFlags(i) & MONSTER) != MONSTER) {
                continue;
            }
            // as latte_blocks.c Radius
            final long r = s.mobjRadius(i) * 3L / 5, x = s.mobjX(i), y = s.mobjY(i), z = s.mobjZ(i), top = z + s.mobjHeight(i) * 6L / 7;
            for (int k = 0; k < b.length; k += BlockBoxes.INTS) {
                if (b[k] < x + r && b[k + 2] > x - r && b[k + 1] < y + r && b[k + 3] > y - r && b[k + 4] < top && b[k + 5] > z) {
                    return true;
                }
            }
        }
        return false;
    }
}
