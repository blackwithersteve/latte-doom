package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.wads.WadFile;
import com.blackwithersteve.lattedoom.wads.WadLibrary;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

final class LatteCommands {
    static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
            ClientCommands.literal("latte")
                .executes(run(ctx -> openPicker()))
                .then(ClientCommands.literal("start")
                    .executes(run(ctx -> LatteDoomClient.start(List.of())))
                    .then(ClientCommands.argument("args", StringArgumentType.greedyString())
                        .executes(run(ctx -> LatteDoomClient.start(Launch.words(StringArgumentType.getString(ctx, "args")))))))
                .then(ClientCommands.literal("wads").executes(run(ctx -> wads())))
                .then(ClientCommands.literal("play")
                    .executes(run(ctx -> LatteDoomClient.play("")))
                    .then(ClientCommands.argument("files", StringArgumentType.greedyString())
                        .suggests((ctx, builder) -> suggestFiles(builder))
                        .executes(run(ctx -> LatteDoomClient.play(StringArgumentType.getString(ctx, "files"))))))
                .then(ClientCommands.literal("screen").executes(run(ctx -> Minecraft.getInstance().execute(LatteDoomClient::toMarine))))
                .then(ClientCommands.literal("steve").executes(run(ctx -> steve())))
                .then(ClientCommands.literal("marine").executes(run(ctx -> Minecraft.getInstance().execute(LatteDoomClient::toMarine))))
                .then(ClientCommands.literal("stop").executes(run(ctx -> LatteDoomClient.stop())))));
    }

    private static Command<FabricClientCommandSource> run(Consumer<CommandContext<FabricClientCommandSource>> action) {
        return ctx -> {
            action.accept(ctx);
            return Command.SINGLE_SUCCESS;
        };
    }

    private static void openPicker() {
        final Minecraft mc = Minecraft.getInstance();
        final boolean back = mc.gui.screen() instanceof WoofScreen && LatteDoomClient.running();
        // a task later: the chat screen closes after the command runs
        mc.execute(() -> LatteDoomClient.openPicker(back));
    }

    private static void wads() {
        final WadLibrary lib = LatteDoomClient.library();
        LatteDoomClient.chat("the library (" + lib.folders.get(0).getParent() + "):");
        for (WadFile.Kind kind : WadFile.Kind.values()) {
            final List<WadFile> of = lib.of(kind);
            if (of.isEmpty()) {
                continue;
            }
            LatteDoomClient.chat(kind == WadFile.Kind.GAME ? "games:" : kind == WadFile.Kind.MOD ? "mods:" : "patches:");
            final StringBuilder along = new StringBuilder();
            for (WadFile f : of) {
                if (lib.owner(f) != null) {
                    along.append(along.isEmpty() ? "" : ", ").append(f.name());
                    continue;
                }
                final StringBuilder line = new StringBuilder("  ").append(f.name());
                if (f.foreign() != null) {
                    line.append("  (").append(f.foreign()).append(": Woof does not run it)");
                } else if (kind != WadFile.Kind.PATCH) {
                    line.append("  ").append(f.maps() == 0 ? (f.archive() ? "archive" : "no maps: resources")
                        : f.maps() + (f.scheme() == WadFile.EPISODES ? " maps, for DOOM" : f.scheme() == WadFile.MAPS ? " maps, for DOOM II"
                        : " maps"));
                    if (f.complevel() != null) {
                        line.append(", ").append(f.complevel());
                    }
                    if (f.dehacked()) {
                        line.append(", DEHACKED inside");
                    }
                    final List<WadFile> brings = kind == WadFile.Kind.MOD ? lib.brings(f) : List.of();
                    if (!brings.isEmpty()) {
                        line.append(", brings ");
                        for (int i = 0; i < brings.size(); i++) {
                            line.append(i == 0 ? "" : " and ").append(brings.get(i).name());
                        }
                    }
                }
                LatteDoomClient.chat(line.toString());
            }
            if (!along.isEmpty()) {
                LatteDoomClient.chat("  resources that come along by themselves: " + along);
            }
        }
        LatteDoomClient.chat("/latte play <file> [more files] [woof arguments]  e.g. /latte play id1.wad -warp 5");
    }

    private static CompletableFuture<Suggestions> suggestFiles(SuggestionsBuilder builder) {
        final String typed = builder.getRemaining();
        final int space = typed.lastIndexOf(' ');
        final String word = typed.substring(space + 1).toLowerCase(Locale.ROOT);
        if (word.startsWith("-") || typed.contains(" -")) {
            return builder.buildFuture();
        }
        final SuggestionsBuilder at = builder.createOffset(builder.getStart() + space + 1);
        for (WadFile f : LatteDoomClient.library().offered()) {
            if (f.name().toLowerCase(Locale.ROOT).startsWith(word)) {
                at.suggest(f.name().chars().anyMatch(Character::isWhitespace) ? "\"" + f.name() + "\"" : f.name());
            }
        }
        return at.buildFuture();
    }

    private static void steve() {
        if (!LatteDoomClient.running() || LatteDoomClient.worldPass() == null) {
            LatteDoomClient.chat("no engine: /latte start first");
            return;
        }
        // a task later: the chat screen closes after the command runs
        Minecraft.getInstance().execute(LatteDoomClient::toSteve);
    }

    private LatteCommands() {
    }
}
