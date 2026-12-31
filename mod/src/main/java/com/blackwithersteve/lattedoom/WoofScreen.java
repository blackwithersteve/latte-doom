package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.chat.ChatRaster;
import com.blackwithersteve.lattedoom.chat.DoomChat;
import com.blackwithersteve.lattedoom.console.ConsoleGlass;
import com.blackwithersteve.lattedoom.console.ConsoleView;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.scene.HudLayer;
import com.blackwithersteve.lattedoom.scene.LayerPack;
import com.blackwithersteve.lattedoom.scene.LevelTarget;
import com.blackwithersteve.lattedoom.scene.MarineLens;
import com.blackwithersteve.lattedoom.scene.PixelArt;
import com.blackwithersteve.lattedoom.scene.WipeCut;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class WoofScreen extends Screen implements DoomScreen {
    private static final int REDRAW_HZ = 120;
    private static final Identifier FRAME = Identifier.fromNamespaceAndPath("lattedoom", "frame");
    private final WoofEngine engine;
    private DynamicTexture texture;
    private int texW, texH;
    private int frameW0, frameH0;
    private final LayerPass layerPass = new LayerPass();
    private final WipePass wipePass = new WipePass();
    private final SmoothPass smoothLevel = new SmoothPass(), smoothLayer = new SmoothPass(), smoothFrame = new SmoothPass();
    private int uploadedSerial = -1;
    private double lastMouseX = Double.NaN, lastMouseY = Double.NaN;
    private final Set<Integer> heldKeys = new HashSet<>();
    private final Set<Integer> heldButtons = new HashSet<>();
    private boolean aspectCorrect = true;
    private int[] converted;
    private int[] shownRects;
    private boolean uploadedHole, uploadedChatOnly;
    private int uploadedChat;
    private ChatRaster.Layer chat;
    private int chatKey;
    private boolean swallowChar;
    private int heardUpTo;
    private boolean frozen;
    private int frameX, frameY, frameW = 1, frameH = 1;
    private boolean frameChanged = true;
    private boolean menuPointer;

    public WoofScreen(WoofEngine engine) {
        super(Component.literal("Latte Doom"));
        this.engine = engine;
    }

    @Override
    public void added() {
        LatteDoomClient.latchSwitch();
        heardUpTo = MarineChat.now();
        menuPointer = false;
        captureCursor();
        lastMouseX = Double.NaN;
        lastMouseY = Double.NaN;
        displayRate();
        engine.setMarkOldView(true);
        aspectCorrect = engine.nativeApi().get(WoofNative.ASPECT_CORRECT) != 0;
        engine.setRefresh(Minecraft.getInstance().getWindow().getRefreshRate());
    }

    private void displayRate() {
        engine.setDisplayHz(REDRAW_HZ);
        engine.setBareBase(0);
    }

    // Minecraft releases the cursor at will: reclaim it every frame
    private void captureCursor() {
        final long handle = Minecraft.getInstance().getWindow().handle();
        final var snap = engine.running() ? engine.snapshot() : null;
        final boolean menu = snap != null && snap.menuActive && !MarineConsole.shown();
        final int want = !menu ? GLFW.GLFW_CURSOR_DISABLED
            : engine.nativeApi().get(WoofNative.SHOW_CURSOR) != 0 ? GLFW.GLFW_CURSOR_NORMAL
            : GLFW.GLFW_CURSOR_HIDDEN;
        if (menu && !menuPointer) {
            final var w = Minecraft.getInstance().getWindow();
            GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, want);
            GLFW.glfwSetCursorPos(handle, w.getScreenWidth() / 2.0, w.getScreenHeight() / 2.0);
        } else if (!menu && menuPointer) {
            lastMouseX = Double.NaN;
        }
        menuPointer = menu;
        if (GLFW.glfwGetInputMode(handle, GLFW.GLFW_CURSOR) != want) {
            GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, want);
        }
    }

    @Override
    public void removed() {
        if (MarineConsole.CONSOLE.accepting()) {
            MarineConsole.hide();
        }
        engine.setDisplayHz(0);
        engine.setBareBase(Steve.on() ? SteveHud.BARE : 0);
        engine.setMarkOldView(Steve.on());
        engine.levelShown(0, 0);
        frozen = false;
        GLFW.glfwSetInputMode(Minecraft.getInstance().getWindow().handle(),
            GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
        releaseHeld();
        MarineChat.CHAT.close();
        layerPass.close();
        wipePass.close();
        smoothLevel.close();
        smoothLayer.close();
        smoothFrame.close();
    }

    private void releaseHeld() {
        if (engine.running()) { // running is cleared before the library unloads
            for (int key : heldKeys) {
                engine.nativeApi().postKey(key, false, 0);
            }
            for (int b : heldButtons) {
                engine.nativeApi().postMouseButton(b, false);
            }
        }
        heldKeys.clear();
        heldButtons.clear();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean aspectCorrect() {
        return aspectCorrect;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (ReplayView.frame()) {
            return;
        }
        final MarineLens.Rect r = MarineView.frameRect();
        if (r == null) {
            g.fill(0, 0, this.width, this.height, 0xFF000000);
            return;
        }
        g.fill(0, 0, this.width, r.y(), 0xFF000000);
        g.fill(0, r.y() + r.h(), this.width, this.height, 0xFF000000);
        g.fill(0, r.y(), r.x(), r.y() + r.h(), 0xFF000000);
        g.fill(r.x() + r.w(), r.y(), this.width, r.y() + r.h(), 0xFF000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        captureCursor();
        if (!engine.running()) {
            worldUnderBlack(g);
            g.centeredText(this.font, "Woof stopped: " + engine.endMessage(), this.width / 2, this.height / 2, 0xFFFF5555);
            g.centeredText(this.font, "press ` to return to Minecraft", this.width / 2, this.height / 2 + 12, 0xFFFFFFFF);
            return;
        }
        // read the pin first: a wipe publishes its first frame before the new level
        final WoofEngine.Pin pin = MarineView.frame() ? MarineView.pin() : engine.pin();
        final Snapshot snap = pin == null ? null : pin.snap();
        final WoofEngine.Frame f = engine.frame();
        if (f == null || !engine.coopThere()) {
            worldUnderBlack(g);
            g.centeredText(this.font, "Booting Woof...", this.width / 2, this.height / 2, 0xFFFFFFFF);
            return;
        }
        Woof.chooseStartView();
        final WorldPass pass = Woof.worldPass();
        final boolean ours = engine.ownView() && pass != null && pass.failure() == null;
        if (ours) {
            engine.setDisplayHz(REDRAW_HZ);
        } else {
            engine.wantFrame();
        }
        final WipeCut cut = ours && f.wipe() != null ? new WipeCut(f.wipe()) : null;
        final boolean melting = cut != null && cut.kind() == WipeCut.MELT && cut.marked();
        final boolean mixing = cut != null && cut.mixes();
        if ((melting || mixing && cut.marked()) && !frozen) {
            frozen = pass.freeze();
        } else if (!melting && !mixing) {
            frozen = false;
            shownRects = f.shades();
        }
        chat(f, snap);
        frameW0 = f.width();
        frameH0 = f.height();
        final int[] at = SteveHud.fit(frameW0, frameH0, aspectCorrect, this.width, this.height, false);
        final int x = at[0], y = at[1], destW = at[2], destH = at[3];
        if (x != frameX || y != frameY || destW != frameW || destH != frameH) {
            frameX = x;
            frameY = y;
            frameW = destW;
            frameH = destH;
            frameChanged = true;
            engine.setRefresh(Minecraft.getInstance().getWindow().getRefreshRate());
            if (menuPointer && !MarineConsole.shown()) {
                final Minecraft mc = Minecraft.getInstance();
                engine.nativeApi().postMouseState((float) ((mc.mouseHandler.getScaledXPos(mc.getWindow()) - frameX) / frameW),
                    (float) ((mc.mouseHandler.getScaledYPos(mc.getWindow()) - frameY) / frameH), true);
                frameChanged = false;
            }
        }
        final boolean world = ours && ReplayView.frame();
        engine.setBareBase(world ? SteveHud.BARE : 0);
        final boolean marine = ours && !world && !melting && !mixing && snap != null && snap.gamestate == Snapshot.GS_LEVEL
            && snap.videoWidth == f.width() && snap.videoHeight == f.height() && MarineView.fits(x, y, destW, destH);
        boolean levelDrawn = false, drawn = false;
        GpuTextureView mixed = null;
        final int scale = Minecraft.getInstance().getWindow().getGuiScale();
        final int shownW = destW * scale, shownH = destH * scale;
        if (ours && !world) {
            drawn = snap != null && snap.videoWidth > 0 && snap.videoHeight > 0 && pass.render(pin,
                LevelTarget.size(snap.videoWidth, snap.videoHeight, shownW, shownH), aspectCorrect);
            levelDrawn = drawn && pass.redrawn();
            engine.levelShown(Minecraft.getInstance().getFrameTimeNs(), drawn ? snap.videoHeight : 0);
            if (mixing || melting && frozen && PixelArt.applies(engine.video(), f.width(), f.height(), shownW, shownH)) {
                final GpuTextureView old = frozen ? pass.frozenIndex() : null;
                final int[] size = LevelTarget.size(f.width(), f.height(), shownW, shownH);
                mixed = wipePass.render(f, cut, engine.wipeScreens(cut.screens()), engine.wipeTables(), engine.sentinel(),
                    engine.oldViewMarker(), old == null ? null : new WipePass.Old(old, 0, 0, 0), drawn ? pass.pictureIndex() : null,
                    size[0], size[1], false);
            }
        } else if (!world) {
            engine.levelShown(0, 0);
        }
        final byte[] plainPalette = world ? engine.basePalette() : null;
        final WoofEngine.Frame shown = plainPalette == null ? f : new WoofEngine.Frame(f.width(), f.height(), f.pixels(), plainPalette,
            f.serial(), f.fuzz(), f.hud(), f.wipe(), f.shades(), f.shadesBaked(), f.viewCleared());
        final GpuTextureView layer = melting || mixed != null ? null
            : layerPass.render(shown, LayerPack.params(ours ? snap : null, f.width(), f.height(), engine.sentinel(), f.viewCleared()));
        final boolean texture = layer == null && mixed == null || chat != null;
        if (texture) {
            upload(f, ours ? snap : null, melting ? cut : null, layer != null || mixed != null);
        }
        final GpuTextureView frameOver = layer != null ? layer : texture ? this.texture.getTextureView() : null;
        if (ours && !world) {
            if (drawn && marine) {
                final GpuTextureView level = pass.picture(), smoothed = smoothedLevel(level, shownW, shownH, frameOver);
                MarineView.mergeNext(smoothed != level ? smoothed : null);
            } else {
                worldUnderBlack(g);
                if (mixed != null) {
                    blit(g, smooth(smoothLevel, mixed, shownW, shownH), x, y, destW, destH);
                } else if (drawn) {
                    blit(g, smoothedLevel(pass.picture(), shownW, shownH, frameOver), x, y, destW, destH);
                } else if (pass.failure() != null) {
                    Woof.followHardware();
                    Latte.chat("the world pass failed (" + pass.failure() + "); back to Woof's view");
                }
            }
            if (melting && frozen && mixed == null && pass.frozen() != null) {
                fillShades(g, f.shades(), 0, f.shadesBaked(), x, y, destW, destH);
                oldPieces(g, pass.frozen(), cut, x, y, destW, destH, shownRects);
            }
        } else if (!world) {
            worldUnderBlack(g);
        }
        engine.presented(levelDrawn, f);
        if (ours && mixed == null) {
            fillShades(g, f.shades(), melting && frozen ? f.shadesBaked() : 0, f.shades().length / 4, x, y, destW, destH);
        }
        if (layer != null) {
            blit(g, smooth(smoothLayer, layer, shownW, shownH), x, y, destW, destH);
        }
        if (texture) {
            // its own pass: the layer's blit reads its target after this one renders
            final GpuTextureView cpu = this.texture.getTextureView(), smoothed = smooth(smoothFrame, cpu, shownW, shownH);
            if (smoothed != cpu) {
                blit(g, smoothed, x, y, destW, destH);
            } else {
                g.blit(RenderPipelines.GUI_TEXTURED, FRAME, x, y, 0.0f, 0.0f, destW, destH, texW, texH, texW, texH);
            }
        }
        MeltLayer.draw(g);
        MeterHud.marine(g, engine);
        MarineConsole.frame();
        if (MarineConsole.shown()) {
            // own stratum: the glass is made from everything drawn before it
            g.nextStratum();
            final boolean glass = ConsoleGlass.arm(g);
            ConsoleView.draw(g, MarineConsole.CONSOLE, glass, MarineConsole.CONSOLE.ghost(MarineConsole::candidates), engine.hudFont());
        }
    }

    private GpuTextureView smooth(SmoothPass p, GpuTextureView src, int shownW, int shownH) {
        return smooth(p, src, shownW, shownH, null);
    }

    private GpuTextureView smooth(SmoothPass p, GpuTextureView src, int shownW, int shownH, GpuTextureView frame) {
        if (src == null || !PixelArt.applies(engine.video(), src.getWidth(0), src.getHeight(0), shownW, shownH)) {
            return src;
        }
        final int w = src.getWidth(0), h = src.getHeight(0);
        final GpuTextureView s = p.render(src, w, h, shownW, shownH, frame);
        return s != null ? s : src;
    }

    private GpuTextureView smoothedLevel(GpuTextureView level, int shownW, int shownH, GpuTextureView frameOver) {
        return smooth(smoothLevel, level, shownW, shownH, frameOver != null && LevelTarget.smoothThroughFrame(level.getWidth(0),
            level.getHeight(0), frameOver.getWidth(0), frameOver.getHeight(0)) ? frameOver : null);
    }

    private static void blit(GuiGraphicsExtractor g, GpuTextureView view, int x, int y, int w, int h) {
        g.blit(view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST), x, y, x + w, y + h, 0.0f, 1.0f, 0.0f, 1.0f);
    }

    private static void worldUnderBlack(GuiGraphicsExtractor g) {
        final MarineLens.Rect r = MarineView.frameRect();
        if (r != null) {
            g.fill(r.x(), r.y(), r.x() + r.w(), r.y() + r.h(), 0xFF000000);
        }
    }

    private void chat(WoofEngine.Frame f, Snapshot snap) {
        final DoomChat c = MarineChat.CHAT;
        final List<DoomChat.Line> log = MarineChat.log();
        hearNew(log);
        final List<DoomChat.Line> lines = DoomChat.shown(log, MarineChat.now(), c.isOpen());
        final String typed = c.isOpen() ? c.typed() : null;
        if (f.hud() == null || snap == null || snap.menuActive || MarineConsole.shown() || (lines.isEmpty() && typed == null)) {
            chat = null;
            chatKey = 0;
            return;
        }
        final boolean cursor = ((System.nanoTime() * 35 / 1_000_000_000L) & 16) != 0;
        final boolean inLevel = snap.gamestate == Snapshot.GS_LEVEL;
        final int key = Objects.hash(lines, typed, cursor, inLevel, Arrays.hashCode(f.hud()));
        if (chat != null && key == chatKey) {
            return;
        }
        chat = ChatRaster.draw(engine.hudFont(), lines, typed, cursor, f.hud(), inLevel);
        chatKey = key == 0 ? 1 : key;
    }

    private void hearNew(List<DoomChat.Line> log) {
        final var p = Minecraft.getInstance().player;
        final String own = p == null ? "" : p.getName().getString() + ": ";
        boolean heard = false;
        int newest = heardUpTo;
        for (DoomChat.Line l : log) {
            if (l.addedTick() <= heardUpTo) {
                break;
            }
            newest = Math.max(newest, l.addedTick());
            if (l.fromPlayer() && !l.text().startsWith(own)) {
                heard = true;
            }
        }
        heardUpTo = newest;
        if (heard) {
            engine.chatSound();
        }
    }

    private void fillShades(GuiGraphicsExtractor g, int[] shades, int from, int to, int x, int y, int destW, int destH) {
        if (to <= from) {
            return;
        }
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale((float) destW / frameW0, (float) destH / frameH0);
        for (int i = from; i < to && i * 4 + 3 < shades.length; i++) {
            g.fill(shades[i * 4], shades[i * 4 + 1], shades[i * 4] + shades[i * 4 + 2], shades[i * 4 + 1] + shades[i * 4 + 3],
                HudLayer.MENU_SHADE_FILL);
        }
        g.pose().popMatrix();
    }

    private void oldPieces(GuiGraphicsExtractor g, GpuTextureView old, WipeCut cut, int x, int y, int destW, int destH, int[] shades) {
        final var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale((float) destW / texW, (float) destH / texH);
        for (WipeCut.Piece p : cut.pieces()) {
            final int rows = p.y1() - p.y0();
            g.blit(old, sampler, p.x0(), p.y0(), p.x1(), p.y1(), (float) p.x0() / texW, (float) p.x1() / texW,
                (float) p.srcY0() / texH, (float) (p.srcY0() + rows) / texH);
            final int drop = p.y0() - p.srcY0();
            for (int i = 0; shades != null && i * 4 + 3 < shades.length; i++) {
                final int x0 = Math.max(shades[i * 4], p.x0()), x1 = Math.min(shades[i * 4] + shades[i * 4 + 2], p.x1());
                final int y0 = Math.max(shades[i * 4 + 1] + drop, p.y0()), y1 = Math.min(shades[i * 4 + 1] + shades[i * 4 + 3] + drop, p.y1());
                if (x1 > x0 && y1 > y0) {
                    g.fill(x0, y0, x1, y1, HudLayer.MENU_SHADE_FILL);
                }
            }
        }
        g.pose().popMatrix();
    }

    private void upload(WoofEngine.Frame f, Snapshot hole, WipeCut cut, boolean chatOnly) {
        if (texture == null || texW != f.width() || texH != f.height()) {
            if (texture != null) {
                texture.close();
            }
            texW = f.width();
            texH = f.height();
            texture = new DynamicTexture("latte-doom frame", texW, texH, true);
            Minecraft.getInstance().getTextureManager().register(FRAME, texture);
            uploadedSerial = -1;
        }
        if (uploadedSerial != -1 && uploadedChat == chatKey && uploadedChatOnly == chatOnly
            && (chatOnly || f.serial() == uploadedSerial && uploadedHole == (hole != null))) {
            return;
        }
        uploadedHole = hole != null;
        uploadedChat = chatKey;
        uploadedChatOnly = chatOnly;
        final var pixels = texture.getPixels();
        if (pixels == null) {
            return;
        }
        final byte[] fb = f.pixels();
        final byte[] pal = f.palette();
        final int[] abgr = new int[256];
        for (int i = 0; i < 256; i++) {
            abgr[i] = 0xFF000000 | ((pal[i * 3 + 2] & 0xFF) << 16) | ((pal[i * 3 + 1] & 0xFF) << 8) | (pal[i * 3] & 0xFF);
        }
        final int n = texW * texH;
        if (converted == null || converted.length != n) {
            converted = new int[n];
        }
        for (int i = 0; i < n; i++) {
            converted[i] = chatOnly ? 0 : abgr[fb[i] & 0xFF];
        }
        if (hole != null && !chatOnly) {
            HudLayer.punchHole(fb, texW, texH, hole, engine.sentinel(), f.viewCleared(), converted);
        }
        if (cut != null) {
            cut.punch(fb, texW, (byte) engine.oldViewMarker(), converted);
        }
        if (chat != null) {
            ChatRaster.stamp(chat, converted, texW, texH, abgr);
        }
        final MemorySegment dst = MemorySegment.ofAddress(pixels.getPointer())
            .reinterpret((long) n * 4);
        MemorySegment.copy(converted, 0, dst, ValueLayout.JAVA_INT_UNALIGNED, 0, n);
        texture.upload();
        uploadedSerial = f.serial();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        ConsoleInput.sawKey(event, MarineChat.CHAT.isOpen() && !MarineConsole.CONSOLE.accepting());
        if (MarineConsole.CONSOLE.accepting()) {
            return ConsoleInput.keyPressed(event);
        }
        if (MarineChat.CHAT.isOpen()) {
            return chatLineKey(event);
        }
        if (LatteDoomClient.isConsoleKey(event)) {
            if (!engine.running()) {
                onClose();
                return true;
            }
            releaseHeld();
            MarineConsole.open();
            ConsoleInput.opened();
            return true;
        }
        if (event.key() == GLFW.GLFW_KEY_F12) {
            Woof.setSoftware(Woof.hardware());
            displayRate();
            return true;
        }
        final Snapshot s = engine.snapshot();
        final boolean menu = s != null && s.menuActive;
        final int key = KeyTable.map(event.key());
        final int ch = key > 0 && key < 128 ? key : 0;
        if (!menu && !MarineChat.CHEATS.continues(ch)) {
            if (LatteDoomClient.switchKey(event)) {
                return true;
            }
            final Options o = Minecraft.getInstance().options;
            if (o.keyChat.matches(event) || o.keyCommand.matches(event)) {
                releaseHeld();
                MarineChat.open(o.keyCommand.matches(event) ? "/" : "");
                swallowChar = true;
                return true;
            }
        }
        if (LatteDoomClient.pickerKeyOnDoomScreen(event)) {
            return true;
        }
        if (!menu && (ReplayView.key(event) || DemoBar.key(event))) {
            return true;
        }
        if (key != 0) {
            heldKeys.add(key);
            engine.nativeApi().postKey(key, true, ch);
            if (s != null && s.gamestate == Snapshot.GS_LEVEL && !menu && reachesCheats(event.key())) {
                MarineChat.CHEATS.feed(ch);
            }
        }
        return true;
    }

    private static boolean reachesCheats(int glfw) {
        return glfw != GLFW.GLFW_KEY_ESCAPE && glfw != GLFW.GLFW_KEY_ENTER && glfw != GLFW.GLFW_KEY_KP_ENTER
            && !(glfw >= GLFW.GLFW_KEY_F1 && glfw <= GLFW.GLFW_KEY_F25) && glfw != GLFW.GLFW_KEY_MINUS && glfw != GLFW.GLFW_KEY_EQUAL;
    }

    private boolean chatLineKey(KeyEvent event) {
        final DoomChat c = MarineChat.CHAT;
        switch (event.key()) {
            case GLFW.GLFW_KEY_ESCAPE -> c.close();
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> MarineChat.send();
            case GLFW.GLFW_KEY_BACKSPACE -> c.backspace();
            case GLFW.GLFW_KEY_UP -> c.history(-1);
            case GLFW.GLFW_KEY_DOWN -> c.history(1);
            default -> {
                if (event.isPaste()) {
                    Minecraft.getInstance().keyboardHandler.getClipboard().codePoints().forEach(c::type);
                }
            }
        }
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        ConsoleInput.keyReleased(event);
        ReplayView.release(event);
        final int key = KeyTable.map(event.key());
        if (key != 0 && heldKeys.remove(key)) {
            engine.nativeApi().postKey(key, false, 0);
        }
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        final int c = ConsoleInput.filter(event);
        if (c < 0) {
            return true;
        }
        if (MarineConsole.CONSOLE.accepting()) {
            ConsoleInput.typed(c);
            return true;
        }
        if (MarineChat.CHAT.isOpen()) {
            if (swallowChar) {
                swallowChar = false;
            } else {
                MarineChat.CHAT.type(c);
            }
            return true;
        }
        swallowChar = false;
        if (c > 0 && c < 128) {
            engine.nativeApi().postText(c);
        }
        return true;
    }

    @Override
    public void mouseMoved(double x, double y) {
        if (MarineConsole.shown()) {
            lastMouseX = Double.NaN;
            return;
        }
        if (menuPointer) {
            engine.nativeApi().postMouseState((float) ((x - frameX) / frameW), (float) ((y - frameY) / frameH), frameChanged);
            frameChanged = false;
            lastMouseX = Double.NaN;
            return;
        }
        if (Double.isNaN(lastMouseX)) {
            lastMouseX = x;
            lastMouseY = y;
            return;
        }
        final double scale = Minecraft.getInstance().getWindow().getGuiScale();
        final double dx = (x - lastMouseX) * scale, dy = (y - lastMouseY) * scale;
        lastMouseX = x;
        lastMouseY = y;
        if ((dx != 0 || dy != 0) && !ReplayView.look(dx, dy)) {
            DemoBar.mouse();
            engine.nativeApi().postMouseMove((float) dx, (float) dy);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (MarineConsole.shown()) {
            if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                MarineConsole.close();
            }
            return true;
        }
        heldButtons.add(KeyTable.button(event.button()));
        engine.nativeApi().postMouseButton(KeyTable.button(event.button()), true);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        heldButtons.remove(KeyTable.button(event.button()));
        engine.nativeApi().postMouseButton(KeyTable.button(event.button()), false);
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (MarineConsole.shown()) {
            ConsoleInput.scrolled(scrollY);
            return true;
        }
        final int wheel = KeyTable.wheel(scrollX, scrollY);
        if (wheel >= 0) {
            engine.nativeApi().postMouseButton(wheel, true);
        }
        return true;
    }
}
