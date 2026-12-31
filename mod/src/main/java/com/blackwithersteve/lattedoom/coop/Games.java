package com.blackwithersteve.lattedoom.coop;

import com.blackwithersteve.lattedoom.LevelBlocks;
import com.blackwithersteve.lattedoom.LevelShots;
import com.blackwithersteve.lattedoom.LevelWorld;
import com.blackwithersteve.lattedoom.config.SteveConfig;
import com.blackwithersteve.lattedoom.config.SteveFolder;
import com.blackwithersteve.lattedoom.config.SteveLevel;
import com.blackwithersteve.lattedoom.scene.FreeCamera;
import com.blackwithersteve.lattedoom.wads.Wish;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import io.netty.buffer.Unpooled;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

// the server thread's, but for the tics. The first part of the level world is for whoever plays alone
public final class Games {
    public static final int APART = 8192;
    private static final Logger LOG = LoggerFactory.getLogger("latte-doom");
    private static volatile Games running;

    private final MinecraftServer server;
    private final ServerRules rules;
    private final Map<Integer, Game> games = new ConcurrentHashMap<>();
    private final Thread clock = new Thread(this::tics, "latte-doom games");
    private final Map<UUID, Spot> outside = new HashMap<>();
    private final Map<UUID, String> versions = new HashMap<>();
    private final SteveFolder folder;
    private int ids;
    private volatile boolean over;

    private record Kept(byte[] game, CompoundTag blocks, String level, int levels, double anchorY, List<UUID> who) {
    }

    private record Spot(ResourceKey<Level> dimension, double x, double y, double z) {
    }

    private final class Game implements Relay.Out {
        final int id, place;
        final String name, args, starter;
        final boolean offered;
        final ServerPlayer[] who = new ServerPlayer[Relay.SEATS];
        WadList wads;
        byte[] settings = new byte[0];
        volatile byte[] saved;
        volatile boolean asLeft;
        Kept kept;
        long left;
        CompoundTag brought;
        boolean brings;
        volatile Relay relay = new Relay(this, null);
        String level = "";
        int skill;
        int levels = Integer.MIN_VALUE;
        double anchorY = FreeCamera.HEIGHT_ZERO;
        // eyes: whose client tells of the level, -1 nobody
        final boolean[] up = new boolean[Relay.SEATS];
        int eyes = -1;
        Ground ground;
        GameConfig config;
        SteveConfig loaded;
        SteveLevel steve;
        final int[] paid = new int[Relay.SEATS];

        Game(int id, int place, String name, String args, WadList wads, String starter) {
            this.id = id;
            this.place = place;
            this.name = name;
            this.args = args;
            this.wads = wads;
            this.starter = starter;
            offered = starter.isEmpty();
        }

        Game(CompoundTag t) {
            this(t.getIntOr("id", 0), t.getIntOr("place", 0), t.getStringOr("name", ""), t.getStringOr("args", ""),
                WadList.read(new FriendlyByteBuf(Unpooled.wrappedBuffer(t.getByteArray("wads").orElseThrow()))), t.getStringOr("starter", ""));
            skill = t.getIntOr("skill", 0);
            settings = t.getByteArray("settings").orElseThrow();
            kept = new Kept(t.getByteArray("game").orElseThrow(), t.getCompoundOrEmpty("world"), t.getStringOr("level", ""),
                t.getIntOr("levels", levels), t.getDoubleOr("anchor", anchorY), Arrays.stream(t.getStringOr("who", "").split(" ", -1))
                .map(w -> w.isEmpty() ? null : UUID.fromString(w)).toList());
            left = t.getLongOr("left", 0);
            rest();
        }

        CompoundTag tag() {
            final CompoundTag t = new CompoundTag();
            final FriendlyByteBuf files = new FriendlyByteBuf(Unpooled.buffer());
            wads.write(files);
            t.putInt("id", id);
            t.putInt("place", place);
            t.putString("name", name);
            t.putString("args", args);
            t.putString("starter", starter);
            t.putInt("skill", skill);
            t.putByteArray("wads", Net.rest(files));
            t.putByteArray("settings", settings);
            t.putByteArray("game", kept.game());
            t.put("world", kept.blocks());
            t.putString("level", kept.level());
            t.putInt("levels", kept.levels());
            t.putDouble("anchor", kept.anchorY());
            t.putLong("left", left);
            t.putString("who", String.join(" ", kept.who().stream().map(id -> id == null ? "" : id.toString()).toList()));
            return t;
        }

        @Override
        public void set(int seat, byte[] set) {
            tic(seat, Net.Tic.TIC, set);
        }

        @Override
        public void load(int seat, byte[] game) {
            tic(seat, Net.Tic.GAME, game);
        }

        @Override
        public void kept(byte[] game) {
            saved = game;
            server.execute(this::note);
        }

        void note() {
            if (saved != null) {
                kept = new Kept(saved, LevelBlocks.standing(server, place), level, levels, anchorY,
                    Arrays.stream(who).map(p -> p == null ? null : p.getUUID()).toList());
                saved = null;
            }
        }

        void rest() {
            level = kept.level();
            levels = kept.levels();
            anchorY = kept.anchorY();
            relay = new Relay(this, kept.game());
        }

        private void tic(int seat, int kind, byte[] bytes) {
            final ServerPlayer p = who[seat];
            if (p != null) {
                p.connection.send(ServerPlayNetworking.createClientboundPacket(new Net.Tic(id, kind, bytes)));
            }
        }

        int seat(ServerPlayer p) {
            for (int i = 0; i < who.length; i++) {
                if (who[i] != null && who[i].getUUID().equals(p.getUUID())) {
                    return i;
                }
            }
            return -1;
        }

        List<String> players() {
            final List<String> all = new ArrayList<>();
            for (ServerPlayer p : who) {
                if (p != null) {
                    all.add(p.getGameProfile().name());
                }
            }
            return all;
        }

        void look() {
            for (int i = 0; i < who.length && eyes < 0; i++) {
                if (up[i]) {
                    eyes = i;
                    send(who[i], Net.talk(Net.EYES, id, b -> {
                    }));
                }
            }
        }

        FreeCamera.Anchor anchor() {
            return new FreeCamera.Anchor(place * (double) APART, anchorY, 0, 0, 0, 0);
        }
    }

    private Games(MinecraftServer server) throws IOException {
        this.server = server;
        final Path dir = FabricLoader.getInstance().getConfigDir().resolve("latte-doom");
        rules = ServerRules.read(dir.resolve("server.txt"));
        folder = new SteveFolder(dir.resolve("steve"));
        folder.unpack();
        waited();
        for (ServerRules.Offer o : rules.offers()) {
            if (games.values().stream().noneMatch(g -> g.offered && g.name.equals(o.name()))) {
                add(o.name(), o.wish(), null, "");
            }
        }
        clock.setDaemon(true);
        clock.start();
    }

    public static void started(MinecraftServer server) {
        try {
            running = new Games(server);
        } catch (IOException e) {
            LOG.error("no DOOM games on this server: its server.txt cannot be read", e);
        }
    }

    public static void stopping() {
        final Games g = running;
        if (g != null) {
            g.write();
            running = null;
            g.over = true;
        }
    }

    private Path waiting() {
        return server.getWorldPath(LevelResource.ROOT).resolve("lattedoom-games");
    }

    private void write() {
        final List<Game> asked = new ArrayList<>();
        for (Game g : games.values()) {
            if (rules.keep() && Arrays.stream(g.who).anyMatch(p -> p != null && p.connection.isAcceptingMessages()) && g.relay.playing() > 0) {
                asked.add(g);
                g.saved = null;
                g.relay.keep();
            }
        }
        final long until = System.nanoTime() + 1_500_000_000L;
        while (asked.stream().anyMatch(g -> g.saved == null) && System.nanoTime() < until) {
            LockSupport.parkNanos(5_000_000);
        }
        asked.forEach(Game::note);
        try {
            if (Files.isDirectory(waiting())) {
                try (var old = Files.list(waiting())) {
                    for (Path p : old.filter(f -> f.toString().endsWith(".game")).toList()) {
                        Files.delete(p);
                    }
                }
            }
            for (Game g : games.values()) {
                if (rules.keep() && g.kept != null && g.wads != null) {
                    Files.createDirectories(waiting());
                    NbtIo.writeCompressed(g.tag(), waiting().resolve(g.id + ".game"));
                }
            }
        } catch (IOException e) {
            LOG.warn("the DOOM games that wait could not be written", e);
        }
    }

    private void waited() {
        if (!rules.keep() || !Files.isDirectory(waiting())) {
            return;
        }
        final ServerLevel world = server.getLevel(LevelWorld.KEY);
        try (var all = Files.list(waiting())) {
            for (Path p : all.filter(f -> f.toString().endsWith(".game")).sorted().toList()) {
                final CompoundTag t = NbtIo.readCompressed(p, NbtAccounter.unlimitedHeap());
                final Game g = new Game(t);
                final boolean offer = rules.offers().stream().anyMatch(o -> o.name().equals(g.name) && o.wish().equals(g.args));
                if (g.offered && !offer || world == null) {
                    continue;
                }
                games.put(g.id, g);
                ids = Math.max(ids, g.id);
                LevelBlocks.putBack(world, g.kept.blocks(), Double.NaN, 0);
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("a DOOM game that waited could not be read", e);
        }
    }

    private void tics() {
        while (!over) {
            boolean any = false;
            for (Game g : games.values()) {
                any |= g.relay.tick(System.nanoTime());
            }
            if (!any) {
                LockSupport.parkNanos(games.isEmpty() ? 50_000_000 : 1_000_000);
            }
        }
    }

    public static void heard(ServerPlayer p, Net.Tic t) {
        final Games all = running;
        final Game g = all == null ? null : all.games.get(t.game());
        final int seat = g == null ? -1 : g.seat(p);
        if (seat < 0) {
            return;
        }
        if (t.kind() == Net.Tic.GAME) {
            // unasked: the save of the last one to leave
            if (!g.relay.saved(seat, t.bytes(), System.nanoTime()) && !g.relay.bring(seat, t.bytes()) && t.bytes().length > 0
                && g.relay.playing() == 1) {
                g.kept(t.bytes());
                g.asLeft = true;
            }
        } else {
            g.relay.record(seat, t.bytes());
        }
    }

    public static void changed(ServerLevel level, BlockPos pos, BlockState state) {
        final Games all = running;
        final Game g = all == null ? null : all.at(pos.getX());
        if (g == null) {
            return;
        }
        final int[] boxes = LevelBlocks.boxes(g.anchor(), level, pos, state);
        final ByteBuffer b = ByteBuffer.allocate(3 + (4 + boxes.length) * 4).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 2).putShort((short) ((4 + boxes.length) * 4));
        b.putInt(pos.getX()).putInt(pos.getY()).putInt(pos.getZ()).putInt(LevelBlocks.hides(state) ? 1 : 0);
        for (int v : boxes) {
            b.putInt(v);
        }
        g.relay.change(b.array());
    }

    private Game at(double x) {
        final int place = place(x);
        for (Game g : games.values()) {
            if (g.place == place) {
                return g;
            }
        }
        return null;
    }

    public static LevelShots.Frame frame(int place) {
        final Games all = running;
        final Game g = all == null ? null : all.at(place * (double) APART);
        return g == null || g.ground == null ? null : new LevelShots.Frame(g.anchor(), g.ground.solid(), g.ground, g.ground);
    }

    public static boolean shot(Projectile shot, int id, int damage) {
        final Games all = running;
        final Game g = all == null || place(shot.getX()) == 0 ? null : all.at(shot.getX());
        if (g != null && shot.getOwner() instanceof ServerPlayer p && g.seat(p) >= 0) {
            send(p, Net.talk(Net.SHOT, g.id, b -> b.writeVarInt(id).writeVarInt(damage)));
        }
        return g != null;
    }

    public static SteveLevel rules(ServerPlayer p) {
        final Games all = running;
        for (Game g : all == null ? List.<Game>of() : all.games.values()) {
            if (g.loaded != null && g.seat(p) >= 0) {
                return g.steve != null ? g.steve : g.loaded.level(g.level, 4, null);
            }
        }
        return null;
    }

    public static int place(double x) {
        return (int) Math.floor((x + APART / 2.0) / APART);
    }

    public static void heard(ServerPlayer p, Net.Talk t) {
        final Games g = running;
        if (g != null) {
            try {
                g.hear(p, t);
            } catch (RuntimeException e) {
                LOG.warn("{} said something about a DOOM game that makes no sense", p.getGameProfile().name(), e);
            }
        }
    }

    private void hear(ServerPlayer p, Net.Talk t) {
        final FriendlyByteBuf b = t.read();
        switch (t.what()) {
            case Net.START -> start(p, b.readUtf(), b.readUtf(), b.readBoolean(), WadList.read(b), b.readBoolean());
            case Net.JOIN -> join(p, games.get(t.game()), b.readBoolean());
            case Net.HELLO -> versions.put(p.getUUID(), b.readUtf(64));
            default -> {
                final Game g = games.get(t.game());
                final int seat = g == null ? -1 : g.seat(p);
                if (seat < 0) {
                    SteveDeeds.hear(p, t.what(), b);
                    return;
                }
                switch (t.what()) {
                    case Net.UP -> up(p, g, seat, b);
                    case Net.CAUGHT_UP -> g.relay.caughtUp(seat);
                    case Net.HASH -> {
                        if (g.relay.hash(seat, b.readVarInt(), b.readLong())) {
                            LOG.info("a player's engine of {} parted from the others and is mended", g.name);
                        }
                    }
                    case Net.GROUND -> {
                        if (seat == g.eyes) {
                            g.ground = Ground.read(b, g.ground);
                        }
                    }
                    case Net.LEVEL -> level(g, b.readVarInt(), b.readUtf(), b.readDouble(), b.readVarInt(), b.readVarInt());
                    case Net.TALLY -> g.paid[seat] = SteveDeeds.tally(p, b, g.paid[seat]);
                    case Net.LEAVE -> {
                        leave(p, g, seat, null);
                        LevelWorld.sendBack(server, p);
                    }
                    case Net.ENTER -> enter(p, g);
                    default -> SteveDeeds.hear(p, t.what(), b);
                }
            }
        }
    }

    private void start(ServerPlayer p, String name, String args, boolean steve, WadList wads, boolean brings) {
        final boolean op = server.getPlayerList().isOp(p.nameAndId()) || server.isSingleplayerOwner(p.nameAndId());
        final String refused = rules.refuses(wads.names());
        final long started = games.values().stream().filter(g -> !g.offered).count();
        if (other(p)) {
            return;
        }
        if (rules.start() == ServerRules.Who.NOBODY || rules.start() == ServerRules.Who.OPS && !op) {
            out(p, "you can't start games here");
        } else if (refused != null) {
            out(p, refused + " is not allowed here");
        } else if (started >= rules.games() && !makeWay()) {
            out(p, "too many games are running");
        } else {
            quit(p);
            final Game g = add(name, args, wads, p.getGameProfile().name());
            if (brings && server.isSingleplayerOwner(p.nameAndId())) {
                g.brings = true;
            }
            if (join(p, g, steve)) {
                tell(q -> q != p, buttons(p.getGameProfile().name() + " started " + name, g));
            }
        }
    }

    private boolean makeWay() {
        final Game oldest = games.values().stream().filter(g -> !g.offered && g.relay.empty()).min(Comparator.comparingLong(g -> g.left)).orElse(null);
        if (oldest != null) {
            games.remove(oldest.id);
            LevelBlocks.clearPlace(server, oldest.place);
        }
        return oldest != null;
    }

    private Component buttons(String line, Game g) {
        final MutableComponent c = Component.literal(line + " ");
        if (rules.as() != ServerRules.As.STEVE) {
            c.append(" ").append(button(g, "marine"));
        }
        if (rules.as() != ServerRules.As.MARINE) {
            c.append(" ").append(button(g, "steve"));
        }
        return c;
    }

    private static Component button(Game g, String as) {
        return Component.literal("[JOIN AS " + as.toUpperCase(Locale.ROOT) + "]").withStyle(s -> s.withColor(ChatFormatting.GREEN)
            .withClickEvent(new ClickEvent.RunCommand("/latte join " + g.id + " " + as)));
    }

    private Game add(String name, String args, WadList wads, String starter) {
        int place = 1;
        while (at(place * (double) APART) != null) {
            place++;
        }
        final Game g = new Game(++ids, place, name, args, wads, starter);
        games.put(g.id, g);
        return g;
    }

    private boolean join(ServerPlayer p, Game g, boolean steve) {
        if (g == null) {
            out(p, "that game is over");
            return false;
        }
        if (g.seat(p) >= 0) {
            return false;
        }
        if (other(p)) {
            return false;
        }
        quit(p);
        if (g.relay.empty()) {
            configure(g);
        }
        int his = -1;
        if (g.kept != null && g.relay.empty()) {
            his = g.kept.who().indexOf(p.getUUID());
            for (int i = 0; his < 0 && i < g.kept.who().size(); i++) {
                his = g.kept.who().get(i) != null ? i : his;
            }
        }
        final int seat = g.relay.sit(rules.players(), his);
        if (seat < 0) {
            out(p, g.name + " is full");
            return false;
        }
        g.who[seat] = p;
        final boolean as = rules.as() == ServerRules.As.STEVE || steve && rules.as() == ServerRules.As.BOTH;
        final WadList wads = g.wads == null ? WadList.NONE : g.wads;
        send(p, Net.talk(Net.SEAT, g.id, new Seat(g.id, g.name, seat, g.place, as, g.args, wads, g.settings, g.config)::write));
        list();
        return true;
    }

    private boolean other(ServerPlayer p) {
        final String version = versions.get(p.getUUID());
        if (Net.VERSION.equals(version)) {
            return false;
        }
        out(p, "this server has Latte Doom " + Net.VERSION + ", you have " + (version == null ? "another" : version));
        return true;
    }

    private void configure(Game g) {
        final List<String> wads = new ArrayList<>();
        for (String name : g.wads == null ? Wish.parse(g.args).names() : g.wads.files().stream().filter(f -> f.kind() != WadList.PATCH)
            .map(WadList.Entry::name).toList()) {
            wads.add(0, SteveFolder.stem(name));
        }
        g.config = GameConfig.of(folder, wads);
        g.loaded = g.config.load();
        g.loaded.problems.forEach(w -> LOG.warn("Steve's config: {}", w));
    }

    private void up(ServerPlayer p, Game g, int seat, FriendlyByteBuf b) {
        final byte[] settings = b.readByteArray();
        final WadList wads = WadList.read(b);
        if (g.settings.length == 0) {
            g.settings = settings;
            g.wads = g.wads == null ? wads : g.wads;
        }
        if (g.brings) {
            g.brings = false;
            g.brought = LevelBlocks.standing(server, 0);
            LevelBlocks.clearPlace(server, 0);
        }
        g.asLeft = false;
        g.relay.up(seat);
        g.up[seat] = true;
        g.look();
    }

    private void enter(ServerPlayer p, Game g) {
        final ServerLevel world = server.getLevel(LevelWorld.KEY);
        if (world == null || LevelWorld.KEY.equals(p.level().dimension()) && place(p.getX()) == g.place) {
            return;
        }
        if (!p.level().dimension().equals(LevelWorld.KEY)) {
            LevelWorld.remember(server, p.getUUID(), p.level().dimension(), p.getX(), p.getY(), p.getZ());
        }
        p.teleportTo(world, g.place * (double) APART + 0.5, 100, 0.5, Set.of(), p.getYRot(), p.getXRot(), false);
    }

    private void level(Game g, int count, String name, double anchorY, int skill, int card) {
        if (g.loaded != null && (g.steve == null || count > g.levels)) {
            g.steve = g.loaded.level(name, skill, g.loaded.cardKey(card));
        }
        if (count <= g.levels || !Double.isFinite(anchorY)) {
            return;
        }
        final boolean first = g.levels == Integer.MIN_VALUE;
        g.levels = count;
        Arrays.fill(g.paid, 0);
        g.level = name;
        g.skill = skill;
        g.anchorY = anchorY;
        if (!first) {
            LevelBlocks.clearPlace(server, g.place);
        } else if (g.brought != null) {
            LevelBlocks.putBack(server.getLevel(LevelWorld.KEY), g.brought, Double.NaN, g.place * APART);
            g.brought = null;
        }
        list();
    }

    private void leave(ServerPlayer p, Game g, int seat, String why) {
        g.relay.leave(seat);
        g.who[seat] = null;
        g.up[seat] = false;
        if (seat == g.eyes) {
            g.eyes = -1;
            g.look();
        }
        if (why != null) {
            out(p, why);
        }
        if (g.relay.empty()) {
            g.ground = null;
            g.steve = null;
            g.note();
            g.left = System.currentTimeMillis();
            if (rules.keep() && g.kept != null) {
                g.rest();
                if (!g.asLeft) {
                    LevelBlocks.clearPlace(server, g.place);
                    LevelBlocks.putBack(server.getLevel(LevelWorld.KEY), g.kept.blocks(), Double.NaN, 0);
                }
            } else if (g.offered) {
                g.relay = new Relay(g, null);
                g.levels = Integer.MIN_VALUE;
                LevelBlocks.clearPlace(server, g.place);
            } else {
                games.remove(g.id);
                LevelBlocks.clearPlace(server, g.place);
            }
        }
        list();
    }

    private void quit(ServerPlayer p) {
        for (Game g : List.copyOf(games.values())) {
            final int seat = g.seat(p);
            if (seat >= 0) {
                leave(p, g, seat, null);
            }
        }
    }

    public static void gone(ServerPlayer p) {
        final Games g = running;
        if (g != null) {
            g.quit(p);
            g.outside.remove(p.getUUID());
            g.versions.remove(p.getUUID());
        }
    }

    public static void came(ServerPlayer p) {
        final Games g = running;
        if (g != null && ServerPlayNetworking.canSend(p, Net.Talk.TYPE)) {
            send(p, g.listing());
            for (Game game : g.games.values()) {
                if (!game.players().isEmpty()) {
                    p.sendSystemMessage(g.buttons(String.join(", ", game.players()) + (game.players().size() == 1 ? " plays " : " play ") + game.name, game));
                }
            }
        }
    }

    public static void tick(MinecraftServer server) {
        final Games g = running;
        final ServerLevel world = g == null ? null : server.getLevel(LevelWorld.KEY);
        if (world == null) {
            return;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.level() != world) {
                g.outside.put(p.getUUID(), new Spot(p.level().dimension(), p.getX(), p.getY(), p.getZ()));
            }
        }
        for (ServerPlayer p : List.copyOf(world.players())) {
            final Game there = g.at(p.getX());
            final boolean alone = server.isSingleplayerOwner(p.nameAndId()) && place(p.getX()) == 0;
            if (alone || p.isSpectator() || there != null && there.seat(p) >= 0) {
                continue;
            }
            final Spot from = g.outside.remove(p.getUUID());
            if (from != null) {
                LevelWorld.remember(server, p.getUUID(), from.dimension(), from.x(), from.y(), from.z());
            }
            final boolean played = there != null && !there.players().isEmpty(), mod = ServerPlayNetworking.canSend(p, Net.Talk.TYPE);
            if (played && mod && g.join(p, there, true)) {
                continue;
            }
            LevelWorld.sendBack(server, p);
            if (!played || !mod) {
                p.sendSystemMessage(Component.literal(played ? "Latte Doom is needed to play " + there.name + "."
                    : "There is no DOOM game there."));
            }
        }
        if (server.getTickCount() % 1200 == 0) {
            for (Game game : g.games.values()) {
                if (g.rules.keep() && game.relay.playing() == 1) {
                    game.relay.keep();
                }
            }
        }
    }

    private Net.Talk listing() {
        final List<Listed> all = new ArrayList<>();
        for (Game g : games.values()) {
            all.add(new Listed(g.id, g.offered ? g.name : g.starter + "'s " + g.name, g.level, g.skill, g.players(), rules.players(), rules.as(), g.args,
                g.wads == null ? WadList.NONE : g.wads));
        }
        return Net.talk(Net.GAMES, 0, b -> Listed.write(b, all));
    }

    private void list() {
        final Net.Talk all = listing();
        for (ServerPlayer p : players()) {
            if (ServerPlayNetworking.canSend(p, Net.Talk.TYPE)) {
                send(p, all);
            }
        }
        for (Game g : games.values()) {
            final Net.Talk who = Net.talk(Net.WHO, g.id, b -> {
                for (ServerPlayer p : g.who) {
                    b.writeOptional(Optional.ofNullable(p).map(ServerPlayer::getUUID), (o, id) -> o.writeUUID(id));
                }
            });
            for (ServerPlayer p : g.who) {
                if (p != null) {
                    send(p, who);
                }
            }
        }
    }

    private void tell(java.util.function.Predicate<ServerPlayer> who, Component line) {
        for (ServerPlayer p : players()) {
            if (who.test(p) && ServerPlayNetworking.canSend(p, Net.Talk.TYPE)) {
                p.sendSystemMessage(line);
            }
        }
    }

    private Collection<ServerPlayer> players() {
        return List.copyOf(server.getPlayerList().getPlayers());
    }

    private static void out(ServerPlayer p, String why) {
        send(p, Net.talk(Net.OUT, 0, b -> b.writeUtf(why)));
    }

    static void send(ServerPlayer p, CustomPacketPayload payload) {
        ServerPlayNetworking.send(p, payload);
    }
}
