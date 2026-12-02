package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.chat.CheatWatch;
import com.blackwithersteve.lattedoom.chat.DoomChat;
import com.blackwithersteve.lattedoom.mixin.ChatLogAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.StringUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

final class MarineChat {
    static final DoomChat CHAT = new DoomChat();
    static final CheatWatch CHEATS = new CheatWatch();

    private MarineChat() {
    }

    static void say(String text) {
        Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(Component.literal(text));
    }

    static int now() {
        return Minecraft.getInstance().gui.hud.getGuiTicks();
    }

    static List<DoomChat.Line> log() {
        final Minecraft mc = Minecraft.getInstance();
        final LocalPlayer p = mc.player;
        final List<DoomChat.Line> out = new ArrayList<>();
        if (p == null) {
            return out;
        }
        final Predicate<GuiMessage> visible = p.chatAbilities().visibleMessagesFilter();
        final List<GuiMessage> all = ((ChatLogAccess) mc.gui.hud.getChat()).lattedoom$allMessages();
        for (int i = 0; i < all.size() && out.size() < DoomChat.SHOWN_OPEN; i++) {
            final GuiMessage m = all.get(i);
            if (!visible.test(m)) {
                continue;
            }
            final String text = StringUtil.stripColor(m.content().getString());
            final boolean player = m.source() == GuiMessageSource.PLAYER;
            final DoomChat.Tone tone = player ? DoomChat.Tone.PLAYER : tone(m.content());
            out.add(new DoomChat.Line(player ? DoomChat.doomStyle(text) : text, tone, m.addedTime(), player));
        }
        return out;
    }

    static DoomChat.Tone tone(Component c) {
        final Optional<TextColor> colour = c.visit((Style style, String s) ->
            style.getColor() != null && !s.isEmpty() ? Optional.of(style.getColor()) : Optional.empty(), Style.EMPTY);
        if (colour.isEmpty()) {
            return DoomChat.Tone.MESSAGE;
        }
        final TextColor t = colour.get();
        if (t.equals(TextColor.YELLOW) || t.equals(TextColor.GOLD)) {
            return DoomChat.Tone.GOLD;
        }
        if (t.equals(TextColor.GRAY) || t.equals(TextColor.DARK_GRAY)) {
            return DoomChat.Tone.GREY;
        }
        if (t.equals(TextColor.RED) || t.equals(TextColor.DARK_RED)) {
            return DoomChat.Tone.WARNING;
        }
        if (t.equals(TextColor.GREEN) || t.equals(TextColor.DARK_GREEN)) {
            return DoomChat.Tone.PLAYER;
        }
        return DoomChat.Tone.MESSAGE;
    }

    static void open(String initial) {
        CHAT.open(initial, new ArrayList<>(Minecraft.getInstance().gui.hud.getChat().getRecentChat()));
    }

    static void send() {
        final String s = CHAT.submit();
        final Minecraft mc = Minecraft.getInstance();
        final LocalPlayer p = mc.player;
        if (s == null || p == null) {
            return;
        }
        mc.gui.hud.getChat().addRecentChat(s);
        if (s.startsWith("/")) {
            if (!p.chatAbilities().canSendCommands()) {
                say(restriction(p));
                return;
            }
            p.connection.sendCommand(s.substring(1));
        } else {
            if (!p.chatAbilities().canSendMessages()) {
                say(restriction(p));
                return;
            }
            p.connection.sendChat(s);
        }
    }

    private static String restriction(LocalPlayer p) {
        return p.chatAbilities().restrictions().findFirst().map(r -> r.display().getString()).orElse("chat is not allowed");
    }
}
