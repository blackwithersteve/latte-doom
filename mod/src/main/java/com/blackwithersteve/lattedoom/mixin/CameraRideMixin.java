package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.SteveMove;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Camera.class)
public abstract class CameraRideMixin {
    @Shadow
    private Entity entity;

    // alignWithEntity lerps x, y, z in order; ordinal 1 is y
    @Redirect(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;lerp(DDD)D", ordinal = 1))
    private double lattedoom$footOnTheFloor(double pt, double from, double to) {
        return SteveMove.cameraFoot(entity, pt, from, to);
    }
}
