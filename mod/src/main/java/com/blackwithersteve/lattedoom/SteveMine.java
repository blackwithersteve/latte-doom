package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.UUID;

final class SteveMine {
    private static long spot = Long.MIN_VALUE;
    private static float progress;
    private static int ticks, delay;
    private static volatile Crack crack;

    private record Crack(Vec3 middle, Vec3 u, Vec3 v, int stage) {
    }

    private record Tree(int id, Vec3 at, double distance, Vec3 across) {
    }

    private SteveMine() {
    }

    static void tick(Minecraft mc, WoofEngine eng) {
        delay = Math.max(0, delay - 1);
        final LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gui.screen() != null || !mc.options.keyAttack.isDown() || p.isUsingItem()
            || mc.gameMode == null || mc.gameMode.getPlayerMode() != GameType.SURVIVAL || SteveFight.target(mc, p, eng, Steve.anchor()) != null) {
            stop();
            return;
        }
        final Tree tree = tree(mc, p, eng);
        if (tree != null) {
            chop(mc, p, eng, tree);
            return;
        }
        final DoomSolid.Face f = DoomSolid.face(mc.hitResult);
        final BlockState block = f == null ? null : SteveSpoils.block(f.texture(), f.surface());
        if (block == null) {
            stop();
            return;
        }
        if (f.spot() != spot) {
            stop();
            spot = f.spot();
        }
        if (delay > 0) {
            return;
        }
        final SoundType sound = block.getSoundType();
        final Vec3 at = f.at();
        progress += Math.max(block.getDestroyProgress(p, mc.level, f.hit().getBlockPos()), hand());
        p.swing(InteractionHand.MAIN_HAND);
        if (ticks++ % 4 == 0) {
            mc.level.playLocalSound(at.x, at.y, at.z, sound.getHitSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 8, sound.getPitch() * 0.5f,
                false);
        }
        bits(mc, f, block, 1);
        if (progress < 1) {
            crack = new Crack(f.middle(), f.u(), f.v(), Math.min(9, (int) (progress * 10)));
            return;
        }
        mc.level.playLocalSound(at.x, at.y, at.z, sound.getBreakSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 2, sound.getPitch() * 0.8f,
            false);
        bits(mc, f, block, 16);
        mined(mc, p, f, block);
        stop();
        delay = 5;
    }

    private static Tree tree(Minecraft mc, LocalPlayer p, WoofEngine eng) {
        final FreeCamera.Anchor a = Steve.anchor();
        final Snapshot s = eng.snapshot();
        final LevelData lv = eng.scene() == null ? null : eng.scene().level();
        if (a == null || s == null || lv == null) {
            return null;
        }
        final Vec3 eye = p.getEyePosition(), look = p.getViewVector(1.0f);
        double most = p.blockInteractionRange();
        if (mc.hitResult != null && mc.hitResult.getType() != HitResult.Type.MISS) {
            most = Math.min(most, mc.hitResult.getLocation().distanceTo(eye));
        }
        Tree best = null;
        for (int i = 0; i < s.numMobjs; i++) {
            final int sprite = s.mobjSprite(i);
            if (sprite < 0 || sprite >= lv.spriteNames.length || !(lv.spriteNames[sprite].equals("TRE1") || lv.spriteNames[sprite].equals("TRE2"))) {
                continue;
            }
            final double cx = a.worldX(s.mobjX(i) / 65536.0), cz = a.worldZ(s.mobjY(i) / 65536.0);
            final double r = s.mobjRadius(i) / 65536.0 / FreeCamera.UNITS_PER_BLOCK;
            final double y0 = a.worldY(s.mobjZ(i) / 65536.0), y1 = a.worldY((s.mobjZ(i) + s.mobjHeight(i)) / 65536.0);
            final double dx = eye.x - cx, dz = eye.z - cz, qa = look.x * look.x + look.z * look.z, qb = 2 * (dx * look.x + dz * look.z);
            final double qc = dx * dx + dz * dz - r * r, disc = qb * qb - 4 * qa * qc;
            if (qa < 1e-9 || disc < 0) {
                continue;
            }
            final double t = (-qb - Math.sqrt(disc)) / (2 * qa);
            final Vec3 at = eye.add(look.scale(t));
            if (t < 0 || t > most || at.y < y0 || at.y > y1 || (best != null && t >= best.distance())) {
                continue;
            }
            best = new Tree(s.mobjId(i), at, t, new Vec3(-(at.z - cz), 0, at.x - cx).normalize());
        }
        return best;
    }

    private static void chop(Minecraft mc, LocalPlayer p, WoofEngine eng, Tree t) {
        if (spot != Long.MIN_VALUE + 1 + t.id()) {
            stop();
            spot = Long.MIN_VALUE + 1 + t.id();
        }
        if (delay > 0) {
            return;
        }
        final BlockState block = Blocks.OAK_LOG.defaultBlockState();
        final SoundType sound = block.getSoundType();
        progress += Math.max(block.getDestroyProgress(p, mc.level, BlockPos.containing(t.at())), hand());
        p.swing(InteractionHand.MAIN_HAND);
        if (ticks++ % 4 == 0) {
            mc.level.playLocalSound(t.at().x, t.at().y, t.at().z, sound.getHitSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 8,
                sound.getPitch() * 0.5f, false);
        }
        final Vec3 out = p.getEyePosition().subtract(t.at()).normalize().scale(0.05);
        mc.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, block), t.at().x + out.x, t.at().y, t.at().z + out.z, 0, 0, 0);
        if (progress < 1) {
            crack = new Crack(t.at().add(out), t.across().scale(0.5), new Vec3(0, 0.5, 0), Math.min(9, (int) (progress * 10)));
            return;
        }
        mc.level.playLocalSound(t.at().x, t.at().y, t.at().z, sound.getBreakSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 2,
            sound.getPitch() * 0.8f, false);
        eng.nativeApi().postHostFell(t.id());
        stop();
        delay = 5;
    }

    // a tick's share of a mine by bare hand
    private static float hand() {
        return (float) (1 / (SteveSpoils.level.handMining * 20));
    }

    private static void stop() {
        spot = Long.MIN_VALUE;
        progress = 0;
        ticks = 0;
        crack = null;
    }

    private static void bits(Minecraft mc, DoomSolid.Face f, BlockState block, int n) {
        final RandomSource r = mc.level.getRandom();
        final Vec3 out = f.normal().scale(0.1);
        for (int i = 0; i < n; i++) {
            final Vec3 at = f.middle().add(f.u().scale(r.nextFloat() * 2 - 1)).add(f.v().scale(r.nextFloat() * 2 - 1)).add(out);
            mc.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, block), at.x, at.y, at.z, out.x, out.y, out.z);
        }
    }

    private static void mined(Minecraft mc, LocalPlayer p, DoomSolid.Face f, BlockState block) {
        final IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) {
            return;
        }
        final UUID id = p.getUUID();
        final BlockPos pos = f.hit().getBlockPos();
        final Vec3 drop = f.at().add(f.normal().scale(0.3));
        server.execute(() -> {
            final ServerPlayer sp = server.getPlayerList().getPlayer(id);
            if (sp != null) {
                SteveSpoils.mined(sp, f.texture(), f.surface(), block, pos, drop.x, drop.y, drop.z);
            }
        });
    }

    static void cracks(LevelRenderContext ctx) {
        final Crack c = crack;
        if (c == null) {
            return;
        }
        final Vec3 cam = ctx.levelState().cameraRenderState.pos;
        final PoseStack ps = ctx.poseStack();
        ps.pushPose();
        ps.translate(c.middle().x - cam.x, c.middle().y - cam.y, c.middle().z - cam.z);
        ctx.submitNodeCollector().submitCustomGeometry(ps, ModelBakery.DESTROY_TYPES.get(c.stage()), (pose, vc) -> {
            corner(pose, vc, c, -1, -1, 0, 1);
            corner(pose, vc, c, 1, -1, 1, 1);
            corner(pose, vc, c, 1, 1, 1, 0);
            corner(pose, vc, c, -1, 1, 0, 0);
        });
        ps.popPose();
    }

    private static void corner(PoseStack.Pose pose, VertexConsumer vc, Crack c, int su, int sv, float u, float v) {
        final Vec3 at = c.u().scale(su).add(c.v().scale(sv));
        vc.addVertex(pose, new Vector3f((float) at.x, (float) at.y, (float) at.z)).setColor(255, 255, 255, 255).setUv(u, v)
            .setLight(LightCoordsUtil.FULL_BRIGHT);
    }
}
