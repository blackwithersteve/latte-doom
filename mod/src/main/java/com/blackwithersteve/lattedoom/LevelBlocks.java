package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.coop.Games;
import com.blackwithersteve.lattedoom.scene.BlockBoxes;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BarrierBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.TagValueInput;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.IntPredicate;

public final class LevelBlocks {
    private static final int CLEAR = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS
        | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS | Block.UPDATE_SKIP_ON_PLACE;
    private static final int PUT = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE;
    private static final String FILE = "lattedoom-level-blocks.dat";
    private static final int[] NONE = new int[0];
    // latte_api.h LATTE_BLOCK_BOXES
    private static final int MOST_BOXES = 16;
    // server thread only
    private static final LongOpenHashSet CHANGED = new LongOpenHashSet();
    private static boolean clearing;
    private static final Logger LOG = LoggerFactory.getLogger("latte-doom");

    public static void changed(ServerLevel level, BlockPos pos, BlockState state) {
        if (level.dimension().equals(LevelWorld.KEY)) {
            if (!clearing) {
                CHANGED.add(pos.asLong());
            }
            Games.changed(level, pos, state);
        }
    }

    static long[] changedBlocks() {
        return changedBlocks(0);
    }

    private static long[] changedBlocks(int place) {
        return Arrays.stream(CHANGED.toLongArray()).filter(p -> Games.place(BlockPos.getX(p)) == place).toArray();
    }

    public static void clearNow(MinecraftServer server) {
        clear(server, p -> true);
    }

    public static void clearPlace(MinecraftServer server, int place) {
        clear(server, p -> p == place);
    }

    private static void clear(MinecraftServer server, IntPredicate places) {
        final ServerLevel level = server.getLevel(LevelWorld.KEY);
        if (level == null) {
            return;
        }
        final List<Entity> left = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (!(e instanceof Player) && places.test(Games.place(e.getX()))) {
                left.add(e);
            }
        }
        left.forEach(Entity::discard);
        final long[] gone = Arrays.stream(CHANGED.toLongArray()).filter(p -> places.test(Games.place(BlockPos.getX(p)))).toArray();
        if (gone.length == 0) {
            return;
        }
        clearing = true;
        try {
            final var air = Blocks.AIR.defaultBlockState();
            for (long p : gone) {
                level.setBlock(BlockPos.of(p), air, CLEAR);
                CHANGED.remove(p);
            }
        } finally {
            clearing = false;
        }
        LOG.info("the level's {} blocks cleared", gone.length);
    }

    // what DOOM's things meet of a block, in map units
    public static int[] boxes(FreeCamera.Anchor a, BlockGetter level, BlockPos pos, BlockState state) {
        final VoxelShape shape = state.getCollisionShape(level, pos, CollisionContext.empty());
        if (shape.isEmpty()) {
            return NONE;
        }
        final List<AABB> all = shape.toAabbs();
        final List<AABB> parts = all.size() > MOST_BOXES ? List.of(shape.bounds()) : all;
        final int[] out = new int[parts.size() * BlockBoxes.INTS];
        for (int i = 0; i < parts.size(); i++) {
            final AABB b = parts.get(i).move(pos);
            BlockBoxes.map(a, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ, out, i * BlockBoxes.INTS);
        }
        return out;
    }

    // from a monster's eyes
    public static boolean hides(BlockState state) {
        final Block b = state.getBlock();
        return !(b instanceof HalfTransparentBlock || b instanceof IronBarsBlock || b instanceof BarrierBlock);
    }

    public record Put(long[] at, BlockState[] states) {
        static final Put NONE = new Put(new long[0], new BlockState[0]);
    }

    // woofsav0.dsg's blocks lie in woofsav0.blocks
    static Path besideSave(String save) {
        try {
            final Path p = Path.of(save);
            final String name = p.getFileName().toString();
            return p.resolveSibling(name.substring(0, name.toLowerCase(Locale.ROOT).endsWith(".dsg") ? name.length() - 4 : name.length())
                + ".blocks");
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static CompoundTag standing(MinecraftServer server, int place) {
        final ServerLevel level = server == null ? null : server.getLevel(LevelWorld.KEY);
        final ListTag blocks = new ListTag();
        for (long p : level == null ? new long[0] : changedBlocks(place)) {
            final BlockPos pos = BlockPos.of(p);
            final BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            final CompoundTag b = new CompoundTag();
            b.putLong("at", pos.asLong());
            b.put("state", NbtUtils.writeBlockState(state));
            final BlockEntity be = level.getBlockEntity(pos);
            if (be != null) {
                b.put("data", be.saveWithoutMetadata(level.registryAccess()));
            }
            blocks.add(b);
        }
        final CompoundTag root = new CompoundTag();
        if (!blocks.isEmpty()) {
            root.put("blocks", blocks);
        }
        return root;
    }

    static void keep(MinecraftServer server, Path file, double anchorY) {
        try {
            final CompoundTag root = standing(server, 0);
            if (root.isEmpty()) {
                Files.deleteIfExists(file);
                return;
            }
            if (!Double.isNaN(anchorY)) {
                root.putDouble("anchor", anchorY);
            }
            final Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            NbtIo.writeCompressed(root, tmp);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.warn("the level's blocks could not be kept beside the save", e);
        }
    }

    // anchorY: the level's height in the world; the save's own moves the blocks to match
    static Put putBack(MinecraftServer server, Path file, double anchorY) {
        final ServerLevel level = server.getLevel(LevelWorld.KEY);
        if (level == null || !Files.exists(file)) {
            return Put.NONE;
        }
        final CompoundTag root;
        try {
            root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        } catch (IOException e) {
            LOG.warn("the level's blocks beside the save could not be read", e);
            return Put.NONE;
        }
        return putBack(level, root, anchorY, 0);
    }

    public static Put putBack(ServerLevel level, CompoundTag root, double anchorY, int east) {
        final double kept = root.getDoubleOr("anchor", Double.NaN);
        final int up = Double.isNaN(kept) || Double.isNaN(anchorY) ? 0 : (int) Math.round(anchorY - kept);
        final HolderGetter<Block> blocks = level.registryAccess().lookupOrThrow(Registries.BLOCK);
        final ListTag list = root.getListOrEmpty("blocks");
        final LongArrayList at = new LongArrayList();
        final List<BlockState> states = new ArrayList<>();
        int lost = 0;
        for (int i = 0; i < list.size(); i++) {
            final CompoundTag b = list.getCompoundOrEmpty(i);
            final Optional<Long> spot = b.getLong("at");
            final BlockState state = NbtUtils.readBlockState(blocks, b.getCompoundOrEmpty("state"));
            final BlockPos pos = spot.isEmpty() ? null : BlockPos.of(spot.get()).offset(east, up, 0);
            if (pos == null || state.isAir() || !level.isInWorldBounds(pos)) {
                lost++;
                continue;
            }
            try {
                if (!level.setBlock(pos, state, PUT)) {
                    continue;
                }
                at.add(pos.asLong());
                states.add(state);
                final BlockEntity be = level.getBlockEntity(pos);
                final Optional<CompoundTag> data = b.getCompound("data");
                if (be != null && data.isPresent()) {
                    be.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data.get()));
                    be.setChanged();
                    level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
                }
            } catch (RuntimeException e) {
                lost++;
                LOG.warn("a block beside the save could not be put back at {}", pos.toShortString(), e);
            }
        }
        LOG.info("the level's {} blocks put back{}", at.size(), lost > 0 ? ", " + lost + " not" : "");
        return new Put(at.toLongArray(), states.toArray(BlockState[]::new));
    }

    static void load(MinecraftServer server) {
        CHANGED.clear();
        final Path f = file(server);
        if (!Files.exists(f)) {
            return;
        }
        try (DataInputStream in = new DataInputStream(Files.newInputStream(f))) {
            for (int n = in.readInt(); n > 0; n--) {
                CHANGED.add(in.readLong());
            }
        } catch (IOException e) {
            LOG.warn("the note of the level's blocks could not be read; they stay", e);
        }
    }

    static void save(MinecraftServer server) {
        final Path f = file(server);
        try {
            if (CHANGED.isEmpty()) {
                Files.deleteIfExists(f);
                return;
            }
            final Path tmp = f.resolveSibling(FILE + ".tmp");
            try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(tmp))) {
                out.writeInt(CHANGED.size());
                for (LongIterator it = CHANGED.iterator(); it.hasNext(); ) {
                    out.writeLong(it.nextLong());
                }
            }
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.warn("the note of the level's blocks could not be saved", e);
        }
    }

    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve(FILE);
    }

    private LevelBlocks() {
    }
}
