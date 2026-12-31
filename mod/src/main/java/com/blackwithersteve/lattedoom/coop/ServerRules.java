package com.blackwithersteve.lattedoom.coop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

// config/latte-doom/server.txt: how a server holds DOOM games
public record ServerRules(Who start, int games, int players, As as, List<String> wads, boolean keep, List<Offer> offers) {
    public enum Who { EVERYONE, OPS, NOBODY }

    public enum As { BOTH, MARINE, STEVE }

    public record Offer(String name, String wish) {
    }

    static final String TEXT = """
        # Read when the server starts
        # start=everyone     (who can start a game: everyone, ops, nobody)
        # games=8            (games at once)
        # players=4          (players in a game, up to 4)
        # as=both            (marine, steve, both)
        # wads=              (allowed WADs, commas between, empty: any)
        # keep=true          (keep a game when everyone leaves)
        # game=Name: DOOM2.WAD -skill 3 -warp 1     (always in the list, one line for each)
        """;

    public static ServerRules read(Path file) throws IOException {
        if (!Files.exists(file)) {
            Files.createDirectories(file.getParent());
            Files.writeString(file, TEXT);
        }
        return parse(Files.readAllLines(file));
    }

    static ServerRules parse(List<String> lines) {
        Who start = Who.EVERYONE;
        As as = As.BOTH;
        int games = 8, players = Relay.SEATS;
        boolean keep = true;
        List<String> wads = List.of();
        final List<Offer> offers = new ArrayList<>();
        for (String raw : lines) {
            final String line = raw.trim();
            final int eq = line.indexOf('=');
            if (line.startsWith("#") || eq < 0) {
                continue;
            }
            final String value = line.substring(eq + 1).trim(), word = value.toUpperCase(Locale.ROOT);
            switch (line.substring(0, eq).trim().toLowerCase(Locale.ROOT)) {
                case "start" -> start = one(Who.values(), word, start);
                case "as" -> as = one(As.values(), word, as);
                case "games" -> games = number(value, 1, 64, games);
                case "players" -> players = number(value, 1, Relay.SEATS, players);
                case "keep" -> keep = !word.equals("FALSE");
                case "wads" -> wads = Arrays.stream(value.split(",")).map(String::trim).filter(w -> !w.isEmpty()).toList();
                case "game" -> {
                    final int colon = value.indexOf(':');
                    if (colon > 0 && !value.substring(colon + 1).isBlank()) {
                        offers.add(new Offer(value.substring(0, colon).trim(), value.substring(colon + 1).trim()));
                    }
                }
                default -> {
                }
            }
        }
        return new ServerRules(start, games, players, as, wads, keep, List.copyOf(offers));
    }

    private static <T extends Enum<T>> T one(T[] all, String word, T otherwise) {
        return Arrays.stream(all).filter(t -> t.name().equals(word)).findFirst().orElse(otherwise);
    }

    private static int number(String text, int least, int most, int otherwise) {
        try {
            return Math.max(least, Math.min(most, Integer.parseInt(text)));
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    // the first file a game here may not use, null when it may use them all
    public String refuses(List<String> files) {
        return wads.isEmpty() ? null : files.stream().filter(f -> wads.stream().noneMatch(f::equalsIgnoreCase)).findFirst().orElse(null);
    }
}
