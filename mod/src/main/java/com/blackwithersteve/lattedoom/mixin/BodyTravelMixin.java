package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.SteveMove;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
public abstract class BodyTravelMixin {
    @WrapOperation(method = "aiStep()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/LivingEntity;travel(Lnet/minecraft/world/phys/Vec3;)V"))
    private void lattedoom$bodyTravel(LivingEntity self, Vec3 input, Operation<Void> travel) {
        final int how = SteveMove.travels(self);
        if (how == SteveMove.STANDS) {
            return;
        }
        try {
            travel.call(self, input);
        } finally {
            if (how == SteveMove.HELD) {
                SteveMove.traveled();
            }
        }
    }
}
