package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.MarineView;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ScreenEffectRenderer.class)
public abstract class MarineOverlayMixin {
    @Inject(method = "submit(ZZFLnet/minecraft/client/renderer/SubmitNodeCollector;Z)V", at = @At("HEAD"), cancellable = true)
    private void lattedoom$noOverlays(boolean firstPerson, boolean sleeping, float partialTicks, SubmitNodeCollector collector,
                                      boolean hideGui, CallbackInfo ci) {
        if (MarineView.frame()) {
            ci.cancel();
        }
    }
}
