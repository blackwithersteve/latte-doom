package com.blackwithersteve.lattedoom.console;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class ConsoleGlass {
    private static boolean armed, broken;
    private static RenderPipeline half, noise, blurH, blurV, finish;
    private static final List<Target> halves = new ArrayList<>();
    private static Target a, b;
    private static int forW, forH;

    private record Target(GpuTexture texture, GpuTextureView view) {
        static Target of(GpuDevice device, String label, int w, int h) {
            final GpuTexture t = device.createTexture(label, GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT,
                GpuFormat.RGBA8_UNORM, w, h, 1, 1);
            return new Target(t, device.createTextureView(t));
        }

        void close() {
            view.close();
            texture.close();
        }
    }

    private ConsoleGlass() {
    }

    public static boolean arm(GuiGraphicsExtractor g) {
        final RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        if (main == null || broken) {
            return false;
        }
        try {
            ensure(main.width, main.height);
            g.blurBeforeThisStratum();
            armed = true;
        } catch (RuntimeException e) {
            armed = false;
        }
        return armed;
    }

    public static boolean takeArmed() {
        final boolean was = armed;
        armed = false;
        return was;
    }

    public static GpuTextureView view() {
        return b == null ? null : b.view();
    }

    private static RenderPipeline pipeline(String name, String fragment) {
        return RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("lattedoom", "pipeline/" + name))
            .withVertexShader("core/screenquad")
            .withFragmentShader(Identifier.fromNamespaceAndPath("lattedoom", "core/" + fragment))
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
            .build();
    }

    private static void ensure(int w, int h) {
        if (half == null) {
            half = pipeline("console_glass_half", "glass_half");
            noise = pipeline("console_glass_noise", "glass_noise");
            blurH = pipeline("console_glass_blur_h", "glass_blur_h");
            blurV = pipeline("console_glass_blur_v", "glass_blur_v");
            finish = pipeline("console_glass_finish", "glass_finish");
        }
        if (w == forW && h == forH && a != null) {
            return;
        }
        halves.forEach(Target::close);
        halves.clear();
        if (a != null) {
            a.close();
            b.close();
        }
        final GpuDevice device = RenderSystem.getDevice();
        int cw = w, ch = h;
        while (ch / 2 >= 300) {
            cw = Math.max(1, cw / 2);
            ch = ch / 2;
            halves.add(Target.of(device, "latte-doom console glass half", cw, ch));
        }
        a = Target.of(device, "latte-doom console glass a", cw, ch);
        b = Target.of(device, "latte-doom console glass b", cw, ch);
        forW = w;
        forH = h;
    }

    // call with no render pass open
    public static void render() {
        final RenderTarget main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        if (main == null || a == null) {
            return;
        }
        try {
            final CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
            final GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            final GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            GpuTextureView from = main.getColorTextureView();
            for (Target t : halves) {
                pass(encoder, half, from, linear, t.view());
                from = t.view();
            }
            pass(encoder, noise, from, nearest, a.view());
            for (int i = 0; i < 3; i++) {
                pass(encoder, blurH, a.view(), nearest, b.view());
                pass(encoder, blurV, b.view(), nearest, a.view());
            }
            pass(encoder, finish, a.view(), nearest, b.view());
        } catch (RuntimeException e) {
            broken = true;
            org.slf4j.LoggerFactory.getLogger("latte-doom").warn("the console's glass failed; the tint alone from now on", e);
        }
    }

    public static boolean broken() {
        return broken;
    }

    private static void pass(CommandEncoder encoder, RenderPipeline p, GpuTextureView from, GpuSampler sampler, GpuTextureView into) {
        try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom console glass", into, Optional.empty())) {
            pass.setPipeline(p);
            pass.bindTexture("Sampler0", from, sampler);
            pass.draw(3, 1, 0, 0);
        }
    }
}
