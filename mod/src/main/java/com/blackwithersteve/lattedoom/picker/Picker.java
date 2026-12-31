package com.blackwithersteve.lattedoom.picker;

import com.blackwithersteve.lattedoom.wads.DemoFile;
import com.blackwithersteve.lattedoom.wads.WadFile;
import com.blackwithersteve.lattedoom.wads.WadLibrary;
import com.blackwithersteve.lattedoom.wads.Wish;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

public final class Picker {
    public enum Key { UP, DOWN, LEFT, RIGHT, ENTER }

    public static final int GAMES = 0, MODS = 1, PLAY = 2, DEMOS = 3, RECORD = 4;
    public static final int MARINE = 0, STEVE = 1;
    public static final int ROWS = 9;

    private static final List<String> GAME_ORDER = List.of("doom2.wad", "doom.wad", "plutonia.wad", "tnt.wad", "doomu.wad",
        "udoom.wad", "doom2f.wad", "doom1.wad", "freedoom2.wad", "freedoom1.wad", "freedm.wad");

    public final WadLibrary library;
    public final List<WadFile> games, mods;
    private final Path preferred;
    private WadFile game;
    private final List<WadFile> chosen = new ArrayList<>();
    private int column = GAMES, lastPanel = GAMES;
    private final int[] row = new int[2], top = new int[2];
    private WadLibrary.Plan plan;
    private String problem;
    private List<String> wishNames;
    private Path demoDir;
    private Demos demos;
    private Demos.Entry watch;
    private boolean folder;
    private Record record, recordWanted;
    private boolean recordLatte = true;
    private static int lastWho = MARINE;
    private boolean asking, wishSteve;
    // the server's games, null: none run
    private Shared shared;
    private boolean onShared;
    private Shared.Entry joining;
    private int join;
    private int who;

    public Picker(WadLibrary library, String remembered, Path preferred) {
        this.library = library;
        this.preferred = preferred;
        final List<WadFile> g = new ArrayList<>(library.of(WadFile.Kind.GAME).stream().filter(f -> f.foreign() == null).toList());
        g.sort(Comparator.comparingInt((WadFile f) -> {
            final int i = GAME_ORDER.indexOf(f.name().toLowerCase(Locale.ROOT));
            return i < 0 ? GAME_ORDER.size() : i;
        }).thenComparing(f -> f.name().toLowerCase(Locale.ROOT)));
        games = List.copyOf(g);

        WadFile rememberedGame = null;
        final List<WadFile> offered = library.offered().stream().filter(f -> f.kind() != WadFile.Kind.GAME).toList();
        if (remembered != null) {
            for (String name : Wish.parse(remembered).names()) {
                final WadFile f = library.find(name);
                if (f == null) {
                    continue;
                }
                if (f.kind() == WadFile.Kind.GAME) {
                    rememberedGame = f;
                } else {
                    final WadFile owner = library.owner(f);
                    final WadFile m = owner != null ? owner : f;
                    if (offered.contains(m) && !chosen.contains(m)) {
                        chosen.add(m);
                    }
                }
            }
        }
        final List<WadFile> m = new ArrayList<>(chosen);
        for (WadFile f : offered) {
            if (!m.contains(f)) {
                m.add(f);
            }
        }
        mods = List.copyOf(m);

        if (rememberedGame != null && games.contains(rememberedGame)) {
            game = rememberedGame;
        } else if (!chosen.isEmpty()) {
            final WadLibrary.Plan p = library.plan(chosen.stream().map(WadFile::name).toList(), preferred);
            game = p.problem() == null && games.contains(p.game()) ? p.game() : null;
        }
        if (game == null && preferred != null) {
            for (WadFile f : games) {
                if (f.path().equals(preferred) || f.name().equalsIgnoreCase(preferred.getFileName().toString())) {
                    game = f;
                }
            }
        }
        if (game == null && !games.isEmpty()) {
            game = games.get(0);
        }
        refresh();
        if (!mods.isEmpty()) {
            column = MODS;
            lastPanel = MODS;
        } else {
            row[GAMES] = game == null ? 0 : Math.max(0, games.indexOf(game));
            show(GAMES);
        }
    }

    public WadFile game() {
        return game;
    }

    public List<WadFile> chosen() {
        return List.copyOf(chosen);
    }

    public WadLibrary.Plan plan() {
        return plan;
    }

    public String problem() {
        return problem;
    }

    public boolean playable() {
        return problem == null && game != null;
    }

    public int column() {
        return column;
    }

    public int row(int panel) {
        return row[panel];
    }

    public int top(int panel) {
        return top[panel];
    }

    public List<WadFile> panel(int panel) {
        return panel == GAMES ? games : mods;
    }

    public List<String> wishNames() {
        return wishNames;
    }

    public boolean wishSteve() {
        return wishSteve;
    }

    public boolean asking() {
        return asking;
    }

    public int who() {
        return who;
    }

    public void closeAsk() {
        asking = false;
    }

    private void ask() {
        asking = true;
        who = lastWho;
    }

    private void choose() {
        asking = false;
        lastWho = who;
        wishSteve = who == STEVE;
        if (onShared) {
            join = joining.id();
            return;
        }
        wishNames = List.copyOf(names());
    }

    private int askAt(double fx, double fy) {
        for (int b = MARINE; b <= STEVE; b++) {
            if (fx >= ASK_X[b][0] && fx < ASK_X[b][1] && fy >= ASK_BUTTON_Y && fy < ASK_BUTTON_Y + 15) {
                return b;
            }
        }
        return -1;
    }

    public Picker withShared(List<Shared.Entry> games) {
        shared(games);
        openShared();
        return this;
    }

    public void openShared() {
        onShared = shared != null;
    }

    public void shared(List<Shared.Entry> games) {
        if (games.isEmpty()) {
            asking &= !onShared;
            onShared = false;
            shared = null;
        } else if (shared == null) {
            shared = new Shared(games);
        } else {
            shared.update(games);
            if (asking && onShared && games.stream().noneMatch(g -> g.id() == joining.id() && g.joinable())) {
                asking = false;
            }
        }
    }

    public Shared shared() {
        return onShared ? shared : null;
    }

    public boolean sharedRun() {
        return shared != null;
    }

    // the game to join, 0: none
    public int takeJoin() {
        final int j = join;
        join = 0;
        return j;
    }

    private void afterShared() {
        onShared = !shared.takeNew();
        final Shared.Entry e = shared.takeJoin();
        if (e != null && e.asks()) {
            joining = e;
            ask();
        } else if (e != null) {
            join = e.id();
        }
    }

    public Picker withDemos(Path dir) {
        demoDir = dir;
        return this;
    }

    public Path demoDir() {
        return demoDir;
    }

    public Demos demos() {
        return demos;
    }

    public void openDemos(String select) {
        final List<Demos.Entry> list = new ArrayList<>();
        for (DemoFile d : Demos.scan(demoDir)) {
            list.add(Demos.resolve(d, library, this));
        }
        for (WadFile f : plan == null ? List.<WadFile>of() : plan.files()) {
            for (DemoFile d : DemoFile.builtIn(f)) {
                list.add(Demos.resolve(d, library, this));
            }
        }
        for (DemoFile d : DemoFile.builtIn(game)) {
            list.add(Demos.resolve(d, library, this));
        }
        demos = new Demos(list, select);
    }

    public void closeDemos() {
        demos = null;
        column = DEMOS;
    }

    public Record record() {
        return record;
    }

    public Picker withRecordMode(boolean latte) {
        recordLatte = latte;
        return this;
    }

    public void openRecord() {
        if (playable() && plan != null) {
            record = new Record(plan, demoDir, recordLatte);
        }
    }

    public void closeRecord() {
        record = null;
        column = RECORD;
    }

    public Record takeRecord() {
        final Record r = recordWanted;
        recordWanted = null;
        return r;
    }

    private void afterRecord() {
        if (record.takeBack()) {
            closeRecord();
        } else if (record.takeStart()) {
            recordWanted = record;
        }
    }

    public Demos.Entry takeWatch() {
        final Demos.Entry w = watch;
        watch = null;
        return w;
    }

    public boolean takeFolder() {
        final boolean f = folder;
        folder = false;
        return f;
    }

    private void afterDemos() {
        if (demos.takeBack()) {
            closeDemos();
            return;
        }
        folder |= demos.takeFolder();
        final Demos.Entry w = demos.takeWatch();
        if (w != null) {
            watch = w;
        }
    }

    public String choice() {
        return game == null ? null : new Wish(names(), List.of()).text();
    }

    public void key(Key k) {
        if (record != null) {
            record.key(k);
            afterRecord();
            return;
        }
        if (demos != null) {
            demos.key(k);
            afterDemos();
            return;
        }
        if (asking) {
            if (k == Key.ENTER) {
                choose();
            } else {
                who = k == Key.LEFT ? MARINE : k == Key.RIGHT ? STEVE : who == MARINE ? STEVE : MARINE;
            }
            return;
        }
        if (onShared) {
            shared.key(k);
            afterShared();
            return;
        }
        switch (k) {
            case UP -> {
                if (bottom()) {
                    enter(above(), panel(above()).size() - 1);
                } else if (row[column] == 0) {
                    toBottom();
                } else {
                    row[column]--;
                    show(column);
                }
            }
            case DOWN -> {
                if (bottom()) {
                    enter(above(), 0);
                } else if (row[column] + 1 >= panel(column).size()) {
                    toBottom();
                } else {
                    row[column]++;
                    show(column);
                }
            }
            case LEFT, RIGHT -> {
                final int other = column == GAMES ? MODS : GAMES;
                if (bottom()) {
                    final List<Integer> along = playable() ? List.of(DEMOS, RECORD, PLAY) : List.of(DEMOS, PLAY);
                    final int at = Math.max(0, along.indexOf(column)) + (k == Key.LEFT ? -1 : 1);
                    column = along.get(Math.max(0, Math.min(along.size() - 1, at)));
                } else if (!panel(other).isEmpty()) {
                    enter(other, row[other]);
                }
            }
            case ENTER -> activate();
        }
    }

    private boolean bottom() {
        return column == PLAY || column == DEMOS || column == RECORD;
    }

    private int above() {
        return column == DEMOS ? GAMES : lastPanel;
    }

    private void toBottom() {
        toButton(column == GAMES ? DEMOS : PLAY);
    }

    private void toButton(int b) {
        if (!bottom()) {
            lastPanel = column;
        }
        column = b;
    }

    private void enter(int panel, int r) {
        if (panel(panel).isEmpty()) {
            final int other = panel == GAMES ? MODS : GAMES;
            if (panel(other).isEmpty()) {
                column = PLAY;
                return;
            }
            panel = other;
            r = r <= 0 ? 0 : panel(other).size() - 1;
        }
        column = panel;
        lastPanel = panel;
        row[panel] = Math.max(0, Math.min(r, panel(panel).size() - 1));
        show(panel);
    }

    private void activate() {
        switch (column) {
            case GAMES -> {
                final WadFile g = cursorFile();
                if (g != null && g != game) {
                    game = g;
                    refresh();
                }
            }
            case DEMOS -> openDemos(null);
            case RECORD -> {
                if (shared != null) {
                    onShared = true;
                } else {
                    openRecord();
                }
            }
            case MODS -> {
                final WadFile m = cursorFile();
                if (m == null) {
                    return;
                }
                if (chosen.remove(m)) {
                    refresh();
                    return;
                }
                chosen.add(m);
                if (game != null && !fits(m, game)) {
                    final WadLibrary.Plan p = library.plan(List.of(m.name()), preferred);
                    if (p.problem() == null && games.contains(p.game())) {
                        game = p.game();
                    }
                }
                refresh();
            }
            default -> {
                if (playable()) {
                    ask();
                }
            }
        }
    }

    private List<String> names() {
        return Stream.concat(Stream.of(game), chosen.stream()).map(WadFile::name).toList();
    }

    private WadFile cursorFile() {
        if (bottom()) {
            return null;
        }
        final List<WadFile> list = panel(column);
        return row[column] < list.size() ? list.get(row[column]) : null;
    }

    static final int[][] PANEL_X = {{6, 92}, {96, 222}};
    static final int PLAY_X0 = 252, PLAY_X1 = 314, PLAY_Y0 = 180, PLAY_Y1 = 199, DEMOS_X0 = 6, DEMOS_X1 = 92, RECORD_X0 = 186,
        RECORD_X1 = 248;
    static final int ASK_X0 = 72, ASK_Y0 = 102, ASK_X1 = 248, ASK_Y1 = 146, ASK_TITLE_Y = 108, ASK_BUTTON_Y = 124;
    static final int[][] ASK_X = {{84, 156}, {164, 236}};

    public int[] itemAt(double fx, double fy) {
        for (int p = GAMES; p <= MODS; p++) {
            if (fx >= PANEL_X[p][0] && fx < PANEL_X[p][1] && fy >= 86 && fy < 86 + 10 * ROWS) {
                final int r = top[p] + (int) ((fy - 86) / 10);
                return r < panel(p).size() ? new int[]{p, r} : null;
            }
        }
        if (fx >= PLAY_X0 && fx < PLAY_X1 && fy >= PLAY_Y0 && fy < PLAY_Y1) {
            return new int[]{PLAY, 0};
        }
        if (fx >= DEMOS_X0 && fx < DEMOS_X1 && fy >= PLAY_Y0 && fy < PLAY_Y1) {
            return new int[]{DEMOS, 0};
        }
        if (playable() && fx >= RECORD_X0 && fx < RECORD_X1 && fy >= PLAY_Y0 && fy < PLAY_Y1) {
            return new int[]{RECORD, 0};
        }
        return null;
    }

    public boolean hover(double fx, double fy) {
        if (record != null) {
            return record.hover(fx, fy);
        }
        if (demos != null) {
            return demos.hover(fx, fy);
        }
        if (asking) {
            final int b = askAt(fx, fy);
            who = b < 0 ? who : b;
            return b >= 0;
        }
        if (onShared) {
            return shared.hover(fx, fy);
        }
        final int[] at = itemAt(fx, fy);
        if (at == null) {
            return false;
        }
        if (at[0] == PLAY || at[0] == DEMOS || at[0] == RECORD) {
            toButton(at[0]);
        } else {
            column = at[0];
            lastPanel = at[0];
            row[at[0]] = at[1];
        }
        return true;
    }

    public boolean click(double fx, double fy) {
        return click(fx, fy, false);
    }

    public boolean click(double fx, double fy, boolean twice) {
        if (record != null) {
            final boolean hit = record.click(fx, fy);
            afterRecord();
            return hit;
        }
        if (demos != null) {
            final boolean hit = demos.click(fx, fy, twice);
            afterDemos();
            return hit;
        }
        if (asking) {
            if (hover(fx, fy)) {
                choose();
            } else if (!twice && (fx < ASK_X0 || fx >= ASK_X1 || fy < ASK_Y0 || fy >= ASK_Y1)) {
                asking = false;
            }
            return true;
        }
        if (onShared) {
            final boolean hit = shared.click(fx, fy, twice);
            afterShared();
            return hit;
        }
        if (!hover(fx, fy)) {
            return false;
        }
        activate();
        return true;
    }

    public boolean scroll(double fx, double fy, double amount) {
        if (record != null) {
            return record.scroll(fx, fy, amount);
        }
        if (demos != null) {
            return demos.scroll(fx, fy, amount);
        }
        if (asking) {
            return false;
        }
        if (onShared) {
            return shared.scroll(fx, fy, amount);
        }
        for (int p = GAMES; p <= MODS; p++) {
            if (fx >= PANEL_X[p][0] && fx < PANEL_X[p][1] && fy >= PickerFrame.TOP && fy < PickerFrame.BOTTOM) {
                final int most = Math.max(0, panel(p).size() - ROWS);
                top[p] = Math.max(0, Math.min(most, top[p] - (int) Math.signum(amount)));
                row[p] = Math.max(top[p], Math.min(top[p] + ROWS - 1, row[p]));
                return true;
            }
        }
        return false;
    }

    private void show(int p) {
        if (row[p] < top[p]) {
            top[p] = row[p];
        } else if (row[p] >= top[p] + ROWS) {
            top[p] = row[p] - ROWS + 1;
        }
    }

    private void refresh() {
        problem = null;
        plan = null;
        if (game == null) {
            problem = "NO GAME";
            return;
        }
        final WadLibrary.Plan p = library.plan(names(), preferred);
        plan = p.problem() == null ? p : null;
        for (WadFile m : chosen) {
            if (!fits(m, game)) {
                problem = display(m) + " NEEDS " + (m.scheme() == WadFile.EPISODES ? "DOOM" : "DOOM II");
                return;
            }
        }
        if (p.problem() != null) {
            problem = p.problem().toUpperCase(Locale.ROOT);
        }
    }

    static boolean fits(WadFile mod, WadFile game) {
        return mod.maps() == 0 || mod.scheme() == WadFile.BOTH || game.scheme() == WadFile.BOTH || game.scheme() == WadFile.NONE
            || mod.scheme() == game.scheme();
    }

    public static String display(WadFile f) {
        return (f.kind() == WadFile.Kind.PATCH ? f.name() : f.stem()).toUpperCase(Locale.ROOT);
    }
}
