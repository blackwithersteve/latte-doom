package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.coop.Games;
import com.blackwithersteve.lattedoom.coop.Net;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

final class Voidworld {
    private static final double Y = 100, Z = 0.5;
    private static volatile WeakReference<IntegratedServer> missingOn = new WeakReference<>(null);
    private static boolean held;

    private static double x() {
        final LocalPlayer p = Minecraft.getInstance().player;
        return (p == null || !LevelWorld.is(p.level()) ? 0 : Games.place(p.getX()) * (double) Games.APART) + 0.5;
    }

    static boolean missing() {
        final IntegratedServer on = missingOn.get();
        return on != null && on == Minecraft.getInstance().getSingleplayerServer();
    }

    static boolean enter(Minecraft mc) {
        final IntegratedServer server = mc.getSingleplayerServer();
        final LocalPlayer p = mc.player;
        if (p == null || mc.level == null || LevelWorld.is(mc.level) || missing()) {
            return false;
        }
        if (Coop.on()) {
            Coop.say(Net.ENTER, b -> {
            });
            return true;
        }
        if (server == null) {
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
                missingOn = new WeakReference<>(server);
                mc.execute(() -> Latte.chat("this save has no empty world of ours (it was made before the mod had one); "
                    + "DOOM runs where you stand. A new world has it."));
                return;
            }
            clearOldPlatform(target);
            LevelWorld.remember(server, id, here, x, y, z);
            sp.teleportTo(target, x(), Y, Z, Set.of(), sp.getYRot(), sp.getXRot(), false);
        });
        return true;
    }

    static void home(Minecraft mc) {
        final LocalPlayer p = mc.player;
        if (p == null || !LevelWorld.is(mc.level)) {
            return;
        }
        p.setPos(x(), Y, Z);
        p.setDeltaMovement(0, 0, 0);
        p.resetFallDistance();
        Coop.say(Net.SNAP, b -> b.writeDouble(x()).writeDouble(Y).writeDouble(Z).writeFloat(p.getYRot()).writeFloat(p.getXRot()));
    }

    static void hold(Minecraft mc) {
        final LocalPlayer p = mc.player;
        if (p == null || !LevelWorld.is(mc.level) || !p.isAlive()) {
            held = false;
            return;
        }
        if (!held || Math.abs(p.getX() - x()) > 4 || Math.abs(p.getZ() - Z) > 4 || Math.abs(p.getY() - Y) > 4) {
            held = true;
            home(mc);
            return;
        }
        p.setPos(x(), Y, Z);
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
        if (server == null || p == null || !LevelWorld.is(mc.level) || Coop.on()) {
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
        clearLevel(mc, null, 0, Double.NaN);
    }

    // putBack: a loaded save's blocks, set where the cleared ones were
    static void clearLevel(Minecraft mc, Path putBack, int epoch, double anchorY) {
        final IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || Coop.on()) {
            return; // a shared game's level is cleared by its server
        }
        MarineBlocks.clearing();
        LevelGrid.clearing();
        if (putBack != null) {
            LevelSaves.puttingBack(epoch);
        }
        server.execute(() -> {
            final long[] gone = LevelBlocks.changedBlocks();
            LevelBlocks.clearPlace(server, 0);
            final LevelBlocks.Put put = putBack == null ? LevelBlocks.Put.NONE : LevelBlocks.putBack(server, putBack, anchorY);
            final LongOpenHashSet back = new LongOpenHashSet(put.at());
            final long[] left = back.isEmpty() ? gone : Arrays.stream(gone).filter(p -> !back.contains(p)).toArray();
            mc.execute(() -> {
                MarineBlocks.cleared(left);
                LevelGrid.cleared(left);
                if (putBack != null) {
                    LevelSaves.putBack(epoch, left, put);
                }
            });
        });
    }

    private Voidworld() {
    }
}
