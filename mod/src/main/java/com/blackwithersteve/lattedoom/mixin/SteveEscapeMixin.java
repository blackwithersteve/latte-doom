package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.SteveMenuAccess;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public abstract class SteveEscapeMixin {
    @Inject(method = "keyPress(JILnet/minecraft/client/input/KeyEvent;)V", at = @At("HEAD"), cancellable = true)
    private void lattedoom$woofsMenu(long handle, int action, KeyEvent event, CallbackInfo ci) {
        // swallow repeats too, or Minecraft's pause opens over the level
        if (event.isEscape() && (action == 1 ? SteveMenuAccess.escape() : action == 2 && SteveMenuAccess.escapeRepeat())) {
            ci.cancel();
        }
    }
}
