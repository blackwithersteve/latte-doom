package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.coop.Seat;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.VideoMirror;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.picker.Demos;
import com.blackwithersteve.lattedoom.picker.Picker;
import com.blackwithersteve.lattedoom.picker.Record;
import com.blackwithersteve.lattedoom.scene.BodyPuppet;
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
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public final class LatteDoomClient implements ClientModInitializer {
    private static int life;
    private static boolean endReported, lostReported;
    private record FromDemos(String key, String from, String name, boolean recording, boolean file, boolean latte, long since) {
        FromDemos(String key, String from, String name, boolean recording, boolean file, boolean latte) {
            this(key, from, name, recording, file, latte, System.currentTimeMillis());
        }

        String chosen() {
            final List<DemoFile> made = Demos.scan(demoDir());
            return !made.isEmpty() && made.get(0).path() != null && Demos.modified(made.get(0).path()) >= since - 2000
                ? made.get(0).path().toString() : key;
        }
    }

    private static FromDemos fromDemos;
    // a mapping clicks on every key repeat: one switch per press
    private static boolean switchLatched, consoleLatched;
    private static int screenWanted;
    private static volatile boolean steveStart;
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("lattedoom", "lattedoom"));
    private static KeyMapping pickerKey, pickerDoomKey, useKey, switchKey, consoleKey;

    public static void relightHand() {
        SteveMode.relight(true);
    }

    @Override
    public void onInitializeClient() {
        LevelGrid.listen();
        Coop.listen();
        pickerKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lattedoom.picker", GLFW.GLFW_KEY_M, CATEGORY));
        pickerDoomKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lattedoom.picker_doom", GLFW.GLFW_KEY_HOME, CATEGORY));
        useKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lattedoom.use", GLFW.GLFW_KEY_R, CATEGORY));
        switchKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lattedoom.switch", GLFW.GLFW_KEY_V, CATEGORY));
        consoleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lattedoom.console", GLFW.GLFW_KEY_GRAVE_ACCENT, CATEGORY));
        LatteCommands.register();
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("lattedoom", "steve_mode"), (g, delta) -> SteveMode.draw(g));
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("lattedoom", "melt"), (g, delta) -> {
            if (!(Minecraft.getInstance().gui.screen() instanceof DoomScreen)) {
                MeltLayer.draw(g);
            }
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("lattedoom", "frame_meter"), (g, delta) -> MeterHud.hud(g));
        HudElementRegistry.attachElementAfter(VanillaHudElements.MISC_OVERLAYS, Identifier.fromNamespaceAndPath("lattedoom", "steve_doom_layer"),
            (g, delta) -> SteveHud.drawLayer(g));
        HudElementRegistry.replaceElement(VanillaHudElements.HOTBAR, vanilla -> (g, delta) -> {
            if (!SteveHud.screen()) {
                vanilla.extractRenderState(g, delta);
                SteveBars.keys(g);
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
            final WoofEngine e = Woof.engine();
            if (e != null && !(Minecraft.getInstance().gui.screen() instanceof DoomScreen)) {
                e.presented(!SteveHud.screen(), null);
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            if (Woof.engine() != null) {
                stop();
            }
        }));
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
        BodyPuppet.tick(client.player == null ? null : client.player.getUUID(), client.player != null && Steve.pinned() && !Steve.on(),
            server == null ? -1 : server.getTickCount());
        MarineBlocks.tick(client);
        LevelGrid.tick(client);
        DoomSolid.update();
        SteveMenuScreen.tick(client);
        Woof.followHardware();
        SteveHud.tick(client);
        DemoBar.tick();
        ReplayView.tick(client);
        if (!Steve.pinned()) {
            Voidworld.hold(client);
        } else {
            Voidworld.release();
        }
        if (screenWanted > 0 && ((LevelWorld.is(client.level) && client.gui.screen() == null) || Voidworld.missing() || ++screenWanted > 200)) {
            screenWanted = 0;
            if (Woof.running() && !Steve.on()) {
                openScreen();
            }
        }
        share(client);
        final WoofEngine engine = Woof.engine();
        if (steveStart && screenWanted == 0 && Woof.running() && engine.coopThere()) {
            final Snapshot s = engine.snapshot();
            if (s != null && s.gamestate == Snapshot.GS_LEVEL && !s.demoPlayback) {
                steveStart = false;
                if (client.gui.screen() instanceof WoofScreen && !Steve.on()) {
                    toSteve();
                    if (Steve.on()) {
                        SteveHud.skipWipe();
                    }
                }
            }
        }
        if (Woof.running()) {
            engine.nativeApi().setFocus((client.gui.screen() instanceof DoomScreen || Steve.on()) && client.isWindowActive());
            engine.nativeApi().setMasterGain(client.options.getSoundSourceVolume(SoundSource.MASTER));
            videoMirror.tick(engine.video(), WINDOW, engine.nativeApi()::setHostVideo);
        }
        if (engine != null && !lostReported && engine.replayLost() != 0) {
            lostReported = true;
            final int tic = engine.replayLost() - 1;
            Latte.LOG.warn("the replay {} left its recording at {}:{} (tic {})", fromDemos == null ? "" : fromDemos.name(),
                tic / DemoFile.TICRATE / 60, String.format("%02d", tic / DemoFile.TICRATE % 60), tic);
        }
        if (engine != null && !engine.running() && !endReported) {
            endReported = true;
            final boolean onDoom = client.gui.screen() instanceof DoomScreen || client.gui.screen() instanceof SteveMenuScreen;
            if (engine.endCode() != 1) {
                Latte.chat("Woof ended: " + engine.endMessage());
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

    public static void start(List<String> more) {
        boot(null, more, false, null, false);
    }

    static boolean steveStart() {
        return steveStart;
    }

    private static void boot(WadLibrary.Plan plan, List<String> more, boolean replace, FromDemos watch, boolean steve) {
        boot(plan, more, replace, watch, steve, null);
    }

    static void boot(WadLibrary.Plan plan, List<String> more, Seat seat) {
        boot(plan, more, true, null, seat.steve(), seat);
    }

    private static void boot(WadLibrary.Plan plan, List<String> more, boolean replace, FromDemos watch, boolean steve, Seat seat) {
        final Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (Woof.running() && !replace) {
                Latte.chat("Woof is already running; /latte screen shows it, /latte stop ends it, /latte play <files> plays something else");
                return;
            }
            try {
                if (Woof.engine() != null) {
                    SteveMode.forget();
                    SteveMode.newEngine();
                    Voidworld.clearLevel(mc);
                    if (mc.gui.screen() instanceof DoomScreen) {
                        mc.gui.setScreen(null);
                    }
                    Coop.end(Woof.end(), seat);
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
                if (seat != null) {
                    launch = launch.withExtra(List.of());
                }
                if (launch.iwad == null) {
                    Latte.chat("no IWAD: set iwad= in config/latte-doom/launch.txt");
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
                final int maxPitch = launch.maxPitch;
                steveStart = steve;
                SteveConfigs.begin(e, launch, seat);
                if (seat != null) {
                    Coop.prepare(e, seat);
                }
                final int rc = e.init(launch.args(args), launch.baseDir, window.getWidth(), window.getHeight(), n -> {
                    n.setMaxPitch(maxPitch);
                    loadReplay(n, more);
                    if (watch != null && watch.recording() && watch.latte()) {
                        n.replayRecord(true);
                    }
                });
                if (rc != 0) {
                    steveStart = false;
                    Latte.chat("Woof failed to start (" + rc + "): " + e.endMessage() + " " + e.nativeApi().lastError());
                    e.stop();
                    Coop.leave();
                    return;
                }
                if (watch != null && !watch.recording()) {
                    DemoBar.start(e, watch.name(), watch.file());
                }
                Woof.started(e, launch.view);
                fromDemos = watch;
                MarineChat.CHEATS.reset();
                endReported = lostReported = false;
                e.start();
                Latte.chat("Woof running: " + (watch == null ? "" : (watch.recording() ? "recording " : "the demo ") + watch.name() + ", ")
                    + (plan != null ? plan.summary()
                    : launch.iwad.getFileName() + (launch.pwads.isEmpty() ? "" : " + " + launch.pwads.size() + " PWAD(s)")));
                if (seat != null) {
                    Coop.up(e, plan);
                    if (LevelWorld.is(mc.level)) {
                        mc.gui.setScreen(new WoofScreen(e));
                    } else {
                        screenWanted = 1;
                    }
                } else if (Voidworld.enter(mc)) {
                    screenWanted = 1;
                } else {
                    openScreen();
                }
            } catch (IOException ex) {
                steveStart = false;
                Coop.leave();
                Latte.chat("Woof start failed: " + ex.getMessage());
            } catch (RuntimeException ex) {
                steveStart = false;
                Coop.leave();
                Latte.chat("Woof start failed: " + ex);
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
                    Latte.chat("nothing played yet: /latte play <file>, /latte wads lists them");
                    return;
                }
                wish = Files.readString(last).trim();
            }
            play(Wish.parse(wish));
        } catch (IOException e) {
            Latte.chat("cannot play that: " + e.getMessage());
        }
    }

    private record Alone(WadLibrary.Plan plan, Wish wish) {
    }

    private static Alone alone;

    private static void share(Minecraft mc) {
        final Alone was = alone;
        final WoofEngine e = Woof.engine();
        final Snapshot s = was == null || e == null || !e.running() || Coop.on() || !Coop.served() ? null : e.snapshot();
        if (s == null || s.gamestate != Snapshot.GS_LEVEL || s.demoPlayback || s.demoRecording || fromDemos != null) {
            return;
        }
        alone = null;
        Coop.start(was.plan(), was.wish(), Steve.on(), true);
    }

    static void play(Wish wish) {
        play(wish, false);
    }

    private static void play(Wish wish, boolean steve) {
        try {
            final Launch launch = Launch.read();
            final WadLibrary.Plan plan = library().plan(wish.names(), launch.iwad);
            if (plan.problem() != null) {
                Latte.chat("cannot play that: " + plan.problem());
                return;
            }
            for (String note : plan.notes()) {
                Latte.chat("  " + note);
            }
            Files.writeString(launch.baseDir.resolve("last-play.txt"), wish.text());
            if (Coop.served()) {
                Coop.start(plan, wish, steve, false);
            } else {
                boot(plan, new ArrayList<>(wish.args()), true, null, steve);
                alone = new Alone(plan, wish);
            }
        } catch (IOException e) {
            Latte.chat("cannot play that: " + e.getMessage());
        }
    }

    static boolean switchKey(KeyEvent event) {
        final WoofEngine engine = Woof.engine();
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
        if (!Woof.running() || Woof.worldPass() == null) {
            return "Woof isn't running.";
        }
        if (Steve.on()) {
            return "Already Steve.";
        }
        final String why = SteveMode.refusal(Woof.engine());
        return why == null ? null : "No Steve: " + why + ".";
    }

    static String marineRefusal() {
        if (!Woof.running()) {
            return "Woof isn't running.";
        }
        return Minecraft.getInstance().gui.screen() instanceof DoomScreen ? "Already the marine." : null;
    }

    static final String IN_BLOCK_LINE = "Steve can't stand inside a block";

    static void toSteve() {
        if (!Woof.running() || Woof.worldPass() == null) {
            return;
        }
        final WoofEngine engine = Woof.engine();
        final String why = SteveMode.enter(engine);
        if (SteveMode.IN_BLOCK.equals(why)) {
            engine.nativeApi().toggleMessage(IN_BLOCK_LINE);
            Latte.chat("no Steve: " + why);
            return;
        }
        if (why != null) {
            MarineChat.say("no Steve: " + why);
            return;
        }
        final Minecraft mc = Minecraft.getInstance();
        MeltLayer.begin();
        if (mc.gui.screen() instanceof DoomScreen) {
            mc.gui.setScreen(null);
        }
    }

    static void toMarine() {
        if (!Woof.running()) {
            return;
        }
        final Minecraft mc = Minecraft.getInstance();
        if (!Steve.on() && !Steve.pinned() && !(mc.gui.screen() instanceof DoomScreen) && Voidworld.enter(mc)) {
            screenWanted = 1;
            return;
        }
        if (mc.gui.screen() instanceof DoomScreen && !Steve.on()) {
            return;
        }
        MeltLayer.begin();
        if (Steve.on()) {
            SteveMode.leave();
        } else if (!Steve.pinned()) {
            Voidworld.home(mc);
        }
        if (mc.gui.screen() instanceof DoomScreen) {
            return;
        }
        mc.gui.setScreen(new WoofScreen(Woof.engine()));
    }

    public static void openScreen() {
        final Minecraft mc = Minecraft.getInstance();
        if (Woof.engine() == null) {
            Latte.chat("no engine: /latte start first");
            return;
        }
        mc.execute(() -> {
            final WoofEngine engine = Woof.engine();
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
            if (Coop.served()) {
                Coop.shared(picker.library, Coop.games(), picker::shared);
            }
            if (back != null) {
                picker.openDemos(back.chosen());
            } else {
                picker.openShared();
            }
            mc.gui.setScreen(new PickerScreen(picker, backToDoom));
        } catch (IOException | RuntimeException e) {
            Latte.LOG.error("the WAD picker failed to open", e);
            Latte.chat("the WAD picker failed to open: " + e);
        }
    }

    static void pickerClosed(boolean backToDoom) {
        if (backToDoom && Woof.running()) {
            openScreen();
        } else {
            Minecraft.getInstance().gui.setScreen(null);
        }
    }

    static boolean isPickerKey(KeyEvent event) {
        return (pickerKey != null && pickerKey.matches(event)) || (pickerDoomKey != null && pickerDoomKey.matches(event));
    }

    static boolean pickerKeyOnDoomScreen(KeyEvent event) {
        final WoofEngine engine = Woof.engine();
        final Snapshot s = engine == null ? null : engine.snapshot();
        if (pickerDoomKey == null || !pickerDoomKey.matches(event) || (s != null && s.menuActive)) {
            return false;
        }
        openPicker(true);
        return true;
    }

    static void playPicked(List<String> names, List<String> args, boolean steve) {
        Minecraft.getInstance().gui.setScreen(null);
        play(new Wish(names, args), steve);
    }

    static Path demoDir() {
        return Launch.dir().resolve("demos");
    }

    private static void loadReplay(WoofNative n, List<String> more) {
        final int at = more.indexOf("-playdemo");
        if (at >= 0 && at + 1 < more.size() && more.get(at + 1).toLowerCase(java.util.Locale.ROOT).endsWith(".lmp")) {
            final DemoFile d = DemoFile.read(Path.of(more.get(at + 1)));
            if (d != null && d.replay()) {
                n.replayLoad(d.aims());
            }
        }
    }

    // woof.cfg is written only when the engine stops
    private static boolean recordLatte(Launch launch) {
        return Woof.running() ? Woof.engine().nativeApi().get(WoofNative.DEMO_RECORDING) != 0 : launch.demoRecordingLatte();
    }

    private static String recordComplevel(Launch launch) {
        return Woof.running() ? Launch.COMPLEVELS.get(Math.max(0, Math.min(3, Woof.engine().nativeApi().get(WoofNative.DEFAULT_COMPLEVEL))))
            : launch.defaultComplevel();
    }

    static void watch(Demos.Entry e, String from, String name) {
        Minecraft.getInstance().gui.setScreen(null);
        boot(new WadLibrary.Plan(e.game(), e.files(), e.patches(), List.of(), null), e.args(), true,
            new FromDemos(e.key(), from, name, false, e.demo().path() != null, false), false);
    }

    static void record(Record r, String from) {
        final List<String> args;
        try {
            Files.createDirectories(demoDir());
            args = r.args(recordComplevel(Launch.read()));
        } catch (IOException e) {
            Latte.chat("cannot record: " + e.getMessage());
            return;
        }
        Minecraft.getInstance().gui.setScreen(null);
        boot(r.plan, args, true, new FromDemos(r.path().toString(), from, r.name(), true, true, r.latte()), false);
    }

    static void openDemoFolder() {
        try {
            Files.createDirectories(demoDir());
            net.minecraft.util.Util.getPlatform().openPath(demoDir());
        } catch (IOException e) {
            Latte.LOG.error("the demos folder cannot be made", e);
        }
    }

    public static void stop() {
        fromDemos = null;
        alone = null;
        steveStart = false;
        SteveMode.forget();
        SteveMode.newEngine();
        screenWanted = 0;
        Voidworld.leave(Minecraft.getInstance());
        final WoofEngine e = Woof.end();
        if (e != null) {
            e.stop();
            Latte.chat("Woof stopped");
        }
        Coop.leave();
    }
}
