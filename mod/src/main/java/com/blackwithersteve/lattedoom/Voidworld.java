package com.blackwithersteve.lattedoom;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

import java.util.Set;
import java.util.UUID;

final class Voidworld {
    private static final double X = 0.5, Y = 100, Z = 0.5;
    private static volatile Object missingOn;
    private static boolean held;

    static boolean inside(Minecraft mc) {
        return mc.level != null && mc.level.dimension().equals(LevelWorld.KEY);
    }

    static boolean missing() {
        final Object on = missingOn;
        return on != null && on == Minecraft.getInstance().getSingleplayerServer();
    }

    static boolean enter(Minecraft mc) {
        final IntegratedServer server = mc.getSingleplayerServer();
        final LocalPlayer p = mc.player;
        if (server == null || p == null || mc.level == null || inside(mc) || missing()) {
            return false;
        }
        final UUID id = p.getUUID();
        final ResourceKey<Level> here = mc.level.dimension();
        final double x = p.getX(), y = p.getY(), z = p.getZ();
        server.execute(() -> {
            final ServerPlayer sp = server.getPlayerList().getPlayer(id);
            final ServerLevel target = server.getLevel(LevelWorld.KEY);
            if (sp == null) {
                return;
            }
            if (target == null) {
                missingOn = server;
                mc.execute(() -> LatteDoomClient.chat("this save has no empty world of ours (it was made before the mod had one); "
                    + "DOOM runs where you stand. A new world has it."));
                return;
            }
            clearOldPlatform(target);
            LevelWorld.remember(server, id, here, x, y, z);
            sp.teleportTo(target, X, Y, Z, Set.of(), sp.getYRot(), sp.getXRot(), false);
        });
        return true;
    }

    static void home(Minecraft mc) {
        final IntegratedServer server = mc.getSingleplayerServer();
        final LocalPlayer p = mc.player;
        if (server == null || p == null || !inside(mc)) {
            return;
        }
        p.setPos(X, Y, Z);
        p.setDeltaMovement(0, 0, 0);
        p.resetFallDistance();
        final UUID id = p.getUUID();
        server.execute(() -> {
            final ServerPlayer sp = server.getPlayerList().getPlayer(id);
            final ServerLevel level = server.getLevel(LevelWorld.KEY);
            if (sp == null || level == null || !sp.level().dimension().equals(LevelWorld.KEY)) {
                return;
            }
            clearOldPlatform(level);
            sp.teleportTo(level, X, Y, Z, Set.of(), sp.getYRot(), sp.getXRot(), false);
            sp.setDeltaMovement(0, 0, 0);
            sp.resetFallDistance();
        });
    }

    static void hold(Minecraft mc) {
        final LocalPlayer p = mc.player;
        if (p == null || !inside(mc) || !p.isAlive()) {
            held = false;
            return;
        }
        if (!held || Math.abs(p.getX() - X) > 4 || Math.abs(p.getZ() - Z) > 4 || Math.abs(p.getY() - Y) > 4) {
            held = true;
            home(mc);
            return;
        }
        p.setPos(X, Y, Z);
        p.setDeltaMovement(0, 0, 0);
        p.resetFallDistance();
    }

    static void release() {
        held = false;
    }

    private static void clearOldPlatform(ServerLevel level) {
        for (int bx = -4; bx <= 4; bx++) {
            for (int bz = -4; bz <= 4; bz++) {
                final BlockPos at = new BlockPos(bx, (int) Y - 1, bz);
                if (level.getBlockState(at).is(Blocks.BARRIER)) {
                    level.setBlock(at, Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
    }

    static void leave(Minecraft mc) {
        final IntegratedServer server = mc.getSingleplayerServer();
        final LocalPlayer p = mc.player;
        if (server == null || p == null || !inside(mc)) {
            return;
        }
        final UUID id = p.getUUID();
        server.execute(() -> {
            final ServerPlayer sp = server.getPlayerList().getPlayer(id);
            if (sp != null) {
                LevelWorld.sendBack(server, sp);
            }
        });
    }

    static void clearLevel(Minecraft mc) {
        final IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) {
            return;
        }
        MarineBlocks.clearing();
        server.execute(() -> {
            final long[] gone = LevelBlocks.changedBlocks();
            LevelBlocks.clearNow(server);
            mc.execute(() -> MarineBlocks.cleared(gone));
        });
    }

    private Voidworld() {
    }
}
