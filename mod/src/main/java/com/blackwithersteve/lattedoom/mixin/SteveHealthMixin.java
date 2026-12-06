package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.SteveBars;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.player.LocalPlayer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LocalPlayer.class)
public abstract class SteveHealthMixin {
    // DOOM's health copied to the body is no hit: no view tilt
    @ModifyExpressionValue(method = "hurtTo(F)V", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
        target = "Lnet/minecraft/client/player/LocalPlayer;flashOnSetHealth:Z"))
    private boolean lattedoom$flash(boolean minecraft) {
        return minecraft && !SteveBars.doom();
    }
}
