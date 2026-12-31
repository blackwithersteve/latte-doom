package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;

// the level's blocks go with DOOM's saves; client thread
final class LevelSaves {
    private static final int WAIT = 40, POSTED = 100;
    private static final ArrayDeque<WoofNative.SaveNote> SAVES = new ArrayDeque<>();
    private static WoofEngine engine;
    private static WoofNative.SaveNote loaded;
    private static int anchorEpoch = Integer.MIN_VALUE, putEpoch, waited, settle;
    private static double anchorY = Double.NaN;
    private static boolean putting;
    private static Long2ObjectOpenHashMap<BlockState> expect;

    private LevelSaves() {
    }

    static void take(Minecraft mc) {
        final WoofEngine e = Woof.engine();
        if (e != engine) {
            engine = e;
            SAVES.clear();
            loaded = null;
            putting = false;
            expect = null;
            settle = 0;
        }
        if (e == null) {
            return;
        }
        for (WoofNative.SaveNote n; (n = e.takeSaveNote()) != null; ) {
            if (n.kind() == WoofNative.NOTE_LOADED) {
                loaded = n;
            } else {
                SAVES.add(n);
            }
        }
        if (Steve.anchor() != null) {
            anchorEpoch = Steve.anchorEpoch();
            anchorY = Steve.anchor().ay();
        }
        if (settle > 0) {
            settle--;
        }
        if (putting && !mc.isPaused()) {
            final Snapshot s = e.running() ? e.snapshot() : null;
            if (s == null || s.epoch != putEpoch || ++waited > (expect == null ? POSTED : WAIT) || expect != null && arrived(mc)) {
                putting = false;
                expect = null;
                settle = 1;
            }
        }
    }

    static Path loadedFile(int epoch) {
        if (loaded == null || loaded.epoch() != epoch) {
            return null;
        }
        final Path f = LevelBlocks.besideSave(loaded.path());
        return f != null && Files.exists(f) ? f : null;
    }

    // a save of a newer level waits for that level's clear
    static void keep(Minecraft mc, int clearedEpoch, boolean last) {
        while (!SAVES.isEmpty()) {
            final WoofNative.SaveNote n = SAVES.peek();
            if (n.epoch() > clearedEpoch && !last && LevelWorld.is(mc.level)) {
                return;
            }
            SAVES.poll();
            final Path file = LevelBlocks.besideSave(n.path());
            if (file == null) {
                continue;
            }
            final double y = n.epoch() == anchorEpoch ? anchorY : Double.NaN;
            final IntegratedServer server = mc.getSingleplayerServer();
            if (server == null) {
                LevelBlocks.keep(null, file, y);
            } else {
                final boolean ours = n.epoch() == clearedEpoch;
                server.execute(() -> LevelBlocks.keep(ours ? server : null, file, y));
            }
        }
    }

    static void puttingBack(int epoch) {
        putting = true;
        putEpoch = epoch;
        expect = null;
        waited = 0;
    }

    static void putBack(int epoch, long[] left, LevelBlocks.Put put) {
        if (!putting || epoch != putEpoch) {
            return;
        }
        expect = new Long2ObjectOpenHashMap<>();
        for (long p : left) {
            expect.put(p, Blocks.AIR.defaultBlockState());
        }
        for (int i = 0; i < put.at().length; i++) {
            expect.put(put.at()[i], put.states()[i]);
        }
        waited = 0;
    }

    // Steve waits until the client has the blocks back
    static boolean holds(int epoch) {
        return putting && putEpoch == epoch;
    }

    // DOOM a tick longer, while the blocks reach its grid
    static boolean pauses(int epoch) {
        return holds(epoch) || settle > 0;
    }

    private static boolean arrived(Minecraft mc) {
        if (!LevelWorld.is(mc.level)) {
            return true;
        }
        for (Long2ObjectMap.Entry<BlockState> en : expect.long2ObjectEntrySet()) {
            final BlockState has = mc.level.getBlockState(BlockPos.of(en.getLongKey()));
            if (has != en.getValue() && !(has.isAir() && en.getValue().isAir())) {
                return false;
            }
        }
        return true;
    }
}
