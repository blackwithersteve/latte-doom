package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.scene.BodyPuppet;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.player.LocalPlayer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LocalPlayer.class)
public abstract class PuppetPushMixin {
    @ModifyExpressionValue(method = "aiStep()V", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
        target = "Lnet/minecraft/client/player/LocalPlayer;noPhysics:Z"))
    private boolean lattedoom$noPushOut(boolean noPhysics) {
        return noPhysics || BodyPuppet.puppet(((LocalPlayer) (Object) this).getUUID());
    }
}
