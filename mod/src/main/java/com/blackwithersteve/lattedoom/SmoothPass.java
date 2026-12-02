package com.blackwithersteve.lattedoom;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.renderer.BindGroupLayouts;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Optional;

final class SmoothPass {
    private static boolean broken;
    private static RenderPipeline pipeline;

    private GpuTexture target;
    private GpuTextureView targetView;
    private int w, h;

    GpuTextureView render(GpuTextureView src, int srcW, int srcH, int outW, int outH, GpuTextureView frame) {
        if (broken || src == null || outW <= 0 || outH <= 0) {
            return null;
        }
        try {
            final GpuDevice device = RenderSystem.getDevice();
            if (pipeline == null) {
                pipeline = LayerPass.compile(device, "smooth", BindGroupLayouts.SAMPLER0_SAMPLER1);
            }
            if (target == null || outW != w || outH != h) {
                close();
                w = outW;
                h = outH;
                target = device.createTexture("latte-doom smooth", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT,
                    GpuFormat.RGBA8_UNORM, w, h, 1, 1);
                targetView = device.createTextureView(target);
            }
            final float[] params = new float[16];
            params[0] = srcW;
            params[1] = srcH;
            params[2] = outW;
            params[3] = outH;
            params[4] = frame != null ? 1 : 0;
            final GpuBufferSlice uniforms = RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f(), new Vector4f(1, 1, 1, 1),
                new Vector3f(), new Matrix4f().set(params));
            final CommandEncoder encoder = device.createCommandEncoder();
            try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom smooth", targetView, Optional.empty())) {
                pass.setPipeline(pipeline);
                pass.setUniform("DynamicTransforms", uniforms);
                pass.bindTexture("Sampler0", src, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
                pass.bindTexture("Sampler1", frame != null ? frame : src, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
                pass.draw(3, 1, 0, 0);
            }
            return targetView;
        } catch (RuntimeException e) {
            broken = true;
            LatteDoomClient.LOG.warn("Smooth Pixel Scaling's pass failed; the picture is shown nearest from now on", e);
            return null;
        }
    }

    void close() {
        if (targetView != null) {
            targetView.close();
        }
        if (target != null) {
            target.close();
        }
        target = null;
        targetView = null;
    }
}
