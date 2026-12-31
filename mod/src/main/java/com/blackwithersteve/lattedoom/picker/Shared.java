package com.blackwithersteve.lattedoom.picker;

import java.util.List;

public final class Shared extends ListPage {
    public static final int NEW = 1, JOIN = 2;
    static final int LIST_X0 = 22, LIST_X1 = 206;

    // needs: the file missing, null: none. other: another version of it is there
    public record Entry(int id, String name, String game, List<String> mods, String map, int skill, List<String> players, int most,
                        String needs, boolean other, boolean mine, boolean asks) {
        public boolean joinable() {
            return needs == null && !mine && players.size() < most;
        }
    }

    private List<Entry> entries;
    private boolean fresh;
    private Entry join;

    Shared(List<Entry> entries) {
        super(LIST_X0, LIST_X1, new int[][]{null, {6, 92}, {252, 314}});
        this.entries = List.copyOf(entries);
    }

    public List<Entry> entries() {
        return entries;
    }

    void update(List<Entry> now) {
        final int id = selected().id();
        entries = List.copyOf(now);
        int at = Math.min(row, entries.size() - 1);
        for (int i = 0; i < entries.size(); i++) {
            at = entries.get(i).id() == id ? i : at;
        }
        row = at;
        top = Math.max(0, Math.min(top, entries.size() - Picker.ROWS));
        show();
    }

    @Override
    int size() {
        return entries.size();
    }

    public Entry selected() {
        return entries.get(row);
    }

    @Override
    void activate() {
        if (column == NEW) {
            fresh = true;
        } else if (selected().joinable()) {
            join = selected();
        }
    }

    boolean takeNew() {
        final boolean f = fresh;
        fresh = false;
        return f;
    }

    Entry takeJoin() {
        final Entry e = join;
        join = null;
        return e;
    }
}
