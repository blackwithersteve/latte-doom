package com.blackwithersteve.lattedoom;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public final class LevelBlocks {
    private static final int CLEAR = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS
        | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS | Block.UPDATE_SKIP_ON_PLACE;
    private static final String FILE = "lattedoom-level-blocks.dat";
    // server thread only
    private static final LongOpenHashSet CHANGED = new LongOpenHashSet();
    private static boolean clearing;
    private static final Logger LOG = LoggerFactory.getLogger("latte-doom");

    public static void changed(ServerLevel level, BlockPos pos) {
        if (!clearing && level.dimension().equals(LevelWorld.KEY)) {
            CHANGED.add(pos.asLong());
        }
    }

    static long[] changedBlocks() {
        return CHANGED.toLongArray();
    }

    public static void clearNow(MinecraftServer server) {
        final ServerLevel level = server.getLevel(LevelWorld.KEY);
        if (level == null) {
            return;
        }
        final List<Entity> left = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (!(e instanceof Player)) {
                left.add(e);
            }
        }
        left.forEach(Entity::discard);
        if (CHANGED.isEmpty()) {
            return;
        }
        clearing = true;
        try {
            final var air = Blocks.AIR.defaultBlockState();
            for (LongIterator it = CHANGED.iterator(); it.hasNext(); ) {
                level.setBlock(BlockPos.of(it.nextLong()), air, CLEAR);
            }
        } finally {
            clearing = false;
        }
        LOG.info("the level's {} blocks cleared", CHANGED.size());
        CHANGED.clear();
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
