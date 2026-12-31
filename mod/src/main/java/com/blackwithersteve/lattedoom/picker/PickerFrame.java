package com.blackwithersteve.lattedoom.picker;

import com.blackwithersteve.lattedoom.wads.DemoFile;
import com.blackwithersteve.lattedoom.wads.WadFile;
import com.blackwithersteve.lattedoom.wads.WadLibrary;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PickerFrame {
    public static final int W = 320, H = 200;

    static final int[] GOLD = {255, 215, 80}, GREEN = {120, 255, 120}, GRAY = {190, 190, 190}, BLUE = {130, 170, 255};
    static final int[] WHITE = {255, 255, 255}, DIM = {90, 90, 90}, DIALOG = {26, 21, 16};
    static final int[] RED = null;
    static final int TOP = 82, BOTTOM = 178;

    private final PickerArt art;
    private final DoomCanvas c;

    private PickerFrame(PickerArt art, int[] out) {
        this.art = art;
        c = new DoomCanvas(art, out);
    }

    public static void draw(Picker p, PickerArt art, int skullFrame, int[] out) {
        new PickerFrame(art, out).draw(p, skullFrame);
    }

    private void draw(Picker p, int skullFrame) {
        c.flat(art.flat);
        if (art.logo != null) {
            c.patch(art.logo, 98 + Math.floorDiv(125 - art.logo.width(), 2), 0, null);
        }
        if (p.demos() != null) {
            demos(p.demos(), skullFrame);
            return;
        }
        if (p.shared() != null) {
            shared(p.shared(), skullFrame);
            if (p.asking()) {
                ask(p);
            }
            return;
        }
        c.shade(6, TOP, 92, BOTTOM, 0.42);
        c.shade(96, TOP, 222, BOTTOM, 0.42);
        c.shade(226, TOP, 314, BOTTOM, 0.42);

        c.centred("GAME", 6, 92, 72, GOLD);
        c.centred("MODS", 96, 222, 72, GOLD);
        c.centred("LOAD ORDER", 226, 314, 72, GOLD);

        rows(p, Picker.GAMES, 22, 66, 11, 89);
        rows(p, Picker.MODS, 126, 88, 115, 219);
        if (p.column() == Picker.GAMES || p.column() == Picker.MODS) {
            final int col = p.column();
            c.patch(art.skull[skullFrame & 1], col == Picker.GAMES ? 2 : 97, 88 + 10 * (p.row(col) - p.top(col)) - 5, null);
        }

        loadOrder(p);

        button("DEMOS", 6, 92, p.column() == Picker.DEMOS ? WHITE : GOLD);
        if (p.playable()) {
            button(p.sharedRun() ? "GAMES" : "RECORD", 186, 248, p.column() == Picker.RECORD ? WHITE : p.sharedRun() ? GOLD : GRAY);
        }
        c.shade(252, 182, 314, 197, 0.3);
        if (p.problem() != null) {
            problem(p.problem().toUpperCase(Locale.ROOT), 96, 152);
        }
        c.centred("PLAY", 252, 314, 186, !p.playable() ? DIM : p.column() == Picker.PLAY ? WHITE : RED);
        if (p.record() != null) {
            record(p.record(), skullFrame);
        }
        if (p.asking()) {
            ask(p);
        }
    }

    private void ask(Picker p) {
        c.shade(0, 62, W, H, 0.45);
        c.fill(Picker.ASK_X0 - 1, Picker.ASK_Y0 - 1, Picker.ASK_X1 + 1, Picker.ASK_Y1 + 1, DIM);
        c.fill(Picker.ASK_X0, Picker.ASK_Y0, Picker.ASK_X1, Picker.ASK_Y1, DIALOG);
        c.centred("PLAY AS", Picker.ASK_X0, Picker.ASK_X1, Picker.ASK_TITLE_Y, GOLD);
        final String[] labels = {"MARINE", "STEVE"};
        for (int b = Picker.MARINE; b <= Picker.STEVE; b++) {
            c.button(labels[b], Picker.ASK_X[b][0], Picker.ASK_X[b][1], Picker.ASK_BUTTON_Y, p.who() == b ? RED : WHITE);
        }
    }

    private void button(String label, int x0, int x1, int[] tint) {
        c.button(label, x0, x1, 182, tint);
    }

    private void record(Record r, int skullFrame) {
        c.shade(0, 62, W, H, 0.45);
        c.fill(Record.X0 - 1, Record.Y0 - 1, Record.X1 + 1, Record.Y1 + 1, DIM);
        c.fill(Record.X0, Record.Y0, Record.X1, Record.Y1, DIALOG);
        c.centred("RECORD A DEMO", Record.X0, Record.X1, Record.TITLE_Y, GOLD);
        c.centred(c.fit(r.title, 260), Record.X0, Record.X1, Record.SET_Y, GRAY);
        final String[] labels = {"SKILL", "MAP", "MODE"}, values = {Record.SKILLS[r.skill()], r.map(), r.latte() ? "LATTE" : "COMPATIBLE"};
        for (int i = Record.SKILL; i <= Record.MODE; i++) {
            final int y = Record.ROW_Y[i];
            c.text(labels[i], Record.LABEL_X, y, GOLD);
            c.text("<", Record.LESS_X, y, GRAY);
            c.right(">", Record.MORE_X1, y, GRAY);
            c.centred(c.fit(values[i], Record.VALUE_X1 - Record.VALUE_X0), Record.VALUE_X0, Record.VALUE_X1, y, WHITE);
        }
        if (r.focus() <= Record.MODE) {
            c.patch(art.skull[skullFrame & 1], 30, Record.ROW_Y[r.focus()] - 5, null);
        }
        c.centred(c.fit(r.refusal != null ? r.refusal : "SAVED IN DEMOS AS " + r.name(), Record.X1 - Record.X0 - 4), Record.X0, Record.X1,
            Record.SAVED_Y, r.refusal != null ? RED : GRAY);
        c.button("BACK", Record.BUTTON_X[Record.BACK][0], Record.BUTTON_X[Record.BACK][1], Record.BUTTON_Y,
            r.focus() == Record.BACK ? WHITE : GOLD);
        c.button("START", Record.BUTTON_X[Record.START][0], Record.BUTTON_X[Record.START][1], Record.BUTTON_Y,
            r.refusal != null ? DIM : r.focus() == Record.START ? WHITE : RED);
    }

    private void problem(String s, int x, int most) {
        if (c.width(s) <= most) {
            c.text(s, x, 186, RED);
            return;
        }
        int cut = s.lastIndexOf(' ');
        while (cut > 0 && c.width(s.substring(0, cut)) > most) {
            cut = s.lastIndexOf(' ', cut - 1);
        }
        if (cut <= 0) {
            c.text(c.fit(s, most), x, 186, RED);
            return;
        }
        c.text(s.substring(0, cut), x, 181, RED);
        c.text(c.fit(s.substring(cut + 1), most), x, 190, RED);
    }

    private void demos(Demos d, int skullFrame) {
        c.shade(Demos.LIST_X0, TOP, Demos.LIST_X1, BOTTOM, 0.42);
        c.shade(210, TOP, 314, BOTTOM, 0.42);
        c.centred("DEMOS", Demos.LIST_X0, Demos.LIST_X1, 72, GOLD);
        c.centred("THIS DEMO", 210, 314, 72, GOLD);
        boolean own = false;
        for (int i = 0; i < Picker.ROWS; i++) {
            final int r = d.top() + i;
            if (r >= d.entries.size()) {
                break;
            }
            final Demos.Entry e = d.entries.get(r);
            int[] tint = e.demo().builtIn() ? BLUE : !e.watchable() ? DIM : e.demo().replay() ? GOLD : GRAY;
            if (r == d.row() && (tint == GRAY || tint == GOLD)) {
                tint = GREEN;
            }
            final int y = 88 + i * 10;
            c.text(c.fit(Demos.name(e), 124), 34, y, tint);
            if (e.demo().valid()) {
                c.right(Demos.length(e.demo().tics()), 200, y, tint);
            }
        }
        for (Demos.Entry e : d.entries) {
            own |= !e.demo().builtIn();
        }
        scrollbar(204, d.entries.size(), d.top());
        if (!own) {
            c.centred("DROP .LMP OR .ZIP FILES", Demos.LIST_X0, Demos.LIST_X1, 158, GRAY);
            c.centred("HERE TO ADD YOUR DEMOS", Demos.LIST_X0, Demos.LIST_X1, 168, GRAY);
        }
        if (d.column() == Demos.LIST && d.selected() != null) {
            c.patch(art.skull[skullFrame & 1], 8, 88 + 10 * (d.row() - d.top()) - 5, null);
        }
        final Demos.Entry e = d.selected();
        if (e != null) {
            info(e);
        }
        final boolean can = e != null && e.watchable();
        button("BACK", 6, 92, d.column() == Demos.BACK ? WHITE : GOLD);
        button("FOLDER", 186, 248, d.column() == Demos.FOLDER ? WHITE : GRAY);
        button("WATCH", 252, 314, !can ? DIM : d.column() == Demos.WATCH ? WHITE : RED);
    }

    private void shared(Shared g, int skullFrame) {
        c.shade(Shared.LIST_X0, TOP, Shared.LIST_X1, BOTTOM, 0.42);
        c.shade(210, TOP, 314, BOTTOM, 0.42);
        c.centred("GAMES", Shared.LIST_X0, Shared.LIST_X1, 72, GOLD);
        c.centred("THIS GAME", 210, 314, 72, GOLD);
        for (int i = 0; i < Picker.ROWS && g.top() + i < g.size(); i++) {
            final Shared.Entry e = g.entries().get(g.top() + i);
            final int[] tint = e.needs() != null || e.players().size() >= e.most() ? DIM : g.top() + i == g.row() ? GREEN : GRAY;
            c.text(c.fit(e.name().toUpperCase(Locale.ROOT), 124), 34, 88 + i * 10, tint);
            c.right(e.players().size() + "/" + e.most(), 200, 88 + i * 10, tint);
        }
        scrollbar(204, g.size(), g.top());
        if (g.column() == Shared.LIST) {
            c.patch(art.skull[skullFrame & 1], 8, 88 + 10 * (g.row() - g.top()) - 5, null);
        }
        final Shared.Entry e = g.selected();
        final boolean lacksGame = e.game().equals(e.needs());
        final String mods = e.mods().isEmpty() ? "NONE" : Demos.display(lacksGame || e.needs() == null ? e.mods().get(0) : e.needs())
            + (e.mods().size() > 1 ? " +" + (e.mods().size() - 1) : "");
        final String[][] rows = {{"GAME", Demos.display(e.game())}, {"MODS", mods}, {"MAP", e.map()}, {"SKILL",
            e.skill() < 1 || e.skill() > Demos.SKILLS.length ? "" : Demos.SKILLS[e.skill() - 1]}};
        final int[][] tints = {lacksGame ? RED : GREEN, e.needs() != null && !lacksGame ? RED : e.mods().isEmpty() ? WHITE : GREEN, WHITE, WHITE};
        for (int i = 0; i < rows.length; i++) {
            c.text(rows[i][0], 215, 88 + i * 10, GRAY);
            c.right(c.fit(rows[i][1], 88 - c.width(rows[i][0])), 309, 88 + i * 10, tints[i]);
        }
        if (e.needs() != null) {
            c.centred(e.other() ? "WRONG VERSION" : "NEEDS", 210, 314, 152, RED);
            c.centred(c.fit(e.needs().toUpperCase(Locale.ROOT), 100), 210, 314, 162, RED);
        } else {
            for (int i = 0; i < Math.min(4, e.players().size()); i++) {
                c.text(c.fit(e.players().get(i).toUpperCase(Locale.ROOT), 94), 215, 134 + i * 10, GOLD);
            }
        }
        button("NEW GAME", 6, 92, g.column() == Shared.NEW ? WHITE : GOLD);
        button("JOIN", 252, 314, !e.joinable() ? DIM : g.column() == Shared.JOIN ? WHITE : RED);
    }

    private void info(Demos.Entry e) {
        final DemoFile demo = e.demo();
        if (!demo.valid()) {
            c.centred("WOOF CANNOT", 210, 314, 152, RED);
            c.centred("PLAY THIS ONE", 210, 314, 162, RED);
            return;
        }
        final List<String> lost = new ArrayList<>(e.missing());
        final boolean gameLost = e.game() == null && !e.picked();
        if (gameLost && !lost.isEmpty()) {
            lost.remove(0);
        }
        final List<WadFile> mods = Demos.mods(e);
        final int[] chosen = e.blocked() ? RED : e.picked() ? GRAY : GREEN;
        final String game = e.game() != null ? Picker.display(e.game()) : gameLost ? Demos.display(demo.iwad()) : "NONE";
        final String modText = !lost.isEmpty() ? Demos.display(lost.get(0)) + (lost.size() > 1 ? " +" + (lost.size() - 1) : "")
            : mods.isEmpty() ? "NONE" : Picker.display(mods.get(0)) + (mods.size() > 1 ? " +" + (mods.size() - 1) : "");
        final String skill = demo.skill() < Demos.SKILLS.length ? Demos.SKILLS[demo.skill()] : Integer.toString(demo.skill() + 1);
        String port = Demos.port(demo);
        if (c.width(port) > 88 - c.width("PORT")) {
            port = port.split(" ")[0];
        }
        final String[][] rows = {{"GAME", game}, {"MODS", modText}, {"MAP", Demos.map(e)}, {"SKILL", skill},
            {"TIME", Demos.length(demo.tics())}, {"PORT", port}};
        final int[][] tints = {e.game() == null ? RED : chosen, !lost.isEmpty() ? RED : mods.isEmpty() ? WHITE : chosen, WHITE, WHITE,
            WHITE, WHITE};
        for (int i = 0; i < rows.length; i++) {
            c.text(rows[i][0], 215, 88 + i * 10, GRAY);
            c.right(c.fit(rows[i][1], 88 - c.width(rows[i][0])), 309, 88 + i * 10, tints[i]);
        }
        if (demo.steve()) {
            c.centred("STEVE REPLAY", 210, 314, 152, RED);
            c.centred("TOO OLD", 210, 314, 162, RED);
        } else if (!e.missing().isEmpty()) {
            c.centred("NEEDS", 210, 314, 152, RED);
            c.centred(c.fit(e.missing().get(0).toUpperCase(Locale.ROOT) + (e.missing().size() > 1 ? " +" + (e.missing().size() - 1) : ""), 100),
                210, 314, 162, RED);
        } else if (e.picked()) {
            c.centred(e.blocked() ? "YOUR CHOICE" : "PLAYS WITH", 210, 314, 152, e.blocked() ? RED : GRAY);
            c.centred(e.blocked() ? "CANNOT PLAY" : "YOUR CHOICE", 210, 314, 162, e.blocked() ? RED : GRAY);
        }
    }

    private void rows(Picker p, int panel, int x, int most, int starX, int barX) {
        final List<WadFile> list = p.panel(panel);
        for (int i = 0; i < Picker.ROWS; i++) {
            final int r = p.top(panel) + i;
            if (r >= list.size()) {
                break;
            }
            final WadFile f = list.get(r);
            final boolean on = panel == Picker.GAMES ? f == p.game() : p.chosen().contains(f);
            final int y = 88 + i * 10;
            c.text(c.fit(Picker.display(f), most), x, y, on ? GREEN : GRAY);
            if (on) {
                c.text("*", starX, y + 1, GREEN);
            }
        }
        scrollbar(barX, list.size(), p.top(panel));
    }

    private void scrollbar(int x, int total, int first) {
        c.scrollbar(x, TOP + 3, BOTTOM - 3, total, first, Picker.ROWS);
    }

    private void loadOrder(Picker p) {
        final WadLibrary.Plan plan = p.plan();
        if (p.game() == null) {
            return;
        }
        final List<WadFile> chosen = p.chosen();
        final List<WadFile> order = new ArrayList<>();
        if (plan != null) {
            order.addAll(plan.files());
            order.addAll(plan.patches());
        } else {
            order.addAll(chosen);
        }
        if (order.isEmpty()) {
            return;
        }
        final int shown = order.size() <= 7 ? order.size() : 6;
        for (int i = 0; i < shown; i++) {
            final int y = 88 + i * 10;
            c.text(Integer.toString(i + 1), 231, y, GRAY);
            c.text(c.fit(Picker.display(order.get(i)), 66), 243, y, chosen.contains(order.get(i)) ? GREEN : BLUE);
        }
        int lines = shown;
        if (shown < order.size()) {
            c.text("+" + (order.size() - shown), 243, 88 + lines * 10, GRAY);
            lines++;
        }
        c.text(c.fit("OVER " + Picker.display(p.game()), 80), 231, 88 + lines * 10 + 6, GRAY);
    }
}
