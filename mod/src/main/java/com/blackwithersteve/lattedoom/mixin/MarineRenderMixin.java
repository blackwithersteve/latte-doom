package com.blackwithersteve.lattedoom.mixin;

import com.blackwithersteve.lattedoom.MarineView;
import com.blackwithersteve.lattedoom.ReplayView;
import com.blackwithersteve.lattedoom.SteveHud;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.extract.LevelExtractor;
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

    @WrapWithCondition(method = "extract(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extract(Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/client/Camera;F)V"))
    private boolean lattedoom$hiddenWorldGathered(LevelExtractor self, DeltaTracker delta, Camera camera, float partialTicks) {
        return !MarineView.worldHidden();
    }

    @WrapWithCondition(method = "render(Lnet/minecraft/client/DeltaTracker;Z)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V"))
    private boolean lattedoom$hiddenWorldDrawn(GameRenderer self, DeltaTracker delta) {
        return !MarineView.worldHidden();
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
