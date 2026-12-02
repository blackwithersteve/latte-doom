package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.SteveMove;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class TurnMixin {
    @Inject(method = "turn(DD)V", at = @At("HEAD"), cancellable = true)
    private void lattedoom$deathHolds(double yRot, double xRot, CallbackInfo ci) {
        if (SteveMove.deathHolds((Entity) (Object) this)) {
            ci.cancel();
        }
    }
}
