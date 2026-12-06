package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.scene.LightCollector;
import com.blackwithersteve.lattedoom.scene.LightSeat;
import com.blackwithersteve.lattedoom.scene.LightShadows;
import com.blackwithersteve.lattedoom.scene.LightTable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class MinecraftLights {
    static final double UNITS_PER_LEVEL = 8;
    // covers LightCollector.FAR plus a lamp's reach
    private static final int CHUNKS = 4;
    private static float[] found = new float[7 * 64], solid = new float[7 * 64], glow = new float[7 * 64], boxes = new float[6 * 64];
    private static final float[] NONE = new float[0];
    private static final int[] KEYS = {0, 1, 2, 3, 6, 4};
    private static final Map<Block, float[]> COLOURS = new HashMap<>();
    private static final double[] SEAT = new double[3];
    private static LightSeat seats;

    private MinecraftLights() {
    }

    static void tick(Minecraft mc) {
        final FreeCamera.Anchor a = ReplayView.lit() != null ? ReplayView.anchor() : Steve.anchor();
        final ClientLevel level = mc.level;
        if (a == null || level == null || mc.player == null || !LevelWorld.is(mc.level)) {
            LightCollector.minecraft = NONE;
            LightCollector.glows = NONE;
            LightCollector.shapes = NONE;
            LightShadows.blocks = NONE;
            return;
        }
        final double[] seen = ReplayView.lit();
        final int cx = seen != null ? (int) Math.floor(seen[0] / 16) : mc.player.chunkPosition().x();
        final int cz = seen != null ? (int) Math.floor(seen[2] / 16) : mc.player.chunkPosition().z();
        final boolean walling = WorldPass.shadows && WorldPass.lights > 0;
        final WoofEngine engine = Woof.engine();
        final WoofEngine.Scene scene = engine == null || !engine.running() ? null : engine.scene();
        final Snapshot snap = scene == null ? null : engine.snapshot();
        final boolean seated = snap != null && snap.gamestate == Snapshot.GS_LEVEL && snap.epoch == scene.level().epoch
            && snap.numSectors == scene.level().numSectors;
        if (seated && (seats == null || seats.level() != scene.level())) {
            seats = new LightSeat(scene.level());
        }
        final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int n = 0, walls = 0;
        for (int x = cx - CHUNKS; x <= cx + CHUNKS; x++) {
            for (int z = cz - CHUNKS; z <= cz + CHUNKS; z++) {
                if (!(level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) {
                    continue;
                }
                final LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    final LevelChunkSection s = sections[i];
                    if (s.hasOnlyAir() || !walling && !s.getStates().maybeHas(state -> state.getLightEmission() > 0)) {
                        continue;
                    }
                    final int y0 = level.getSectionYFromSectionIndex(i) * 16;
                    for (int by = 0; by < 16; by++) {
                        for (int bz = 0; bz < 16; bz++) {
                            for (int bx = 0; bx < 16; bx++) {
                                final BlockState state = s.getBlockState(bx, by, bz);
                                final int wx = x * 16 + bx, wy = y0 + by, wz = z * 16 + bz;
                                if (walling && blocksLight(level, state, at.set(wx, wy, wz))) {
                                    final int open = state.canOcclude() ? openSides(level, at, wx, wy, wz) : 15;
                                    for (AABB box : open == 0 ? List.<AABB>of() : state.getShape(level, at.set(wx, wy, wz)).toAabbs()) {
                                        if (walls * 7 + 7 > solid.length) {
                                            solid = Arrays.copyOf(solid, solid.length * 2);
                                        }
                                        solid[walls * 7] = (float) a.mapX(wx + box.minX);
                                        solid[walls * 7 + 1] = (float) a.mapY(wz + box.maxZ);
                                        solid[walls * 7 + 2] = (float) a.mapX(wx + box.maxX);
                                        solid[walls * 7 + 3] = (float) a.mapY(wz + box.minZ);
                                        solid[walls * 7 + 4] = (float) a.mapZ(wy + box.minY);
                                        solid[walls * 7 + 5] = (float) a.mapZ(wy + box.maxY);
                                        solid[walls * 7 + 6] = open;
                                        walls++;
                                    }
                                }
                                final int emission = state.getLightEmission();
                                if (emission <= 0) {
                                    continue;
                                }
                                if (n * 7 + 7 > found.length) {
                                    found = Arrays.copyOf(found, found.length * 2);
                                    glow = Arrays.copyOf(glow, glow.length * 2);
                                    boxes = Arrays.copyOf(boxes, boxes.length * 2);
                                }
                                final float[] c = colour(state);
                                SEAT[0] = a.mapX(wx + 0.5);
                                SEAT[1] = a.mapY(wz + 0.5);
                                SEAT[2] = a.mapZ(wy + 0.5);
                                if (seated) {
                                    seats.seat(snap, BlockPos.asLong(wx, wy, wz), SEAT[0], SEAT[1], SEAT[2], SEAT);
                                }
                                found[n * 7] = (float) SEAT[0];
                                found[n * 7 + 1] = (float) SEAT[1];
                                found[n * 7 + 2] = (float) SEAT[2];
                                found[n * 7 + 3] = (float) (emission * UNITS_PER_LEVEL * c[3]);
                                System.arraycopy(c, 0, found, n * 7 + 4, 3);
                                final var shape = state.getShape(level, at.set(wx, wy, wz));
                                final AABB box = shape.isEmpty() ? new AABB(0.25, 0.25, 0.25, 0.75, 0.75, 0.75) : shape.bounds();
                                final double across = Math.max(box.maxX - box.minX, Math.max(box.maxZ - box.minZ, (box.maxY - box.minY) / FreeCamera.STRETCH));
                                glow[n * 7] = (float) a.mapX(wx + (box.minX + box.maxX) / 2);
                                glow[n * 7 + 1] = (float) a.mapY(wz + (box.minZ + box.maxZ) / 2);
                                glow[n * 7 + 2] = (float) a.mapZ(wy + (box.minY + box.maxY) / 2);
                                glow[n * 7 + 3] = (float) (Math.max(0.25, across) * 1.5 * FreeCamera.UNITS_PER_BLOCK);
                                for (int ch = 0; ch < 3; ch++) {
                                    glow[n * 7 + 4 + ch] = c[ch] * emission / 15f;
                                }
                                boxes[n * 6] = (float) a.mapX(wx + box.minX);
                                boxes[n * 6 + 1] = (float) a.mapY(wz + box.maxZ);
                                boxes[n * 6 + 2] = (float) a.mapZ(wy + box.minY);
                                boxes[n * 6 + 3] = (float) a.mapX(wx + box.maxX);
                                boxes[n * 6 + 4] = (float) a.mapY(wz + box.minZ);
                                boxes[n * 6 + 5] = (float) a.mapZ(wy + box.maxY);
                                n++;
                            }
                        }
                    }
                }
            }
        }
        if (seated) {
            seats.turn();
        }
        LightCollector.minecraft = Arrays.copyOf(found, n * 7);
        LightCollector.glows = Arrays.copyOf(glow, n * 7);
        LightCollector.shapes = Arrays.copyOf(boxes, n * 6);
        LightShadows.blocks = stacked(solid, walls);
    }

    private static float[] stacked(float[] s, int n) {
        final Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (a, b) -> {
            for (int k : KEYS) {
                final int c = Float.compare(s[a * 7 + k], s[b * 7 + k]);
                if (c != 0) {
                    return c;
                }
            }
            return 0;
        });
        final float[] out = new float[n * 7];
        int m = 0;
        for (int j = 0; j < n; j++) {
            final int i = order[j] * 7, last = (m - 1) * 7;
            if (m > 0 && s[i] == out[last] && s[i + 1] == out[last + 1] && s[i + 2] == out[last + 2] && s[i + 3] == out[last + 3]
                && s[i + 6] == out[last + 6] && s[i + 4] <= out[last + 5] + 1e-3f) {
                out[last + 5] = Math.max(out[last + 5], s[i + 5]);
            } else {
                System.arraycopy(s, i, out, m++ * 7, 7);
            }
        }
        return Arrays.copyOf(out, m * 7);
    }

    private static int openSides(ClientLevel level, BlockPos.MutableBlockPos at, int wx, int wy, int wz) {
        return (level.getBlockState(at.set(wx, wy, wz + 1)).canOcclude() ? 0 : 1) | (level.getBlockState(at.set(wx + 1, wy, wz)).canOcclude() ? 0 : 2)
            | (level.getBlockState(at.set(wx, wy, wz - 1)).canOcclude() ? 0 : 4) | (level.getBlockState(at.set(wx - 1, wy, wz)).canOcclude() ? 0 : 8);
    }

    private static boolean blocksLight(ClientLevel level, BlockState state, BlockPos at) {
        return state.getLightEmission() == 0 && (state.canOcclude() || !state.isAir() && !(state.getBlock() instanceof HalfTransparentBlock)
            && !(state.getBlock() instanceof IronBarsBlock) && !state.getCollisionShape(level, at).isEmpty());
    }

    static float[] colour(BlockState state) {
        return COLOURS.computeIfAbsent(state.getBlock(), b -> LightTable.block(BuiltInRegistries.BLOCK.getKey(b).getPath()));
    }
}
