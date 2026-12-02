package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.scene.SteveClip;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

final class SteveFight {
    private static final double MARGIN = 128;

    private SteveFight() {
    }

    static boolean preAttack(Minecraft mc, LocalPlayer p, int clicks) {
        final WoofEngine eng = LatteDoomClient.engine();
        final FreeCamera.Anchor a = SteveMode.anchor();
        final IntegratedServer server = mc.getSingleplayerServer();
        if (clicks <= 0 || !SteveMode.on() || eng == null || !eng.running() || a == null || server == null || p.isSpectator()
            || p.isUsingItem()) {
            return false;
        }
        final int[] t = target(mc, p, eng, a);
        if (t == null) {
            return false;
        }
        final Vec3 eye = p.getEyePosition();
        final int angle = FreeCamera.angle(p.getYRot()), pitch = FreeCamera.pitch(p.getXRot());
        final int eyeAbove = SteveClip.fixed((eye.y - p.getY()) * FreeCamera.UNITS_PER_BLOCK / FreeCamera.STRETCH);
        final double x = t[WoofNative.TARGET_X] / 65536.0, y = t[WoofNative.TARGET_Y] / 65536.0, z = t[WoofNative.TARGET_Z] / 65536.0;
        final double r = t[WoofNative.TARGET_RADIUS] / 65536.0;
        final double wx = a.worldX(x), wy = a.worldY(z), wz = a.worldZ(y);
        final SteveStrike.Kind kind = SteveStrike.kind(t[WoofNative.TARGET_TYPE]);
        final int range = SteveClip.fixed(Math.hypot(x - a.mapX(eye.x), y - a.mapY(eye.z)) + r + 16);
        final UUID id = p.getUUID();
        server.execute(() -> {
            final ServerPlayer sp = server.getPlayerList().getPlayer(id);
            if (sp == null) {
                return;
            }
            final int damage = SteveStrike.swing(sp, kind, wx, wy, wz).doom();
            mc.execute(() -> {
                if (damage > 0 && SteveMode.on() && eng == LatteDoomClient.engine() && eng.running()) {
                    eng.nativeApi().postHostStrike(damage, range, angle, pitch, eyeAbove);
                }
            });
        });
        p.resetAttackStrengthTicker();
        p.swing(InteractionHand.MAIN_HAND);
        return true;
    }

    static int[] target(Minecraft mc, LocalPlayer p, WoofEngine eng, FreeCamera.Anchor a) {
        final double reach = p.entityInteractionRange();
        final Vec3 eye = p.getEyePosition();
        final int angle = FreeCamera.angle(p.getYRot()), pitch = FreeCamera.pitch(p.getXRot());
        final int eyeAbove = SteveClip.fixed((eye.y - p.getY()) * FreeCamera.UNITS_PER_BLOCK / FreeCamera.STRETCH);
        final int[] t = eng.steveTarget(angle, pitch, eyeAbove, SteveClip.fixed(reach * FreeCamera.UNITS_PER_BLOCK + MARGIN));
        if (t == null) {
            return null;
        }
        final double x = t[WoofNative.TARGET_X] / 65536.0, y = t[WoofNative.TARGET_Y] / 65536.0, z = t[WoofNative.TARGET_Z] / 65536.0;
        final double r = t[WoofNative.TARGET_RADIUS] / 65536.0, h = t[WoofNative.TARGET_HEIGHT] / 65536.0;
        final AABB box = new AABB(a.worldX(x - r), a.worldY(z), a.worldZ(y - r), a.worldX(x + r), a.worldY(z + h), a.worldZ(y + r));
        final double dist = box.contains(eye) ? 0 : box.clip(eye, eye.add(p.getViewVector(1).scale(reach))).map(eye::distanceTo)
            .orElse(Double.NaN);
        final HitResult nearer = mc.hitResult;
        return Double.isNaN(dist) || nearer != null && nearer.getType() != HitResult.Type.MISS && nearer.getLocation().distanceTo(eye) < dist
            ? null : t;
    }
}
