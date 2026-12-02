package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.ReplayView;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AvatarRenderer.class)
public abstract class StandInNameMixin {
    @Inject(method = "shouldShowName(Lnet/minecraft/world/entity/Avatar;D)Z", at = @At("HEAD"), cancellable = true)
    private void lattedoom$noName(Avatar avatar, double distanceToCameraSq, CallbackInfoReturnable<Boolean> cir) {
        if (ReplayView.standIn(avatar)) {
            cir.setReturnValue(false);
        }
    }
}
