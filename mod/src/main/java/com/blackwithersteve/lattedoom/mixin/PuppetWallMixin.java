package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.scene.BodyPuppet;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
public abstract class PuppetWallMixin {
    @ModifyExpressionValue(method = "baseTick()V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isInWall()Z"))
    private boolean lattedoom$noSuffocation(boolean inWall) {
        return inWall && !BodyPuppet.puppet(((LivingEntity) (Object) this).getUUID());
    }
}
