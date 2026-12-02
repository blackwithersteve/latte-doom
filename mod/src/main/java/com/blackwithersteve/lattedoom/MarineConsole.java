package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.chat.DoomChat;
import com.blackwithersteve.lattedoom.console.AwayWatch;
import com.blackwithersteve.lattedoom.console.Console;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.engine.WoofNative;
import com.blackwithersteve.lattedoom.mixin.ChatLogAccess;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.StringUtil;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.UnaryOperator;

public final class MarineConsole {
    public static final Console CONSOLE = new Console();
    private static final List<String> LATTE_WORDS = List.of("help", "steve", "marine", "marineview", "showfps", "showfps_scale", "clear");

    private static final String[][] HELP = {
        {"CONSOLE"},
        {"help", "List commands"},
        {"clear", "Clear the console"},
        {"steve", "Switch to Steve"},
        {"marine", "Switch to the marine"},
        {"marineview [on|off]", "Minecraft's world in the marine's view"},
        {"showfps [0|1|2|3|4]", "Frame meter, 0 to 4 (4: the GPU's time)"},
        {"showfps_scale [0.25 to 2]", "Size of the frame meter"},
        {"MINECRAFT"},
        {"/<command>", "Minecraft command"},
        {"/latte", "start, play, wads, stop, screen, steve, marine"},
        {"WOOF"},
        {"<setting> [value]", "Show or set a Woof setting"},
        {"settings [text]", "List Woof settings"},
        {"map <MAPxx | ExMy>", "Warp to a level"},
        {"nextlevel", "Next level"},
        {"prevlevel", "Previous level"},
        {"restart", "Restart the level"},
        {"quit", "Quit Woof"},
        {"CHEATS"},
        {"iddqd", "God mode"},
        {"idkfa", "Weapons, ammo, keys and armor"},
        {"idfa", "Weapons, ammo and armor"},
        {"idk", "Keys"},
        {"idclip", "No clipping"},
        {"idspispopd", "No clipping"},
        {"idchoppers", "Chainsaw"},
        {"idbeholdv", "Invulnerability"},
        {"idbeholds", "Berserk"},
        {"idbeholdi", "Invisibility"},
        {"idbeholdr", "Radiation suit"},
        {"idbeholda", "Computer map"},
        {"idbeholdl", "Light amplification"},
        {"idbeholdh", "Health"},
        {"idbeholdm", "Mega armor"},
        {"idbehold0", "Remove power-ups"},
        {"idclev<xx>", "Warp to level xx"},
        {"idmus<xx>", "Music of level xx"},
        {"idmypos", "Show position"},
        {"iddt", "Automap: all lines, again for things"},
        {"iddst", "Automap: next secret"},
        {"iddkt", "Automap: next monster"},
        {"iddit", "Automap: next item"},
        {"buddha", "Buddha mode (hurt, never killed)"},
        {"notarget", "Monsters ignore you"},
        {"freeze", "Freeze monsters"},
        {"killem", "Kill all monsters"},
        {"spechits", "Trigger all line specials (not exits or teleporters)"},
        {"key<r|y|b><c|s>", "Toggle a key card or skull"},
        {"weap<1-9>", "Toggle a weapon"},
        {"ammo<1-4 | b>", "Toggle an ammo type, or the backpack"},
        {"skill<1-5>", "Skill of the next level"},
        {"comp<xx>", "Complevel"},
        {"fast", "Fast monsters"},
        {"smart", "Smart monsters"},
        {"tran", "Translucency"},
        {"pitch", "Pitched sounds"},
        {"ice", "Variable friction"},
        {"push", "Pushers"},
        {"nuke", "Nukage damage"},
        {"hom", "Hall of mirrors detection"},
        {"rate", "Render stats"},
        {"speed", "Speedometer"},
    };
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.ENGLISH);

    private static final AwayWatch SENT = new AwayWatch();

    private static int woofSerial, awaySeen;
    private static WoofEngine woofOf, awayOf;
    private static boolean awayRunning;
    private static GuiMessage mcNewest;
    private static boolean seeded, downSent;
    private static String mcAskedFor;
    private static CompletableFuture<Suggestions> mcPending;
    private static List<String> mcReady = List.of();

    private MarineConsole() {
    }

    public static boolean shown() {
        return CONSOLE.shown();
    }

    public static void open() {
        if (!seeded) {
            seeded = true;
            final List<String> commands = new ArrayList<>();
            for (String s : Minecraft.getInstance().gui.hud.getChat().getRecentChat()) {
                if (s.startsWith("/")) {
                    commands.add(s);
                }
            }
            CONSOLE.seed(commands);
        }
        if (!CONSOLE.accepting()) {
            sound(true);
        }
        CONSOLE.open(System.nanoTime());
    }

    public static void close() {
        if (CONSOLE.accepting()) {
            sound(false);
        }
        CONSOLE.close(System.nanoTime());
    }

    public static void hide() {
        CONSOLE.hide();
    }

    private static void sound(boolean open) {
        final WoofEngine e = LatteDoomClient.engine();
        if (e != null && e.running()) {
            e.menuSound(open);
        }
    }

    public static void frame() {
        CONSOLE.advance(System.nanoTime());
        final WoofEngine e = LatteDoomClient.engine();
        away(e);
        final boolean down = CONSOLE.active() && e != null && e.running();
        if (down != downSent && e != null && e.running()) {
            e.nativeApi().consoleSetDown(down);
            downSent = down;
        } else if (e == null || !e.running()) {
            downSent = false;
        }
        feed();
    }

    private static void away(WoofEngine e) {
        final boolean running = e != null && e.running();
        final int n = running ? e.nativeApi().get(WoofNative.CONSOLE_AWAY) : 0;
        if (running && e == awayOf && n != awaySeen || awayRunning && !running) {
            hide();
        }
        awayOf = e;
        awaySeen = n;
        awayRunning = running;
    }

    public static void tick(Minecraft mc) {
        final LocalPlayer p = mc.player;
        if (p != null && SENT.tick(mc.level, p.getX(), p.getY(), p.getZ())) {
            hide();
        }
    }

    private static String now() {
        return LocalTime.now().format(STAMP);
    }

    private static void feed() {
        final WoofEngine e = LatteDoomClient.engine();
        if (e != woofOf) {
            woofOf = e;
            woofSerial = 0;
        }
        if (e != null && e.running()) {
            for (WoofNative.ConsoleLine l : e.nativeApi().consoleLines(woofSerial, 256)) {
                woofSerial = l.serial();
                woofLine(l);
            }
        }
        final Minecraft mc = Minecraft.getInstance();
        final LocalPlayer p = mc.player;
        if (p == null) {
            return;
        }
        final List<GuiMessage> all = ((ChatLogAccess) mc.gui.hud.getChat()).lattedoom$allMessages();
        final List<GuiMessage> fresh = new ArrayList<>();
        for (GuiMessage m : all) {
            if (m == mcNewest) {
                break;
            }
            fresh.add(0, m);
        }
        if (!all.isEmpty()) {
            mcNewest = all.get(0);
        }
        for (GuiMessage m : fresh) {
            if (!p.chatAbilities().visibleMessagesFilter().test(m)) {
                continue;
            }
            final String text = StringUtil.stripColor(m.content().getString());
            if (m.source() == GuiMessageSource.PLAYER) {
                CONSOLE.add(0, Console.Kind.PLAYER, text, now());
            } else {
                CONSOLE.add(0, MarineChat.tone(m.content()) == DoomChat.Tone.WARNING ? Console.Kind.WARNING : Console.Kind.OUTPUT, text, null);
            }
        }
    }

    private static void woofLine(WoofNative.ConsoleLine l) {
        if (l.replaces() != 0) {
            CONSOLE.replace(l.replaces(), l.serial(), l.text());
            if (CONSOLE.lines().stream().anyMatch(x -> x.serial() == l.serial())) {
                return;
            }
        }
        switch (l.kind()) {
            case WoofNative.LINE_MESSAGE, WoofNative.LINE_SECRET -> CONSOLE.add(l.serial(), Console.Kind.PLAYER, l.text(), now());
            case WoofNative.LINE_LEVEL -> {
                CONSOLE.add(0, Console.Kind.DIVIDER, "", null);
                CONSOLE.add(l.serial(), Console.Kind.PLAYER, l.text(), now());
            }
            case WoofNative.LINE_ANSWER -> {
                if (l.sub() == WoofNative.ANSWER_HEADER) {
                    CONSOLE.header(l.text());
                } else if (l.sub() == WoofNative.ANSWER_ROW) {
                    final int tab = l.text().indexOf('\t');
                    CONSOLE.row(tab < 0 ? l.text() : l.text().substring(0, tab), tab < 0 ? "" : l.text().substring(tab + 1));
                } else {
                    CONSOLE.add(l.serial(), l.sub() == WoofNative.ANSWER_REFUSED || l.sub() == WoofNative.ANSWER_BADVALUE
                        ? Console.Kind.WARNING : Console.Kind.OUTPUT, l.text(), null);
                }
            }
            // VB_ERROR 1, VB_WARNING 2
            default -> CONSOLE.add(l.serial(), l.sub() == 1 || l.sub() == 2 ? Console.Kind.WARNING : Console.Kind.OUTPUT, l.text(), null);
        }
    }

    public static void enter() {
        final String s = CONSOLE.input().strip();
        if (s.isEmpty()) {
            close();
            return;
        }
        final Minecraft mc = Minecraft.getInstance();
        if (s.startsWith("/")) {
            final LocalPlayer p = mc.player;
            if (p == null) {
                return;
            }
            echo(s);
            final String cmd = StringUtil.trimChatMessage(s.replaceAll("\\s+", " "));
            mc.gui.hud.getChat().addRecentChat(cmd);
            if (!p.chatAbilities().canSendCommands()) {
                CONSOLE.add(0, Console.Kind.WARNING, p.chatAbilities().restrictions().findFirst()
                    .map(r -> r.display().getString()).orElse("Commands are not allowed."), null);
                return;
            }
            SENT.sent(mc.level, p.getX(), p.getY(), p.getZ());
            p.connection.sendCommand(cmd.substring(1));
            return;
        }
        final String word = s.split("\\s+")[0].toLowerCase(Locale.ROOT);
        if (LATTE_WORDS.contains(word)) {
            echo(s);
            switch (word) {
                case "clear" -> CONSOLE.clear();
                case "help" -> {
                    for (String[] h : HELP) {
                        if (h.length == 1) {
                            CONSOLE.header(h[0]);
                        } else {
                            CONSOLE.row(h[0], h[1]);
                        }
                    }
                }
                case "steve", "marine" -> {
                    final boolean steve = word.equals("steve");
                    final String why = steve ? LatteDoomClient.steveRefusal() : LatteDoomClient.marineRefusal();
                    if (why != null) {
                        CONSOLE.add(0, Console.Kind.WARNING, why, null);
                    } else {
                        close();
                        if (steve) {
                            LatteDoomClient.toSteve();
                        } else {
                            LatteDoomClient.toMarine();
                        }
                    }
                }
                case "marineview" -> {
                    final String[] parts = s.trim().split("\\s+");
                    final String v = parts.length > 1 ? parts[1].toLowerCase(Locale.ROOT) : "";
                    final Boolean on = v.equals("on") || v.equals("1") ? Boolean.TRUE : v.equals("off") || v.equals("0") ? Boolean.FALSE : null;
                    if (!v.isEmpty() && on == null) {
                        CONSOLE.add(0, Console.Kind.WARNING, "marineview on or off", null);
                    } else {
                        CONSOLE.add(0, Console.Kind.OUTPUT, MarineView.set(on), null);
                    }
                }
                case "showfps" -> setting(s, MeterHud::set, "showfps 0 to 4");
                case "showfps_scale" -> setting(s, MeterHud::scale, "showfps_scale 0.25 to 2");
            }
            return;
        }
        final WoofEngine e = LatteDoomClient.engine();
        if (e == null || !e.running()) {
            echo(s);
            CONSOLE.add(0, Console.Kind.WARNING, "Woof isn't running.", null);
            return;
        }
        echo(s);
        e.nativeApi().consoleSubmit(s);
    }

    private static void echo(String s) {
        CONSOLE.take();
        CONSOLE.add(0, Console.Kind.INPUT, s, null);
        CONSOLE.remember(s);
    }

    private static void setting(String s, UnaryOperator<String> set, String usage) {
        final String[] parts = s.trim().split("\\s+");
        final String answer = parts.length > 2 ? null : set.apply(parts.length > 1 ? parts[1] : "");
        CONSOLE.add(0, answer == null ? Console.Kind.WARNING : Console.Kind.OUTPUT, answer == null ? usage : answer, null);
    }

    public static List<String> candidates(String typed) {
        if (typed.startsWith("/")) {
            return minecraft(typed);
        }
        final List<String> out = new ArrayList<>();
        if (typed.contains(" ")) {
            return out;
        }
        out.addAll(LATTE_WORDS);
        final WoofEngine e = LatteDoomClient.engine();
        if (e != null && e.running()) {
            for (String n : e.consoleNames()) {
                out.add(n.substring(1));
            }
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    private static List<String> minecraft(String typed) {
        final LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return List.of();
        }
        if (!typed.equals(mcAskedFor)) {
            mcAskedFor = typed;
            mcReady = List.of();
            final CommandDispatcher<ClientSuggestionProvider> d = p.connection.getCommands();
            final StringReader r = new StringReader(typed);
            if (r.canRead() && r.peek() == '/') {
                r.skip();
            }
            final ParseResults<ClientSuggestionProvider> parse = d.parse(r, p.connection.getSuggestionsProvider());
            final CompletableFuture<Suggestions> f = d.getCompletionSuggestions(parse, typed.length());
            mcPending = f;
            f.thenAccept(sug -> {
                if (mcPending == f) {
                    final List<String> lines = new ArrayList<>();
                    for (Suggestion s : sug.getList()) {
                        lines.add(s.apply(typed));
                    }
                    mcReady = lines;
                }
            });
        }
        return mcReady;
    }
}
