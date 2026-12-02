package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.console.ConsoleGlass;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class GlassMixin {
    @Inject(method = "processBlurEffect()V", at = @At("HEAD"), cancellable = true)
    private void lattedoom$glass(CallbackInfo ci) {
        if (ConsoleGlass.takeArmed()) {
            ConsoleGlass.render();
            ci.cancel();
        }
    }
}
