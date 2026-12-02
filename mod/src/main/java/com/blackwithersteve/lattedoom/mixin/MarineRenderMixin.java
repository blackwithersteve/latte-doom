package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.MarineView;
import com.blackwithersteve.lattedoom.ReplayView;
import com.blackwithersteve.lattedoom.SteveHud;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class MarineRenderMixin {
    @Inject(method = "shouldRenderBlockOutline()Z", at = @At("HEAD"), cancellable = true)
    private void lattedoom$noOutline(CallbackInfoReturnable<Boolean> cir) {
        if (MarineView.frame() || ReplayView.frame()) {
            cir.setReturnValue(false);
        }
    }

    @WrapWithCondition(method = "renderLevel(Lnet/minecraft/client/DeltaTracker;)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/GameRenderer;bobHurt(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private boolean lattedoom$noHurtTilt(GameRenderer self, CameraRenderState camera, PoseStack poseStack) {
        return !(MarineView.frame() || ReplayView.frame() || SteveHud.levelInWorld());
    }

    @WrapWithCondition(method = "renderLevel(Lnet/minecraft/client/DeltaTracker;)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private boolean lattedoom$noBob(GameRenderer self, CameraRenderState camera, PoseStack poseStack) {
        return !(MarineView.frame() || ReplayView.frame() || SteveHud.levelInWorld());
    }
}
