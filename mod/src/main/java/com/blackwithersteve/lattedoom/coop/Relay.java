package com.blackwithersteve.lattedoom.coop;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// one shared game on the server: the players' records made into the tics every engine runs
public final class Relay {
    public static final int SEATS = 4;
    public static final long TIC = 1_000_000_000L / 35;
    // how long a tic waits for a player who was on time until now
    static final long GRACE = 120_000_000L;
    static final long MELT = 3_000_000_000L;
    // a refused save (between two levels) is asked for again after this
    private static final long AGAIN = 1_000_000_000L, UNANSWERED = 10_000_000_000L;
    private static final int SAVE = 1, HASHES = 128;

    public interface Out {
        void set(int seat, byte[] set);

        void load(int seat, byte[] game);

        void kept(byte[] game);
    }

    private enum State { EMPTY, STARTING, WAITING, CATCHING, PLAYING }

    private static final class Seat {
        State state = State.EMPTY;
        final Deque<byte[]> records = new ArrayDeque<>();
        List<byte[]> since;
        boolean drifted, late;
        long playing;
    }

    private final Out out;
    private final Seat[] seats = new Seat[SEATS];
    private final ByteArrayOutputStream world = new ByteArrayOutputStream();
    private final Map<Integer, long[]> hashes = new HashMap<>();
    private byte[] kept;
    private long lastTic, askedAt, again, tics;
    private int asked = -1;
    private boolean keep;

    public Relay(Out out, byte[] kept) {
        this.out = out;
        this.kept = kept;
        for (int i = 0; i < SEATS; i++) {
            seats[i] = new Seat();
        }
    }

    // a free seat for a player whose engine is about to start, -1 when there is none. wish: that one if it is free
    public synchronized int sit(int most, int wish) {
        int free = -1, taken = 0;
        for (int i = SEATS - 1; i >= 0; i--) {
            if (seats[i].state == State.EMPTY) {
                free = i;
            } else {
                taken++;
            }
        }
        if (free < 0 || taken >= most) {
            return -1;
        }
        if (wish >= 0 && seats[wish].state == State.EMPTY) {
            free = wish;
        }
        seats[free] = new Seat();
        seats[free].state = State.STARTING;
        return free;
    }

    public synchronized void leave(int seat) {
        seats[seat] = new Seat();
        if (asked == seat) {
            forget();
        }
    }

    public synchronized boolean bring(int seat, byte[] game) {
        if (kept != null || playing() > 0 || seats[seat].state != State.STARTING || game.length == 0) {
            return false;
        }
        kept = game;
        return true;
    }

    public synchronized void up(int seat) {
        final Seat s = seats[seat];
        if (s.state != State.STARTING) {
            return;
        }
        if (playing() > 0) {
            s.state = State.WAITING;
        } else if (kept != null) {
            s.state = State.CATCHING;
            out.load(seat, kept);
        } else {
            play(s);
        }
    }

    public synchronized void caughtUp(int seat) {
        if (seats[seat].state == State.CATCHING) {
            play(seats[seat]);
        }
    }

    private void play(Seat s) {
        s.state = State.PLAYING;
        s.since = null;
        s.records.clear();
        s.playing = tics;
        s.late = true;
    }

    public synchronized void record(int seat, byte[] record) {
        final Seat s = seats[seat];
        if (s.state == State.PLAYING && s.records.size() < 1000) {
            s.records.add(record);
            s.late = false;
        }
    }

    // what the server changes in the game's level, in latte_api.h's form after a set's records
    public synchronized void change(byte[] bytes) {
        if (playing() > 0) {
            world.writeBytes(bytes);
        }
    }

    public synchronized void keep() {
        keep = true;
    }

    // empty: not now. false: nobody had asked
    public synchronized boolean saved(int seat, byte[] game, long now) {
        if (seat != asked) {
            return false;
        }
        if (game.length == 0) {
            forget();
            again = now + AGAIN;
            return true;
        }
        asked = -1;
        if (keep) {
            keep = false;
            kept = game;
            out.kept(game);
        }
        for (int i = 0; i < SEATS; i++) {
            final Seat s = seats[i];
            if (s.since == null || s.state != State.WAITING && !s.drifted) {
                continue;
            }
            out.load(i, game);
            for (byte[] set : s.since) {
                out.set(i, set);
            }
            s.drifted = false;
            if (s.state == State.WAITING) {
                s.state = State.CATCHING;
            }
            s.since = null;
        }
        return true;
    }

    private void forget() {
        asked = -1;
        for (Seat s : seats) {
            s.since = null;
        }
    }

    // true: the hash is not the others'
    public synchronized boolean hash(int seat, int tic, long hash) {
        final Seat s = seats[seat];
        if (s.state != State.PLAYING || s.drifted) {
            return false;
        }
        hashes.keySet().removeIf(t -> t < tic - HASHES * 35);
        final long[] all = hashes.computeIfAbsent(tic, t -> new long[SEATS * 2]);
        all[seat * 2] = 1;
        all[seat * 2 + 1] = hash;
        int with = 0, against = 0, older = -1;
        for (int i = 0; i < SEATS; i++) {
            if (all[i * 2] != 0 && seats[i].state == State.PLAYING) {
                if (all[i * 2 + 1] == hash) {
                    with++;
                } else {
                    against++;
                    older = older < 0 || seats[i].playing < seats[older].playing ? i : older;
                }
            }
        }
        if (against == 0 || with > against) {
            return false;
        }
        final int wrong = against > with || seats[older].playing < s.playing || seats[older].playing == s.playing && older < seat ? seat : older;
        seats[wrong].drifted = true;
        return true;
    }

    public synchronized int playing() {
        int n = 0;
        for (Seat s : seats) {
            n += s.state == State.PLAYING ? 1 : 0;
        }
        return n;
    }

    public synchronized boolean empty() {
        for (Seat s : seats) {
            if (s.state != State.EMPTY) {
                return false;
            }
        }
        return true;
    }

    public synchronized long tics() {
        return tics;
    }

    // true: there was a tic to make
    public synchronized boolean tick(long now) {
        if (playing() == 0) {
            for (int i = 0; i < SEATS; i++) {
                if (seats[i].state == State.WAITING) {
                    forget();
                    seats[i].state = State.STARTING;
                    up(i);
                    return false;
                }
            }
            return false;
        }
        boolean all = true, none = true;
        for (Seat s : seats) {
            final boolean here = s.state == State.PLAYING && !s.records.isEmpty();
            none &= !here;
            all &= s.state != State.PLAYING || s.late || here;
        }
        final long since = now - lastTic;
        if (since < (none ? MELT : all ? TIC / 2 : TIC + GRACE)) {
            return false;
        }
        lastTic = now;
        if (asked >= 0 && now - askedAt > UNANSWERED) {
            forget();
        }
        final ByteArrayOutputStream set = new ByteArrayOutputStream();
        int mask = 0;
        for (int i = 0; i < SEATS; i++) {
            mask |= seats[i].state == State.PLAYING ? 1 << i : 0;
        }
        set.write(mask);
        for (Seat s : seats) {
            if (s.state != State.PLAYING) {
                continue;
            }
            final int waiting = s.records.size();
            s.late = waiting == 0;
            // more than one once they piled up, so the delay goes down again
            final int take = waiting <= 2 ? Math.min(waiting, 1) : waiting <= 6 ? 2 : Math.min(waiting / 2, 200);
            set.write(take);
            for (int k = 0; k < take; k++) {
                final byte[] r = s.records.remove();
                set.write(r.length);
                set.write(r.length >> 8);
                set.writeBytes(r);
            }
        }
        final boolean ask = asked < 0 && now >= again && ask(set, now);
        set.writeBytes(world.toByteArray());
        world.reset();
        final byte[] bytes = set.toByteArray();
        for (int i = 0; i < SEATS; i++) {
            final Seat s = seats[i];
            if (ask && (s.state == State.WAITING || s.drifted)) {
                s.since = new ArrayList<>();
            }
            if (s.since != null && (s.state == State.WAITING || s.drifted)) {
                s.since.add(bytes);
            }
            if (s.state == State.CATCHING || s.state == State.PLAYING && !(s.drifted && s.since != null)) {
                out.set(i, bytes);
            }
        }
        tics++;
        return true;
    }

    private boolean ask(ByteArrayOutputStream set, long now) {
        boolean wanted = keep;
        int by = -1;
        for (int i = 0; i < SEATS; i++) {
            final Seat s = seats[i];
            wanted |= s.state == State.WAITING || s.drifted;
            if (s.state == State.PLAYING && !s.drifted && !s.late && (by < 0 || s.playing < seats[by].playing)) {
                by = i;
            }
        }
        if (!wanted || by < 0) {
            return false;
        }
        set.writeBytes(new byte[] {SAVE, 1, 0, (byte) by});
        asked = by;
        askedAt = now;
        return true;
    }
}
