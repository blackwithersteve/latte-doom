package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.config.SteveLevel;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

public final class SteveRun {
    private static final Identifier BAR = Identifier.withDefaultNamespace("hud/experience_bar_background"),
        PROGRESS = Identifier.withDefaultNamespace("hud/experience_bar_progress");
    private static final int ROW = 10, ROW_STEP = 18, ROW_UP = 29;
    private static WoofEngine seenEngine;
    private static volatile int serial = -1;
    private static int paid;
    private static boolean altarShown;
    private static final List<ItemStack> PAID = new CopyOnWriteArrayList<>();

    static void tick(Minecraft mc, WoofEngine eng, Snapshot snap) {
        final LocalPlayer p = mc.player;
        eng.nativeApi().postHostXp(p.experienceLevel);
        final int[] s = eng.runState();
        if (eng != seenEngine || s[WoofNative.RUN_SERIAL] != serial) {
            seenEngine = eng;
            serial = s[WoofNative.RUN_SERIAL];
            paid = 0;
            altarShown = false;
            PAID.clear();
        }
        if (snap.demoPlayback || s[WoofNative.RUN_SHOWN] == 0) {
            return;
        }
        final int landed = s[WoofNative.RUN_LANDED] & 15 & ~paid;
        if (landed != 0) {
            int levels = 0, lines = 0;
            for (int i = 0; i < 4; i++) {
                levels += (landed >> i & 1) != 0 ? s[WoofNative.RUN_KILLS + i] : 0;
                lines += s[WoofNative.RUN_KILLS + i];
            }
            if ((landed & 8) != 0) {
                levels += Math.max(0, s[WoofNative.RUN_TOTAL] - lines);
            }
            paid |= landed;
            final SteveLevel lv = SteveConfigs.started();
            final List<SteveLevel.Reward> met = new ArrayList<>();
            for (SteveLevel.Reward r : lv == null ? List.<SteveLevel.Reward>of() : lv.rewards()) {
                if ((landed >> r.line() & 1) != 0 && r.met(s[WoofNative.RUN_PCT_KILLS], s[WoofNative.RUN_PCT_KILLS + 1],
                    s[WoofNative.RUN_PCT_KILLS + 2], s[WoofNative.RUN_UNDER_PAR] != 0)) {
                    met.add(r);
                }
            }
            give(mc, levels, lv, met);
        }
        if (s[WoofNative.RUN_WAITING] != 0 && !altarShown) {
            altarShown = true;
            RunScreen.open(mc, eng);
        }
    }

    private static void give(Minecraft mc, int levels, SteveLevel lv, List<SteveLevel.Reward> met) {
        final IntegratedServer server = mc.getSingleplayerServer();
        if ((levels <= 0 && met.isEmpty()) || server == null || mc.player == null) {
            return;
        }
        final UUID id = mc.player.getUUID();
        final int run = serial;
        server.execute(() -> {
            final ServerPlayer sp = server.getPlayerList().getPlayer(id);
            if (sp == null) {
                return;
            }
            if (levels > 0) {
                sp.giveExperienceLevels(levels);
            }
            for (SteveLevel.Reward r : met) {
                final List<ItemStack> got = SteveSpoils.paid(sp, lv, r);
                if (run == serial) {
                    PAID.addAll(got);
                }
            }
        });
    }

    static void drawBar(GuiGraphicsExtractor g, int[] at, int frameW, int frameH) {
        final WoofEngine e = Woof.engine();
        final LocalPlayer p = Minecraft.getInstance().player;
        if (e == null || p == null || frameW <= 0 || frameH <= 0) {
            return;
        }
        final int[] s = e.runState();
        if (s[WoofNative.RUN_SHOWN] == 0 || s[WoofNative.RUN_BAR_W] <= 0) {
            return;
        }
        final float sx = (float) at[2] / frameW, sy = (float) at[3] / frameH;
        g.pose().pushMatrix();
        g.pose().translate(at[0] + s[WoofNative.RUN_BAR_X] * sx, at[1] + s[WoofNative.RUN_BAR_Y] * sy);
        g.pose().scale(s[WoofNative.RUN_BAR_W] * sx / 182.0f, s[WoofNative.RUN_BAR_H] * sy / 5.0f);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, BAR, 0, 0, 182, 5);
        final int done = (int) (p.experienceProgress * 183.0f);
        if (done > 0) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, PROGRESS, 182, 5, 0, 0, 0, 0, done, 5);
        }
        int shown = 0;
        for (ItemStack stack : PAID) {
            if (shown == ROW) {
                break;
            }
            g.item(stack, shown * ROW_STEP, -ROW_UP);
            g.itemDecorations(Minecraft.getInstance().font, stack, shown * ROW_STEP, -ROW_UP);
            shown++;
        }
        g.pose().popMatrix();
    }

    private SteveRun() {
    }
}
