package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.scene.LayerPack;
import com.blackwithersteve.lattedoom.scene.WipeCut;
import com.blackwithersteve.lattedoom.scene.WipeMix;
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Optional;

final class WipePass {
    private static boolean broken;
    private static RenderPipeline pipeline;

    private GpuTexture frame, start, end, palette, tables, blank, target, drops;
    private GpuTextureView frameView, startView, endView, paletteView, tablesView, blankView, targetView, dropsView;
    private int fw, fh, tw, th;
    // by identity: serials restart with each engine
    private WoofEngine.Frame frameFor;
    private WoofEngine.WipeScreens screensFor;
    private WipeMix.Tables tablesFor;
    private ByteBuffer packBuf, palBuf, startBuf, endBuf;

    record Old(GpuTextureView view, int x, int y, int flipHeight) {
    }

    GpuTextureView render(WoofEngine.Frame f, WipeCut cut, WoofEngine.WipeScreens screens, WipeMix.Tables t, int sentinel, int marker,
                          Old old, GpuTextureView nu, int targetW, int targetH, boolean steve) {
        final boolean melt = cut.kind() == WipeCut.MELT && cut.marked() && !steve && old != null;
        if (broken || t == null || !cut.mixes() && !melt || targetW <= 0 || targetH <= 0
            || cut.kind() == WipeCut.CROSSFADE && (screens == null || screens.width() != f.width() || screens.height() != f.height())) {
            return null;
        }
        try {
            final GpuDevice device = RenderSystem.getDevice();
            if (pipeline == null) {
                pipeline = LayerPass.compile(device, "wipe", BindGroupLayout.builder().withSampler("Sampler0").withSampler("Sampler1")
                    .withSampler("Sampler2").withSampler("Sampler3").withSampler("Sampler4").withSampler("Sampler5")
                    .withSampler("Sampler6").build());
            }
            final CommandEncoder encoder = device.createCommandEncoder();
            if (frame == null || f.width() != fw || f.height() != fh) {
                closeFrame();
                fw = f.width();
                fh = f.height();
                frame = texture(device, "latte-doom wipe frame", LayerPack.texels(fw), fh);
                start = texture(device, "latte-doom wipe old screen", LayerPack.texels(fw), fh);
                end = texture(device, "latte-doom wipe new screen", LayerPack.texels(fw), fh);
                frameView = device.createTextureView(frame);
                startView = device.createTextureView(start);
                endView = device.createTextureView(end);
                drops = texture(device, "latte-doom wipe melt drops", fw, 1);
                dropsView = device.createTextureView(drops);
                frameFor = null;
                screensFor = null;
            }
            if (palette == null) {
                palette = texture(device, "latte-doom wipe palette", 256, 1);
                tables = texture(device, "latte-doom wipe tables", 1024, 33);
                blank = texture(device, "latte-doom wipe blank", 1, 1);
                paletteView = device.createTextureView(palette);
                tablesView = device.createTextureView(tables);
                blankView = device.createTextureView(blank);
                encoder.writeToTexture(blank, ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()), 0, 0, 0, 0, 1, 1);
                tablesFor = null;
            }
            if (tablesFor != t) {
                encoder.writeToTexture(tables, WipeMix.tableTexels(t), 0, 0, 0, 0, 1024, 33);
                tablesFor = t;
            }
            if (target == null || targetW != tw || targetH != th) {
                if (target != null) {
                    targetView.close();
                    target.close();
                }
                tw = targetW;
                th = targetH;
                target = device.createTexture("latte-doom wipe", GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT,
                    GpuFormat.RGBA8_UNORM, tw, th, 1, 1);
                targetView = device.createTextureView(target);
            }
            if (f != frameFor) {
                packBuf = LayerPack.pack(f.pixels(), fw, fh, packBuf);
                encoder.writeToTexture(frame, packBuf, 0, 0, 0, 0, LayerPack.texels(fw), fh);
                palBuf = LayerPack.palette(f.palette(), palBuf);
                encoder.writeToTexture(palette, palBuf, 0, 0, 0, 0, 256, 1);
                frameFor = f;
            }
            if (screens != null && screens != screensFor) {
                startBuf = LayerPack.pack(screens.start(), fw, fh, startBuf);
                encoder.writeToTexture(start, startBuf, 0, 0, 0, 0, LayerPack.texels(fw), fh);
                endBuf = LayerPack.pack(screens.end(), fw, fh, endBuf);
                encoder.writeToTexture(end, endBuf, 0, 0, 0, 0, LayerPack.texels(fw), fh);
                screensFor = screens;
            }
            if (melt) {
                encoder.writeToTexture(drops, WipeMix.dropTexels(cut, fw, 0), 0, 0, 0, 0, fw, 1);
            }
            final Matrix4f params = new Matrix4f().set(WipeMix.params(cut, sentinel, marker, fw, fh, tw, th));
            final Matrix4f which = new Matrix4f().set(WipeMix.which(steve, old != null, nu != null, old != null ? old.flipHeight() : 0,
                old != null ? old.x() : 0, old != null ? old.y() : 0));
            final GpuBufferSlice uniforms = RenderSystem.getDynamicUniforms().writeTransform(which, new Vector4f(1, 1, 1, 1), new Vector3f(),
                params);
            final GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom wipe", targetView, Optional.empty())) {
                pass.setPipeline(pipeline);
                pass.setUniform("DynamicTransforms", uniforms);
                pass.bindTexture("Sampler0", frameView, nearest);
                pass.bindTexture("Sampler1", paletteView, nearest);
                pass.bindTexture("Sampler2", melt ? dropsView : screens != null ? startView : frameView, nearest);
                pass.bindTexture("Sampler3", screens != null ? endView : frameView, nearest);
                pass.bindTexture("Sampler4", old != null ? old.view() : blankView, nearest);
                pass.bindTexture("Sampler5", nu != null ? nu : blankView, nearest);
                pass.bindTexture("Sampler6", tablesView, nearest);
                pass.draw(3, 1, 0, 0);
            }
            return targetView;
        } catch (RuntimeException e) {
            broken = true;
            LatteDoomClient.LOG.warn("Woof's wipe over our view failed on the GPU; it shows as before from now on", e);
            return null;
        }
    }

    private static GpuTexture texture(GpuDevice device, String label, int w, int h) {
        return device.createTexture(label, GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA8_UNORM, w, h, 1, 1);
    }

    private void closeFrame() {
        LayerPass.closeAll(frameView, startView, endView, dropsView, frame, start, end, drops);
        frame = start = end = drops = null;
        frameView = startView = endView = dropsView = null;
    }

    void close() {
        closeFrame();
        LayerPass.closeAll(paletteView, tablesView, blankView, targetView, palette, tables, blank, target);
        palette = tables = blank = target = null;
        paletteView = tablesView = blankView = targetView = null;
        tablesFor = null;
        frameFor = null;
        screensFor = null;
    }
}
