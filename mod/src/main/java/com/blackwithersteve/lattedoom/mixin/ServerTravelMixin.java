package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.LevelWorld;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
public abstract class ServerTravelMixin {
    @WrapWithCondition(method = "aiStep()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/LivingEntity;travel(Lnet/minecraft/world/phys/Vec3;)V"))
    private boolean lattedoom$serverTravel(LivingEntity self, Vec3 input) {
        return !LevelWorld.clientPlaced(self);
    }
}
