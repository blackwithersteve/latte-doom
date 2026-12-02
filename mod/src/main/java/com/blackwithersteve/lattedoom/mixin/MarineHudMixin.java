package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.MarineView;
import com.blackwithersteve.lattedoom.ReplayView;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class MarineHudMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
        at = @At("HEAD"), cancellable = true)
    private void lattedoom$woofsHudOnly(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (MarineView.frame() || ReplayView.frame()) {
            Minecraft.getInstance().gameRenderer.gameRenderState().guiRenderState.isHudHidden = true;
            ci.cancel();
        }
    }
}
