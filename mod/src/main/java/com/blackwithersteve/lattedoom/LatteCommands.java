package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.coop.Listed;
import com.blackwithersteve.lattedoom.wads.WadFile;
import com.blackwithersteve.lattedoom.wads.WadLibrary;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SharedSuggestionProvider;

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
                .then(ClientCommands.literal("games").executes(run(ctx -> games())))
                .then(ClientCommands.literal("join")
                    .then(ClientCommands.argument("game", IntegerArgumentType.integer(1))
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(Coop.games().stream().map(g -> Integer.toString(g.id())), builder))
                        .executes(run(ctx -> Coop.join(IntegerArgumentType.getInteger(ctx, "game"), false)))
                        .then(ClientCommands.literal("marine").executes(run(ctx -> Coop.join(IntegerArgumentType.getInteger(ctx, "game"), false))))
                        .then(ClientCommands.literal("steve").executes(run(ctx -> Coop.join(IntegerArgumentType.getInteger(ctx, "game"), true))))))
                .then(ClientCommands.literal("screen").executes(run(ctx -> Minecraft.getInstance().execute(LatteDoomClient::toMarine))))
                .then(ClientCommands.literal("steve").executes(run(ctx -> steve())))
                .then(ClientCommands.literal("config")
                    .then(ClientCommands.literal("reload").executes(run(ctx -> SteveConfigs.reload().forEach(Latte::chat))))
                    .then(ClientCommands.literal("look").executes(run(ctx -> SteveConfigs.look(Minecraft.getInstance()).forEach(Latte::chat))))
                    .then(ClientCommands.literal("test")
                        .then(ClientCommands.argument("name", StringArgumentType.string())
                            .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(SteveConfigs.testable(), builder))
                            .executes(run(ctx -> SteveConfigs.test(StringArgumentType.getString(ctx, "name"), 100).forEach(Latte::chat)))
                            .then(ClientCommands.argument("times", IntegerArgumentType.integer(1, 100000))
                                .executes(run(ctx -> SteveConfigs.test(StringArgumentType.getString(ctx, "name"),
                                    IntegerArgumentType.getInteger(ctx, "times")).forEach(Latte::chat)))))))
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
        final boolean back = mc.gui.screen() instanceof DoomScreen && Woof.running();
        // after the chat screen closes
        mc.execute(() -> LatteDoomClient.openPicker(back));
    }

    private static void games() {
        if (!Coop.served()) {
            Latte.chat("no DOOM games here");
            return;
        }
        if (Coop.games().isEmpty()) {
            Latte.chat("no games yet, start one with /latte play <file>");
        }
        for (Listed g : Coop.games()) {
            Latte.chat("  " + g.id() + "  " + g.name() + (g.level().isEmpty() ? "" : " " + g.level()) + "  " + g.players().size() + "/" + g.most()
                + (g.players().isEmpty() ? "" : "  " + String.join(", ", g.players())));
        }
    }

    private static void wads() {
        final WadLibrary lib = LatteDoomClient.library();
        Latte.chat("the library (" + lib.folders.get(0).getParent() + "):");
        for (WadFile.Kind kind : WadFile.Kind.values()) {
            final List<WadFile> of = lib.of(kind);
            if (of.isEmpty()) {
                continue;
            }
            Latte.chat(kind == WadFile.Kind.GAME ? "games:" : kind == WadFile.Kind.MOD ? "mods:" : "patches:");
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
                Latte.chat(line.toString());
            }
            if (!along.isEmpty()) {
                Latte.chat("  resources that come along by themselves: " + along);
            }
        }
        Latte.chat("/latte play <file> [more files] [woof arguments]  e.g. /latte play id1.wad -warp 5");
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
        if (!Woof.running() || Woof.worldPass() == null) {
            Latte.chat("no engine: /latte start first");
            return;
        }
        // after the chat screen closes
        Minecraft.getInstance().execute(LatteDoomClient::toSteve);
    }

    private LatteCommands() {
    }
}
