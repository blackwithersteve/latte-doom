package com.blackwithersteve.lattedoom.wads;

import java.util.ArrayList;
import java.util.List;

public record Wish(List<String> names, List<String> args) {

    public static Wish parse(String text) {
        final List<String> names = new ArrayList<>(), args = new ArrayList<>();
        for (String w : words(text)) {
            if (!args.isEmpty() || w.startsWith("-")) {
                args.add(w);
            } else if (!w.isEmpty()) {
                names.add(w);
            }
        }
        return new Wish(List.copyOf(names), List.copyOf(args));
    }

    static List<String> words(String text) {
        final List<String> out = new ArrayList<>();
        final StringBuilder w = new StringBuilder();
        boolean quoted = false, any = false;
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (c == '"') {
                quoted = !quoted;
                any = true;
            } else if (Character.isWhitespace(c) && !quoted) {
                if (any) {
                    out.add(w.toString());
                }
                w.setLength(0);
                any = false;
            } else {
                w.append(c);
                any = true;
            }
        }
        if (any) {
            out.add(w.toString());
        }
        return out;
    }

    public String text() {
        final StringBuilder s = new StringBuilder();
        for (List<String> part : List.of(names, args)) {
            for (String w : part) {
                s.append(s.isEmpty() ? "" : " ");
                s.append(w.chars().anyMatch(Character::isWhitespace) ? "\"" + w + "\"" : w);
            }
        }
        return s.toString();
    }
}
