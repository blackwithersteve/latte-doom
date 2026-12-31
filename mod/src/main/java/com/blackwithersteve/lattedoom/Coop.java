package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.coop.Listed;
import com.blackwithersteve.lattedoom.coop.Net;
import com.blackwithersteve.lattedoom.coop.Relay;
import com.blackwithersteve.lattedoom.coop.Seat;
import com.blackwithersteve.lattedoom.coop.ServerRules;
import com.blackwithersteve.lattedoom.coop.WadList;
import com.blackwithersteve.lattedoom.engine.CoopLink;
import com.blackwithersteve.lattedoom.engine.Snapshot;
import com.blackwithersteve.lattedoom.engine.WoofEngine;
import com.blackwithersteve.lattedoom.picker.Shared;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.wads.Wish;
import com.blackwithersteve.lattedoom.wads.WadFile;
import com.blackwithersteve.lattedoom.wads.WadLibrary;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

// this player's part in shared games; the client thread's, but for the tics
public final class Coop {
    private static volatile Seat seat;
    private static volatile WoofEngine engine;
    private static List<Listed> games = List.of();
    // who sits where in it, null: nobody
    private static UUID[] who = new UUID[0];
    private static int levelTold = Integer.MIN_VALUE;
    private static boolean bringing, greeted;
    private static byte[] brought;

    private Coop() {
    }

    static void listen() {
        ClientPlayNetworking.registerGlobalReceiver(Net.Talk.TYPE, (talk, context) -> hear(talk));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            seat = null;
            games = List.of();
            greeted = false;
        }));
    }

    static boolean on() {
        final WoofEngine e = engine;
        return seat != null && e != null && e == Woof.engine();
    }

    static List<Listed> games() {
        return games;
    }

    static boolean served() {
        final Minecraft mc = Minecraft.getInstance();
        final IntegratedServer own = mc.getSingleplayerServer();
        return reached() && (own == null || own.isPublished());
    }

    private static boolean reached() {
        return Minecraft.getInstance().getConnection() != null && ClientPlayNetworking.canSend(Net.Talk.TYPE);
    }

    static void say(int what, Consumer<FriendlyByteBuf> body) {
        if (reached()) {
            final Seat s = seat;
            ClientPlayNetworking.send(Net.talk(what, s == null ? 0 : s.game(), body));
        }
    }

    private static <T> void later(Work<T> work, Consumer<T> then) {
        CompletableFuture.supplyAsync(() -> {
            try {
                return work.get();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }).whenComplete((t, e) -> Minecraft.getInstance().execute(() -> {
            if (e != null) {
                Latte.LOG.error("a WAD could not be read", e);
                Latte.chat("a WAD could not be read: " + e.getMessage());
                leave();
            } else {
                then.accept(t);
            }
        }));
    }

    private interface Work<T> {
        T get() throws IOException;
    }

    private static WadList hashed(WadLibrary.Plan plan) throws IOException {
        final List<WadList.Entry> all = new ArrayList<>();
        all.add(new WadList.Entry(WadList.GAME, plan.game().name(), WadList.hash(plan.game().path())));
        for (WadFile f : plan.files()) {
            all.add(new WadList.Entry(WadList.FILE, f.name(), WadList.hash(f.path())));
        }
        for (WadFile f : plan.patches()) {
            all.add(new WadList.Entry(WadList.PATCH, f.name(), WadList.hash(f.path())));
        }
        return new WadList(List.copyOf(all));
    }

    static void start(WadLibrary.Plan plan, Wish wish, boolean steve, boolean brings) {
        bringing = brings;
        brought = null;
        final WadFile named = plan.files().stream().filter(f -> f.maps() > 0).findFirst().orElse(plan.game());
        later(() -> hashed(plan), wads -> ClientPlayNetworking.send(Net.talk(Net.START, 0, b -> {
            b.writeUtf(named.stem().toUpperCase(Locale.ROOT)).writeUtf(wish.text()).writeBoolean(steve);
            wads.write(b);
            b.writeBoolean(brings);
        })));
    }

    static void join(int game, boolean steve) {
        if (!served()) {
            Latte.chat("no DOOM games here");
        } else if (seat != null && seat.game() == game) {
            Latte.chat("you are already in that game");
        } else {
            ClientPlayNetworking.send(Net.talk(Net.JOIN, game, b -> b.writeBoolean(steve)));
        }
    }

    private static void hear(Net.Talk t) {
        final FriendlyByteBuf b = t.read();
        switch (t.what()) {
            case Net.GAMES -> {
                games = Listed.read(b);
                if (!greeted) {
                    greeted = true;
                    ClientPlayNetworking.send(Net.talk(Net.HELLO, 0, o -> o.writeUtf(Net.VERSION)));
                }
            }
            case Net.SEAT -> sit(Seat.read(t.game(), b));
            case Net.OUT -> {
                Latte.chat(b.readUtf());
                if (seat != null && t.game() == seat.game()) {
                    LatteDoomClient.stop();
                }
            }
            case Net.WHO -> {
                if (seat != null && t.game() == seat.game()) {
                    final UUID[] all = new UUID[Relay.SEATS];
                    for (int i = 0; i < all.length; i++) {
                        all[i] = b.readOptional(o -> ((FriendlyByteBuf) o).readUUID()).orElse(null);
                    }
                    who = all;
                }
            }
            case Net.STRUCK -> {
                final int damage = b.readVarInt();
                final int[] aim = b.readVarIntArray(4);
                final WoofEngine e = Woof.engine();
                if (Steve.on() && e != null && e.running() && aim.length == 4) {
                    e.nativeApi().postHostStrike(damage, aim[0], aim[1], aim[2], aim[3]);
                }
            }
            case Net.EYES -> CoopEyes.asked = seat != null && t.game() == seat.game();
            case Net.SHOT -> {
                final WoofEngine e = Woof.engine();
                if (on() && e.running()) {
                    e.nativeApi().postHostDamage(b.readVarInt(), b.readVarInt());
                }
            }
            case Net.PAID -> {
                final int run = b.readVarInt();
                SteveRun.paid(run, ItemStack.OPTIONAL_LIST_STREAM_CODEC.decode(new RegistryFriendlyByteBuf(b, Minecraft.getInstance().level.registryAccess())));
            }
            case Net.MEND -> {
                final WoofEngine e = Woof.engine();
                if (e != null && e.running()) {
                    e.nativeApi().postHostMend(b.readVarInt(), b.readVarInt(), b.readVarInt());
                }
            }
            default -> {
            }
        }
    }

    private static void sit(Seat s) {
        seat = s;
        levelTold = Integer.MIN_VALUE;
        final Wish wish = Wish.parse(s.args());
        final WadLibrary library = LatteDoomClient.library();
        later(() -> {
            if (!s.wads().files().isEmpty()) {
                return plan(library, s.wads());
            }
            return library.plan(wish.names(), Launch.read().iwad);
        }, plan -> {
            if (seat != s) {
                return;
            }
            if (plan.problem() != null) {
                Latte.chat("cannot join " + s.name() + ": " + plan.problem());
                leave();
                return;
            }
            final List<String> args = new ArrayList<>(wish.args());
            args.add("-noautoload");
            LatteDoomClient.boot(plan, args, s);
        });
    }

    private static WadFile find(WadLibrary library, WadList.Entry e) throws IOException {
        for (int pass = 0; pass < 2; pass++) {
            for (WadFile f : library.files) {
                if (f.name().equalsIgnoreCase(e.name()) == (pass == 0) && WadList.hash(f.path()).equals(e.hash())) {
                    return f;
                }
            }
        }
        return null;
    }

    static void shared(WadLibrary library, List<Listed> of, Consumer<List<Shared.Entry>> to) {
        try {
            to.accept(entries(library, of, false));
        } catch (IOException e) {
            Latte.LOG.error("launch.txt could not be read", e);
        }
        later(() -> entries(library, of, true), all -> {
            if (games == of) {
                to.accept(all);
            }
        });
    }

    private static List<Shared.Entry> entries(WadLibrary library, List<Listed> of, boolean hashed) throws IOException {
        final List<Shared.Entry> all = new ArrayList<>();
        final Seat s = seat;
        for (Listed g : of) {
            final Wish wish = Wish.parse(g.args());
            String game = "", needs = null;
            boolean other = false;
            final List<String> mods = new ArrayList<>();
            for (WadList.Entry e : g.wads().files()) {
                final WadFile f = hashed ? find(library, e) : library.find(e.name());
                if (f == null && needs == null) {
                    needs = e.name();
                    other = library.find(e.name()) != null;
                }
                if (e.kind() == WadList.GAME) {
                    game = e.name();
                } else if (e.kind() == WadList.FILE && (f == null || f.maps() > 0 || f.archive())) {
                    mods.add(e.name());
                }
            }
            if (g.wads().files().isEmpty()) {
                final WadLibrary.Plan plan = library.plan(wish.names(), Launch.read().iwad);
                needs = wish.names().stream().filter(n -> library.find(n) == null).findFirst().orElse(null);
                game = plan.game() != null ? plan.game().name() : wish.names().isEmpty() ? "" : wish.names().get(0);
                for (WadFile f : plan.files()) {
                    if (f.maps() > 0 || f.archive()) {
                        mods.add(f.name());
                    }
                }
                if (needs != null && !needs.equals(game)) {
                    mods.add(needs);
                }
            }
            all.add(new Shared.Entry(g.id(), g.name(), game, mods, g.level().isEmpty() ? map(wish.args()) : g.level(),
                g.skill() > 0 ? g.skill() : word(wish.args(), "-skill", 1), g.players(), g.most(), needs, other,
                s != null && s.game() == g.id(), g.as() == ServerRules.As.BOTH));
        }
        return all;
    }

    private static int word(List<String> args, String after, int at) {
        final int i = args.indexOf(after);
        try {
            return i < 0 || i + at >= args.size() ? 0 : Integer.parseInt(args.get(i + at));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String map(List<String> args) {
        final int first = word(args, "-warp", 1), second = word(args, "-warp", 2);
        return first == 0 ? "" : second == 0 ? String.format(Locale.ROOT, "MAP%02d", first) : "E" + first + "M" + second;
    }

    private static WadLibrary.Plan plan(WadLibrary library, WadList wads) throws IOException {
        WadFile game = null;
        final List<WadFile> files = new ArrayList<>(), patches = new ArrayList<>();
        for (WadList.Entry e : wads.files()) {
            final WadFile found = find(library, e);
            if (found == null) {
                return new WadLibrary.Plan(null, List.of(), List.of(), List.of(), library.find(e.name()) != null
                    ? "your " + e.name() + " is a different version" : "you need " + e.name());
            }
            switch (e.kind()) {
                case WadList.GAME -> game = found;
                case WadList.FILE -> files.add(found);
                default -> patches.add(found);
            }
        }
        return new WadLibrary.Plan(game, files, patches, List.of(), game == null ? "no game WAD" : null);
    }

    static void prepare(WoofEngine e, Seat s) {
        final ClientPacketListener to = Minecraft.getInstance().getConnection();
        e.coop(s.index(), s.settings().length == 0 ? null : s.settings(), new CoopLink() {
            private void send(Net.Tic t) {
                if (to != null) {
                    to.send(ClientPlayNetworking.createServerboundPacket(t));
                }
            }

            @Override
            public void record(byte[] record) {
                send(new Net.Tic(s.game(), Net.Tic.TIC, record));
            }

            @Override
            public void saved(byte[] game) {
                send(new Net.Tic(s.game(), Net.Tic.GAME, game));
            }

            @Override
            public void caughtUp() {
                Minecraft.getInstance().execute(() -> say(Net.CAUGHT_UP, b -> {
                }));
            }

            @Override
            public void hash(int tic, long hash) {
                Minecraft.getInstance().execute(() -> say(Net.HASH, b -> b.writeVarInt(tic).writeLong(hash)));
            }
        });
        FreeCamera.placeX = s.x();
        engine = e;
    }

    static void end(WoofEngine before, Seat to) {
        if (to != null && bringing && to.settings().length == 0) {
            brought = before.handOver();
        } else {
            before.stop();
        }
        bringing = false;
    }

    static void up(WoofEngine e, WadLibrary.Plan plan) {
        final byte[] settings = e.coopSettings();
        later(() -> hashed(plan), wads -> {
            if (engine == e) {
                final Seat s = seat;
                if (brought != null && s != null && s.settings().length == 0) {
                    ClientPlayNetworking.send(new Net.Tic(s.game(), Net.Tic.GAME, brought));
                }
                brought = null;
                say(Net.UP, b -> {
                    b.writeByteArray(settings);
                    wads.write(b);
                });
            }
        });
        say(Net.ENTER, b -> {
        });
    }

    // the connection's thread
    public static void heard(Net.Tic t) {
        final Seat s = seat;
        final WoofEngine e = engine;
        if (s != null && e != null && s.game() == t.game()) {
            e.coopHear(t.kind() == Net.Tic.GAME, t.bytes());
        }
    }

    static void tick(WoofEngine e, Snapshot snap) {
        if (seat == null || e != engine || !e.coopThere() || snap.gamestate != Snapshot.GS_LEVEL || e.scene() == null
            || e.scene().level().epoch != snap.epoch) {
            return;
        }
        level(e, snap);
        CoopEyes.tick(e.scene().level(), snap);
    }

    private static void level(WoofEngine e, Snapshot snap) {
        if (e.coopLevel() == levelTold || SteveConfigs.setup() == null) {
            return;
        }
        levelTold = e.coopLevel();
        final SteveConfigs.Setup set = SteveConfigs.setup();
        final double y = FreeCamera.anchorFor(snap).ay();
        say(Net.LEVEL, b -> b.writeVarInt(levelTold).writeUtf(set.map()).writeDouble(y).writeVarInt(set.skill()).writeVarInt(set.card()));
    }

    static int minecraftBodies(Snapshot s) {
        final Minecraft mc = Minecraft.getInstance();
        int bits = 0;
        if (on() && mc.level != null && (Steve.on() || MarineView.frame())) {
            for (int i = 0; i < who.length; i++) {
                if (i != s.displayPlayer && who[i] != null && minecrafts(s, i) && mc.level.getPlayerByUUID(who[i]) != null) {
                    bits |= 1 << i;
                }
            }
        }
        return bits;
    }

    private static boolean minecrafts(Snapshot s, int player) {
        return s.playerSteve(player) && s.playerState(player) == 0;
    }

    public enum Shown { WHOLE, NAME, NOT }

    public static Shown shown(Entity e) {
        final WoofEngine eng = engine;
        final Snapshot s = e instanceof Player && on() ? eng.snapshot() : null;
        if (s == null || e == Minecraft.getInstance().player || !LevelWorld.is(e.level())) {
            return Shown.WHOLE;
        }
        for (int i = 0; i < who.length; i++) {
            if (e.getUUID().equals(who[i])) {
                return s.gamestate != Snapshot.GS_LEVEL || s.playerMobj(i) < 0 ? Shown.NOT : minecrafts(s, i) ? Shown.WHOLE : Shown.NAME;
            }
        }
        return Shown.WHOLE;
    }

    static void leave() {
        if (seat != null) {
            say(Net.LEAVE, b -> {
            });
            seat = null;
        }
        who = new UUID[0];
        engine = null;
        CoopEyes.close();
        FreeCamera.placeX = 0;
    }
}
