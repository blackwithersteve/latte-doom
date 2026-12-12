package com.blackwithersteve.lattedoom.run;

import com.blackwithersteve.lattedoom.config.SteveLevel;
import com.blackwithersteve.lattedoom.picker.DoomCanvas;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public final class Pact {
    public static final int CARDS = 0, NONE = 1, TAKE = 2;
    public static final int CARD_STEP = 102, CARD_W = 92, CARD_Y0 = 44, CARD_Y1 = 166, BUTTON_Y = 182;
    static final int[] NONE_X = {6, 92}, TAKE_X = {252, 314};

    public enum Key { UP, DOWN, LEFT, RIGHT, ENTER, BACK }

    // id: the engine's number, over 0; a line may be null; shown by its first sprite the WAD has
    public record Card(int id, String name, String burden, String gift, String xp, String... sprites) {
    }

    public static Card card(int id, SteveLevel.Card c) {
        return new Card(id, c.name.toUpperCase(Locale.ROOT), c.lines.isEmpty() ? null : c.lines.get(0).toUpperCase(Locale.ROOT),
            c.lines.size() < 2 ? null : c.lines.get(1).toUpperCase(Locale.ROOT), c.levels == 1 ? null : "XP X" + SteveLevel.plain(c.levels),
            c.sprites.toArray(String[]::new));
    }

    private final List<Card> hand;
    private int chosen, focus = CARDS;
    private Integer taken;
    private boolean back;

    public Pact(List<Card> hand) {
        this.hand = hand;
    }

    public static List<Card> deal(List<Card> deck, int dealt, Random r) {
        final List<Card> d = new ArrayList<>(deck);
        Collections.shuffle(d, r);
        final List<Card> hand = new ArrayList<>(d.subList(0, Math.max(0, Math.min(3, Math.min(dealt, d.size())))));
        hand.sort(Comparator.comparingInt(deck::indexOf));
        return hand;
    }

    public static int cardX(int i, int cards) {
        return (DoomCanvas.W - cards * CARD_W - (cards - 1) * (CARD_STEP - CARD_W)) / 2 + i * CARD_STEP;
    }

    public List<Card> hand() {
        return hand;
    }

    public int chosen() {
        return chosen;
    }

    public int focus() {
        return focus;
    }

    public Integer takeChoice() {
        final Integer t = taken;
        taken = null;
        return t;
    }

    public boolean takeBack() {
        final boolean b = back;
        back = false;
        return b;
    }

    public void key(Key k) {
        switch (k) {
            case LEFT -> {
                if (focus == CARDS) {
                    chosen = Math.max(0, chosen - 1);
                } else if (focus == TAKE) {
                    focus = NONE;
                }
            }
            case RIGHT -> {
                if (focus == CARDS) {
                    chosen = Math.min(hand.size() - 1, chosen + 1);
                } else if (focus == NONE) {
                    focus = TAKE;
                }
            }
            case DOWN -> focus = focus == CARDS ? TAKE : focus;
            case UP -> focus = CARDS;
            case ENTER -> taken = focus == NONE || hand.isEmpty() ? 0 : hand.get(chosen).id();
            case BACK -> back = true;
        }
    }

    private int cardAt(double x, double y) {
        for (int i = 0; i < hand.size(); i++) {
            final int x0 = cardX(i, hand.size());
            if (x >= x0 && x < x0 + CARD_W && y >= CARD_Y0 && y < CARD_Y1) {
                return i;
            }
        }
        return -1;
    }

    private static boolean on(int[] xs, double x, double y) {
        return x >= xs[0] && x < xs[1] && y >= BUTTON_Y && y < BUTTON_Y + 15;
    }

    public void hover(double x, double y) {
        final int c = cardAt(x, y);
        if (c >= 0) {
            chosen = c;
            focus = CARDS;
        } else if (on(NONE_X, x, y)) {
            focus = NONE;
        } else if (on(TAKE_X, x, y)) {
            focus = TAKE;
        }
    }

    public void click(double x, double y, boolean twice) {
        final int c = cardAt(x, y);
        if (c >= 0) {
            chosen = c;
            focus = CARDS;
            if (twice) {
                taken = hand.get(c).id();
            }
        } else if (on(NONE_X, x, y)) {
            focus = NONE;
            taken = 0;
        } else if (on(TAKE_X, x, y)) {
            focus = TAKE;
            taken = hand.isEmpty() ? 0 : hand.get(chosen).id();
        }
    }

    @Override
    public String toString() {
        return Arrays.toString(hand.stream().map(Card::name).toArray());
    }
}
