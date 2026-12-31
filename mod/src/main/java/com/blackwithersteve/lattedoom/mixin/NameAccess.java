package com.blackwithersteve.lattedoom.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(EntityRenderer.class)
public interface NameAccess {
    @Invoker("submitNameDisplay")
    void lattedoom$name(EntityRenderState state, PoseStack pose, SubmitNodeCollector to, CameraRenderState camera);
}
