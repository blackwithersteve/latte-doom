package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.coop.Games;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public final class LevelWorld {
    public static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath("lattedoom", "level"));
    private static final Logger LOG = LoggerFactory.getLogger("latte-doom");
    private static final String BACK = "lattedoom-way-back.txt";

    private LevelWorld() {
    }

    static boolean is(Level level) {
        return level != null && level.dimension().equals(KEY);
    }

    // in a game others may be in: there DOOM alone says who hits whom
    public static boolean shared(Entity e) {
        return is(e.level()) && Games.place(e.getX()) != 0;
    }

    public static boolean clientPlaced(Entity e) {
        return e instanceof ServerPlayer && e.level().dimension().equals(KEY);
    }

    public static BlockHitResult intoFloor(Vec3 at) {
        final BlockPos pos = BlockPos.containing(at.x, Math.floor(at.y + 1e-6) - 1, at.z);
        return new BlockHitResult(new Vec3(at.x, pos.getY() + 1, at.z), Direction.UP, pos, false);
    }

    public static void sendBack(MinecraftServer server, ServerPlayer sp) {
        if (!sp.level().dimension().equals(KEY)) {
            return;
        }
        final String[] way = recall(server, sp.getUUID());
        final ServerLevel back = way == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(way[1])));
        if (back != null) {
            sp.teleportTo(back, Double.parseDouble(way[2]), Double.parseDouble(way[3]), Double.parseDouble(way[4]), Set.of(), sp.getYRot(),
                sp.getXRot(), false);
        } else {
            final ServerLevel overworld = server.overworld();
            final BlockPos spawn = overworld.getRespawnData().pos();
            sp.teleportTo(overworld, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, Set.of(), sp.getYRot(), sp.getXRot(), false);
        }
        sp.resetFallDistance();
        sp.setDeltaMovement(0, 0, 0);
        remember(server, sp.getUUID(), null, 0, 0, 0);
    }

    public static void stopping(MinecraftServer server) {
        for (ServerPlayer sp : List.copyOf(server.getPlayerList().getPlayers())) {
            sendBack(server, sp);
        }
        LevelBlocks.clearNow(server);
    }

    public static void remember(MinecraftServer server, UUID id, ResourceKey<Level> dimension, double x, double y, double z) {
        final Path f = server.getWorldPath(LevelResource.ROOT).resolve(BACK);
        try {
            final List<String> lines = new ArrayList<>();
            if (Files.exists(f)) {
                for (String line : Files.readAllLines(f)) {
                    if (!line.startsWith(id + " ")) {
                        lines.add(line);
                    }
                }
            }
            if (dimension != null) {
                lines.add(String.format(Locale.ROOT, "%s %s %s %s %s", id, dimension.identifier(), x, y, z));
            }
            if (lines.isEmpty()) {
                Files.deleteIfExists(f);
            } else {
                Files.write(f, lines);
            }
        } catch (IOException e) {
            LOG.warn("the way back out of the level world could not be kept", e);
        }
    }

    private static String[] recall(MinecraftServer server, UUID id) {
        final Path f = server.getWorldPath(LevelResource.ROOT).resolve(BACK);
        try {
            if (Files.exists(f)) {
                for (String line : Files.readAllLines(f)) {
                    final String[] way = line.split(" ");
                    if (way.length == 5 && way[0].equals(id.toString())) {
                        return way;
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("the way back out of the level world could not be read; the spawn it is", e);
        }
        return null;
    }
}
