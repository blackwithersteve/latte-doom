package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.DoomSolid;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class PickMixin {
    @Inject(method = "pick", at = @At("TAIL"))
    private void lattedoom$doomFaces(float partialTicks, CallbackInfo ci) {
        DoomSolid.pick((Minecraft) (Object) this);
    }
}
