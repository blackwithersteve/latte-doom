package com.blackwithersteve.lattedoom.config;

import com.blackwithersteve.lattedoom.config.Json.Node;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public final class SteveConfig {
    public static final String DEFAULT = "default", LUMP = "LATSTEVE", SHIPPED = "/lattedoom/steve/default.json";
    public static final int WALL = 1, FLOOR = 2, CEILING = 4;
    public static final List<String> MONSTERS = List.of("zombieman", "shotgun_guy", "chaingunner", "imp", "demon", "spectre",
        "lost_soul", "cacodemon", "hell_knight", "baron_of_hell", "arachnotron", "pain_elemental", "revenant", "mancubus",
        "arch_vile", "spider_mastermind", "cyberdemon", "wolfenstein_ss", "commander_keen");
    public static final List<String> PICKUPS = List.of("clip", "box_of_bullets", "shells", "box_of_shells", "rocket",
        "box_of_rockets", "cell", "cell_pack", "backpack", "chainsaw", "shotgun", "super_shotgun", "chaingun",
        "rocket_launcher", "plasma_rifle", "bfg9000", "other_ammo", "other_weapon");
    public static final List<String> TREES = List.of("big_tree", "burnt_tree");
    // info.h: each of MONSTERS' type, editor number and spawn health
    private static final int[][] STOCK = {{1, 3004, 20}, {2, 9, 30}, {10, 65, 70}, {11, 3001, 60}, {12, 3002, 150}, {13, 58, 150},
        {18, 3006, 100}, {14, 3005, 400}, {17, 69, 500}, {15, 3003, 1000}, {20, 68, 500}, {22, 71, 400}, {5, 66, 300},
        {8, 67, 600}, {3, 64, 700}, {19, 7, 3000}, {21, 16, 4000}, {23, 84, 50}, {24, 72, 100}};
    private static final String[] STOCK_SPRITE = {"POSS", "SPOS", "CPOS", "TROO", "SARG", "SARG", "SKUL", "HEAD", "BOS2", "BOSS",
        "BSPI", "PAIN", "SKEL", "FATT", "VILE", "SPID", "CYBR", "SSWV", "KEEN"};
    static final List<String> PARTS = List.of("loot", "skill", "level_end", "altar", "pacts", "rules");
    static final List<String> KINDS = List.of("mining", "monsters", "pickups", "trees");
    static final List<String> SURFACES = List.of("wall", "floor", "ceiling");
    static final Set<String> GIFTS = Set.of("xp", "looting", "fortune", "finds");
    private static final Set<String> ENTRY = Set.of("item", "table", "loot_table", "nothing", "count", "weight", "chance",
        "looting", "fortune", "kind");
    private static final Map<String, Set<String>> RULE = Map.of(
        "mining", Set.of("texture", "surface", "when", "add", "mineable", "block", "bulk", "drops", "finds", "find_chance"),
        "monsters", Set.of("monster", "doomednum", "sprite", "health", "when", "add", "xp", "table", "drops"),
        "pickups", Set.of("pickup", "when", "add", "table", "drops"),
        "trees", Set.of("tree", "when", "add", "table", "drops"));

    public interface Source {
        // null: no config of that name
        String read(String name) throws IOException;
    }

    static final class Entry {
        static final int ITEM = 0, TABLE = 1, LOOT_TABLE = 2, NOTHING = 3;
        int type, least = 1, most = 1;
        String name, kind;
        Table table;
        double weight = 1, chance = 1;
        boolean looting, fortune;
    }

    static final class Table {
        final String name;
        final List<Entry> entries = new ArrayList<>();
        boolean all;
        int least = 1, most = 1;
        String kind;

        Table(String name) {
            this.name = name;
        }
    }

    static final class When {
        List<Pattern> maps;
        int skills;

        boolean holds(String map, int skill) {
            return (maps == null || matches(maps, map)) && (skills == 0 || (skills >> skill & 1) != 0);
        }
    }

    static class Rule {
        Node node;
        When when;
        boolean add;
        Table table;
        List<Entry> drops = List.of();
    }

    static final class MineRule extends Rule {
        List<Pattern> textures;
        int surfaces = WALL | FLOOR | CEILING;
        boolean mineable = true;
        String block;
        Table bulk, finds;
        double findChance = -1;
    }

    static final class MonsterRule extends Rule {
        final Set<String> monsters = new HashSet<>(), sprites = new HashSet<>();
        final Set<Integer> numbers = new HashSet<>();
        int least, most;
        boolean health, keyed;
        double xp;
    }

    static final class NameRule extends Rule {
        final Set<String> names = new HashSet<>();
    }

    static final class Report {
        final List<String> out;

        Report(List<String> out) {
            this.out = out;
        }

        void add(Node at, String text) {
            if (out != null) {
                final String s = at.at() + ": " + text;
                if (!out.contains(s)) {
                    out.add(s);
                }
            }
        }
    }

    public final String name;
    public final List<String> files = new ArrayList<>();
    public final List<String> problems = new ArrayList<>();
    final Map<String, Table> tables = new LinkedHashMap<>();
    final List<MineRule> mining = new ArrayList<>();
    final List<MonsterRule> monsters = new ArrayList<>();
    final List<NameRule> pickups = new ArrayList<>(), trees = new ArrayList<>();
    final Map<String, Node> parts = new LinkedHashMap<>();
    final List<Node> cases = new ArrayList<>();
    final Set<String> kinds = new HashSet<>(GIFTS);
    private final Predicate<String> itemKnown;
    private final Report report = new Report(problems);

    private SteveConfig(String name, Predicate<String> itemKnown) {
        this.name = name;
        this.itemKnown = itemKnown;
    }

    public static String shipped() {
        try (InputStream in = SteveConfig.class.getResourceAsStream(SHIPPED)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    // a rule's name fits a monster only as DOOM made it: a WAD's changed one has none
    public static SteveLevel.Monster monster(int type, int doomednum, int health, String sprite) {
        for (int i = 0; i < STOCK.length; i++) {
            if (STOCK[i][0] == type && STOCK[i][1] == doomednum && STOCK[i][2] == health && STOCK_SPRITE[i].equals(sprite)) {
                return new SteveLevel.Monster(MONSTERS.get(i), health, doomednum, sprite);
            }
        }
        return new SteveLevel.Monster(null, health, doomednum, sprite);
    }

    // null: no such name
    public static SteveLevel.Monster stock(String name) {
        final int i = MONSTERS.indexOf(name);
        return i < 0 ? null : new SteveLevel.Monster(name, STOCK[i][2], STOCK[i][1], STOCK_SPRITE[i]);
    }

    // itemKnown: an item as /give writes it; null: items unchecked
    public static SteveConfig load(Source source, String name, Predicate<String> itemKnown) {
        final SteveConfig c = new SteveConfig(name == null ? DEFAULT : name, itemKnown);
        final List<Node> chain = new ArrayList<>(), over = new ArrayList<>();
        final Node first = c.read(source, DEFAULT, null);
        if (first != null) {
            chain.add(first);
        }
        final Set<String> seen = new HashSet<>(Set.of(DEFAULT));
        String next = c.name, from = null;
        while (next != null && seen.add(next.toLowerCase(Locale.ROOT))) {
            final Node root = c.read(source, next, from);
            if (root == null) {
                break;
            }
            over.add(0, root);
            final Node base = root.get("base");
            from = root.file;
            next = base == null ? null : base.text();
            if (base != null && next == null) {
                c.report.add(base, "\"base\" is a config's name");
            }
        }
        chain.addAll(over);
        c.build(chain);
        return c;
    }

    public static String label(String name) {
        return LUMP.equals(name) ? LUMP : name + ".json";
    }

    private Node read(Source source, String name, String from) {
        final String label = label(name);
        try {
            final String text = source.read(name);
            if (text == null) {
                problems.add(from == null ? label + ": no such config" : from + ": its base \"" + name + "\" is no config here");
                return null;
            }
            final Node root = Json.parse(text, label);
            if (root.map() == null) {
                problems.add(label + " line " + root.line + ": a config is written in { }");
                return null;
            }
            return root;
        } catch (Json.Problem e) {
            problems.add(label + " line " + e.line + ": " + e.getMessage());
        } catch (IOException e) {
            problems.add(label + ": " + e.getMessage());
        }
        return null;
    }

    private void build(List<Node> chain) {
        final Map<String, Node> rawTables = new LinkedHashMap<>();
        final Map<String, List<Node>> rawRules = new LinkedHashMap<>();
        for (String kind : KINDS) {
            rawRules.put(kind, new ArrayList<>());
        }
        for (Node root : chain) {
            files.add(root.file);
            for (Map.Entry<String, Node> e : root.map().entrySet()) {
                final String key = e.getKey();
                final Node value = e.getValue();
                if (key.equals("base")) {
                    continue;
                }
                if (key.equals("tables")) {
                    if (value.map() == null) {
                        report.add(value, "\"tables\" holds tables by name, in { }");
                    } else {
                        rawTables.putAll(value.map());
                    }
                } else if (KINDS.contains(key) || key.equals("cases")) {
                    if (value.list() == null) {
                        report.add(value, "\"" + key + "\" is a list, in [ ]");
                    } else if (key.equals("cases")) {
                        cases.addAll(value.list());
                    } else {
                        rawRules.get(key).addAll(0, value.list());
                    }
                } else if (PARTS.contains(key)) {
                    if (value.map() == null) {
                        report.add(value, "\"" + key + "\" is written in { }");
                    } else {
                        parts.put(key, Json.lay(parts.get(key), value));
                    }
                } else {
                    report.add(value, "no part is called \"" + key + "\"");
                }
            }
        }
        for (Map.Entry<String, Node> e : rawTables.entrySet()) {
            if (e.getValue().map() == null) {
                report.add(e.getValue(), "a table is written in { }");
            } else {
                tables.put(e.getKey(), new Table(e.getKey()));
            }
        }
        for (Table t : tables.values()) {
            fill(t, rawTables.get(t.name));
        }
        for (Table t : tables.values()) {
            uncoil(t, rawTables.get(t.name), new ArrayList<>());
        }
        for (Node n : rawRules.get("mining")) {
            final MineRule r = new MineRule();
            if (rule(r, n, "mining")) {
                mine(r, n);
                mining.add(r);
            }
        }
        for (Node n : rawRules.get("monsters")) {
            final MonsterRule r = new MonsterRule();
            if (rule(r, n, "monsters")) {
                monster(r, n);
                monsters.add(r);
            }
        }
        for (Node n : rawRules.get("pickups")) {
            final NameRule r = new NameRule();
            if (rule(r, n, "pickups")) {
                names(r, n.get("pickup"), PICKUPS, "no pickup is called");
                pickups.add(r);
            }
        }
        for (Node n : rawRules.get("trees")) {
            final NameRule r = new NameRule();
            if (rule(r, n, "trees")) {
                names(r, n.get("tree"), TREES, "no tree is called");
                trees.add(r);
            }
        }
        for (Node c : cases) {
            if (c.map() == null) {
                report.add(c, "a case is written in { }");
                continue;
            }
            for (String key : c.map().keySet()) {
                if (!key.equals("when") && !PARTS.contains(key)) {
                    report.add(c.get(key), "\"" + key + "\" is not known in a case");
                }
            }
            if (c.get("when") == null) {
                report.add(c, "a case says \"when\"");
            }
        }
        cases.removeIf(c -> c.map() == null);
        new SteveLevel(this, "", 4, null, List.of(), report);
        for (Node c : cases) {
            new SteveLevel(this, "", 4, null, List.of(c), report);
        }
    }

    private void fill(Table t, Node node) {
        for (String key : node.map().keySet()) {
            if (!Set.of("entries", "pick", "rolls", "kind").contains(key)) {
                report.add(node.get(key), "\"" + key + "\" is not known in a table");
            }
        }
        final Node pick = node.get("pick");
        if (pick != null) {
            if ("all".equals(pick.text())) {
                t.all = true;
            } else if (!"one".equals(pick.text())) {
                report.add(pick, "\"pick\" is \"one\" or \"all\"");
            }
        }
        final int[] rolls = range(node.get("rolls"), report);
        if (rolls != null) {
            t.least = rolls[0];
            t.most = rolls[1];
        }
        t.kind = kind(node.get("kind"), report);
        final Node entries = node.get("entries");
        if (entries != null) {
            t.entries.addAll(entries(entries, t.all, report));
        }
    }

    // a table that holds itself, however far down, loses that entry
    private void uncoil(Table t, Node node, List<Table> path) {
        path.add(t);
        t.entries.removeIf(e -> {
            if (e.type != Entry.TABLE) {
                return false;
            }
            if (path.contains(e.table)) {
                report.add(node, "table \"" + path.get(0).name + "\" holds itself");
                return true;
            }
            uncoil(e.table, node, path);
            return false;
        });
        path.remove(path.size() - 1);
    }

    List<Entry> entries(Node list, boolean all, Report report) {
        final List<Entry> out = new ArrayList<>();
        if (list.list() == null) {
            report.add(list, "entries are a list, in [ ]");
            return out;
        }
        for (Node n : list.list()) {
            final Entry e = entry(n, all, report);
            if (e != null) {
                out.add(e);
            }
        }
        return out;
    }

    private Entry entry(Node n, boolean all, Report report) {
        final Map<String, Node> m = n.map();
        if (m == null) {
            report.add(n, "an entry is written in { }");
            return null;
        }
        int said = 0;
        for (String key : m.keySet()) {
            if (!ENTRY.contains(key)) {
                report.add(m.get(key), "\"" + key + "\" is not known in an entry");
            }
            said += Set.of("item", "table", "loot_table", "nothing").contains(key) ? 1 : 0;
        }
        if (said != 1) {
            report.add(n, "an entry is one of \"item\", \"table\", \"loot_table\", \"nothing\"");
            return null;
        }
        final Entry e = new Entry();
        if (m.containsKey("item")) {
            e.name = m.get("item").text();
            if (e.name == null || e.name.isBlank()) {
                report.add(m.get("item"), "\"item\" is an item's name, as in /give");
                return null;
            }
            if (itemKnown != null && !itemKnown.test(e.name)) {
                report.add(m.get("item"), "the game has no item \"" + e.name + "\"");
                return null;
            }
        } else if (m.containsKey("table")) {
            e.type = Entry.TABLE;
            e.table = table(m.get("table"), report);
            if (e.table == null) {
                return null;
            }
        } else if (m.containsKey("loot_table")) {
            e.type = Entry.LOOT_TABLE;
            e.name = m.get("loot_table").text();
            if (e.name == null || e.name.isBlank()) {
                report.add(m.get("loot_table"), "\"loot_table\" is a loot table's name");
                return null;
            }
        } else {
            e.type = Entry.NOTHING;
        }
        final int[] count = range(m.get("count"), report);
        if (count != null) {
            e.least = count[0];
            e.most = count[1];
        }
        final Node weight = m.get("weight"), chance = m.get("chance");
        if (weight != null) {
            if (weight.number() == null || weight.number() <= 0) {
                report.add(weight, "a weight is a number over 0");
            } else {
                e.weight = weight.number();
            }
            if (all) {
                report.add(weight, "a table that gives all goes by \"chance\"");
            }
        }
        if (chance != null) {
            if (chance.number() == null || chance.number() < 0 || chance.number() > 1) {
                report.add(chance, "a chance is a number from 0 to 1");
            } else {
                e.chance = chance.number();
            }
            if (!all) {
                report.add(chance, "a table that gives one entry goes by \"weight\"");
            }
        }
        e.looting = flag(m.get("looting"), false, report);
        e.fortune = flag(m.get("fortune"), false, report);
        e.kind = kind(m.get("kind"), report);
        return e;
    }

    Table table(Node name, Report report) {
        if (name == null) {
            return null;
        }
        final Table t = name.text() == null ? null : tables.get(name.text());
        if (t == null) {
            report.add(name, "no table is called \"" + (name.text() == null ? name.value : name.text()) + "\"");
        }
        return t;
    }

    private String kind(Node n, Report report) {
        if (n == null) {
            return null;
        }
        if (n.text() == null) {
            report.add(n, "\"kind\" is a word");
            return null;
        }
        kinds.add(n.text());
        return n.text();
    }

    static boolean flag(Node n, boolean fallback, Report report) {
        if (n == null) {
            return fallback;
        }
        if (n.flag() == null) {
            report.add(n, "true or false is expected");
            return fallback;
        }
        return n.flag();
    }

    static int[] range(Node n, Report report) {
        if (n == null) {
            return null;
        }
        final List<Node> l = n.list();
        final Double a = l == null ? n.number() : l.size() == 2 ? l.get(0).number() : null;
        final Double b = l == null ? a : l.size() == 2 ? l.get(1).number() : null;
        if (a == null || b == null || a < 0 || b < a || a != Math.rint(a) || b != Math.rint(b) || b > 1_000_000) {
            report.add(n, "a whole number or [least, most] is expected");
            return null;
        }
        return new int[] {a.intValue(), b.intValue()};
    }

    When when(Node n, Report report) {
        if (n == null) {
            return null;
        }
        if (n.map() == null) {
            report.add(n, "\"when\" is written in { }");
            return null;
        }
        final When w = new When();
        for (Map.Entry<String, Node> e : n.map().entrySet()) {
            if (e.getKey().equals("map")) {
                w.maps = globs(e.getValue(), report);
            } else if (e.getKey().equals("skill")) {
                for (Node s : e.getValue().listed()) {
                    final Double v = s.number();
                    if (v == null || v < 1 || v > 5 || v != Math.rint(v)) {
                        report.add(s, "a skill is 1 to 5");
                    } else {
                        w.skills |= 1 << v.intValue();
                    }
                }
                if (w.skills == 0) {
                    w.skills = 1;
                }
            } else {
                report.add(e.getValue(), "\"when\" says \"map\" and \"skill\", not \"" + e.getKey() + "\"");
            }
        }
        return w;
    }

    private static List<Pattern> globs(Node n, Report report) {
        final List<Pattern> out = new ArrayList<>();
        for (Node g : n.listed()) {
            if (g.text() == null) {
                report.add(g, "a name is expected, * for any run of letters");
                continue;
            }
            try {
                out.add(glob(g.text()));
            } catch (PatternSyntaxException e) {
                report.add(g, "\"" + g.text() + "\" is no pattern");
            }
        }
        return out;
    }

    static Pattern glob(String g) {
        final StringBuilder b = new StringBuilder();
        for (int i = 0; i < g.length(); i++) {
            final char c = Character.toUpperCase(g.charAt(i));
            final int end = c == '[' ? g.indexOf(']', i + 2) : -1;
            if (c == '*') {
                b.append(".*");
            } else if (c == '?') {
                b.append('.');
            } else if (end > 0) {
                final String set = g.substring(i + 1, end).toUpperCase(Locale.ROOT).replace("\\", "\\\\").replace("[", "\\[");
                b.append('[').append(set.startsWith("!") ? "^" + set.substring(1) : set.startsWith("^") ? "\\" + set : set).append(']');
                i = end;
            } else if (Character.isLetterOrDigit(c) || c == '_') {
                b.append(c);
            } else {
                b.append('\\').append(c);
            }
        }
        return Pattern.compile(b.toString());
    }

    static boolean matches(List<Pattern> patterns, String name) {
        final String upper = name.toUpperCase(Locale.ROOT);
        for (Pattern p : patterns) {
            if (p.matcher(upper).matches()) {
                return true;
            }
        }
        return false;
    }

    private boolean rule(Rule r, Node n, String kind) {
        if (n.map() == null) {
            report.add(n, "a rule is written in { }");
            return false;
        }
        for (String key : n.map().keySet()) {
            if (!RULE.get(kind).contains(key)) {
                report.add(n.get(key), "\"" + key + "\" is not known in a rule of \"" + kind + "\"");
            }
        }
        r.node = n;
        r.when = when(n.get("when"), report);
        r.add = flag(n.get("add"), false, report);
        r.table = table(n.get("table"), report);
        if (n.get("drops") != null) {
            r.drops = entries(n.get("drops"), true, report);
        }
        return true;
    }

    private void mine(MineRule r, Node n) {
        r.table = null;
        r.textures = n.get("texture") == null ? List.of(glob("*")) : globs(n.get("texture"), report);
        if (n.get("surface") != null) {
            r.surfaces = 0;
            for (Node s : n.get("surface").listed()) {
                final int at = SURFACES.indexOf(s.text());
                if (at < 0) {
                    report.add(s, "a surface is a wall, a floor or a ceiling");
                } else {
                    r.surfaces |= 1 << at;
                }
            }
        }
        r.mineable = flag(n.get("mineable"), true, report);
        final Node block = n.get("block");
        if (block != null && block.text() == null) {
            report.add(block, "\"block\" is a block's name");
        }
        r.block = block == null ? null : block.text();
        r.bulk = table(n.get("bulk"), report);
        r.finds = table(n.get("finds"), report);
        final Node chance = n.get("find_chance");
        if (chance != null) {
            if (chance.number() == null || chance.number() < 0 || chance.number() > 1) {
                report.add(chance, "a chance is a number from 0 to 1");
            } else {
                r.findChance = chance.number();
            }
        }
    }

    private void monster(MonsterRule r, Node n) {
        final Node monster = n.get("monster"), number = n.get("doomednum"), sprite = n.get("sprite"), health = n.get("health");
        r.keyed = monster != null || number != null || sprite != null || health != null;
        if (monster != null) {
            for (Node m : monster.listed()) {
                if (MONSTERS.contains(m.text())) {
                    r.monsters.add(m.text());
                } else {
                    report.add(m, "DOOM has no monster \"" + (m.text() == null ? m.value : m.text()) + "\"");
                }
            }
        }
        if (number != null) {
            for (Node m : number.listed()) {
                if (m.number() == null || m.number() != Math.rint(m.number())) {
                    report.add(m, "an editor number is a whole number");
                } else {
                    r.numbers.add(m.number().intValue());
                }
            }
        }
        if (sprite != null) {
            for (Node m : sprite.listed()) {
                if (m.text() == null || m.text().length() != 4) {
                    report.add(m, "a sprite is its four letters");
                } else {
                    r.sprites.add(m.text().toUpperCase(Locale.ROOT));
                }
            }
        }
        final int[] h = range(health, report);
        if (h != null) {
            r.health = true;
            r.least = h[0];
            r.most = h[1];
        }
        final Node xp = n.get("xp");
        if (xp != null) {
            if (xp.number() == null || xp.number() < 0) {
                report.add(xp, "\"xp\" is a number, 0 or more");
            } else {
                r.xp = xp.number();
            }
        }
    }

    private void names(NameRule r, Node n, List<String> known, String problem) {
        if (n == null) {
            report.add(r.node, "the rule names nothing");
            return;
        }
        for (Node m : n.listed()) {
            if (known.contains(m.text())) {
                r.names.add(m.text());
            } else {
                report.add(m, problem + " \"" + (m.text() == null ? m.value : m.text()) + "\"");
            }
        }
    }

    // from the name, the same in every engine of a shared game. 0: none
    public static int cardId(String key) {
        return 1 + (key.hashCode() & 0x1fffffff);
    }

    public String cardKey(int id) {
        final List<Node> pacts = new ArrayList<>(Arrays.asList(parts.get("pacts")));
        cases.forEach(c -> pacts.add(c.get("pacts")));
        for (Node p : pacts) {
            final Node cards = p == null ? null : p.get("cards");
            for (String key : cards == null || cards.map() == null ? Set.<String>of() : cards.map().keySet()) {
                if (cardId(key) == id) {
                    return key;
                }
            }
        }
        return null;
    }

    // map: MAP07 or E1M8; skill: 1 to 5; card: the one taken for the level, or null
    public SteveLevel level(String map, int skill, String card) {
        final int s = Math.max(1, Math.min(5, skill));
        final Report silent = new Report(null);
        final List<Node> held = new ArrayList<>();
        for (Node c : cases) {
            final When w = when(c.get("when"), silent);
            if (w != null && w.holds(map, s)) {
                held.add(c);
            }
        }
        return new SteveLevel(this, map, s, card, held, silent);
    }
}
