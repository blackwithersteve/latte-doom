package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.config.SteveLevel;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.picker.PickerArt;
import com.blackwithersteve.lattedoom.run.Altar;
import com.blackwithersteve.lattedoom.run.AltarFrame;
import com.blackwithersteve.lattedoom.run.Pact;
import com.blackwithersteve.lattedoom.run.PactFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

final class RunScreen extends FrameScreen {
    private static final Identifier BAR = Identifier.withDefaultNamespace("hud/experience_bar_background"),
        PROGRESS = Identifier.withDefaultNamespace("hud/experience_bar_progress");
    private final WoofEngine engine;
    private final PickerArt art;
    private final Altar altar;
    private final String next;
    private final SteveLevel level;
    private Pact pact, dealt;
    private int chosen; // SteveConfigs.cardId
    private boolean done;

    private RunScreen(WoofEngine engine, PickerArt art, LocalPlayer p, SteveLevel level) {
        super("Steve's altar", "run");
        this.engine = engine;
        this.art = art;
        this.level = level;
        this.altar = new Altar(SteveAltar.entries(p), p.experienceLevel);
        this.next = engine.nativeApi().runNext();
        if (!level.altarOpen) {
            pact = dealt = new Pact(hand());
        }
    }

    static void open(Minecraft mc, WoofEngine engine) {
        final PickerArt art = art(engine);
        final SteveLevel level = SteveSpoils.level;
        if (art == null || mc.player == null) {
            Latte.LOG.warn("no DOOM art for Steve's altar; the intermission goes on");
            engine.nativeApi().postRunGo(0);
            return;
        }
        if (!level.altarOpen && !cards(level)) {
            engine.nativeApi().postRunGo(0);
            return;
        }
        mc.gui.setScreen(new RunScreen(engine, art, mc.player, level));
    }

    private static boolean cards(SteveLevel level) {
        return level.dealt > 0 && !level.deck.isEmpty();
    }

    private List<Pact.Card> hand() {
        final List<Pact.Card> deck = new ArrayList<>();
        for (SteveLevel.Card c : level.deck) {
            final int id = SteveConfigs.cardId(c.key);
            if (id > 0) {
                deck.add(Pact.card(id, c));
            }
        }
        return Pact.deal(deck, level.dealt, new Random());
    }

    private static PickerArt art(WoofEngine e) {
        PickerArt a = e.iwad() == null ? null : PickerArt.of(e.iwad());
        if (a == null) {
            try {
                final Launch l = Launch.read();
                a = l.iwad == null ? null : PickerArt.of(l.iwad);
            } catch (IOException ex) {
                a = null;
            }
        }
        return a;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        final LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !engine.running()) {
            Minecraft.getInstance().gui.setScreen(null);
            return;
        }
        altar.update(SteveAltar.entries(p), p.experienceLevel);
    }

    @Override
    public void removed() {
        super.removed();
        if (!done) {
            done = true;
            engine.nativeApi().postRunGo(chosen);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        final int skull = (int) (((System.nanoTime() - openedAt) * 35 / 1_000_000_000L / 8) & 1);
        if (pact != null) {
            PactFrame.draw(pact, art, next, frame);
        } else {
            AltarFrame.draw(altar, art, skull, frame);
        }
        blitFrame(g);
        final LocalPlayer p = Minecraft.getInstance().player;
        if (pact != null) {
            return;
        }
        for (int i = 0; i < Altar.ITEM_ROWS && altar.itemTop() + i < altar.entries().size(); i++) {
            final Altar.Entry e = altar.entries().get(altar.itemTop() + i);
            final int y = Altar.ITEM_Y + i * Altar.ITEM_STEP;
            at(g, AltarFrame.ICON_X, y);
            if (e.icon() instanceof ItemStack s) {
                g.item(s, 0, 0);
                g.itemDecorations(this.font, s, 0, 0);
            } else if (p != null) {
                PlayerFaceExtractor.extractRenderState(g, p.getSkin(), 0, 0, 16);
            }
            g.pose().popMatrix();
        }
        if (p != null) {
            at(g, AltarFrame.BAR_X, AltarFrame.BAR_Y);
            g.blitSprite(RenderPipelines.GUI_TEXTURED, BAR, 0, 0, 182, 5);
            final int done = (int) (p.experienceProgress * 183.0f);
            if (done > 0) {
                g.blitSprite(RenderPipelines.GUI_TEXTURED, PROGRESS, 182, 5, 0, 0, 0, 0, done, 5);
            }
            g.pose().popMatrix();
        }
    }

    private void at(GuiGraphicsExtractor g, int fx, int fy) {
        g.pose().pushMatrix();
        if (whole) {
            final float gs = Minecraft.getInstance().getWindow().getGuiScale();
            g.pose().translate((pxLeft + fx * pxScale) / gs, (pxTop + fy * pxScale) / gs);
            g.pose().scale(pxScale / gs, pxScale / gs);
        } else {
            g.pose().translate((float) (left + fx * scale), (float) (top + fy * scale));
            g.pose().scale((float) scale, (float) scale);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        final Altar.Key k = switch (event.key()) {
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_W, GLFW.GLFW_KEY_KP_8 -> Altar.Key.UP;
            case GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_S, GLFW.GLFW_KEY_KP_2 -> Altar.Key.DOWN;
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_KP_4 -> Altar.Key.LEFT;
            case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_D, GLFW.GLFW_KEY_KP_6 -> Altar.Key.RIGHT;
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE -> Altar.Key.ENTER;
            case GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_BACKSPACE -> Altar.Key.BACK;
            default -> null;
        };
        if (k != null && pact != null) {
            pact.key(Pact.Key.valueOf(k.name()));
            act();
        } else if (k != null) {
            altar.key(k);
            act();
        }
        return true;
    }

    @Override
    public void mouseMoved(double x, double y) {
        if (pact != null) {
            pact.hover(toFrame(x, true), toFrame(y, false));
        } else {
            altar.hover(toFrame(x, true), toFrame(y, false));
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (pact != null) {
                pact.click(toFrame(event.x(), true), toFrame(event.y(), false), doubleClick);
            } else {
                altar.click(toFrame(event.x(), true), toFrame(event.y(), false), doubleClick);
            }
            act();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (pact == null) {
            altar.scroll(toFrame(x, true), toFrame(y, false), scrollY);
        }
        return true;
    }

    private void act() {
        if (pact != null) {
            if (pact.takeBack()) {
                pact = level.altarOpen ? null : pact;
                return;
            }
            final Integer took = pact.takeChoice();
            if (took != null) {
                chosen = took;
                Minecraft.getInstance().gui.setScreen(null);
            }
            return;
        }
        final Altar.Offer o = altar.takeBuy();
        if (o != null) {
            buy(altar.buySlot(), o.key());
        }
        if (altar.takeLeave()) {
            if (cards(level)) {
                pact = dealt != null ? dealt : (dealt = new Pact(hand()));
            } else {
                Minecraft.getInstance().gui.setScreen(null);
            }
        }
    }

    private void buy(int slot, String key) {
        final Minecraft mc = Minecraft.getInstance();
        final IntegratedServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) {
            return;
        }
        mc.getSoundManager().play(SimpleSoundInstance.forUI(key.equals(SteveAltar.REPAIR) ? SoundEvents.ANVIL_USE
            : SoundEvents.ENCHANTMENT_TABLE_USE, 1.0f));
        final UUID id = mc.player.getUUID();
        server.execute(() -> {
            final ServerPlayer sp = server.getPlayerList().getPlayer(id);
            final String no = sp == null ? "no player" : SteveAltar.buy(sp, slot, key);
            if (no != null) {
                Latte.LOG.info("the altar did not sell {} for slot {}: {}", key, slot, no);
            }
        });
    }
}
