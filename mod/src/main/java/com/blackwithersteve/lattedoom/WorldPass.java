package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.GpuTimes;
import com.blackwithersteve.lattedoom.engine.LevelData;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.scene.Art;
import com.blackwithersteve.lattedoom.scene.DoomLight;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.scene.GlassPlan;
import com.blackwithersteve.lattedoom.scene.Glow;
import com.blackwithersteve.lattedoom.scene.GlowQuads;
import com.blackwithersteve.lattedoom.scene.Glowing;
import com.blackwithersteve.lattedoom.scene.GpuScene;
import com.blackwithersteve.lattedoom.scene.LightCollector;
import com.blackwithersteve.lattedoom.scene.LightShadows;
import com.blackwithersteve.lattedoom.scene.Relight;
import com.blackwithersteve.lattedoom.scene.SceneBuffer;
import com.blackwithersteve.lattedoom.scene.SceneBuilder;
import com.blackwithersteve.lattedoom.scene.SkyModel;
import com.blackwithersteve.lattedoom.scene.Swirl;
import com.blackwithersteve.lattedoom.scene.View;
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.GpuQueryPool;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderPassDescriptor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

final class WorldPass implements AutoCloseable {
    private record Texture(GpuTexture texture, GpuTextureView view) {
        static Texture create(GpuDevice device, String label, int usage, int width, int height) {
            return create(device, label, usage, GpuFormat.RGBA8_UNORM, width, height);
        }

        static Texture create(GpuDevice device, String label, int usage, GpuFormat format, int width, int height) {
            final GpuTexture t = device.createTexture(label, usage, format, width, height, 1, 1);
            return new Texture(t, device.createTextureView(t));
        }

        void close() {
            view.close();
            texture.close();
        }
    }

    private static final class Targets {
        TextureTarget world;
        Texture behind, shown;
        Texture thingDepth;
        Texture sky, ao, glow, halfA, halfB, resolved;

        void ensure(GpuDevice device, String name, int width, int height) {
            if (world != null && world.width == width && world.height == height) {
                return;
            }
            close();
            world = new TextureTarget("latte-doom " + name, width, height, true, GpuFormat.RGBA8_UNORM);
            behind = Texture.create(device, "latte-doom " + name + " behind", COPIED | GpuTexture.USAGE_RENDER_ATTACHMENT, width, height);
            shown = Texture.create(device, "latte-doom " + name + " shown", DRAWN | GpuTexture.USAGE_COPY_SRC, width, height);
            thingDepth = Texture.create(device, "latte-doom " + name + " things' depth",
                GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_RENDER_ATTACHMENT, GpuFormat.D32_FLOAT, width, height);
            sky = Texture.create(device, "latte-doom " + name + " sky", DRAWN, width, height);
            ao = Texture.create(device, "latte-doom " + name + " occlusion", DRAWN, (width + 1) / 2, (height + 1) / 2);
            glow = Texture.create(device, "latte-doom " + name + " glow", DRAWN, width, height);
            halfA = Texture.create(device, "latte-doom " + name + " glow, half", DRAWN, Math.max(1, width / 2), Math.max(1, height / 2));
            halfB = Texture.create(device, "latte-doom " + name + " glow, half again", DRAWN, Math.max(1, width / 2), Math.max(1, height / 2));
            resolved = Texture.create(device, "latte-doom " + name + " before the glow", DRAWN, width, height);
        }

        void close() {
            if (world != null) {
                world.destroyBuffers();
                for (Texture t : new Texture[]{behind, shown, thingDepth, sky, ao, glow, halfA, halfB, resolved}) {
                    t.close();
                }
                world = null;
            }
        }
    }

    private final GlassPlan glassPlan = new GlassPlan();
    static volatile int lighting = GpuScene.SMOOTH;
    // ColorModulator carries the Lighting and the dither's cell to world.fsh
    private static final Vector4f LIGHT = new Vector4f(GpuScene.SMOOTH, 1, 0, 1);
    static volatile int ao, bloom, lights, skyFade, lightReach = 10;
    static volatile boolean shadows;
    static volatile boolean timeGpu;
    private static final float[] AO_STRENGTH = {0, 0.55f, 1f}, BLOOM_STRENGTH = {0, 0.6f, 1.2f};
    private static final float AO_REACH = 48;
    private static final int DRAWN = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT;
    private static final int COPIED = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST;
    static final Matrix4f MAP_TO_WORLD = new Matrix4f().set(FreeCamera.mapToWorld());

    record Counts(int triangles, int calls, int sprites, int things, int width, int height) {
    }

    private final WoofEngine engine;
    private final SceneBuffer scene = new SceneBuffer();
    private final List<GpuScene.Draw> draws = new ArrayList<>();
    private final Map<Long, Texture> art = new HashMap<>();
    private final Map<Integer, Texture> tables = new HashMap<>();
    private final byte[] tablePalette = new byte[768];
    private final Targets live = new Targets();
    private final Targets steve = new Targets();
    private RenderPipeline world, bleed, sky, paint, cover, backdrop, glass, fuzz, fuzzTop, resolve, floor;
    private RenderPipeline glowPipe, skyMask, aoPipe, aoResolve, bloomBright, bloomBlur, bloomAdd, copyPipe, lightGlowPipe;
    private GpuBuffer glowQuads;
    private ByteBuffer glowBytes;
    private String glowFailure;
    private LightCollector lightCollector;
    private LightShadows lightShadows;
    private RenderPipeline shadowPipe;
    private final Texture[] shadowMaps = new Texture[LightShadows.LAYERS];
    private Texture shadowSegments;
    private float[] wallGlow = new float[0], flatGlow = new float[0];
    private GpuBuffer lightBuffer;
    private GpuBuffer glowingBuffer;
    private final ByteBuffer glowingBlock = ByteBuffer.allocateDirect(Glowing.BYTES).order(ByteOrder.nativeOrder());
    private final ByteBuffer lightBlock = ByteBuffer.allocateDirect(16 + 64 * 32).order(ByteOrder.nativeOrder());
    private Boolean zeroToOne;
    private RenderPipeline merge;
    private GpuBuffer mergeVertices;
    private String mergeFailure;
    private String inWorldFailure;
    private RenderPipeline relight;
    private Texture relightMap, relightColour;
    private LevelData relightLevel;
    private ByteBuffer relightSectors;
    private String relightFailure;
    private boolean steveDrawn, handDue, marineDue;
    private boolean plain;
    private Targets relightOf;
    private final Matrix4f relightUnclip = new Matrix4f(), relightClip = new Matrix4f();
    private final float[] relightParams = new float[16];
    private int[] sectorLight = new int[0], sectorBase = new int[0];
    private int handRow, handBase, relightWhite, relightHeight;
    private double relightEyeX, relightEyeY, relightEyeZ;
    private final Vector4f marineFrame = new Vector4f();
    private final Vector3f marineTerms = new Vector3f();
    private GpuBuffer vertexBuffer;
    private ByteBuffer vertices;
    private SceneBuilder builder;
    private WoofEngine.Scene builtFor;
    private Texture table;
    private byte[][] colormaps;
    private String failure;
    private long sceneNanos;
    private final long[] sceneParts = new long[6];
    private final GpuTimes gpuTimes = new GpuTimes();
    private GpuQueryPool gpuStamps;
    private Counts counts;
    private Snapshot liveSnap;
    private WoofEngine.Frame liveFrame;
    private int liveFrac, liveW, liveH;
    private boolean liveAspect, redrawn;
    private boolean incomplete;
    private int fireTic = Integer.MIN_VALUE;
    private final Map<Long, Integer> artVersion = new HashMap<>();

    WorldPass(WoofEngine engine) {
        this.engine = engine;
    }

    String failure() {
        return failure;
    }

    long sceneNanos() {
        return sceneNanos;
    }

    long[] sceneParts() {
        return sceneParts;
    }

    GpuTimes gpuTimes() {
        return gpuTimes;
    }

    Counts counts() {
        return counts;
    }

    GpuTextureView picture() {
        return live.shown == null ? null : live.shown.view();
    }

    boolean redrawn() {
        return redrawn;
    }

    GpuTextureView pictureIndex() {
        return live.world == null ? null : live.world.getColorTextureView();
    }

    private Texture frozen, frozenIndex;

    boolean freeze() {
        if (live.shown == null || live.world == null || failure != null) {
            return false;
        }
        try {
            final GpuTexture src = live.shown.texture();
            final int w = src.getWidth(0), h = src.getHeight(0);
            final GpuDevice device = RenderSystem.getDevice();
            if (frozen == null || frozen.texture().getWidth(0) != w || frozen.texture().getHeight(0) != h) {
                if (frozen != null) {
                    frozen.close();
                    frozenIndex.close();
                }
                frozen = Texture.create(device, "latte-doom frozen", COPIED, w, h);
                frozenIndex = Texture.create(device, "latte-doom frozen indices", COPIED, w, h);
            }
            final CommandEncoder encoder = device.createCommandEncoder();
            encoder.copyTextureToTexture(src, frozen.texture(), 0, 0, 0, 0, 0, w, h);
            encoder.copyTextureToTexture(live.world.getColorTexture(), frozenIndex.texture(), 0, 0, 0, 0, 0, w, h);
            return true;
        } catch (RuntimeException e) {
            Latte.LOG.error("keeping the picture for the melt failed; the old view melts without it", e);
            return false;
        }
    }

    GpuTextureView frozen() {
        return frozen == null ? null : frozen.view();
    }

    GpuTextureView frozenIndex() {
        return frozenIndex == null ? null : frozenIndex.view();
    }

    private int[] hand;

    boolean render(WoofEngine.Pin pin, int[] size, boolean aspectCorrected) {
        hand = pin.hand();
        return render(live, pin.snap(), pin.frac(), engine.frame(), size[0], size[1], aspectCorrected, null);
    }

    String inWorldFailure() {
        return inWorldFailure;
    }

    String mergeFailure() {
        return mergeFailure;
    }

    boolean merge(GpuTextureView colour, GpuTextureView depth, int x, int y, int w, int h, int targetHeight, float m22, float m32,
                  boolean zeroToOne, GpuTextureView smoothed, Matrix4f clip) {
        if (failure != null || mergeFailure != null || live.world == null || live.shown == null) {
            return false;
        }
        final float[] params = new float[16];
        params[0] = x;
        params[1] = y;
        params[2] = w;
        params[3] = h;
        params[4] = targetHeight;
        params[5] = m22;
        params[6] = (float) (m32 * FreeCamera.UNITS_PER_BLOCK / GpuScene.NEAR);
        params[7] = zeroToOne ? 1 : 0;
        try {
            layIn(live, colour, depth, params, smoothed);
            marineDue = clip != null && relightOf == live;
            if (marineDue) {
                relightClip.set(clip);
                relightUnclip.set(clip).invert();
                relightHeight = targetHeight;
                marineFrame.set(x, y, w, h);
                marineTerms.set(m22, params[6], 0);
            }
            return true;
        } catch (RuntimeException | LinkageError e) {
            mergeFailure = e.toString();
            Latte.LOG.error("the marine's view of the world failed; the DOOM screen goes back to its own picture", e);
            return false;
        }
    }

    private void layIn(Targets from, GpuTextureView colour, GpuTextureView depth, float[] params, GpuTextureView picture) {
        final GpuDevice device = RenderSystem.getDevice();
        final CommandEncoder encoder = device.createCommandEncoder();
        if (merge == null) {
            merge = pipeline("merge", "resolve", "merge", BindGroupLayouts.SAMPLER0_SAMPLER1, true,
                new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true), ColorTargetState.WRITE_COLOR);
        }
        fullScreen(device, encoder);
        final GpuBufferSlice uniforms = uniforms(new Matrix4f(), params);
        final GpuSampler clamp = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom into Minecraft's picture", colour, Optional.empty(), depth,
            OptionalDouble.empty())) {
            pass.setPipeline(merge);
            pass.setUniform("DynamicTransforms", uniforms);
            pass.bindTexture("Sampler0", picture != null ? picture : from.shown.view(), clamp);
            pass.bindTexture("Sampler1", from.world.getDepthTextureView(), clamp);
            pass.setVertexBuffer(0, mergeVertices.slice());
            pass.draw(3, 1, 0, 0);
        }
    }

    private void fullScreen(GpuDevice device, CommandEncoder encoder) {
        if (mergeVertices != null) {
            return;
        }
        final ByteBuffer triangle = ByteBuffer.allocateDirect(3 * GpuScene.VERTEX_BYTES).order(ByteOrder.nativeOrder());
        for (float[] corner : new float[][]{{-1, -1}, {3, -1}, {-1, 3}}) {
            triangle.putFloat(corner[0]).putFloat(corner[1]).putFloat(0).putFloat(0).putFloat(0).putInt(0);
        }
        triangle.flip();
        mergeVertices = device.createBuffer(() -> "latte-doom over the whole picture", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
            (long) triangle.remaining());
        encoder.writeToBuffer(mergeVertices.slice(0, triangle.remaining()), triangle);
    }

    boolean renderInWorld(LevelTerrainRenderContext ctx, FreeCamera.Anchor anchor, Snapshot snap, WoofEngine.Pin at, boolean plain) {
        final Minecraft mc = Minecraft.getInstance();
        final CameraRenderState cam = ctx.levelState().cameraRenderState;
        final RenderTarget main = ctx.gameRenderer().mainRenderTarget();
        final int levelH = snap.videoHeight > 0 && snap.videoHeight < main.height ? snap.videoHeight : main.height;
        final int levelW = levelH == main.height ? main.width : Math.max(1, (int) Math.round(main.width * (double) levelH / main.height));
        final double vfov = Math.toDegrees(2 * Math.atan(1 / Math.max(1e-3, Math.abs(cam.projectionMatrix.m11()))));
        final View view = FreeCamera.view(anchor, cam.pos.x, cam.pos.y, cam.pos.z, cam.yRot, cam.xRot, vfov, levelW, levelH,
            snap.projection / 65536.0);
        final Matrix4f clip = new Matrix4f(cam.projectionMatrix).mul(cam.viewRotationMatrix).mul(MAP_TO_WORLD);
        final boolean drawn = renderInWorld(view, clip, main.getColorTextureView(), main.getDepthTextureView(), main.width, main.height,
            levelW, levelH, LevelWorld.is(mc.level), at, plain);
        engine.levelShown(mc.getFrameTimeNs(), drawn ? snap.videoHeight : 0);
        return drawn;
    }

    private boolean renderInWorld(View view, Matrix4f clip, GpuTextureView colour, GpuTextureView depth, int width, int height, int levelW,
                                  int levelH, boolean withSky, WoofEngine.Pin at, boolean plain) {
        if (failure != null || inWorldFailure != null) {
            return false;
        }
        final WoofEngine.Pin pin = at != null ? at : engine.pin();
        if (pin == null) {
            return false;
        }
        final Snapshot snap = pin.snap();
        final WoofEngine.Scene level = engine.scene();
        final WoofEngine.Frame frame = engine.frame();
        if (snap == null || level == null || frame == null || snap.gamestate != Snapshot.GS_LEVEL
            || level.level().epoch != snap.epoch || snap.projection <= 0) {
            return false;
        }
        try {
            final long t0 = System.nanoTime();
            this.plain = plain;
            try {
                draw(steve, snap, pin.frac(), level, frame, levelW, levelH, false, view, new Matrix4f().scaling(1, -1, 1).mul(clip), withSky);
            } finally {
                this.plain = false;
            }
            relightClip.set(clip);
            relightUnclip.set(clip).invert();
            relightHeight = height;
            steveDrawn = true;
            handDue = false;
            final float[] params = new float[16];
            params[2] = width;
            params[3] = height;
            params[4] = height;
            params[8] = 1;
            params[9] = withSky ? 0 : 1;
            layIn(steve, colour, depth, params, null);
            final long took = System.nanoTime() - t0;
            sceneNanos += took;
            return true;
        } catch (RuntimeException | LinkageError e) {
            inWorldFailure = e.toString();
            Latte.LOG.error("drawing inside Minecraft's picture failed; the Steve test goes back to a picture over it", e);
            return false;
        }
    }

    boolean renderFree(int width, int height, View camera) {
        return render(steve, engine.snapshot(), engine.frac(), engine.frame(), width, height, false, camera);
    }

    GpuTextureView stevePicture() {
        return steve.shown == null ? null : steve.shown.view();
    }

    private boolean render(Targets into, Snapshot snap, int frac, WoofEngine.Frame frame, int width, int height,
                           boolean aspectCorrected, View camera) {
        if (failure != null) {
            return false;
        }
        final WoofEngine.Scene level = engine.scene();
        if (snap == null || level == null || frame == null || snap.gamestate != Snapshot.GS_LEVEL
            || level.level().epoch != snap.epoch || snap.viewWidth <= 0 || snap.projection <= 0) {
            return false;
        }
        final boolean keyed = into == live && camera == null;
        if (keyed && !snap.uncapped && snap == liveSnap && frame == liveFrame && frac == liveFrac && width == liveW && height == liveH
            && aspectCorrected == liveAspect) {
            redrawn = false;
            return true;
        }
        if (into == live) {
            liveSnap = null;
        }
        try {
            final long t0 = System.nanoTime();
            draw(into, snap, frac, level, frame, width, height, aspectCorrected, camera, null, true);
            if (camera == null || into == steve) {
                final long took = System.nanoTime() - t0;
                sceneNanos += took;
            }
            if (keyed) {
                redrawn = true;
                if (!incomplete) {
                    liveSnap = snap;
                    liveFrame = frame;
                    liveFrac = frac;
                    liveW = width;
                    liveH = height;
                    liveAspect = aspectCorrected;
                }
            }
            return true;
        } catch (RuntimeException | LinkageError e) {
            failure = e.toString();
            Latte.LOG.error("the world pass failed; Woof's own view takes over", e);
            return false;
        }
    }

    private void draw(Targets into, Snapshot snap, int frac, WoofEngine.Scene level, WoofEngine.Frame frame, int width,
                      int height, boolean aspectCorrected, View camera, Matrix4f worldClip, boolean withSky) {
        final long t0 = System.nanoTime();
        if (builtFor != level) {
            builder = new SceneBuilder(level.level(), level.mesh(), engine.spriteTable(), engine.art());
            builder.brightmaps = engine.brightmaps();
            builtFor = level;
            lightCollector = new LightCollector(level.level(), engine.spriteTable(), engine.art());
            wallGlow = new float[level.level().textureNames.length];
            for (int i = 0; i < wallGlow.length; i++) {
                wallGlow[i] = Glow.wall(level.level().textureNames[i]);
            }
            flatGlow = new float[level.level().flatNames.length];
            for (int i = 0; i < flatGlow.length; i++) {
                flatGlow[i] = Glow.flat(level.level().flatNames[i]);
            }
        }
        final int player = snap.displayPlayer;
        View view = camera;
        if (view == null) {
            final int[] v = snap.viewAt(player, frac, hand);
            view = View.pitched(v[0], v[1], v[2], v[3], v[4], snap.viewWidth, snap.viewHeight, snap.projection, aspectCorrected);
        }
        final Art store = engine.art();
        store.newFrame();
        incomplete = false;
        if (snap.gametic != fireTic) {
            if (SkyModel.refreshFire(snap, store)) {
                fireTic = snap.gametic;
            } else {
                incomplete = true;
            }
        }
        builder.elsewhere = Coop.minecraftBodies(snap);
        builder.build(snap, frac, view, scene);
        final long t1 = System.nanoTime();

        final GpuDevice device = RenderSystem.getDevice();
        final CommandEncoder encoder = device.createCommandEncoder();
        final GpuTimes.Stamps stamps = timeGpu && (camera == null || into == steve) ? stamps(device, encoder) : null;
        if (stamps != null) {
            gpuTimes.begin(stamps);
        }
        into.ensure(device, camera == null ? "world" : "steve", width, height);
        pipelines();
        fullScreen(device, encoder);
        final byte[] base = plain ? engine.basePalette() : null;
        final byte[] palette = base != null ? base : frame.palette();
        colourTable(device, encoder, palette);

        vertices = GpuScene.fill(scene, vertices, draws, camera == null ? frame.fuzz() : null, 0, 0, snap.videoWidth,
            snap.videoHeight, width, height, GpuScene.fuzzBlock(snap));
        if (vertexBuffer == null || vertexBuffer.size() < vertices.remaining()) {
            if (vertexBuffer != null) {
                vertexBuffer.close();
            }
            vertexBuffer = device.createBuffer(() -> "latte-doom vertices", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                (long) vertices.capacity());
        }
        encoder.writeToBuffer(vertexBuffer.slice(0, vertices.remaining()), vertices);
        final long t2 = System.nanoTime();

        // uploads and uniform writes must happen before a pass opens
        final Matrix4f clipMatrix = worldClip != null ? new Matrix4f(worldClip) : new Matrix4f().set(view.free
            ? GpuScene.clipMatrix(view, view.width, view.height, 0, 0, true)
            : GpuScene.clipMatrix(view, snap.videoWidth, snap.videoHeight, snap.viewWindowX, snap.viewWindowY, true));
        final Matrix4f backdropClip = worldClip != null ? new Matrix4f(clipMatrix).scale(1f / 64) : clipMatrix;
        final int viewColormap = builder.eyeColormap();
        final int fixed = plain ? 0 : snap.playerFixedColormap(player);
        final int fixedRow = fixed > 0 ? fixed : -1;
        final int skyRow = GpuScene.tableRow(0, snap.skyKeepsColormap || fixedRow < 0 ? 0 : fixedRow, viewColormap, colormaps.length);
        final float[] params = GpuScene.worldParams(view, (plain ? 0 : snap.playerExtraLight(player)) + snap.extraBrightness, fixedRow, colormaps,
            viewColormap, GpuScene.fuzzPos(snap.gametic), GpuScene.fuzzCell(snap, height), GpuScene.fuzzStyle(snap), Swirl.phase(snap));
        LIGHT.set(Math.max(0, Math.min(2, lighting)), GpuScene.doomPixel(height), 0, 1);
        if (into == steve || into == live) {
            relightFrame(into, level.level(), view, params, fixedRow, viewColormap, palette);
        }
        if (worldClip == null && !view.free && view.pitch == 0) {
            GpuScene.padParams(params, view.focal, snap.viewWindowY + view.centerY, (double) snap.videoHeight / height, view, false);
        }
        final GpuBufferSlice worldUniforms = uniforms(clipMatrix, params);
        final int lit = Math.max(0, lights);
        final float reach = Math.max(1, lightReach) / 10f;
        if (lit > 0) {
            lightCollector.collect(snap, frac, view, builder, palette);
        }
        final int lightCount = lit > 0 ? lightCollector.count : 0;
        final boolean shadowed = shadows && lightCount > 0;
        lightBlock.clear();
        lightBlock.putFloat(lightCount).putFloat(lit / 10f).putFloat(reach).putFloat(shadowed ? 1 : 0);
        for (float[] part : new float[][]{lightCollector.place, lightCollector.colour}) {
            for (int k = 0; k < LightCollector.MOST * 4; k++) {
                lightBlock.putFloat(k < lightCount * 4 ? part[k] : 0);
            }
        }
        lightBlock.flip();
        if (lightBuffer == null) {
            lightBuffer = device.createBuffer(() -> "latte-doom lights", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, lightBlock.capacity());
        }
        encoder.writeToBuffer(lightBuffer.slice(), lightBlock);
        shadowMap(device, encoder, level, snap, frac, shadowed ? reach : 0);
        final long t3 = System.nanoTime();
        final GpuBufferSlice[] drawUniforms = new GpuBufferSlice[draws.size()];
        final Texture[] drawArt = new Texture[draws.size()], drawTable = new Texture[draws.size()];
        final boolean floorPass = worldClip != null && !withSky;
        final GpuBufferSlice[] floorUniforms = floorPass ? new GpuBufferSlice[draws.size()] : null;
        for (int i = 0; i < draws.size(); i++) {
            final GpuScene.Draw d = draws.get(i);
            if (d.kind() == SceneBuffer.SKY) {
                final SkyModel.Layer layer = withSky ? SkyModel.resolve(snap, d.id(), 0, frac) : null;
                final Art.Texture t = layer == null ? null : store.wall(layer.texture());
                if (t != null) {
                    drawArt[i] = art(device, encoder, store, SceneBuffer.WALL, layer.texture());
                    drawUniforms[i] = uniforms(i == 0 ? backdropClip : clipMatrix, GpuScene.skyParams(view, layer, t.width(), skyRow, snap,
                        skyFade > 0));
                }
            } else {
                drawArt[i] = art(device, encoder, store, d.kind(), d.id());
                drawUniforms[i] = d.kind() == GpuScene.WEAPON ? uniforms(new Matrix4f(), params)
                    : d.through() == SceneBuffer.BLEED ? uniforms(clipMatrix, params, d.planeZ()) : worldUniforms;
                if (d.through() > 0) {
                    drawTable[i] = tranmap(device, encoder, store, d.through());
                    if (drawTable[i] == null) {
                        drawArt[i] = null;
                    }
                }
                if (floorPass && d.through() != 0 && d.through() != SceneBuffer.BLEED && d.kind() != GpuScene.WEAPON) {
                    final float[] cover = params.clone();
                    cover[9] = GpuScene.FLOOR_DEPTH;
                    cover[10] = d.through() == SceneBuffer.FUZZ ? 1 : 0;
                    floorUniforms[i] = uniforms(clipMatrix, cover);
                }
            }
        }

        final GpuSampler repeat = RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST);
        final GpuSampler clamp = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        final GpuTextureView colour = into.world.getColorTextureView(), depth = into.world.getDepthTextureView();
        glassPlan.plan(vertices, draws, clipMatrix.get(new float[16]), width, height,
            (int) Math.ceil(GpuScene.fuzzCell(snap, height)));
        final int[] glassCopy = glassPlan.copy, glassGroup = glassPlan.group;
        final int aoOn = Math.max(0, Math.min(2, ao)), bloomOn = Math.max(0, Math.min(2, bloom));
        final int first = GpuScene.resolveFirst(vertices);
        final long t4 = System.nanoTime();
        int next = 0, calls = 0;
        boolean cleared = false, occluded = aoOn == 0;
        boolean thingsApart = false;
        while (next < draws.size()) {
            if (draws.get(next).through() == SceneBuffer.COVER && !thingsApart) {
                encoder.copyTextureToTexture(into.world.getDepthTexture(), into.thingDepth.texture(), 0, 0, 0, 0, 0, width, height);
                thingsApart = true;
            }
            final boolean glassNow = GlassPlan.translucent(draws.get(next));
            if (glassNow && !occluded && cleared) {
                stamp(stamps, GpuTimes.OCCLUSION);
                calls += occlude(encoder, into, colour, depth, clipMatrix, drawUniforms, drawArt, clamp, aoOn, first, width, height);
                stamp(stamps, GpuTimes.OCCLUDED);
                occluded = true;
            }
            final int start = next;
            if (glassNow && glassCopy[start * 4 + 2] > 0) {
                final int at = start * 4;
                copyRect(encoder, colour, into.behind, glassCopy[at], glassCopy[at + 1], glassCopy[at + 2], glassCopy[at + 3]);
            }
            final boolean thing = glassNow && thingsApart && draws.get(next).kind() == SceneBuffer.SPRITE;
            try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom world", colour,
                cleared ? Optional.empty() : Optional.of(new Vector4f(0, 0, 0, 0)), thing ? into.thingDepth.view() : depth,
                cleared ? OptionalDouble.empty() : OptionalDouble.of(0.0))) {
                cleared = true;
                pass.setUniform("Lights", lightBuffer.slice());
                do {
                    final GpuScene.Draw d = draws.get(next);
                    if (drawArt[next] != null) {
                        final RenderPipeline drawn = next == 0 ? backdrop : d.kind() == SceneBuffer.SKY ? (d.through() == SceneBuffer.PAINT
                            ? paint : d.through() == SceneBuffer.COVER ? cover : sky) : d.through() == SceneBuffer.BLEED ? bleed
                            : d.through() == SceneBuffer.FUZZ ? (d.kind() == GpuScene.WEAPON ? fuzzTop : fuzz) : glassNow ? glass : world;
                        pass.setPipeline(drawn);
                        pass.setUniform("DynamicTransforms", drawUniforms[next]);
                        pass.bindTexture("Sampler0", drawArt[next].view(), repeat);
                        pass.bindTexture("Sampler1", table.view(), clamp);
                        if (glassNow) {
                            pass.bindTexture("Sampler2", into.behind.view(), clamp);
                        } else if (drawn == world || drawn == bleed) {
                            bindShadows(pass, clamp);
                        }
                        if (drawTable[next] != null) {
                            pass.bindTexture("Sampler3", drawTable[next].view(), clamp);
                        }
                        pass.setVertexBuffer(0, vertexBuffer.slice());
                        pass.draw(d.count(), 1, d.first(), 0);
                        calls++;
                    }
                    next++;
                } while (next < draws.size() && (glassNow ? glassGroup[next] == start
                    : !GlassPlan.translucent(draws.get(next)) && (thingsApart || draws.get(next).through() != SceneBuffer.COVER)));
            }
        }
        if (!occluded && cleared) {
            stamp(stamps, GpuTimes.OCCLUSION);
            calls += occlude(encoder, into, colour, depth, clipMatrix, drawUniforms, drawArt, clamp, aoOn, first, width, height);
            stamp(stamps, GpuTimes.OCCLUDED);
        }
        if (floorPass) {
            try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom the pieces' cover", colour, Optional.empty(), depth,
                OptionalDouble.empty())) {
                pass.setPipeline(floor);
                for (int i = 0; i < draws.size(); i++) {
                    if (floorUniforms[i] != null && drawArt[i] != null) {
                        final GpuScene.Draw d = draws.get(i);
                        pass.setUniform("DynamicTransforms", floorUniforms[i]);
                        pass.bindTexture("Sampler0", drawArt[i].view(), repeat);
                        pass.setVertexBuffer(0, vertexBuffer.slice());
                        pass.draw(d.count(), 1, d.first(), 0);
                        calls++;
                    }
                }
            }
        }
        stamp(stamps, GpuTimes.DRAWN);
        if (bloomOn > 0) {
            calls += glow(encoder, into, depth, clipMatrix, params, drawArt, repeat, clamp);
        }
        final GpuTextureView picture = bloomOn > 0 ? into.resolved.view() : into.shown.view();
        try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom resolve", picture, Optional.empty())) {
            pass.setPipeline(resolve);
            pass.bindTexture("Sampler0", colour, clamp);
            pass.setVertexBuffer(0, vertexBuffer.slice());
            pass.draw(GpuScene.RESOLVE_VERTICES, 1, first, 0);
            calls++;
        }
        if (bloomOn > 0) {
            final GpuBufferSlice[] blurs = new GpuBufferSlice[2];
            for (int k = 0; k < 2; k++) {
                blurs[k] = RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f(), new Vector4f(0, k % 2 == 0 ? 1 : 0, k % 2 == 0 ? 0 : 1, 0),
                    new Vector3f(), new Matrix4f());
            }
            final GpuBufferSlice add = RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f(), new Vector4f(BLOOM_STRENGTH[bloomOn], 0, 0, 0),
                new Vector3f(), new Matrix4f());
            try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom glow, half", into.halfA.view(), Optional.empty())) {
                pass.setPipeline(bloomBright);
                pass.bindTexture("Sampler0", into.glow.view(), clamp);
                pass.setVertexBuffer(0, vertexBuffer.slice());
                pass.draw(GpuScene.RESOLVE_VERTICES, 1, first, 0);
            }
            for (int k = 0; k < 4; k++) {
                final boolean across = k % 2 == 0;
                try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom glow, blurred", (across ? into.halfB : into.halfA).view(),
                    Optional.empty())) {
                    pass.setPipeline(bloomBlur);
                    pass.setUniform("DynamicTransforms", blurs[k % 2]);
                    pass.bindTexture("Sampler0", (across ? into.halfA : into.halfB).view(), clamp);
                    pass.setVertexBuffer(0, vertexBuffer.slice());
                    pass.draw(GpuScene.RESOLVE_VERTICES, 1, first, 0);
                }
            }
            try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom glow, over the picture", into.shown.view(), Optional.empty())) {
                pass.setPipeline(bloomAdd);
                pass.setUniform("DynamicTransforms", add);
                pass.bindTexture("Sampler0", picture, clamp);
                pass.bindTexture("Sampler1", into.halfA.view(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                pass.setVertexBuffer(0, vertexBuffer.slice());
                pass.draw(GpuScene.RESOLVE_VERTICES, 1, first, 0);
            }
            calls += 6;
        }
        stamp(stamps, GpuTimes.END);
        counts = new Counts(scene.triangles(), calls, builder.spritesDrawn(), snap.numMobjs, width, height);
        if (camera == null || into == steve) {
            final long t5 = System.nanoTime();
            sceneParts[0]++;
            sceneParts[1] += t1 - t0;
            sceneParts[2] += t2 - t1;
            sceneParts[3] += t3 - t2;
            sceneParts[4] += t4 - t3;
            sceneParts[5] += t5 - t4;
        }
    }

    private GpuTimes.Stamps stamps(GpuDevice device, CommandEncoder encoder) {
        if (gpuStamps == null) {
            gpuStamps = device.createTimestampQueryPool(GpuTimes.FRAMES * GpuTimes.STAMPS);
        }
        final GpuQueryPool pool = gpuStamps;
        return new GpuTimes.Stamps() {
            @Override
            public void write(int index) {
                encoder.writeTimestamp(pool, index);
            }

            @Override
            public long read(int index) {
                return pool.getValue(index).orElse(-1);
            }
        };
    }

    private void stamp(GpuTimes.Stamps stamps, int stamp) {
        if (stamps != null) {
            gpuTimes.mark(stamps, stamp);
        }
    }

    // before the glass: see-through draws read the occluded picture by index
    private int occlude(CommandEncoder encoder, Targets into, GpuTextureView colour, GpuTextureView depth, Matrix4f clipMatrix,
                        GpuBufferSlice[] drawUniforms, Texture[] drawArt, GpuSampler clamp, int aoOn, int first, int width, int height) {
        if (zeroToOne == null) {
            zeroToOne = depthZeroToOne();
        }
        final GpuBufferSlice told = RenderSystem.getDynamicUniforms().writeTransform(clipMatrix,
            new Vector4f(AO_STRENGTH[aoOn], AO_REACH, zeroToOne ? 1 : 0, 0), new Vector3f(), new Matrix4f(clipMatrix).invert());
        int calls = 0;
        // draw 0 is the backdrop: it leaves the depth at 0
        try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom sky mask", into.sky.view(), Optional.of(new Vector4f(0, 0, 0, 0)),
            depth, OptionalDouble.empty())) {
            pass.setPipeline(skyMask);
            for (int i = 1; i < draws.size(); i++) {
                final GpuScene.Draw d = draws.get(i);
                if (d.kind() == SceneBuffer.SKY && drawArt[i] != null) {
                    pass.setUniform("DynamicTransforms", drawUniforms[i]);
                    pass.setVertexBuffer(0, vertexBuffer.slice());
                    pass.draw(d.count(), 1, d.first(), 0);
                    calls++;
                }
            }
        }
        try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom occlusion", into.ao.view(), Optional.empty())) {
            pass.setPipeline(aoPipe);
            pass.setUniform("DynamicTransforms", told);
            pass.bindTexture("Sampler0", into.sky.view(), clamp);
            pass.bindTexture("Sampler1", depth, clamp);
            pass.setVertexBuffer(0, vertexBuffer.slice());
            pass.draw(GpuScene.RESOLVE_VERTICES, 1, first, 0);
        }
        encoder.copyTextureToTexture(into.world.getColorTexture(), into.behind.texture(), 0, 0, 0, 0, 0, width, height);
        try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom occlusion on the picture", colour, Optional.empty())) {
            pass.setPipeline(aoResolve);
            pass.setUniform("DynamicTransforms", told);
            pass.bindTexture("Sampler0", into.behind.view(), clamp);
            pass.bindTexture("Sampler1", into.ao.view(), clamp);
            pass.bindTexture("Sampler2", depth, clamp);
            pass.bindTexture("Sampler3", into.sky.view(), clamp);
            pass.setVertexBuffer(0, vertexBuffer.slice());
            pass.draw(GpuScene.RESOLVE_VERTICES, 1, first, 0);
        }
        return calls + 2;
    }

    private int glow(CommandEncoder encoder, Targets into, GpuTextureView depth, Matrix4f clip, float[] params, Texture[] drawArt,
                     GpuSampler repeat, GpuSampler clamp) {
        final GpuBufferSlice[] told = new GpuBufferSlice[draws.size()];
        for (int i = 0; i < draws.size(); i++) {
            final GpuScene.Draw d = draws.get(i);
            if (drawArt[i] == null || d.kind() == SceneBuffer.SKY || d.kind() == GpuScene.WEAPON || d.through() == SceneBuffer.FUZZ
                || d.through() == SceneBuffer.BLEED || d.count() == 0) {
                continue;
            }
            final float g = d.kind() == SceneBuffer.WALL && d.id() >= 0 && d.id() < wallGlow.length ? wallGlow[d.id()]
                : d.kind() == SceneBuffer.FLAT && d.id() >= 0 && d.id() < flatGlow.length ? flatGlow[d.id()] : 0;
            final boolean bright = vertices.get(d.first() * GpuScene.VERTEX_BYTES + 23) != 0;
            if (g > 0 || bright || d.kind() == SceneBuffer.SPRITE) {
                told[i] = RenderSystem.getDynamicUniforms().writeTransform(clip, new Vector4f(LIGHT.x, LIGHT.y, g, 1), new Vector3f(),
                    new Matrix4f().set(params));
            }
        }
        int calls = 0;
        try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom glow", into.glow.view(), Optional.of(new Vector4f(0, 0, 0, 0)), depth,
            OptionalDouble.empty())) {
            pass.setPipeline(glowPipe);
            for (int i = 0; i < draws.size(); i++) {
                if (told[i] != null) {
                    final GpuScene.Draw d = draws.get(i);
                    pass.setUniform("DynamicTransforms", told[i]);
                    pass.bindTexture("Sampler0", drawArt[i].view(), repeat);
                    pass.bindTexture("Sampler1", table.view(), clamp);
                    pass.setVertexBuffer(0, vertexBuffer.slice());
                    pass.draw(d.count(), 1, d.first(), 0);
                    calls++;
                }
            }
        }
        return calls;
    }

    private static boolean depthZeroToOne() {
        try {
            return org.lwjgl.opengl.GL.getCapabilities().GL_ARB_clip_control;
        } catch (RuntimeException | LinkageError e) {
            return true;
        }
    }

    private static GpuBufferSlice uniforms(Matrix4f clip, float[] params) {
        return uniforms(clip, params, 0);
    }

    private static GpuBufferSlice uniforms(Matrix4f clip, float[] params, float planeZ) {
        return RenderSystem.getDynamicUniforms().writeTransform(clip, LIGHT, new Vector3f(0, 0, planeZ), new Matrix4f().set(params));
    }

    private void pipelines() {
        if (world != null) {
            return;
        }
        final BindGroupLayout four = BindGroupLayout.builder().withSampler("Sampler0").withSampler("Sampler1")
            .withSampler("Sampler2").withSampler("Sampler3").build();
        final DepthStencilState tested = new DepthStencilState(CompareOp.GREATER_THAN, true);
        final BindGroupLayout lit = BindGroupLayout.builder().withUniform("Lights", UniformType.UNIFORM_BUFFER).build();
        final BindGroupLayout shaded = BindGroupLayout.builder().withSampler("Sampler0").withSampler("Sampler1").withSampler("Shadow0")
            .withSampler("Shadow1").withSampler("Shadow2").withSampler("Shadow3").build();
        world = pipeline("world", "world", "world", shaded, true, tested, ColorTargetState.WRITE_ALL, lit);
        bleed = pipeline("bleed", "bleed", "world", shaded, true, tested, ColorTargetState.WRITE_ALL, lit);
        final RenderPipeline.Builder maps = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("lattedoom", "pipeline/shadow"))
            .withVertexShader(Identifier.fromNamespaceAndPath("lattedoom", "core/resolve"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("lattedoom", "core/shadow"))
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withCull(false)
            .withDepthStencilState(Optional.empty());
        for (int i = 0; i < LightShadows.LAYERS; i++) {
            maps.withColorTargetState(i, new ColorTargetState(Optional.empty(), GpuFormat.RGBA32_FLOAT, ColorTargetState.WRITE_ALL));
        }
        shadowPipe = maps.build();
        sky = pipeline("sky", "sky", "sky", BindGroupLayouts.SAMPLER0_SAMPLER1, true, tested);
        paint = pipeline("sky_paint", "sky", "sky", BindGroupLayouts.SAMPLER0_SAMPLER1, true, new DepthStencilState(CompareOp.GREATER_THAN, false));
        cover = pipeline("sky_cover", "sky", "sky", BindGroupLayouts.SAMPLER0_SAMPLER1, true, tested, ColorTargetState.WRITE_NONE);
        backdrop = pipeline("backdrop", "sky", "sky", BindGroupLayouts.SAMPLER0_SAMPLER1, true,
            new DepthStencilState(CompareOp.ALWAYS_PASS, false));
        glass = pipeline("glass", "world", "glass", four, true, new DepthStencilState(CompareOp.GREATER_THAN, false));
        fuzz = pipeline("fuzz", "world", "fuzz", BindGroupLayouts.SAMPLER0_SAMPLER1_SAMPLER2, true,
            new DepthStencilState(CompareOp.GREATER_THAN, false));
        fuzzTop = pipeline("fuzz_top", "world", "fuzz", BindGroupLayouts.SAMPLER0_SAMPLER1_SAMPLER2, true, tested);
        resolve = pipeline("resolve", "resolve", "resolve", BindGroupLayouts.SAMPLER0, false, null);
        copyPipe = pipeline("copy", "resolve", "copy", BindGroupLayouts.SAMPLER0, false, null);
        final BindGroupLayout nine = BindGroupLayout.builder().withSampler("Sampler0").withSampler("Sampler1").withSampler("Sampler2")
            .withSampler("Sampler3").withSampler("Sampler4").withSampler("Shadow0").withSampler("Shadow1").withSampler("Shadow2")
            .withSampler("Shadow3").build();
        final BindGroupLayout glowing = BindGroupLayout.builder().withUniform("Glowing", UniformType.UNIFORM_BUFFER).build();
        relight = pipeline("relight", "resolve", "relight", nine, true, null, ColorTargetState.WRITE_COLOR, lit, glowing);
        floor = pipeline("floor", "world", "floor", BindGroupLayouts.SAMPLER0, true, tested, ColorTargetState.WRITE_NONE);
        glowPipe = pipeline("glow", "world", "glow", BindGroupLayouts.SAMPLER0_SAMPLER1, true,
            new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false));
        lightGlowPipe = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("lattedoom", "pipeline/lightglow"))
            .withVertexShader(Identifier.fromNamespaceAndPath("lattedoom", "core/lightglow"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("lattedoom", "core/lightglow"))
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withCull(false)
            .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.ADDITIVE), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_COLOR))
            .withDepthStencilState(Optional.empty())
            .build();
        skyMask = pipeline("sky_mask", "sky", "sky_mask", BindGroupLayout.builder().build(), true,
            new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false));
        aoPipe = pipeline("ao", "resolve", "ao", BindGroupLayouts.SAMPLER0_SAMPLER1, true, null);
        aoResolve = pipeline("ao_resolve", "resolve", "ao_resolve", four, true, null);
        bloomBright = pipeline("bloom_bright", "resolve", "bloom_bright", BindGroupLayouts.SAMPLER0, false, null);
        bloomBlur = pipeline("bloom_blur", "resolve", "bloom_blur", BindGroupLayouts.SAMPLER0, true, null);
        bloomAdd = pipeline("bloom_add", "resolve", "bloom_add", BindGroupLayouts.SAMPLER0_SAMPLER1, true, null);
    }

    private static RenderPipeline pipeline(String name, String vertex, String fragment, BindGroupLayout samplers, boolean transforms,
                                           DepthStencilState depth) {
        return pipeline(name, vertex, fragment, samplers, transforms, depth, ColorTargetState.WRITE_ALL);
    }

    private static RenderPipeline pipeline(String name, String vertex, String fragment, BindGroupLayout samplers, boolean transforms,
                                           DepthStencilState depth, int writes, BindGroupLayout... more) {
        final RenderPipeline.Builder b = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("lattedoom", "pipeline/" + name))
            .withVertexShader(Identifier.fromNamespaceAndPath("lattedoom", "core/" + vertex))
            .withFragmentShader(Identifier.fromNamespaceAndPath("lattedoom", "core/" + fragment));
        if (transforms) {
            b.withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS);
        }
        for (BindGroupLayout layout : more) {
            b.withBindGroupLayout(layout);
        }
        return b.withBindGroupLayout(samplers)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withCull(false)
            .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, writes))
            .withDepthStencilState(Optional.ofNullable(depth))
            .build();
    }

    private void colourTable(GpuDevice device, CommandEncoder encoder, byte[] palette) {
        final byte[][] maps = engine.colormaps();
        if (table != null && maps == colormaps && Arrays.equals(palette, tablePalette)) {
            return;
        }
        colormaps = maps;
        final byte[][] masks = engine.brightmaps().masks();
        final int rows = GpuScene.colourTableRows(colormaps, masks);
        if (table == null) {
            table = Texture.create(device, "latte-doom colours", COPIED, 256, rows);
        }
        encoder.writeToTexture(table.texture(), GpuScene.colourTable(colormaps, palette, engine.swirlTerms(), masks), 0, 0, 0, 0, 256, rows);
        System.arraycopy(palette, 0, tablePalette, 0, 768);
    }

    private Texture art(GpuDevice device, CommandEncoder encoder, Art store, int kind, int id) {
        final long key = (long) kind << 32 | (id & 0xFFFFFFFFL);
        Texture t = art.get(key);
        if (t != null && kind == SceneBuffer.WALL && artVersion.getOrDefault(key, 0) != store.wallVersion(id)) {
            final Art.Texture a = store.wall(id);
            if (a != null) {
                encoder.writeToTexture(t.texture(), GpuScene.artPixels(a), 0, 0, 0, 0, a.width(), a.height());
                artVersion.put(key, store.wallVersion(id));
            }
        }
        if (t == null) {
            final Art.Texture a = GpuScene.art(store, kind, id);
            if (a == null) {
                incomplete = true;
                return null;
            }
            t = Texture.create(device, "latte-doom art " + kind + "/" + id, COPIED, a.width(), a.height());
            encoder.writeToTexture(t.texture(), GpuScene.artPixels(a), 0, 0, 0, 0, a.width(), a.height());
            art.put(key, t);
            if (kind == SceneBuffer.WALL) {
                artVersion.put(key, store.wallVersion(id));
            }
        }
        return t;
    }

    private Texture tranmap(GpuDevice device, CommandEncoder encoder, Art store, int id) {
        Texture t = tables.get(id);
        final byte[] table = t == null ? store.tranmap(id) : null;
        if (table != null) {
            t = Texture.create(device, "latte-doom tranmap " + id, COPIED, 256, 256);
            encoder.writeToTexture(t.texture(), GpuScene.tranmapPixels(table), 0, 0, 0, 0, 256, 256);
            tables.put(id, t);
        }
        return t;
    }

    private void bindShadows(RenderPass pass, GpuSampler clamp) {
        for (int i = 0; i < LightShadows.LAYERS; i++) {
            pass.bindTexture("Shadow" + i, shadowMaps[i].view(), clamp);
        }
    }

    // rect from the bottom left; a scissored pass, as Minecraft's copy reads a size as a corner
    private void copyRect(CommandEncoder encoder, GpuTextureView from, Texture to, int x, int y, int w, int h) {
        try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom behind the glass", to.view(), Optional.empty())) {
            pass.enableScissor(x, y, w, h);
            pass.setPipeline(copyPipe);
            pass.bindTexture("Sampler0", from, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setVertexBuffer(0, mergeVertices.slice());
            pass.draw(3, 1, 0, 0);
        }
    }

    private void shadowMap(GpuDevice device, CommandEncoder encoder, WoofEngine.Scene level, Snapshot snap, int frac, float reachScale) {
        if (shadowMaps[0] == null) {
            for (int i = 0; i < LightShadows.LAYERS; i++) {
                shadowMaps[i] = Texture.create(device, "latte-doom the lights' shadows " + i, DRAWN, GpuFormat.RGBA32_FLOAT, LightShadows.ANGLES,
                    LightCollector.MOST);
            }
            shadowSegments = Texture.create(device, "latte-doom what the lights cannot see past", COPIED, LightShadows.WIDTH, LightShadows.ROWS);
        }
        if (reachScale <= 0) {
            return;
        }
        if (lightShadows == null || lightShadows.level() != level.level()) {
            lightShadows = new LightShadows(level.level());
        }
        final int rows = lightShadows.collect(lightCollector, snap, frac, reachScale, LightShadows.blocks);
        encoder.writeToTexture(shadowSegments.texture(), lightShadows.bytes(), 0, 0, 0, 0, LightShadows.WIDTH, rows);
        fullScreen(device, encoder);
        RenderPassDescriptor maps = RenderPassDescriptor.create(() -> "latte-doom the lights' shadows")
            .withRenderArea(new RenderPass.RenderArea(0, 0, LightShadows.ANGLES, LightCollector.MOST));
        for (Texture map : shadowMaps) {
            maps = maps.withColorAttachment(map.view());
        }
        try (RenderPass pass = encoder.createRenderPass(maps)) {
            pass.enableScissor(0, 0, LightShadows.ANGLES, lightCollector.count);
            pass.setPipeline(shadowPipe);
            pass.bindTexture("Sampler0", shadowSegments.view(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setVertexBuffer(0, mergeVertices.slice());
            pass.draw(3, 1, 0, 0);
        }
    }

    String relightFailure() {
        return relightFailure;
    }

    private void relightFrame(Targets of, LevelData level, View view, float[] params, int fixedRow, int viewColormap, byte[] palette) {
        if (sectorLight.length < level.numSectors) {
            sectorLight = new int[level.numSectors];
            sectorBase = new int[level.numSectors];
        }
        for (int s = 0; s < level.numSectors; s++) {
            sectorLight[s] = builder.thingLight(s);
            sectorBase[s] = GpuScene.tableRow(SceneBuffer.tint(builder.thingColormap(s)), 0, viewColormap, colormaps.length);
        }
        System.arraycopy(params, 0, relightParams, 0, 16);
        relightEyeX = view.x;
        relightEyeY = view.y;
        relightEyeZ = view.z;
        final int eye = Math.max(0, FreeCamera.sectorAt(level, view.x, view.y, false));
        handRow = fixedRow >= 0 ? fixedRow : DoomLight.wallRow(sectorLight[eye] >> 4, 0, Math.round(params[2]), 0);
        handBase = sectorBase[eye];
        relightWhite = Relight.white(palette);
        relightOf = of;
    }

    boolean relight(RenderTarget main, boolean hand) {
        final boolean marine = !hand && marineDue, due = hand ? handDue : steveDrawn || marine;
        if (!hand) {
            steveDrawn = false;
            marineDue = false;
        }
        handDue = !hand && due && !marine;
        final Targets of = marine ? live : steve;
        if (!due || relightOf != of || failure != null || relightFailure != null || relight == null || table == null
            || builtFor == null || mergeVertices == null || lightBuffer == null || shadowMaps[0] == null) {
            return false;
        }
        try {
            final GpuDevice device = RenderSystem.getDevice();
            final CommandEncoder encoder = device.createCommandEncoder();
            final GpuTexture colour = main.getColorTexture();
            final int w = main.width, h = main.height;
            if (relightColour == null || relightColour.texture().getWidth(0) != w || relightColour.texture().getHeight(0) != h
                || relightColour.texture().getFormat() != colour.getFormat()) {
                if (relightColour != null) {
                    relightColour.close();
                }
                relightColour = Texture.create(device, "latte-doom Minecraft's picture before DOOM's light", COPIED, colour.getFormat(), w, h);
            }
            encoder.copyTextureToTexture(colour, relightColour.texture(), 0, 0, 0, 0, 0, w, h);
            final LevelData level = builtFor.level();
            relightMap(device, encoder, level);
            final float[] p = Relight.params(relightParams, relightEyeX, relightEyeY, level, relightWhite, hand, handRow, handBase,
                relightHeight, depthZeroToOne(), marine);
            final GpuBufferSlice uniforms = RenderSystem.getDynamicUniforms().writeTransform(relightUnclip, marine ? marineFrame : LIGHT,
                marine ? marineTerms : new Vector3f(), new Matrix4f().set(p));
            Glowing.fill(hand ? new float[0] : LightCollector.shapes, relightEyeX, relightEyeY, relightEyeZ, glowingBlock);
            if (glowingBuffer == null) {
                glowingBuffer = device.createBuffer(() -> "latte-doom the light blocks' shapes", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST,
                    Glowing.BYTES);
            }
            encoder.writeToBuffer(glowingBuffer.slice(), glowingBlock);
            final GpuSampler clamp = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            try (RenderPass pass = encoder.createRenderPass(() -> hand ? "latte-doom the held item in DOOM's light"
                : "latte-doom Minecraft in DOOM's light", main.getColorTextureView(), Optional.empty())) {
                pass.setPipeline(relight);
                pass.setUniform("DynamicTransforms", uniforms);
                pass.setUniform("Lights", lightBuffer.slice());
                pass.setUniform("Glowing", glowingBuffer.slice());
                pass.bindTexture("Sampler0", relightColour.view(), clamp);
                pass.bindTexture("Sampler1", main.getDepthTextureView(), clamp);
                pass.bindTexture("Sampler2", of.world.getDepthTextureView(), clamp);
                pass.bindTexture("Sampler3", relightMap.view(), clamp);
                pass.bindTexture("Sampler4", table.view(), clamp);
                bindShadows(pass, clamp);
                pass.setVertexBuffer(0, mergeVertices.slice());
                pass.draw(3, 1, 0, 0);
            }
        } catch (RuntimeException | LinkageError e) {
            relightFailure = e.toString();
            Latte.LOG.error("Minecraft's picture in DOOM's light failed; it keeps Minecraft's own", e);
            return false;
        }
        if (!hand && bloom > 0 && LightCollector.glows.length > 0 && glowFailure == null) {
            try {
                lightGlows(main);
            } catch (RuntimeException | LinkageError e) {
                glowFailure = e.toString();
                Latte.LOG.error("Minecraft's light blocks' glow failed; they go without it", e);
            }
        }
        return true;
    }

    private void lightGlows(RenderTarget main) {
        final GpuDevice device = RenderSystem.getDevice();
        final CommandEncoder encoder = device.createCommandEncoder();
        final float[] glows = LightCollector.glows;
        final int bytes = glows.length / 7 * GlowQuads.VERTICES * GpuScene.VERTEX_BYTES;
        if (glowBytes == null || glowBytes.capacity() < bytes) {
            glowBytes = ByteBuffer.allocateDirect(Math.max(bytes, 64 * GlowQuads.VERTICES * GpuScene.VERTEX_BYTES)).order(ByteOrder.nativeOrder());
        }
        glowBytes.clear();
        final int quads = GlowQuads.fill(glows, relightEyeX, relightEyeY, relightEyeZ, glowBytes);
        glowBytes.flip();
        if (glowQuads == null || glowQuads.size() < glowBytes.capacity()) {
            if (glowQuads != null) {
                glowQuads.close();
            }
            glowQuads = device.createBuffer(() -> "latte-doom the light blocks' glows", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
                (long) glowBytes.capacity());
        }
        encoder.writeToBuffer(glowQuads.slice(0, glowBytes.remaining()), glowBytes);
        final float strength = BLOOM_STRENGTH[Math.max(0, Math.min(2, bloom))] / 2;
        final Matrix4f u = relightUnclip;
        final GpuBufferSlice uniforms = RenderSystem.getDynamicUniforms().writeTransform(relightClip, new Vector4f(strength, strength, strength, 1),
            new Vector3f(GlowQuads.scale(u.m00(), u.m01(), u.m02()), GlowQuads.scale(u.m10(), u.m11(), u.m12()), depthZeroToOne() ? 1 : 0),
            new Matrix4f());
        try (RenderPass pass = encoder.createRenderPass(() -> "latte-doom Minecraft's light blocks' glow", main.getColorTextureView(),
            Optional.empty())) {
            pass.setPipeline(lightGlowPipe);
            pass.setUniform("DynamicTransforms", uniforms);
            pass.bindTexture("Sampler0", main.getDepthTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setVertexBuffer(0, glowQuads.slice());
            pass.draw(quads, 1, 0, 0);
        }
    }

    private void relightMap(GpuDevice device, CommandEncoder encoder, LevelData level) {
        final int head = Relight.headRows(level);
        if (relightLevel != level) {
            closeRelightMap();
            relightMap = Texture.create(device, "latte-doom the map for DOOM's light", COPIED, Relight.WIDTH, head + Relight.sectorRows(level));
            encoder.writeToTexture(relightMap.texture(), Relight.head(level), 0, 0, 0, 0, Relight.WIDTH, head);
            relightLevel = level;
        }
        relightSectors = Relight.sectors(level, sectorLight, sectorBase, relightSectors);
        encoder.writeToTexture(relightMap.texture(), relightSectors, 0, 0, 0, head, Relight.WIDTH, Relight.sectorRows(level));
    }

    private void closeRelightMap() {
        if (relightMap != null) {
            relightMap.close();
            relightMap = null;
        }
        relightLevel = null;
    }

    private void closeRelight() {
        closeRelightMap();
        if (relightColour != null) {
            relightColour.close();
            relightColour = null;
        }
    }

    @Override
    public void close() {
        for (Texture t : art.values()) {
            t.close();
        }
        art.clear();
        for (Texture t : tables.values()) {
            t.close();
        }
        tables.clear();
        if (table != null) {
            table.close();
            table = null;
        }
        if (vertexBuffer != null) {
            vertexBuffer.close();
            vertexBuffer = null;
        }
        if (mergeVertices != null) {
            mergeVertices.close();
            mergeVertices = null;
        }
        closeRelight();
        if (glowQuads != null) {
            glowQuads.close();
            glowQuads = null;
        }
        if (lightBuffer != null) {
            lightBuffer.close();
            lightBuffer = null;
        }
        if (glowingBuffer != null) {
            glowingBuffer.close();
            glowingBuffer = null;
        }
        if (shadowMaps[0] != null) {
            for (int i = 0; i < LightShadows.LAYERS; i++) {
                shadowMaps[i].close();
                shadowMaps[i] = null;
            }
            shadowSegments.close();
        }
        live.close();
        steve.close();
        if (gpuStamps != null) {
            gpuStamps.close();
            gpuStamps = null;
        }
        if (frozen != null) {
            frozen.close();
            frozenIndex.close();
            frozen = null;
            frozenIndex = null;
        }
    }
}
