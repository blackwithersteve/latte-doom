package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.coop.Net;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.List;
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
        if (snap.demoPlayback || s[WoofNative.RUN_HELD] == 0 || !Steve.on()) {
            return;
        }
        final int landed = s[WoofNative.RUN_LANDED] & 15, before = paid;
        if ((landed & ~before) != 0) {
            paid |= landed;
            Coop.say(Net.TALLY, b -> b.writeVarInt(serial).writeByte(before).writeByte(landed).writeVarInt(s[WoofNative.RUN_PCT_KILLS])
                .writeVarInt(s[WoofNative.RUN_PCT_KILLS + 1]).writeVarInt(s[WoofNative.RUN_PCT_KILLS + 2])
                .writeBoolean(s[WoofNative.RUN_UNDER_PAR] != 0));
        }
        if (s[WoofNative.RUN_WAITING] != 0 && !altarShown) {
            altarShown = true;
            RunScreen.open(mc, eng);
        }
    }

    static void paid(int run, List<ItemStack> items) {
        if (run == serial) {
            PAID.addAll(items);
        }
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
