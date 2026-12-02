package com.blackwithersteve.lattedoom.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

public final class DoomChat {
    public enum Tone { MESSAGE, PLAYER, GREY, GOLD, WARNING }

    public record Line(String text, Tone tone, int addedTick, boolean fromPlayer) {
    }

    public static final int SHOWN_TICKS = 200, SHOWN_CLOSED = 4, SHOWN_OPEN = 8, MOST_TYPED = 256;

    private final StringBuilder typed = new StringBuilder();
    private boolean open;
    private List<String> history = List.of();
    private int historyAt;
    private String draft = "";

    public synchronized void open(String initial, List<String> recent) {
        open = true;
        typed.setLength(0);
        typed.append(initial);
        history = List.copyOf(recent);
        historyAt = history.size();
    }

    public synchronized void close() {
        open = false;
        typed.setLength(0);
    }

    public synchronized boolean isOpen() {
        return open;
    }

    public synchronized String typed() {
        return typed.toString();
    }

    // Minecraft's chat characters only: a server kicks for others
    public synchronized void type(int codepoint) {
        if (!open || codepoint < 32 || codepoint == 127 || codepoint == 0xA7 || typed.length() >= MOST_TYPED) {
            return;
        }
        typed.appendCodePoint(codepoint);
    }

    public synchronized void backspace() {
        if (open && typed.length() > 0) {
            typed.setLength(typed.offsetByCodePoints(typed.length(), -1));
        }
    }

    public synchronized String submit() {
        final String s = typed.toString().strip().replaceAll("\\s+", " ");
        close();
        return s.isEmpty() ? null : s.substring(0, Math.min(s.length(), MOST_TYPED));
    }

    public synchronized void history(int step) {
        if (!open) {
            return;
        }
        final int at = Math.max(0, Math.min(history.size(), historyAt + step));
        if (at == historyAt) {
            return;
        }
        if (historyAt == history.size()) {
            draft = typed.toString();
        }
        historyAt = at;
        typed.setLength(0);
        typed.append(at == history.size() ? draft : history.get(at));
    }

    public static List<Line> shown(List<Line> newestFirst, int nowTick, boolean open) {
        final List<Line> out = new ArrayList<>();
        final int most = open ? SHOWN_OPEN : SHOWN_CLOSED;
        for (int i = 0; i < newestFirst.size() && out.size() < most; i++) {
            final Line l = newestFirst.get(i);
            if (!open && nowTick - l.addedTick() >= SHOWN_TICKS) {
                break;
            }
            out.add(0, l);
        }
        return out;
    }

    public static String doomStyle(String text) {
        if (text.startsWith("<")) {
            final int close = text.indexOf("> ");
            if (close > 1) {
                return text.substring(1, close) + ": " + text.substring(close + 2);
            }
        }
        return text;
    }

    public static List<String> wrap(String rest, int width, IntUnaryOperator glyph) {
        final List<String> out = new ArrayList<>();
        while (!rest.isEmpty()) {
            int w = 0, cut = rest.length(), lastSpace = -1;
            for (int i = 0; i < rest.length(); i++) {
                final char ch = rest.charAt(i);
                if (ch == ' ') {
                    lastSpace = i;
                }
                w += glyph.applyAsInt(ch);
                if (w > width) {
                    cut = lastSpace > 0 ? lastSpace : Math.max(1, i);
                    break;
                }
            }
            out.add(rest.substring(0, cut));
            rest = rest.substring(cut).stripLeading();
        }
        return out;
    }
}
