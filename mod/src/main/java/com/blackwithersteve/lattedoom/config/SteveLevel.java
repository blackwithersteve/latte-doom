package com.blackwithersteve.lattedoom.config;

import com.blackwithersteve.lattedoom.config.Json.Node;
import com.blackwithersteve.lattedoom.config.SteveConfig.Entry;
import com.blackwithersteve.lattedoom.config.SteveConfig.MineRule;
import com.blackwithersteve.lattedoom.config.SteveConfig.MonsterRule;
import com.blackwithersteve.lattedoom.config.SteveConfig.NameRule;
import com.blackwithersteve.lattedoom.config.SteveConfig.Report;
import com.blackwithersteve.lattedoom.config.SteveConfig.Rule;
import com.blackwithersteve.lattedoom.config.SteveConfig.Table;
import com.blackwithersteve.lattedoom.config.SteveConfig.When;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

public final class SteveLevel {
    // latte_api.h's LATTE_RULE order
    public static final int DAMAGE_TAKEN = 0, HEALING = 1, MONSTER_HEALTH = 2, FAST = 3, LIGHT = 4, RISE_CHANCE = 5,
        RISE_AFTER = 6, RISE_TIMES = 7, VITALITY = 8, PLATING = 9, END_KILLS = 10, END_SHARE = 14, END_ITEMS_ROW = 15,
        ENGINE_INTS = 16;
    private static final Set<String> BURDEN = Set.of("damage_taken", "damage_dealt", "healing", "monster_health",
        "fast_monsters", "light", "rise");
    private static final Set<String> RISE = Set.of("chance", "after", "times");
    private static final String[] LINES = {"kills", "items", "secrets", "par"};

    public interface Rng {
        // both ends included
        int between(int least, int most);

        double unit();
    }

    public record Drop(String item, int count, boolean lootTable) {
    }

    // name: null unless the monster is as DOOM made it
    public record Monster(String name, int health, int doomednum, String sprite) {
    }

    public record Kill(List<Drop> drops, double xp) {
    }

    // block: null for stone
    public record Surface(String block) {
    }

    public static final class Card {
        public final String key, name;
        public final List<String> sprites = new ArrayList<>(), lines = new ArrayList<>();
        public final Map<String, Double> gift = new LinkedHashMap<>();
        public double levels = 1;
        Node burden;

        Card(String key) {
            this.key = key;
            this.name = key.toUpperCase(Locale.ROOT).replace('_', ' ');
        }

        Card(String key, String name) {
            this.key = key;
            this.name = name;
        }
    }

    public static final class Reward {
        public int kills, items, secrets;
        public boolean par;
        When when;
        Table table;
        List<Entry> drops = List.of();

        public boolean met(int killed, int found, int secret, boolean underPar) {
            return killed >= kills && found >= items && secret >= secrets && (!par || underPar);
        }

        public int line() {
            return par ? 3 : secrets > 0 ? 2 : items > 0 ? 1 : 0;
        }
    }

    private record Ctx(boolean single, int looting, int fortune, double dropped, String kind) {
        Ctx as(String k) {
            return k == null ? this : new Ctx(single, looting, fortune, dropped, k);
        }
    }

    private static final Ctx PLAIN = new Ctx(false, 0, 0, -1, null);

    public final SteveConfig config;
    public final String map;
    public final int skill;
    public final Card card;
    public final double findChance, fortuneChance, lootingChance, dropped, counts, xp, share;
    public final double damageTaken, damageDealt, healing, monsterHealth, light, handMining, riseChance, riseAfter;
    public final boolean fastMonsters;
    public final int riseTimes;
    public final boolean altarOpen;
    public final double altarPrice, repair, rankPrice;
    public final int rankMost, vitality, plating, dealt;
    public final List<Card> deck = new ArrayList<>();
    private final int[] endLevels = new int[4];
    private final List<Reward> rewards = new ArrayList<>();
    private final Map<String, Card> cards = new LinkedHashMap<>();
    private final Map<String, double[]> prices = new HashMap<>();
    private final Set<String> never = new HashSet<>();
    private final Map<String, Integer> most = new HashMap<>();
    private final Map<String, Double> gift;

    SteveLevel(SteveConfig config, String map, int skill, String cardKey, List<Node> cases, Report report) {
        this.config = config;
        this.map = map;
        this.skill = skill;
        final Map<String, Node> parts = new HashMap<>(config.parts);
        for (Node c : cases) {
            for (String part : SteveConfig.PARTS) {
                final Node over = c.get(part);
                if (over != null && over.map() == null) {
                    report.add(over, "\"" + part + "\" is written in { }");
                } else if (over != null) {
                    parts.put(part, Json.lay(parts.get(part), over));
                }
            }
        }

        final Node pacts = parts.get("pacts");
        known(pacts, Set.of("dealt", "deck", "cards"), "pacts", report);
        final Node cardNodes = pacts == null ? null : pacts.get("cards");
        if (cardNodes != null && cardNodes.map() == null) {
            report.add(cardNodes, "\"cards\" holds cards by name, in { }");
        } else if (cardNodes != null) {
            for (Map.Entry<String, Node> e : cardNodes.map().entrySet()) {
                final Card c = card(e.getKey(), e.getValue(), report);
                if (c != null) {
                    cards.put(c.key, c);
                }
            }
        }
        final Node deckNode = pacts == null ? null : pacts.get("deck");
        if (deckNode != null && deckNode.list() == null) {
            report.add(deckNode, "\"deck\" is a list of cards, in [ ]");
        } else if (deckNode != null) {
            for (Node n : deckNode.list()) {
                final Card c = n.text() == null ? null : cards.get(n.text());
                if (c == null) {
                    report.add(n, "the deck's \"" + (n.text() == null ? n.value : n.text()) + "\" is no card");
                } else if (!deck.contains(c)) {
                    deck.add(c);
                }
            }
        }
        dealt = whole(pacts, "dealt", 3, 0, 3, report);
        card = cardKey == null ? null : cards.get(cardKey);
        gift = card == null ? Map.of() : card.gift;

        final Node loot = parts.get("loot"), sk = parts.get("skill");
        known(loot, Set.of("find_chance", "fortune_chance", "looting_chance", "counts", "xp", "dropped"), "loot", report);
        known(sk, Set.of("counts", "xp", "levels"), "skill", report);
        findChance = num(loot, "find_chance", 0.3, 0, 1, report);
        fortuneChance = num(loot, "fortune_chance", 0.1, 0, 1, report);
        lootingChance = num(loot, "looting_chance", 0.1, 0, 1, report);
        dropped = num(loot, "dropped", 0.5, 0, 100, report);
        counts = num(loot, "counts", 1, 0, 1000, report) * five(sk, "counts", report);
        xp = num(loot, "xp", 1, 0, 1000, report) * five(sk, "xp", report) * gift("xp");
        share = Math.min(1000, (card == null ? 1 : card.levels) * five(sk, "levels", report));

        final Node rules = parts.get("rules");
        known(rules, Set.of("damage_taken", "damage_dealt", "healing", "monster_health", "fast_monsters", "light", "rise",
            "hand_mining"), "rules", report);
        final Node rise = rules == null ? null : rules.get("rise");
        known(rise, RISE, "rise", report);
        final double[] v = {num(rules, "damage_taken", 1, 0, 100, report), num(rules, "damage_dealt", 1, 0, 100, report),
            num(rules, "healing", 1, 0, 100, report), num(rules, "monster_health", 1, 0.01, 100, report),
            num(rules, "light", 1, 0, 4, report)};
        boolean fast = SteveConfig.flag(rules == null ? null : rules.get("fast_monsters"), false, report);
        double chance = num(rise, "chance", 0, 0, 1, report), after = num(rise, "after", 4, 0, 600, report);
        int times = whole(rise, "times", 1, 0, 3, report);
        if (card != null && card.burden != null) {
            final Report silent = new Report(null);
            final Node b = card.burden;
            v[0] = Math.min(100, v[0] * num(b, "damage_taken", 1, 0, 100, silent));
            v[1] = Math.min(100, v[1] * num(b, "damage_dealt", 1, 0, 100, silent));
            v[2] = Math.min(100, v[2] * num(b, "healing", 1, 0, 100, silent));
            v[3] = Math.max(0.01, Math.min(100, v[3] * num(b, "monster_health", 1, 0.01, 100, silent)));
            v[4] = Math.min(4, v[4] * num(b, "light", 1, 0, 4, silent));
            fast |= SteveConfig.flag(b.get("fast_monsters"), false, silent);
            chance = num(b.get("rise"), "chance", chance, 0, 1, silent);
            after = num(b.get("rise"), "after", after, 0, 600, silent);
            times = whole(b.get("rise"), "times", times, 0, 3, silent);
        }
        damageTaken = v[0];
        damageDealt = v[1];
        healing = v[2];
        monsterHealth = v[3];
        light = v[4];
        fastMonsters = fast;
        riseChance = chance;
        riseAfter = after;
        riseTimes = times;
        handMining = num(rules, "hand_mining", 1.5, 0.05, 60, report);

        final Node end = parts.get("level_end");
        known(end, Set.of("levels", "rewards"), "level_end", report);
        final Node levels = end == null ? null : end.get("levels");
        known(levels, Set.of(LINES), "levels", report);
        for (int i = 0; i < 4; i++) {
            endLevels[i] = whole(levels, LINES[i], 0, 0, 1000, report);
        }
        final Node rewardNodes = end == null ? null : end.get("rewards");
        if (rewardNodes != null && rewardNodes.list() == null) {
            report.add(rewardNodes, "\"rewards\" is a list, in [ ]");
        } else if (rewardNodes != null) {
            for (Node n : rewardNodes.list()) {
                final Reward r = reward(n, report);
                if (r != null && (r.when == null || r.when.holds(map, skill))) {
                    rewards.add(r);
                }
            }
        }

        final Node altar = parts.get("altar");
        known(altar, Set.of("open", "price", "prices", "never", "most", "repair", "ranks"), "altar", report);
        altarOpen = SteveConfig.flag(altar == null ? null : altar.get("open"), true, report);
        altarPrice = num(altar, "price", 2, 0, 1000, report);
        repair = num(altar, "repair", 4, 0, 1000, report);
        final Node ranks = altar == null ? null : altar.get("ranks");
        known(ranks, Set.of("price", "most", "vitality", "plating"), "ranks", report);
        rankPrice = num(ranks, "price", 3, 0, 1000, report);
        rankMost = whole(ranks, "most", 6, 0, 255, report);
        vitality = whole(ranks, "vitality", 25, 0, 1000, report);
        plating = whole(ranks, "plating", 50, 0, 1000, report);
        final Node priceNodes = altar == null ? null : altar.get("prices");
        if (priceNodes != null && priceNodes.map() == null) {
            report.add(priceNodes, "\"prices\" holds prices by enchantment, in { }");
        } else if (priceNodes != null) {
            for (Map.Entry<String, Node> e : priceNodes.map().entrySet()) {
                final List<Node> each = e.getValue().listed();
                final double[] p = new double[each.size()];
                boolean good = !each.isEmpty();
                for (int i = 0; i < p.length; i++) {
                    final Double n = each.get(i).number();
                    good &= n != null && n >= 0 && n <= 100000;
                    p[i] = n == null ? 0 : n;
                }
                if (good) {
                    prices.put(id(e.getKey()), p);
                } else {
                    report.add(e.getValue(), "the price of " + e.getKey() + " is a number, or a list with one for each level");
                }
            }
        }
        final Node neverNode = altar == null ? null : altar.get("never");
        if (neverNode != null) {
            for (Node n : neverNode.listed()) {
                if (n.text() == null) {
                    report.add(n, "an enchantment's name is expected");
                } else {
                    never.add(id(n.text()));
                }
            }
        }
        final Node mostNode = altar == null ? null : altar.get("most");
        if (mostNode != null && mostNode.map() == null) {
            report.add(mostNode, "\"most\" holds top levels by enchantment, in { }");
        } else if (mostNode != null) {
            for (String key : mostNode.map().keySet()) {
                most.put(id(key), whole(mostNode, key, 0, 0, 255, report));
            }
        }
    }

    private Card card(String key, Node n, Report report) {
        if (n.map() == null) {
            report.add(n, "a card is written in { }");
            return null;
        }
        known(n, Set.of("name", "sprite", "lines", "burden", "gift", "levels"), "card", report);
        final Node name = n.get("name");
        final Card c = name == null || name.text() == null ? new Card(key) : new Card(key, name.text());
        if (name != null && name.text() == null) {
            report.add(name, "a card's name is in quotes");
        }
        if (n.get("sprite") != null) {
            for (Node s : n.get("sprite").listed()) {
                if (s.text() == null) {
                    report.add(s, "a sprite is a patch's name, such as TROOA1");
                } else {
                    c.sprites.add(s.text().toUpperCase(Locale.ROOT));
                }
            }
        }
        if (n.get("lines") != null) {
            for (Node s : n.get("lines").listed()) {
                if (s.text() == null || c.lines.size() == 2) {
                    report.add(s, "a card has two lines");
                } else {
                    c.lines.add(s.text());
                }
            }
        }
        c.levels = num(n, "levels", 1, 0, 100, report);
        final Node burden = n.get("burden");
        if (burden != null && burden.map() == null) {
            report.add(burden, "\"burden\" is written in { }");
        } else if (burden != null) {
            known(burden, BURDEN, "burden", report);
            known(burden.get("rise"), RISE, "rise", report);
            for (String k : List.of("damage_taken", "damage_dealt", "healing", "light")) {
                num(burden, k, 1, 0, 100, report);
            }
            num(burden, "monster_health", 1, 0.01, 100, report);
            SteveConfig.flag(burden.get("fast_monsters"), false, report);
            num(burden.get("rise"), "chance", 0, 0, 1, report);
            num(burden.get("rise"), "after", 4, 0, 600, report);
            whole(burden.get("rise"), "times", 1, 0, 3, report);
            c.burden = burden;
        }
        final Node g = n.get("gift");
        if (g != null && g.map() == null) {
            report.add(g, "\"gift\" is written in { }");
        } else if (g != null) {
            for (String kind : g.map().keySet()) {
                if (!config.kinds.contains(kind)) {
                    report.add(g.get(kind), "the gift's \"" + kind + "\" is no table's kind");
                } else {
                    c.gift.put(kind, num(g, kind, 1, 0, 1000, report));
                }
            }
        }
        return c;
    }

    private Reward reward(Node n, Report report) {
        if (n.map() == null) {
            report.add(n, "a reward is written in { }");
            return null;
        }
        known(n, Set.of("kills", "items", "secrets", "par", "when", "table", "drops"), "reward", report);
        final Reward r = new Reward();
        r.kills = whole(n, "kills", 0, 0, 100, report);
        r.items = whole(n, "items", 0, 0, 100, report);
        r.secrets = whole(n, "secrets", 0, 0, 100, report);
        r.par = SteveConfig.flag(n.get("par"), false, report);
        r.when = config.when(n.get("when"), report);
        r.table = config.table(n.get("table"), report);
        if (n.get("drops") != null) {
            r.drops = config.entries(n.get("drops"), true, report);
        }
        return r;
    }

    private static void known(Node part, Set<String> keys, String what, Report report) {
        if (part == null) {
            return;
        }
        if (part.map() == null) {
            report.add(part, "\"" + what + "\" is written in { }");
            return;
        }
        for (String key : part.map().keySet()) {
            if (!keys.contains(key)) {
                report.add(part.get(key), "\"" + key + "\" is not known in \"" + what + "\"");
            }
        }
    }

    private static double num(Node part, String key, double fallback, double least, double most, Report report) {
        final Node n = part == null ? null : part.get(key);
        if (n == null) {
            return fallback;
        }
        if (n.number() == null || n.number().isNaN()) {
            report.add(n, "\"" + key + "\" is a number");
            return fallback;
        }
        final double v = Math.max(least, Math.min(most, n.number()));
        if (v != n.number()) {
            report.add(n, "\"" + key + "\" is brought to " + plain(v));
        }
        return v;
    }

    private static int whole(Node part, String key, int fallback, int least, int most, Report report) {
        final Node n = part == null ? null : part.get(key);
        if (n != null && n.number() != null && n.number() != Math.rint(n.number())) {
            report.add(n, "\"" + key + "\" is a whole number");
            return fallback;
        }
        return (int) num(part, key, fallback, least, most, report);
    }

    private double five(Node part, String key, Report report) {
        final Node n = part == null ? null : part.get(key);
        if (n == null) {
            return 1;
        }
        final List<Node> l = n.list();
        boolean good = l != null && l.size() == 5;
        for (int i = 0; good && i < 5; i++) {
            good = l.get(i).number() != null && l.get(i).number() >= 0 && l.get(i).number() <= 1000;
        }
        if (!good) {
            report.add(n, "\"" + key + "\" is five numbers, one for each skill");
            return 1;
        }
        return l.get(skill - 1).number();
    }

    public static String plain(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    private static String id(String name) {
        final String n = name.toLowerCase(Locale.ROOT);
        return n.indexOf(':') < 0 ? "minecraft:" + n : n;
    }

    private double gift(String kind) {
        final Double g = kind == null ? null : gift.get(kind);
        return g == null ? 1 : g;
    }

    public int giftLevels(String kind) {
        final Double g = gift.get(kind);
        return g == null ? 0 : (int) Math.round(g);
    }

    public Card card(String key) {
        return key == null ? null : cards.get(key);
    }

    // atStart false: without what only a level's start can set
    public int[] engine(boolean atStart) {
        final int[] out = new int[ENGINE_INTS];
        out[DAMAGE_TAKEN] = thousandths(damageTaken);
        out[HEALING] = thousandths(healing);
        out[MONSTER_HEALTH] = atStart ? thousandths(monsterHealth) : 1000;
        out[FAST] = atStart && fastMonsters ? 1 : 0;
        out[LIGHT] = atStart ? thousandths(light) : 1000;
        out[RISE_CHANCE] = (int) Math.round(riseChance * 256);
        out[RISE_AFTER] = Math.max(1, (int) Math.round(riseAfter * 35));
        out[RISE_TIMES] = riseTimes;
        out[VITALITY] = vitality;
        out[PLATING] = plating;
        System.arraycopy(endLevels, 0, out, END_KILLS, 4);
        out[END_SHARE] = thousandths(share);
        out[END_ITEMS_ROW] = rewards.isEmpty() ? 0 : 1;
        return out;
    }

    private static int thousandths(double v) {
        return (int) Math.round(v * 1000);
    }

    public boolean sells(String enchantment) {
        return !never.contains(id(enchantment));
    }

    public int most(String enchantment, int games) {
        final Integer m = most.get(id(enchantment));
        return m == null ? games : Math.min(games, m);
    }

    public int price(String enchantment, int next) {
        final double[] own = prices.get(id(enchantment));
        final double p = own == null ? altarPrice * next : own.length == 1 ? own[0] * next : own[Math.min(next, own.length) - 1];
        return (int) Math.ceil(p - 1e-9);
    }

    public int rankPrice(int next) {
        return (int) Math.ceil(rankPrice * next - 1e-9);
    }

    // -1: the altar mends nothing
    public int repairPrice(int damage, int whole) {
        return repair <= 0 ? -1 : Math.max(1, (int) Math.ceil(repair * damage / Math.max(1, whole) - 1e-9));
    }

    public int[] lines(int kills, int items, int secrets, boolean par) {
        final int[] pct = {kills, items, secrets};
        final int[] out = new int[4];
        for (int i = 0; i < 3; i++) {
            out[i] = Math.max(0, Math.min(endLevels[i], pct[i] * endLevels[i] / 100));
        }
        out[3] = par ? endLevels[3] : 0;
        return out;
    }

    public int total(int[] lines) {
        return ((lines[0] + lines[1] + lines[2] + lines[3]) * thousandths(share) + 500) / 1000;
    }

    public List<Reward> rewards() {
        return rewards;
    }

    public List<Drop> pay(Rng r, Reward reward) {
        final Bag out = new Bag();
        drops(reward.table, reward.drops, r, PLAIN, out);
        return out.drops();
    }

    private static final class Bag {
        final Map<String, Integer> held = new LinkedHashMap<>();

        void add(String key, int n) {
            held.merge(key, n, Integer::sum);
        }

        List<Drop> drops() {
            final List<Drop> out = new ArrayList<>();
            for (Map.Entry<String, Integer> e : held.entrySet()) {
                final boolean table = e.getKey().startsWith("(");
                out.add(new Drop(table ? e.getKey().substring(1) : e.getKey(), e.getValue(), table));
            }
            return out;
        }
    }

    private int count(Entry e, Rng r, Ctx ctx) {
        int n = e.least == e.most ? e.least : r.between(e.least, e.most);
        if (ctx.single) {
            return 1;
        }
        if (e.looting && ctx.looting > 0) {
            n += r.between(0, ctx.looting);
        }
        if (e.fortune && ctx.fortune > 0) {
            n *= 1 + Math.max(0, r.between(0, ctx.fortune + 1) - 1);
        }
        double x = n;
        if (ctx.dropped >= 0 && n > 0) {
            x = Math.max(1, (int) (n * ctx.dropped));
        }
        x *= counts * gift(ctx.kind);
        final int whole = (int) x;
        return whole + (r.unit() < x - whole ? 1 : 0);
    }

    private void give(Entry e, Rng r, Ctx ctx, Bag out, int depth) {
        final Ctx c = ctx.as(e.kind);
        switch (e.type) {
            case Entry.ITEM -> {
                final int n = count(e, r, c);
                if (n > 0) {
                    out.add(e.name, n);
                }
            }
            case Entry.TABLE -> roll(e.table, r, c, out, depth + 1);
            case Entry.LOOT_TABLE -> out.add("(" + e.name, 1);
            default -> {
            }
        }
    }

    private void roll(Table t, Rng r, Ctx ctx, Bag out, int depth) {
        if (depth > 16) {
            return;
        }
        final Ctx c = ctx.as(t.kind);
        final int rolls = t.least == t.most ? t.least : r.between(t.least, t.most);
        for (int i = 0; i < rolls; i++) {
            if (t.all) {
                all(t.entries, r, c, out, depth);
            } else if (!t.entries.isEmpty()) {
                double total = 0;
                for (Entry e : t.entries) {
                    total += e.weight;
                }
                double at = r.unit() * total;
                Entry picked = t.entries.get(t.entries.size() - 1);
                for (Entry e : t.entries) {
                    at -= e.weight;
                    if (at < 0) {
                        picked = e;
                        break;
                    }
                }
                give(picked, r, c, out, depth);
            }
        }
    }

    private void all(List<Entry> entries, Rng r, Ctx ctx, Bag out, int depth) {
        for (Entry e : entries) {
            final double bonus = e.looting ? lootingChance * ctx.looting : 0;
            if (r.unit() < e.chance + bonus) {
                give(e, r, ctx, out, depth);
            }
        }
    }

    private void drops(Table table, List<Entry> drops, Rng r, Ctx ctx, Bag out) {
        if (table != null) {
            roll(table, r, ctx, out, 0);
        }
        all(drops, r, ctx, out, 0);
    }

    private <R extends Rule> List<R> matching(List<R> rules, Predicate<R> test) {
        final List<R> out = new ArrayList<>();
        for (R rule : rules) {
            if ((rule.when == null || rule.when.holds(map, skill)) && test.test(rule)) {
                out.add(rule);
                if (!rule.add) {
                    break;
                }
            }
        }
        return out;
    }

    private List<MineRule> mining(String texture, int surface) {
        return matching(config.mining, rule -> (rule.surfaces & surface) != 0 && SteveConfig.matches(rule.textures, texture));
    }

    // null: not mined
    public Surface surface(String texture, int surface) {
        String block = null;
        for (MineRule rule : mining(texture, surface)) {
            if (!rule.mineable) {
                return null;
            }
            block = block == null ? rule.block : block;
        }
        return new Surface(block);
    }

    // the rules that take a surface, the one that holds first
    public List<String> look(String texture, int surface) {
        final List<String> out = new ArrayList<>();
        for (MineRule rule : mining(texture, surface)) {
            out.add(rule.node.at() + ": " + (!rule.mineable ? "not mined" : (rule.block == null ? "minecraft:stone" : rule.block)
                + (rule.bulk == null ? "" : ", bulk " + rule.bulk.name) + (rule.finds == null ? "" : ", finds " + rule.finds.name)
                + (rule.drops.isEmpty() ? "" : ", drops")));
        }
        return out;
    }

    // null: not mined; without the tool one item of the bulk and no find
    public List<Drop> mine(Rng r, String texture, int surface, boolean tool, int fortune) {
        final Bag out = new Bag();
        for (MineRule rule : mining(texture, surface)) {
            if (!rule.mineable) {
                return null;
            }
            final Bag got = tool ? out : new Bag();
            drops(rule.bulk, rule.drops, r, new Ctx(!tool, 0, 0, -1, null), got);
            if (!tool) {
                if (!got.held.isEmpty()) {
                    out.add(got.held.keySet().iterator().next(), 1);
                }
                continue;
            }
            final double chance = (rule.findChance < 0 ? findChance : rule.findChance) + fortuneChance * fortune;
            if (rule.finds != null && r.unit() < chance) {
                roll(rule.finds, r, new Ctx(false, 0, fortune + giftLevels("fortune"), -1, "finds"), out, 0);
            }
        }
        return out.drops();
    }

    public Kill kill(Rng r, Monster m, int looting) {
        final Bag out = new Bag();
        final Ctx ctx = new Ctx(false, looting + giftLevels("looting"), 0, -1, null);
        double earned = 0;
        for (MonsterRule rule : matching(config.monsters, rule -> !rule.keyed
            || (m.name() != null && rule.monsters.contains(m.name())) || rule.numbers.contains(m.doomednum())
            || (m.sprite() != null && rule.sprites.contains(m.sprite()))
            || (rule.health && rule.least <= m.health() && m.health() <= rule.most))) {
            earned += rule.xp;
            drops(rule.table, rule.drops, r, ctx, out);
        }
        return new Kill(out.drops(), earned * xp);
    }

    public List<Drop> pickup(Rng r, String name, boolean fromMonster) {
        final Bag out = new Bag();
        final Ctx ctx = new Ctx(false, 0, 0, fromMonster ? dropped : -1, "finds");
        for (NameRule rule : matching(config.pickups, rule -> rule.names.contains(name))) {
            drops(rule.table, rule.drops, r, ctx, out);
        }
        return out.drops();
    }

    public List<Drop> tree(Rng r, String name) {
        final Bag out = new Bag();
        for (NameRule rule : matching(config.trees, rule -> rule.names.contains(name))) {
            drops(rule.table, rule.drops, r, PLAIN, out);
        }
        return out.drops();
    }
}
