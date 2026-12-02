package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.VideoMirror;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.picker.Demos;
import com.blackwithersteve.lattedoom.picker.Picker;
import com.blackwithersteve.lattedoom.picker.Record;
import com.blackwithersteve.lattedoom.scene.BlockRule;
import com.blackwithersteve.lattedoom.scene.BodyPuppet;
import com.blackwithersteve.lattedoom.scene.GpuScene;
import com.blackwithersteve.lattedoom.scene.SceneBuilder;
import com.blackwithersteve.lattedoom.wads.DemoFile;
import com.blackwithersteve.lattedoom.wads.WadFile;
import com.blackwithersteve.lattedoom.wads.WadLibrary;
import com.blackwithersteve.lattedoom.wads.Wish;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageTypes;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public final class LatteDoomClient implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("latte-doom");
    private static WoofEngine engine;
    private static WorldPass worldPass;
    private static int life;
    private static boolean endReported;
    private record FromDemos(String key, String from, String name, boolean recording, boolean file, boolean latte, long since) {
        FromDemos(String key, String from, String name, boolean recording, boolean file, boolean latte) {
            this(key, from, name, recording, file, latte, System.currentTimeMillis());
        }

        String chosen() {
            final List<com.blackwithersteve.lattedoom.wads.DemoFile> made = Demos.scan(demoDir());
            return !made.isEmpty() && made.get(0).path() != null && modified(made.get(0).path()) >= since - 2000
                ? made.get(0).path().toString() : key;
        }

        private static long modified(Path p) {
            try {
                return Files.getLastModifiedTime(p).toMillis();
            } catch (IOException e) {
                return 0;
            }
        }
    }

    private static FromDemos fromDemos;
    // Minecraft clicks a mapping on each key repeat: one switch per press
    private static boolean switchLatched, consoleLatched;
    private static int screenWanted;
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("lattedoom", "lattedoom"));
    private static KeyMapping pickerKey, pickerDoomKey, useKey, switchKey, consoleKey;

    public static WoofEngine engine() {
        return engine;
    }

    static WorldPass worldPass() {
        return worldPass;
    }

    public static void relightHand() {
        SteveMode.relight(true);
    }

    static boolean running() {
        return engine != null && engine.running();
    }

    @Override
    public void onInitializeClient() {
        SteveGuard.init();
        pickerKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lattedoom.picker", GLFW.GLFW_KEY_M, CATEGORY));
        pickerDoomKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lattedoom.picker_doom", GLFW.GLFW_KEY_HOME, CATEGORY));
        useKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lattedoom.use", GLFW.GLFW_KEY_R, CATEGORY));
        switchKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lattedoom.switch", GLFW.GLFW_KEY_V, CATEGORY));
        consoleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lattedoom.console", GLFW.GLFW_KEY_GRAVE_ACCENT, CATEGORY));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
            !(entity instanceof ServerPlayer && entity.level().dimension().equals(LevelWorld.KEY)
                && source.is(DamageTypes.FALL)));
        LatteCommands.register();
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("lattedoom", "steve_mode"), (g, delta) -> SteveMode.draw(g));
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("lattedoom", "melt"), (g, delta) -> {
            if (!(Minecraft.getInstance().gui.screen() instanceof WoofScreen)) {
                MeltLayer.draw(g);
            }
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("lattedoom", "frame_meter"), (g, delta) -> MeterHud.hud(g));
        HudElementRegistry.attachElementAfter(VanillaHudElements.MISC_OVERLAYS, Identifier.fromNamespaceAndPath("lattedoom", "steve_doom_layer"),
            (g, delta) -> SteveHud.drawLayer(g));
        HudElementRegistry.replaceElement(VanillaHudElements.HOTBAR, vanilla -> (g, delta) -> {
            if (!SteveHud.screen()) {
                vanilla.extractRenderState(g, delta);
            }
        });
        for (Identifier low : List.of(VanillaHudElements.HELD_ITEM_TOOLTIP, VanillaHudElements.OVERLAY_MESSAGE, VanillaHudElements.CHAT,
            VanillaHudElements.SUBTITLES)) {
            HudElementRegistry.replaceElement(low, vanilla -> (g, delta) -> {
                if (SteveHud.screen() && low.equals(VanillaHudElements.HELD_ITEM_TOOLTIP)) {
                    return;
                }
                if (low.equals(VanillaHudElements.CHAT) && MarineConsole.shown()) {
                    return;
                }
                vanilla.extractRenderState(g, delta);
            });
        }
        for (Identifier bar : List.of(VanillaHudElements.HEALTH_BAR, VanillaHudElements.ARMOR_BAR, VanillaHudElements.FOOD_BAR,
            VanillaHudElements.AIR_BAR, VanillaHudElements.MOUNT_HEALTH, VanillaHudElements.INFO_BAR, VanillaHudElements.EXPERIENCE_LEVEL)) {
            HudElementRegistry.replaceElement(bar, vanilla -> (g, delta) -> {
                if (SteveHud.screen()) {
                    return;
                }
                if ((bar.equals(VanillaHudElements.FOOD_BAR) || bar.equals(VanillaHudElements.AIR_BAR)) && SteveBars.creativeLevel()) {
                    return;
                }
                vanilla.extractRenderState(g, delta);
            });
        }
        HudElementRegistry.replaceElement(VanillaHudElements.CROSSHAIR, vanilla -> (g, delta) -> {
            if (!SteveHud.screen() && !(Minecraft.getInstance().gui.screen() instanceof SteveMenuScreen)) {
                vanilla.extractRenderState(g, delta);
            }
        });
        LevelRenderEvents.AFTER_OPAQUE_TERRAIN.register(SteveMode::inWorld);
        LevelRenderEvents.AFTER_OPAQUE_TERRAIN.register(MarineView::inWorld);
        LevelRenderEvents.AFTER_OPAQUE_TERRAIN.register(ReplayView::inWorld);
        LevelRenderEvents.COLLECT_SUBMITS.register(SteveMine::cracks);
        LevelRenderEvents.END_MAIN.register(ctx -> SteveMode.relight(false));
        LevelRenderEvents.END_MAIN.register(ctx -> {
            if (engine != null && !(Minecraft.getInstance().gui.screen() instanceof WoofScreen)) {
                engine.presented(!SteveHud.screen(), null);
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(LevelBlocks::load);
        ServerLifecycleEvents.SERVER_STOPPING.register(LevelWorld::stopping);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> LevelWorld.sendBack(server, handler.player));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            if (engine != null) {
                stop();
            }
        }));
        ServerLifecycleEvents.BEFORE_SAVE.register((server, flush, force) -> LevelBlocks.save(server));
        ClientTickEvents.END_CLIENT_TICK.register(LatteDoomClient::tick);
        ClientPreAttackCallback.EVENT.register(SteveFight::preAttack);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> stop());
    }

    private static void tick(Minecraft client) {
        while (consoleKey.consumeClick()) {
            if (client.gui.screen() == null && client.player != null && !consoleLatched) {
                consoleLatched = true;
                MarineConsole.open();
                ConsoleInput.openedFromWorld(consoleKeyName());
                client.gui.setScreen(new ConsoleScreen());
            }
        }
        if (consoleLatched && !keyDown(client, consoleKey)) {
            consoleLatched = false;
        }
        MarineConsole.frame();
        MarineConsole.tick(client);
        MinecraftLights.tick(client);
        while (switchKey.consumeClick()) {
            if (client.gui.screen() == null && client.player != null && !switchLatched && !MeltLayer.active()) {
                switchLatched = true;
                toMarine();
            }
        }
        if (switchLatched && !keyDown(client, switchKey)) {
            switchLatched = false;
        }
        while (pickerKey.consumeClick()) {
            if (client.gui.screen() == null && client.player != null) {
                openPicker(false);
            }
        }
        SteveMode.levelBlocks(client);
        SteveMode.pinForMarine(client);
        SteveMode.tick(client, new SteveMove.LocalPlayerKeys(client.options.keyAttack.isDown(), useKey.isDown()));
        final var server = client.getSingleplayerServer();
        BodyPuppet.tick(client.player == null ? null : client.player.getUUID(), client.player != null && SteveMode.pinned() && !SteveMode.on(),
            server == null ? -1 : server.getTickCount());
        MarineBlocks.tick(client);
        DoomSolid.update();
        SteveMenuScreen.tick(client);
        followHardware();
        SteveHud.tick(client);
        DemoBar.tick();
        ReplayView.tick(client);
        ReplayTape.record(client);
        if (!SteveMode.pinned()) {
            Voidworld.hold(client);
        } else {
            Voidworld.release();
        }
        if (screenWanted > 0 && ((Voidworld.inside(client) && client.gui.screen() == null) || Voidworld.missing() || ++screenWanted > 200)) {
            screenWanted = 0;
            if (running() && !SteveMode.on()) {
                openScreen();
            }
        }
        if (running()) {
            engine.nativeApi().setFocus((client.gui.screen() instanceof WoofScreen || SteveMode.on()) && client.isWindowActive());
            engine.nativeApi().setMasterGain(client.options.getSoundSourceVolume(SoundSource.MASTER));
            videoMirror.tick(engine.video(), WINDOW, engine.nativeApi()::setHostVideo);
        }
        if (engine != null && !engine.running() && !endReported) {
            endReported = true;
            final boolean onDoom = client.gui.screen() instanceof WoofScreen || client.gui.screen() instanceof SteveMenuScreen;
            if (engine.endCode() != 1) {
                chat("Woof ended: " + engine.endMessage());
            } else if (onDoom) {
                client.gui.setScreen(null);
            }
            final FromDemos w = fromDemos;
            stop();
            if (w != null && onDoom) {
                openPicker(false, w);
            }
        }
    }

    private static VideoMirror videoMirror = new VideoMirror();

    private static final VideoMirror.Window WINDOW =
        new VideoMirror.Window() {
            @Override
            public boolean fullscreen() {
                return Minecraft.getInstance().getWindow().isFullscreen();
            }

            @Override
            public void fullscreen(boolean on) {
                final Minecraft mc = Minecraft.getInstance();
                if (mc.getWindow().isFullscreen() != on) {
                    mc.getWindow().toggleFullScreen();
                    mc.options.fullscreen().set(mc.getWindow().isFullscreen());
                    mc.options.save();
                }
            }

            @Override
            public boolean vsync() {
                return Minecraft.getInstance().options.enableVsync().get();
            }

            @Override
            public void vsync(boolean on) {
                final Minecraft mc = Minecraft.getInstance();
                mc.options.enableVsync().set(on);
                mc.options.save();
            }
        };

    static void chat(String s) {
        if (Launch.quiet()) {
            LOG.info("[quiet] {}", s);
            return;
        }
        final Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(s));
        } else {
            System.out.println("[latte-doom] " + s);
        }
    }

    public static void start(List<String> more) {
        boot(null, more, false, null);
    }

    private static void boot(WadLibrary.Plan plan, List<String> more, boolean replace, FromDemos watch) {
        final Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (running() && !replace) {
                chat("Woof is already running; /latte screen shows it, /latte stop ends it, /latte play <files> plays something else");
                return;
            }
            try {
                if (engine != null) {
                    SteveMode.forget();
                    SteveMode.newEngine();
                    Voidworld.clearLevel(mc);
                    if (mc.gui.screen() instanceof WoofScreen) {
                        mc.gui.setScreen(null);
                    }
                    if (worldPass != null) {
                        worldPass.close();
                        worldPass = null;
                    }
                    engine.stop();
                    engine = null;
                }
                final Path natives = Natives.unpack();
                Natives.sweep(natives);
                Natives.preload(natives);
                final Path dll = Natives.freshLibrary(natives, ++life);
                Launch launch = Launch.read();
                if (plan != null) {
                    launch = launch.with(plan.game().path(), plan.files().stream().map(WadFile::path).toList(),
                        plan.patches().stream().map(WadFile::path).toList());
                }
                if (watch != null) {
                    launch = launch.withExtra(DemoFile.forDemo(launch.extra));
                }
                if (launch.iwad == null) {
                    chat("no IWAD: set iwad= in config/latte-doom/launch.txt");
                    return;
                }
                final Path pk3 = launch.baseDir.resolve("woof.pk3");
                final Path pk3Src = natives.resolve("woof.pk3");
                if (!Files.exists(pk3) || Files.size(pk3) != Files.size(pk3Src)) {
                    Files.copy(pk3Src, pk3, StandardCopyOption.REPLACE_EXISTING);
                }
                final List<String> args = new ArrayList<>(List.of("-nogui"));
                args.addAll(more);
                final WoofEngine e = new WoofEngine(dll);
                final var window = mc.getWindow();
                videoMirror = new VideoMirror();
                videoMirror.start(WINDOW, e.nativeApi()::setHostVideo);
                final int rc = e.init(launch.args(args), launch.baseDir, window.getWidth(), window.getHeight());
                if (rc != 0) {
                    chat("Woof failed to start (" + rc + "): " + e.endMessage() + " " + e.nativeApi().lastError());
                    e.stop();
                    return;
                }
                e.nativeApi().setMaxPitch(launch.maxPitch);
                loadReplay(e, more);
                if (watch != null && watch.recording() && watch.latte()) {
                    e.nativeApi().replayRecord(true);
                }
                if (watch != null && !watch.recording()) {
                    DemoBar.start(e, watch.name(), watch.file());
                }
                engine = e;
                fromDemos = watch;
                MarineChat.CHEATS.reset();
                worldPass = new WorldPass(e);
                endReported = false;
                startView = launch.view;
                viewChosen = false;
                e.start();
                chat("Woof running: " + (watch == null ? "" : (watch.recording() ? "recording " : "the demo ") + watch.name() + ", ")
                    + (plan != null ? plan.summary()
                    : launch.iwad.getFileName() + (launch.pwads.isEmpty() ? "" : " + " + launch.pwads.size() + " PWAD(s)")));
                if (Voidworld.enter(mc)) {
                    screenWanted = 1;
                } else {
                    openScreen();
                }
            } catch (IOException ex) {
                chat("Woof start failed: " + ex.getMessage());
            } catch (RuntimeException ex) {
                chat("Woof start failed: " + ex);
                ex.printStackTrace();
            }
        });
    }

    static WadLibrary library() {
        final WadLibrary kept = scanned;
        if (kept != null && System.nanoTime() - scannedAt < 2_000_000_000L) {
            return kept;
        }
        final Path dir = Launch.dir();
        final Path own = dir.resolve("wads");
        try {
            Files.createDirectories(own);
        } catch (IOException ignored) {
        }
        scanned = WadLibrary.scan(List.of(own, dir, dir.resolve("pwads")));
        scannedAt = System.nanoTime();
        return scanned;
    }

    private static volatile WadLibrary scanned;
    private static volatile long scannedAt;

    static void play(String text) {
        try {
            final Path last = Launch.read().baseDir.resolve("last-play.txt");
            String wish = text.trim();
            if (wish.isEmpty()) {
                if (!Files.exists(last)) {
                    chat("nothing played yet: /latte play <file>, /latte wads lists them");
                    return;
                }
                wish = Files.readString(last).trim();
            }
            play(Wish.parse(wish));
        } catch (IOException e) {
            chat("cannot play that: " + e.getMessage());
        }
    }

    static void play(Wish wish) {
        try {
            final Launch launch = Launch.read();
            final WadLibrary.Plan plan = library().plan(wish.names(), launch.iwad);
            if (plan.problem() != null) {
                chat("cannot play that: " + plan.problem());
                return;
            }
            for (String note : plan.notes()) {
                chat("  " + note);
            }
            Files.writeString(launch.baseDir.resolve("last-play.txt"), wish.text());
            boot(plan, new ArrayList<>(wish.args()), true, null);
        } catch (IOException e) {
            chat("cannot play that: " + e.getMessage());
        }
    }

    static boolean switchKey(KeyEvent event) {
        final Snapshot s = engine == null ? null : engine.snapshot();
        if (switchKey == null || !switchKey.matches(event) || (s != null && s.menuActive)) {
            return false;
        }
        if (!switchLatched && !MeltLayer.active()) {
            switchLatched = true;
            toSteve();
        }
        return true;
    }

    private static boolean keyDown(Minecraft mc, KeyMapping m) {
        final InputConstants.Key k = KeyMappingHelper.getBoundKeyOf(m);
        return k.getType() == InputConstants.Type.KEYSYM
            && InputConstants.isKeyDown(mc.getWindow(), k.getValue());
    }

    static boolean consoleKeyDown() {
        return consoleKey != null && keyDown(Minecraft.getInstance(), consoleKey);
    }

    static String consoleKeyName() {
        final InputConstants.Key k = KeyMappingHelper.getBoundKeyOf(consoleKey);
        return switch (k.getType()) {
            case KEYSYM -> GLFW.glfwGetKeyName(k.getValue(), 0);
            case SCANCODE -> GLFW.glfwGetKeyName(GLFW.GLFW_KEY_UNKNOWN, k.getValue());
            default -> null;
        };
    }

    static boolean isConsoleKey(KeyEvent event) {
        return consoleKey != null && consoleKey.matches(event);
    }

    static void latchSwitch() {
        if (switchKey != null && keyDown(Minecraft.getInstance(), switchKey)) {
            switchLatched = true;
        }
    }

    static String steveRefusal() {
        if (!running() || worldPass == null) {
            return "Woof isn't running.";
        }
        if (SteveMode.on()) {
            return "Already Steve.";
        }
        final String why = SteveMode.refusal(engine);
        return why == null ? null : "No Steve: " + why + ".";
    }

    static String marineRefusal() {
        if (!running()) {
            return "Woof isn't running.";
        }
        return Minecraft.getInstance().gui.screen() instanceof WoofScreen ? "Already the marine." : null;
    }

    static final String IN_BLOCK_LINE = "Steve can't stand inside a block";

    static void toSteve() {
        if (!running() || worldPass == null) {
            return;
        }
        final String why = SteveMode.enter(engine);
        if (SteveMode.IN_BLOCK.equals(why)) {
            engine.nativeApi().toggleMessage(IN_BLOCK_LINE);
            chat("no Steve: " + why);
            return;
        }
        if (why != null) {
            MarineChat.say("no Steve: " + why);
            return;
        }
        final Minecraft mc = Minecraft.getInstance();
        MeltLayer.begin();
        if (mc.gui.screen() instanceof WoofScreen) {
            mc.gui.setScreen(null);
        }
    }

    static void toMarine() {
        if (!running()) {
            return;
        }
        final Minecraft mc = Minecraft.getInstance();
        if (!SteveMode.on() && !SteveMode.pinned() && !(mc.gui.screen() instanceof WoofScreen) && Voidworld.enter(mc)) {
            screenWanted = 1;
            return;
        }
        if (mc.gui.screen() instanceof WoofScreen && !SteveMode.on()) {
            return;
        }
        MeltLayer.begin();
        if (SteveMode.on()) {
            SteveMode.leave();
        } else if (!SteveMode.pinned()) {
            Voidworld.home(mc);
        }
        if (mc.gui.screen() instanceof WoofScreen) {
            return;
        }
        mc.gui.setScreen(new WoofScreen(engine));
    }

    public static void openScreen() {
        final Minecraft mc = Minecraft.getInstance();
        if (engine == null) {
            chat("no engine: /latte start first");
            return;
        }
        mc.execute(() -> {
            if (engine != null) {
                mc.gui.setScreen(new WoofScreen(engine));
            }
        });
    }

    static void openPicker(boolean backToDoom) {
        openPicker(backToDoom, null);
    }

    private static void openPicker(boolean backToDoom, FromDemos back) {
        final Minecraft mc = Minecraft.getInstance();
        try {
            final Launch launch = Launch.read();
            final Path last = launch.baseDir.resolve("last-play.txt");
            final String remembered = back != null ? back.from() : Files.exists(last) ? Files.readString(last).trim() : null;
            final Picker picker = new Picker(library(), remembered, launch.iwad).withDemos(demoDir()).withRecordMode(recordLatte(launch));
            if (back != null) {
                picker.openDemos(back.chosen());
            }
            mc.gui.setScreen(new PickerScreen(picker, backToDoom));
        } catch (IOException | RuntimeException e) {
            LOG.error("the WAD picker failed to open", e);
            chat("the WAD picker failed to open: " + e);
        }
    }

    static void pickerClosed(boolean backToDoom) {
        if (backToDoom && running()) {
            openScreen();
        } else {
            Minecraft.getInstance().gui.setScreen(null);
        }
    }

    static boolean isPickerKey(KeyEvent event) {
        return (pickerKey != null && pickerKey.matches(event)) || (pickerDoomKey != null && pickerDoomKey.matches(event));
    }

    static boolean pickerKeyOnDoomScreen(KeyEvent event) {
        final Snapshot s = engine == null ? null : engine.snapshot();
        if (pickerDoomKey == null || !pickerDoomKey.matches(event) || (s != null && s.menuActive)) {
            return false;
        }
        openPicker(true);
        return true;
    }

    static void playPicked(List<String> names, List<String> args) {
        Minecraft.getInstance().gui.setScreen(null);
        play(new Wish(names, args));
    }

    static Path demoDir() {
        return Launch.dir().resolve("demos");
    }

    private static void loadReplay(WoofEngine e, List<String> more) {
        ReplayTape.load(null);
        final int at = more.indexOf("-playdemo");
        if (at >= 0 && at + 1 < more.size() && more.get(at + 1).toLowerCase(java.util.Locale.ROOT).endsWith(".lmp")) {
            final DemoFile d = DemoFile.read(Path.of(more.get(at + 1)));
            if (d != null && d.replay()) {
                e.nativeApi().replayLoad(d.aims());
                ReplayTape.load(d.aims());
            }
        }
    }

    // woof.cfg is written when the engine stops, so a running engine is read instead
    private static boolean recordLatte(Launch launch) {
        return running() ? engine.nativeApi().get(WoofNative.DEMO_RECORDING) != 0 : launch.demoRecordingLatte();
    }

    private static String recordComplevel(Launch launch) {
        return running() ? Launch.COMPLEVELS.get(Math.max(0, Math.min(3, engine.nativeApi().get(WoofNative.DEFAULT_COMPLEVEL))))
            : launch.defaultComplevel();
    }

    static void watch(Demos.Entry e, String from, String name) {
        Minecraft.getInstance().gui.setScreen(null);
        boot(new WadLibrary.Plan(e.game(), e.files(), e.patches(), List.of(), null), e.args(), true,
            new FromDemos(e.key(), from, name, false, e.demo().path() != null, false));
    }

    static void record(Record r, String from) {
        final List<String> args;
        try {
            Files.createDirectories(demoDir());
            args = r.args(recordComplevel(Launch.read()));
        } catch (IOException e) {
            chat("cannot record: " + e.getMessage());
            return;
        }
        Minecraft.getInstance().gui.setScreen(null);
        boot(r.plan, args, true, new FromDemos(r.path().toString(), from, r.name(), true, true, r.latte()));
    }

    static void openDemoFolder() {
        try {
            Files.createDirectories(demoDir());
            net.minecraft.util.Util.getPlatform().openPath(demoDir());
        } catch (IOException e) {
            LOG.error("the demos folder cannot be made", e);
        }
    }

    public static void stop() {
        fromDemos = null;
        SteveMode.forget();
        SteveMode.newEngine();
        screenWanted = 0;
        Voidworld.leave(Minecraft.getInstance());
        final WoofEngine e = engine;
        engine = null;
        if (worldPass != null) {
            worldPass.close();
            worldPass = null;
        }
        if (e != null) {
            e.stop();
            chat("Woof stopped");
        }
    }

    private static Boolean startView;
    private static int startRenderer;
    private static boolean viewChosen = true;

    static void chooseStartView() {
        if (viewChosen || engine == null || engine.frame() == null) {
            return;
        }
        viewChosen = true;
        startRenderer = engine.nativeApi().get(WoofNative.RENDERER);
        followHardware();
    }

    static void followHardware() {
        if (!running() || !viewChosen) {
            return;
        }
        final var n = engine.nativeApi();
        final boolean extras = n.get(WoofNative.EXTRAS) != 0;
        SceneBuilder.spritesFaceEye = extras && n.get(WoofNative.SPRITES_FACE_EYE) != 0;
        WorldPass.lighting = extras ? n.get(WoofNative.LIGHTING) : GpuScene.BANDED;
        WorldPass.ao = extras ? n.get(WoofNative.AMBIENT_OCCLUSION) : 0;
        WorldPass.bloom = extras ? n.get(WoofNative.BLOOM) : 0;
        WorldPass.lights = extras ? n.get(WoofNative.DYNAMIC_LIGHTS) : 0;
        WorldPass.lightReach = n.get(WoofNative.LIGHT_REACH);
        WorldPass.shadows = extras && n.get(WoofNative.LIGHT_SHADOWS) != 0;
        WorldPass.skyFade = extras ? n.get(WoofNative.SKY_FADE) : 0;
        SceneBuilder.spriteClipping = extras ? n.get(WoofNative.SPRITE_CLIPPING) : SceneBuilder.WOOFS;
        final int renderer = n.get(WoofNative.RENDERER);
        if (startView != null && renderer != startRenderer) {
            startView = null;
        }
        final boolean hardware = BlockRule.hardware(startView, renderer);
        final boolean ours = BlockRule.ourView(hardware, SteveMode.on(), worldPass != null && worldPass.failure() != null);
        if (ours != engine.ownView()) {
            engine.setOwnView(ours, sentinel());
        }
    }

    static void setSoftware(boolean on) {
        if (!running()) {
            return;
        }
        startView = null;
        engine.nativeApi().setRenderer(!on);
        followHardware();
        final boolean failed = worldPass != null && worldPass.failure() != null;
        engine.nativeApi().toggleMessage(on ? "Software Renderer" : failed ? "Hardware Renderer Unavailable" : "Hardware Renderer");
        chat(on ? (SteveMode.on() ? "the renderer is Software: Woof's own view once the marine is back (Steve's view stays ours)"
                : "the renderer is Software: Woof's own view")
            : failed ? "the renderer is Hardware, but the world pass failed: Woof's view stays"
            : "the renderer is Hardware: the view is ours");
    }

    static boolean hardware() {
        return running() && BlockRule.hardware(startView, engine.nativeApi().get(WoofNative.RENDERER));
    }

    static int sentinel() {
        final WoofEngine.Frame f = engine.frame();
        final int spare = f == null ? 0 : WoofEngine.marker(f.palette(), -1);
        return spare > 0 ? spare : 255;
    }
}
