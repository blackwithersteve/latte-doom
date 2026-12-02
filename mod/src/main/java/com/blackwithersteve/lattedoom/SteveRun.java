package com.blackwithersteve.lattedoom;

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

import java.util.UUID;

public final class SteveRun {
    private static final Identifier BAR = Identifier.withDefaultNamespace("hud/experience_bar_background"),
        PROGRESS = Identifier.withDefaultNamespace("hud/experience_bar_progress");
    private static WoofEngine seenEngine;
    private static int serial = -1, paid;
    private static boolean altarShown;

    static void tick(Minecraft mc, WoofEngine eng, Snapshot snap) {
        final LocalPlayer p = mc.player;
        eng.nativeApi().postHostXp(p.experienceLevel);
        final int[] s = eng.runState();
        if (eng != seenEngine || s[WoofNative.RUN_SERIAL] != serial) {
            seenEngine = eng;
            serial = s[WoofNative.RUN_SERIAL];
            paid = 0;
            altarShown = false;
        }
        SteveSpoils.pact = snap.demoPlayback ? WoofNative.PACT_NONE : s[WoofNative.RUN_PACT];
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
            give(mc, levels);
        }
        if (s[WoofNative.RUN_WAITING] != 0 && !altarShown) {
            altarShown = true;
            RunScreen.open(mc, eng);
        }
    }

    private static void give(Minecraft mc, int levels) {
        final IntegratedServer server = mc.getSingleplayerServer();
        if (levels <= 0 || server == null || mc.player == null) {
            return;
        }
        final UUID id = mc.player.getUUID();
        server.execute(() -> {
            final ServerPlayer sp = server.getPlayerList().getPlayer(id);
            if (sp != null) {
                sp.giveExperienceLevels(levels);
            }
        });
    }

    static void drawBar(GuiGraphicsExtractor g, int[] at, int frameW, int frameH) {
        final WoofEngine e = LatteDoomClient.engine();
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
        g.pose().popMatrix();
    }

    private SteveRun() {
    }
}
