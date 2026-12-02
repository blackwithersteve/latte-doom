package com.blackwithersteve.lattedoom.console;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

public final class Console {
    public enum Kind { INPUT, OUTPUT, WARNING, PLAYER, DIVIDER, HEADER, ROW }

    public record Entry(int serial, Kind kind, String text, String stamp, String detail, int count) {
        public String shown() {
            return count > 1 ? text + " (" + String.format(Locale.ROOT, "%,d", count) + ")" : text;
        }
    }

    // c_console.c drop and rise heights, out of 195
    static final int[] DOWN = {12, 29, 45, 60, 84, 97, 109, 120, 130, 139, 147, 154, 160, 165, 169, 173, 176, 179, 182, 184,
        186, 188, 190, 192, 194, 194, 195, 195};
    static final int[] UP = {183, 167, 150, 133, 117, 100, 83, 67, 50, 33, 17, 0};
    public static final int FULL = 195, MOST_LINES = 1000, MOST_TYPED = 256;
    private static final long FAST_NANOS = 10_000_000L, SLOW_NANOS = 16_666_667L;

    private enum Motion { HIDDEN, DROPPING, DOWN, RISING }

    private Motion motion = Motion.HIDDEN;
    private int step, height;
    private long nextStepNanos;

    private final List<Entry> lines = new ArrayList<>();
    private final StringBuilder input = new StringBuilder();
    private int caret, anchor = -1;
    private final Deque<String[]> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private final List<String> history = new ArrayList<>();
    private int historyAt = -1;
    private String draft = "";
    private int scroll;
    private List<String> tabList;
    private String tabTyped;
    private int tabAt;

    public void open(long now) {
        if (motion == Motion.DOWN || motion == Motion.DROPPING) {
            return;
        }
        motion = Motion.DROPPING;
        step = 0;
        while (step < DOWN.length - 1 && DOWN[step] <= height) {
            step++;
        }
        nextStepNanos = now;
    }

    public void close(long now) {
        if (motion == Motion.HIDDEN || motion == Motion.RISING) {
            return;
        }
        motion = Motion.RISING;
        step = 0;
        while (step < UP.length - 1 && UP[step] >= height) {
            step++;
        }
        nextStepNanos = now;
    }

    public void hide() {
        motion = Motion.HIDDEN;
        step = 0;
        height = 0;
    }

    public void advance(long now) {
        if ((motion != Motion.DROPPING && motion != Motion.RISING) || now < nextStepNanos) {
            return;
        }
        if (motion == Motion.DROPPING) {
            height = DOWN[step];
            nextStepNanos = now + (step < 16 ? FAST_NANOS : SLOW_NANOS);
            if (++step >= DOWN.length) {
                motion = Motion.DOWN;
            }
        } else {
            height = UP[step];
            nextStepNanos = now + (step < 6 ? SLOW_NANOS : FAST_NANOS);
            if (++step >= UP.length) {
                motion = Motion.HIDDEN;
                height = 0;
            }
        }
    }

    public int height() {
        return height;
    }

    public boolean shown() {
        return motion != Motion.HIDDEN;
    }

    public boolean accepting() {
        return motion == Motion.DROPPING || motion == Motion.DOWN;
    }

    public boolean active() {
        return switch (motion) {
            case DOWN -> true;
            case DROPPING -> step > 14;
            case RISING -> step < 6;
            case HIDDEN -> false;
        };
    }

    public List<Entry> lines() {
        return lines;
    }

    public void add(int serial, Kind kind, String text, String stamp) {
        if ((kind == Kind.OUTPUT || kind == Kind.PLAYER) && !text.isEmpty() && Character.isLowerCase(text.charAt(0))) {
            text = Character.toUpperCase(text.charAt(0)) + text.substring(1);
        }
        if (kind == Kind.DIVIDER && !lines.isEmpty() && lines.get(lines.size() - 1).kind() == Kind.DIVIDER) {
            return;
        }
        final Entry last = lines.isEmpty() ? null : lines.get(lines.size() - 1);
        final boolean repeat = (kind == Kind.WARNING || kind == Kind.PLAYER) && last != null && last.kind() == kind
            && last.text().equalsIgnoreCase(text);
        if (repeat) {
            lines.set(lines.size() - 1, new Entry(serial, kind, last.text(), kind == Kind.PLAYER ? stamp : last.stamp(), null,
                last.count() + 1));
            return;
        }
        push(new Entry(serial, kind, text, stamp, null, 1));
    }

    public void header(String text) {
        push(new Entry(0, Kind.HEADER, text, null, null, 1));
    }

    public void row(String name, String detail) {
        push(new Entry(0, Kind.ROW, name, null, detail, 1));
    }

    private void push(Entry e) {
        lines.add(e);
        while (lines.size() > MOST_LINES) {
            lines.remove(0);
        }
        if (scroll > 0) {
            scroll++;
        }
    }

    public void replace(int oldSerial, int newSerial, String text) {
        for (int i = lines.size() - 1; i >= 0; i--) {
            final Entry e = lines.get(i);
            if (e.serial() == oldSerial) {
                lines.set(i, new Entry(newSerial, e.kind(), text, e.stamp(), e.detail(), e.count()));
                return;
            }
        }
    }

    public void clear() {
        lines.clear();
        scroll = 0;
    }

    public int scroll() {
        return scroll;
    }

    public void scrollBy(int n) {
        scroll = Math.max(0, Math.min(Math.max(0, lines.size() - 1), scroll + n));
    }

    public String input() {
        return input.toString();
    }

    public int caret() {
        return caret;
    }

    public int[] selection() {
        return anchor < 0 || anchor == caret ? null : new int[]{Math.min(anchor, caret), Math.max(anchor, caret)};
    }

    private void remember() {
        undo.push(new String[]{input.toString(), Integer.toString(caret)});
        redo.clear();
        tabList = null;
    }

    private void deleteSelection() {
        final int[] s = selection();
        if (s != null) {
            input.delete(s[0], s[1]);
            caret = s[0];
        }
        anchor = -1;
    }

    public void type(String s) {
        final StringBuilder ok = new StringBuilder();
        s.codePoints().filter(c -> c >= 32 && c != 127 && c != 0xA7).forEach(ok::appendCodePoint);
        if (ok.isEmpty()) {
            return;
        }
        final int[] sel = selection();
        final int room = MOST_TYPED - input.length() + (sel == null ? 0 : sel[1] - sel[0]);
        if (ok.length() > room) {
            return;
        }
        remember();
        deleteSelection();
        input.insert(caret, ok);
        caret += ok.length();
        historyAt = -1;
    }

    public void backspace() {
        if (!cut() && caret > 0) {
            remember();
            input.deleteCharAt(--caret);
            anchor = -1;
        }
    }

    public void delete() {
        if (!cut() && caret < input.length()) {
            remember();
            input.deleteCharAt(caret);
            anchor = -1;
        }
    }

    private void moveTo(int at, boolean shift) {
        if (shift) {
            if (anchor < 0) {
                anchor = caret;
            }
        } else {
            anchor = -1;
        }
        caret = Math.max(0, Math.min(input.length(), at));
    }

    public void left(boolean shift) {
        final int[] s = selection();
        moveTo(!shift && s != null ? s[0] : caret - 1, shift);
    }

    public void right(boolean shift) {
        final int[] s = selection();
        moveTo(!shift && s != null ? s[1] : caret + 1, shift);
    }

    public void home(boolean shift) {
        if ((caret == 0 && !shift) || scroll > 0) {
            scroll = Math.max(0, lines.size() - 1);
            return;
        }
        moveTo(0, shift);
    }

    public void end(boolean shift) {
        if (caret == input.length() && scroll > 0 && !shift) {
            scroll = 0;
            return;
        }
        moveTo(input.length(), shift);
    }

    public void selectAll() {
        anchor = 0;
        caret = input.length();
    }

    public String selected() {
        final int[] s = selection();
        return s == null ? "" : input.substring(s[0], s[1]);
    }

    public boolean cut() {
        if (selection() == null) {
            return false;
        }
        remember();
        deleteSelection();
        return true;
    }

    public void undo() {
        travel(undo, redo);
    }

    public void redo() {
        travel(redo, undo);
    }

    private void travel(Deque<String[]> from, Deque<String[]> to) {
        if (!from.isEmpty()) {
            to.push(new String[]{input.toString(), Integer.toString(caret)});
            final String[] snap = from.pop();
            input.setLength(0);
            input.append(snap[0]);
            caret = Math.min(input.length(), Integer.parseInt(snap[1]));
            anchor = -1;
            tabList = null;
        }
    }

    public String take() {
        final String s = input.toString();
        scroll = 0;
        input.setLength(0);
        caret = 0;
        anchor = -1;
        undo.clear();
        redo.clear();
        historyAt = -1;
        tabList = null;
        return s;
    }

    public void remember(String line) {
        if (history.isEmpty() || !history.get(history.size() - 1).equals(line)) {
            history.add(line);
        }
    }

    public void seed(List<String> commands) {
        if (history.isEmpty()) {
            history.addAll(commands);
        }
    }

    public void history(int dir) {
        int at = historyAt < 0 ? history.size() : historyAt;
        if (historyAt < 0) {
            draft = input.toString();
        }
        do {
            at += dir;
        } while (at >= 0 && at < history.size() && history.get(at).equals(input.toString()));
        if (at < 0) {
            return;
        }
        historyAt = at < history.size() ? at : -1;
        input.setLength(0);
        input.append(historyAt < 0 ? draft : history.get(at));
        caret = input.length();
        anchor = -1;
        tabList = null;
    }

    public void tab(boolean back, Function<String, List<String>> candidates, boolean keepCase) {
        if (input.isEmpty() || caret != input.length()) {
            return;
        }
        if (tabList == null) {
            tabTyped = input.toString();
            final String low = tabTyped.toLowerCase(Locale.ROOT);
            tabList = candidates.apply(tabTyped).stream().filter(c -> c.toLowerCase(Locale.ROOT).startsWith(low))
                .filter(c -> !c.equalsIgnoreCase(tabTyped)).distinct().toList();
            tabAt = -1;
        }
        if (tabList.isEmpty()) {
            return;
        }
        final int next = tabAt + (back ? -1 : 1);
        if (next < 0 || next >= tabList.size()) {
            return;
        }
        tabAt = next;
        input.setLength(0);
        input.append(keepCase ? tabList.get(tabAt) : matchCase(tabList.get(tabAt), tabTyped));
        caret = input.length();
        anchor = -1;
    }

    static String matchCase(String completion, String typed) {
        final boolean upper = typed.equals(typed.toUpperCase(Locale.ROOT)), lower = typed.equals(typed.toLowerCase(Locale.ROOT));
        return upper == lower ? completion : upper ? completion.toUpperCase(Locale.ROOT) : completion.toLowerCase(Locale.ROOT);
    }

    public String ghost(Function<String, List<String>> candidates) {
        if (input.isEmpty() || caret != input.length() || tabList != null) {
            return "";
        }
        final String typed = input.toString(), low = typed.toLowerCase(Locale.ROOT);
        for (String c : candidates.apply(typed)) {
            if (c.length() > typed.length() && c.toLowerCase(Locale.ROOT).startsWith(low)) {
                return c.substring(typed.length());
            }
        }
        return "";
    }
}
