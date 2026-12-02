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
    private final int[] out;

    private PickerFrame(PickerArt art, int[] out) {
        this.art = art;
        this.out = out;
    }

    public static void draw(Picker p, PickerArt art, int skullFrame, int[] out) {
        new PickerFrame(art, out).draw(p, skullFrame);
    }

    private void draw(Picker p, int skullFrame) {
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                out[y * W + x] = 0xFF000000 | art.palette[art.flat[(y % 64) * 64 + (x % 64)] & 0xFF];
            }
        }
        if (art.logo != null) {
            patch(art.logo, 98 + Math.floorDiv(125 - art.logo.width(), 2), 0, null);
        }
        if (p.demos() != null) {
            demos(p.demos(), skullFrame);
            return;
        }
        shade(6, TOP, 92, BOTTOM, 0.42);
        shade(96, TOP, 222, BOTTOM, 0.42);
        shade(226, TOP, 314, BOTTOM, 0.42);

        centred("GAME", 6, 92, 72, GOLD);
        centred("MODS", 96, 222, 72, GOLD);
        centred("LOAD ORDER", 226, 314, 72, GOLD);

        rows(p, Picker.GAMES, 22, 66, 11, 89);
        rows(p, Picker.MODS, 126, 88, 115, 219);
        if (p.column() == Picker.GAMES || p.column() == Picker.MODS) {
            final int c = p.column();
            patch(art.skull[skullFrame & 1], c == Picker.GAMES ? 2 : 97, 88 + 10 * (p.row(c) - p.top(c)) - 5, null);
        }

        loadOrder(p);

        button("DEMOS", 6, 92, p.column() == Picker.DEMOS ? WHITE : GOLD);
        if (p.playable()) {
            button("RECORD", 186, 248, p.column() == Picker.RECORD ? WHITE : GRAY);
        }
        shade(252, 182, 314, 197, 0.3);
        if (p.problem() != null) {
            problem(p.problem().toUpperCase(Locale.ROOT), 96, 152);
        }
        centred("PLAY", 252, 314, 186, !p.playable() ? DIM : p.column() == Picker.PLAY ? WHITE : RED);
        if (p.record() != null) {
            record(p.record(), skullFrame);
        }
    }

    private void button(String label, int x0, int x1, int[] tint) {
        button(label, x0, x1, 182, tint);
    }

    private void button(String label, int x0, int x1, int y, int[] tint) {
        shade(x0, y, x1, y + 15, 0.3);
        centred(label, x0, x1, y + 4, tint);
    }

    private void record(Record r, int skullFrame) {
        shade(0, 62, W, H, 0.45);
        fill(Record.X0 - 1, Record.Y0 - 1, Record.X1 + 1, Record.Y1 + 1, DIM);
        fill(Record.X0, Record.Y0, Record.X1, Record.Y1, DIALOG);
        centred("RECORD A DEMO", Record.X0, Record.X1, Record.TITLE_Y, GOLD);
        centred(fit(r.title, 260), Record.X0, Record.X1, Record.SET_Y, GRAY);
        final String[] labels = {"SKILL", "MAP", "MODE"}, values = {Record.SKILLS[r.skill()], r.map(), r.latte() ? "LATTE" : "COMPATIBLE"};
        for (int i = Record.SKILL; i <= Record.MODE; i++) {
            final int y = Record.ROW_Y[i];
            text(labels[i], Record.LABEL_X, y, GOLD);
            text("<", Record.LESS_X, y, GRAY);
            right(">", Record.MORE_X1, y, GRAY);
            centred(fit(values[i], Record.VALUE_X1 - Record.VALUE_X0), Record.VALUE_X0, Record.VALUE_X1, y, WHITE);
        }
        if (r.focus() <= Record.MODE) {
            patch(art.skull[skullFrame & 1], 30, Record.ROW_Y[r.focus()] - 5, null);
        }
        centred(fit(r.refusal != null ? r.refusal : "SAVED IN DEMOS AS " + r.name(), Record.X1 - Record.X0 - 4), Record.X0, Record.X1,
            Record.SAVED_Y, r.refusal != null ? RED : GRAY);
        button("BACK", Record.BUTTON_X[Record.BACK][0], Record.BUTTON_X[Record.BACK][1], Record.BUTTON_Y,
            r.focus() == Record.BACK ? WHITE : GOLD);
        button("START", Record.BUTTON_X[Record.START][0], Record.BUTTON_X[Record.START][1], Record.BUTTON_Y,
            r.refusal != null ? DIM : r.focus() == Record.START ? WHITE : RED);
    }

    private void fill(int x0, int y0, int x1, int y1, int[] rgb) {
        for (int y = Math.max(0, y0); y < Math.min(H, y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(W, x1); x++) {
                out[y * W + x] = 0xFF000000 | rgb[0] << 16 | rgb[1] << 8 | rgb[2];
            }
        }
    }

    private void problem(String s, int x, int most) {
        if (width(s) <= most) {
            text(s, x, 186, RED);
            return;
        }
        int cut = s.lastIndexOf(' ');
        while (cut > 0 && width(s.substring(0, cut)) > most) {
            cut = s.lastIndexOf(' ', cut - 1);
        }
        if (cut <= 0) {
            text(fit(s, most), x, 186, RED);
            return;
        }
        text(s.substring(0, cut), x, 181, RED);
        text(fit(s.substring(cut + 1), most), x, 190, RED);
    }

    private void demos(Demos d, int skullFrame) {
        shade(Demos.LIST_X0, TOP, Demos.LIST_X1, BOTTOM, 0.42);
        shade(210, TOP, 314, BOTTOM, 0.42);
        centred("DEMOS", Demos.LIST_X0, Demos.LIST_X1, 72, GOLD);
        centred("THIS DEMO", 210, 314, 72, GOLD);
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
            text(fit(Demos.name(e), 124), 34, y, tint);
            if (e.demo().valid()) {
                right(Demos.length(e.demo().tics()), 200, y, tint);
            }
        }
        for (Demos.Entry e : d.entries) {
            own |= !e.demo().builtIn();
        }
        scrollbar(204, d.entries.size(), d.top());
        if (!own) {
            centred("DROP .LMP OR .ZIP FILES", Demos.LIST_X0, Demos.LIST_X1, 158, GRAY);
            centred("HERE TO ADD YOUR DEMOS", Demos.LIST_X0, Demos.LIST_X1, 168, GRAY);
        }
        if (d.column() == Demos.LIST && d.selected() != null) {
            patch(art.skull[skullFrame & 1], 8, 88 + 10 * (d.row() - d.top()) - 5, null);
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

    private void info(Demos.Entry e) {
        final DemoFile demo = e.demo();
        if (!demo.valid()) {
            centred("WOOF CANNOT", 210, 314, 152, RED);
            centred("PLAY THIS ONE", 210, 314, 162, RED);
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
        if (width(port) > 88 - width("PORT")) {
            port = port.split(" ")[0];
        }
        final String[][] rows = {{"GAME", game}, {"MODS", modText}, {"MAP", Demos.map(e)}, {"SKILL", skill},
            {"TIME", Demos.length(demo.tics())}, {"PORT", port}};
        final int[][] tints = {e.game() == null ? RED : chosen, !lost.isEmpty() ? RED : mods.isEmpty() ? WHITE : chosen, WHITE, WHITE,
            WHITE, WHITE};
        for (int i = 0; i < rows.length; i++) {
            text(rows[i][0], 215, 88 + i * 10, GRAY);
            right(fit(rows[i][1], 88 - width(rows[i][0])), 309, 88 + i * 10, tints[i]);
        }
        if (!e.missing().isEmpty()) {
            centred("NEEDS", 210, 314, 152, RED);
            centred(fit(e.missing().get(0).toUpperCase(Locale.ROOT) + (e.missing().size() > 1 ? " +" + (e.missing().size() - 1) : ""), 100),
                210, 314, 162, RED);
        } else if (e.picked()) {
            centred(e.blocked() ? "YOUR CHOICE" : "PLAYS WITH", 210, 314, 152, e.blocked() ? RED : GRAY);
            centred(e.blocked() ? "CANNOT PLAY" : "YOUR CHOICE", 210, 314, 162, e.blocked() ? RED : GRAY);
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
            text(fit(Picker.display(f), most), x, y, on ? GREEN : GRAY);
            if (on) {
                text("*", starX, y + 1, GREEN);
            }
        }
        scrollbar(barX, list.size(), p.top(panel));
    }

    private void scrollbar(int x, int total, int first) {
        if (total <= Picker.ROWS) {
            return;
        }
        final int y0 = TOP + 3, y1 = BOTTOM - 3, span = y1 - y0;
        shade(x, y0, x + 1, y1, 0.55);
        for (int y = y0 + span * first / total; y < y0 + span * (first + Picker.ROWS) / total; y++) {
            for (int dx = -1; dx <= 0; dx++) {
                out[y * W + x + dx] = 0xFF000000 | GRAY[0] << 16 | GRAY[1] << 8 | GRAY[2];
            }
        }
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
            text(Integer.toString(i + 1), 231, y, GRAY);
            text(fit(Picker.display(order.get(i)), 66), 243, y, chosen.contains(order.get(i)) ? GREEN : BLUE);
        }
        int lines = shown;
        if (shown < order.size()) {
            text("+" + (order.size() - shown), 243, 88 + lines * 10, GRAY);
            lines++;
        }
        text(fit("OVER " + Picker.display(p.game()), 80), 231, 88 + lines * 10 + 6, GRAY);
    }

    private void shade(int x0, int y0, int x1, int y1, double amount) {
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                final int c = out[y * W + x];
                final int r = (int) (((c >> 16) & 0xFF) * amount), g = (int) (((c >> 8) & 0xFF) * amount), b = (int) ((c & 0xFF) * amount);
                out[y * W + x] = 0xFF000000 | r << 16 | g << 8 | b;
            }
        }
    }

    private void patch(DoomPatch d, int x, int y, int[] tint) {
        for (int cy = 0; cy < d.height(); cy++) {
            for (int cx = 0; cx < d.width(); cx++) {
                final int idx = d.at(cx, cy);
                final int px = x + cx, py = y + cy;
                if (idx < 0 || px < 0 || px >= W || py < 0 || py >= H) {
                    continue;
                }
                int c = art.palette[idx];
                if (tint != null) {
                    final double v = Math.max((c >> 16) & 0xFF, Math.max((c >> 8) & 0xFF, c & 0xFF)) / 255.0;
                    c = (int) (tint[0] * v) << 16 | (int) (tint[1] * v) << 8 | (int) (tint[2] * v);
                }
                out[py * W + px] = 0xFF000000 | c;
            }
        }
    }

    private DoomPatch glyph(int ch) {
        return ch == ' ' ? null : art.glyphs.get(ch);
    }

    private void text(String s, int x, int y, int[] tint) {
        final String u = s.toUpperCase(Locale.ROOT);
        for (int i = 0; i < u.length(); i++) {
            final char ch = u.charAt(i);
            final DoomPatch g = glyph(ch);
            if (g == null) {
                x += 4;
                continue;
            }
            patch(g, x, y + (".,_".indexOf(ch) >= 0 ? 7 - g.height() : ch == '-' && g.height() < 7 ? 3 : 0), tint);
            x += g.width();
        }
    }

    int width(String s) {
        final String u = s.toUpperCase(Locale.ROOT);
        int total = 0;
        for (int i = 0; i < u.length(); i++) {
            final DoomPatch g = glyph(u.charAt(i));
            total += g == null ? 4 : g.width();
        }
        return total;
    }

    private String fit(String s, int most) {
        while (width(s) > most && s.length() > 1) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    private void centred(String s, int x0, int x1, int y, int[] tint) {
        text(s, x0 + Math.floorDiv(x1 - x0 - width(s), 2), y, tint);
    }

    private void right(String s, int x1, int y, int[] tint) {
        text(s, x1 - width(s), y, tint);
    }
}
