package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.scene.BlockBoxes;
import com.blackwithersteve.lattedoom.scene.BlockHold;
import com.blackwithersteve.lattedoom.scene.BlockRule;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

final class MarineBlocks {
    private static final double ACROSS = 4, UPDOWN = 6;
    private static int[] last;
    private static int lastEpoch = Integer.MIN_VALUE;
    private static WoofEngine lastEngine;
    private static boolean clearPending;
    private static final LongOpenHashSet GONE = new LongOpenHashSet();
    private static final BlockHold HOLD = new BlockHold();

    static void clearing() {
        clearPending = true;
    }

    static void cleared(long[] gone) {
        clearPending = false;
        for (long p : gone) {
            GONE.add(p);
        }
    }

    static void tick(Minecraft mc) {
        final WoofEngine eng = LatteDoomClient.engine();
        if (eng == null || !eng.running()) {
            last = null;
            lastEpoch = Integer.MIN_VALUE;
            lastEngine = null;
            clearPending = false;
            GONE.clear();
            HOLD.down();
            return;
        }
        if (clearPending) {
            HOLD.down();
            post(eng, -1, new int[0]);
            return;
        }
        if (mc.level != null) {
            for (LongIterator it = GONE.iterator(); it.hasNext(); ) {
                if (mc.level.getBlockState(BlockPos.of(it.nextLong())).isAir()) {
                    it.remove();
                }
            }
        }
        final FreeCamera.Anchor a = SteveMode.anchor();
        final Snapshot s = eng.snapshot();
        final LocalPlayer p = mc.player;
        if (a == null || s == null || s.gamestate != Snapshot.GS_LEVEL || s.demoPlayback || s.epoch != SteveMode.anchorEpoch()
            || p == null || !p.isAlive() || mc.level == null || !Voidworld.inside(mc)
            || !BlockRule.blocksStand(LatteDoomClient.hardware(), eng.ownView())) {
            HOLD.down();
            post(eng, -1, new int[0]);
            return;
        }
        final AABB region = new AABB(p.getX() - ACROSS, p.getY() - UPDOWN, p.getZ() - ACROSS, p.getX() + ACROSS, p.getY() + UPDOWN,
            p.getZ() + ACROSS);
        final List<AABB> boxes = new ArrayList<>();
        for (VoxelShape shape : mc.level.getBlockCollisions(p, region)) {
            for (AABB b : shape.toAabbs()) {
                if (GONE.isEmpty() || !GONE.contains(BlockPos.containing(b.minX + 1e-7, b.minY + 1e-7, b.minZ + 1e-7).asLong())) {
                    boxes.add(b);
                }
            }
        }
        final double[][] world = new double[boxes.size()][];
        for (int i = 0; i < world.length; i++) {
            final AABB b = boxes.get(i);
            world[i] = new double[] {b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ};
        }
        final boolean[] keep = HOLD.stand(world, p.getX(), p.getY(), p.getZ(), p.getDimensions(Pose.STANDING).width() / 2.0F, !SteveMode.on());
        if (HOLD.held()) {
            final List<AABB> kept = new ArrayList<>();
            for (int i = 0; i < keep.length; i++) {
                if (keep[i]) {
                    kept.add(boxes.get(i));
                }
            }
            boxes.clear();
            boxes.addAll(kept);
        }
        if (boxes.size() > WoofNative.BOX_MAX) {
            final Vec3 centre = new Vec3(p.getX(), p.getY() + 0.9, p.getZ());
            boxes.sort(Comparator.comparingDouble(b -> b.distanceToSqr(centre)));
        }
        final int n = Math.min(boxes.size(), WoofNative.BOX_MAX);
        final int[] out = new int[n * BlockBoxes.INTS];
        for (int i = 0; i < n; i++) {
            final AABB b = boxes.get(i);
            BlockBoxes.map(a, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ, out, i * BlockBoxes.INTS);
        }
        post(eng, s.epoch, out);
    }

    private static void post(WoofEngine eng, int epoch, int[] boxes) {
        if (eng == lastEngine && epoch == lastEpoch && Arrays.equals(boxes, last)) {
            return;
        }
        eng.setBlockBoxes(epoch, boxes);
        last = boxes;
        lastEpoch = epoch;
        lastEngine = eng;
    }

    private MarineBlocks() {
    }
}
