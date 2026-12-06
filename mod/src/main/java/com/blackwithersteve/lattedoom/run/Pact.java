package com.blackwithersteve.lattedoom.run;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

public final class Pact {
    public static final int CARDS = 0, NONE = 1, TAKE = 2;
    public static final int CARD_X = 12, CARD_STEP = 102, CARD_W = 92, CARD_Y0 = 44, CARD_Y1 = 166, BUTTON_Y = 182;
    static final int[] NONE_X = {6, 92}, TAKE_X = {252, 314};

    public enum Key { UP, DOWN, LEFT, RIGHT, ENTER, BACK }

    // id: LATTE_PACT_*; shown by the first of its sprites the WAD has
    public record Card(int id, String name, String burden, String gift, String xp, String... sprites) {
    }

    public static final List<Card> DECK = List.of(new Card(1, "SWIFT HORDE", "FAST FOES", "ARROWS X2", "XP X1.5", "TROOA1"),
        new Card(2, "THICK HIDES", "TOUGH FOES", "FOOD X2", "XP X1.5", "BOSSA1", "TROOA1"),
        new Card(3, "LONG NIGHT", "DARK HALLS", "FINDS X2", "XP X1.3", "SKULA1"),
        new Card(4, "LEAN TIMES", "WEAK HEALS", "FINDS X2", "XP X1.4", "MEDIA0"),
        new Card(5, "ECHOES", "DEAD RISE", "ORBS X2", "XP X1.6", "VILEA1", "SARGA1"),
        new Card(6, "GLASS JAW", "HARD HITS", "LOOTING +1", "XP X1.6", "SKELA1", "POSSA1"));

    private final List<Card> hand;
    private int chosen, focus = CARDS;
    private Integer taken;
    private boolean back;

    public Pact(List<Card> hand) {
        this.hand = hand;
    }

    public static List<Card> deal(Random r) {
        final List<Card> d = new ArrayList<>(DECK);
        java.util.Collections.shuffle(d, r);
        final List<Card> three = new ArrayList<>(d.subList(0, 3));
        three.sort((a, b) -> Integer.compare(a.id(), b.id()));
        return three;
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
            case ENTER -> {
                if (focus == NONE) {
                    taken = 0;
                } else {
                    taken = hand.get(chosen).id();
                }
            }
            case BACK -> back = true;
        }
    }

    private int cardAt(double x, double y) {
        for (int i = 0; i < hand.size(); i++) {
            final int x0 = CARD_X + i * CARD_STEP;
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
            taken = hand.get(chosen).id();
        }
    }

    @Override
    public String toString() {
        return Arrays.toString(hand.stream().map(Card::name).toArray());
    }
}
