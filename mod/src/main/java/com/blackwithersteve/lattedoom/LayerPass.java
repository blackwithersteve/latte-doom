package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.scene.LayerPack;
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Optional;

final class LayerPass {
    private static boolean broken;
    private static RenderPipeline pipeline;

    private GpuTexture packed, palette, target;
    private GpuTextureView packedView, paletteView, targetView;
    private int w, h, shownSerial = -1;
    private float[] shownParams;
    private final byte[] shownPalette = new byte[768];
    private ByteBuffer packBuf, palBuf;

    GpuTextureView render(WoofEngine.Frame f, float[] params) {
        if (broken) {
            return null;
        }
        try {
            final GpuDevice device = RenderSystem.getDevice();
            if (pipeline == null) {
                pipeline = compile(device, "layer", BindGroupLayouts.SAMPLER0_SAMPLER1);
            }
            if (target == null || f.width() != w || f.height() != h) {
                close();
                w = f.width();
                h = f.height();
                packed = device.createTexture("latte-doom layer indices", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
                    GpuFormat.RGBA8_UNORM, LayerPack.texels(w), h, 1, 1);
                palette = device.createTexture("latte-doom layer palette", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST,
                    GpuFormat.RGBA8_UNORM, 256, 1, 1, 1);
                target = device.createTexture("latte-doom layer", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT,
                    GpuFormat.RGBA8_UNORM, w, h, 1, 1);
                packedView = device.createTextureView(packed);
                paletteView = device.createTextureView(palette);
                targetView = device.createTextureView(target);
                shownSerial = -1;
                shownParams = null;
                Arrays.fill(shownPalette, (byte) 0);
                shownPalette[0] = 1;
            }
            final boolean newFrame = f.serial() != shownSerial, newPalette = !Arrays.equals(f.palette(), shownPalette);
            if (!newFrame && !newPalette && Arrays.equals(params, shownParams)) {
                return targetView;
            }
            final CommandEncoder encoder = device.createCommandEncoder();
            if (newFrame) {
                packBuf = LayerPack.pack(f.pixels(), w, h, packBuf);
                encoder.writeToTexture(packed, packBuf, 0, 0, 0, 0, LayerPack.texels(w), h);
            }
            if (newPalette) {
                palBuf = LayerPack.palette(f.palette(), palBuf);
                encoder.writeToTexture(palette, palBuf, 0, 0, 0, 0, 256, 1);
                System.arraycopy(f.palette(), 0, shownPalette, 0, 768);
            }
            final GpuBufferSlice uniforms = RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f(), new Vector4f(1, 1, 1, 1),
                new Vector3f(), new Matrix4f().set(params));
            final GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom layer", targetView, Optional.empty())) {
                pass.setPipeline(pipeline);
                pass.setUniform("DynamicTransforms", uniforms);
                pass.bindTexture("Sampler0", packedView, nearest);
                pass.bindTexture("Sampler1", paletteView, nearest);
                pass.draw(3, 1, 0, 0);
            }
            shownSerial = f.serial();
            shownParams = params.clone();
            return targetView;
        } catch (RuntimeException e) {
            broken = true;
            LatteDoomClient.LOG.warn("the DOOM screen's GPU layer failed; the CPU path from now on", e);
            return null;
        }
    }

    static RenderPipeline compile(GpuDevice device, String name, BindGroupLayout samplers) {
        final RenderPipeline p = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("lattedoom", "pipeline/" + name))
            .withVertexShader(Identifier.fromNamespaceAndPath("lattedoom", "core/layer"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("lattedoom", "core/" + name))
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(samplers)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
            .build();
        if (!device.precompilePipeline(p).isValid()) {
            throw new IllegalStateException(name + ".fsh did not compile");
        }
        return p;
    }

    void close() {
        closeAll(packedView, paletteView, targetView, packed, palette, target);
        packed = palette = target = null;
        packedView = paletteView = targetView = null;
    }

    static void closeAll(AutoCloseable... all) {
        for (AutoCloseable c : all) {
            if (c != null) {
                try {
                    c.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
