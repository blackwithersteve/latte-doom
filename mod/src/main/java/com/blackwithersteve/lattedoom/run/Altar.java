package com.blackwithersteve.lattedoom.run;

import java.util.List;

public final class Altar {
    public static final int ITEM_ROWS = 7, OFFER_ROWS = 10;
    public static final int ITEMS = 0, OFFERS = 1, BACK = 2, ENCHANT = 3;
    public static final int ITEM_Y = 24, ITEM_STEP = 21, OFFER_Y = 26, OFFER_STEP = 15;
    public static final int BUTTON_Y = 182;
    static final int[] LEFT = {6, 126}, RIGHT = {130, 314}, PANEL = {18, 176}, BACK_X = {6, 60}, ENCHANT_X = {252, 314};

    public enum Key { UP, DOWN, LEFT, RIGHT, ENTER, BACK }

    public enum State { OK, POOR, CONFLICT, MAX }

    public record Offer(String key, String name, int now, int next, int price, State state) {
    }

    // slot -1 is STEVE
    public record Entry(int slot, String name, Object icon, List<Offer> offers) {
    }

    private List<Entry> entries;
    private int level, item, itemTop, offer, offerTop, focus = ITEMS;
    private Offer buy;
    private int buySlot;
    private boolean leave;

    public Altar(List<Entry> entries, int level) {
        this.entries = entries;
        this.level = level;
    }

    public void update(List<Entry> fresh, int level) {
        final Entry was = selected();
        final Offer had = selectedOffer();
        this.entries = fresh;
        this.level = level;
        int at = 0;
        for (int i = 0; was != null && i < fresh.size(); i++) {
            if (fresh.get(i).slot() == was.slot()) {
                at = i;
                break;
            }
        }
        item = Math.min(at, Math.max(0, fresh.size() - 1));
        if (was == null || selected() == null || selected().slot() != was.slot()) {
            offer = offerTop = 0;
        } else if (had != null) {
            final List<Offer> offers = selected().offers();
            for (int i = 0; i < offers.size(); i++) {
                if (offers.get(i).key().equals(had.key())) {
                    offer = i;
                    break;
                }
            }
            offer = Math.min(offer, Math.max(0, offers.size() - 1));
        }
        keepInView();
    }

    public List<Entry> entries() {
        return entries;
    }

    public int level() {
        return level;
    }

    public int item() {
        return item;
    }

    public int itemTop() {
        return itemTop;
    }

    public int offer() {
        return offer;
    }

    public int offerTop() {
        return offerTop;
    }

    public int focus() {
        return focus;
    }

    public Entry selected() {
        return item < entries.size() ? entries.get(item) : null;
    }

    public Offer selectedOffer() {
        final Entry e = selected();
        return e == null || offer >= e.offers().size() ? null : e.offers().get(offer);
    }

    public boolean canBuy() {
        final Offer o = selectedOffer();
        return o != null && o.state() == State.OK;
    }

    public Offer takeBuy() {
        final Offer o = buy;
        buy = null;
        return o;
    }

    public int buySlot() {
        return buySlot;
    }

    public boolean takeLeave() {
        final boolean l = leave;
        leave = false;
        return l;
    }

    public void key(Key k) {
        final int offers = selected() == null ? 0 : selected().offers().size();
        switch (k) {
            case UP -> {
                if (focus == ITEMS && item > 0) {
                    choose(item - 1);
                } else if (focus == OFFERS && offer > 0) {
                    offer--;
                } else if (focus == BACK) {
                    focus = ITEMS;
                } else if (focus == ENCHANT) {
                    focus = offers > 0 ? OFFERS : ITEMS;
                }
            }
            case DOWN -> {
                if (focus == ITEMS) {
                    if (item + 1 < entries.size()) {
                        choose(item + 1);
                    } else {
                        focus = BACK;
                    }
                } else if (focus == OFFERS) {
                    if (offer + 1 < offers) {
                        offer++;
                    } else {
                        focus = ENCHANT;
                    }
                }
            }
            case LEFT -> focus = focus == OFFERS ? ITEMS : focus == ENCHANT ? BACK : focus;
            case RIGHT -> focus = focus == ITEMS && offers > 0 ? OFFERS : focus == BACK ? ENCHANT : focus;
            case ENTER -> {
                if (focus == ITEMS && offers > 0) {
                    focus = OFFERS;
                } else if (focus == OFFERS || focus == ENCHANT) {
                    buy();
                } else if (focus == BACK) {
                    leave = true;
                }
            }
            case BACK -> leave = true;
        }
        keepInView();
    }

    private void choose(int i) {
        if (i != item) {
            item = i;
            offer = offerTop = 0;
        }
    }

    private void buy() {
        if (canBuy()) {
            buy = selectedOffer();
            buySlot = selected().slot();
        }
    }

    private void keepInView() {
        itemTop = Math.max(0, Math.min(itemTop, entries.size() - ITEM_ROWS));
        if (item < itemTop) {
            itemTop = item;
        } else if (item >= itemTop + ITEM_ROWS) {
            itemTop = item - ITEM_ROWS + 1;
        }
        final int offers = selected() == null ? 0 : selected().offers().size();
        offerTop = Math.max(0, Math.min(offerTop, offers - OFFER_ROWS));
        if (offer < offerTop) {
            offerTop = offer;
        } else if (offer >= offerTop + OFFER_ROWS) {
            offerTop = offer - OFFER_ROWS + 1;
        }
    }

    private int itemAt(double x, double y) {
        final int i = (int) Math.floor((y - (ITEM_Y - 3)) / ITEM_STEP);
        return x >= LEFT[0] && x < LEFT[1] && y >= PANEL[0] && y < PANEL[1] && i >= 0 && i < ITEM_ROWS && itemTop + i < entries.size()
            ? itemTop + i : -1;
    }

    private int offerAt(double x, double y) {
        final int i = (int) Math.floor((y - (OFFER_Y - 4)) / OFFER_STEP);
        final int offers = selected() == null ? 0 : selected().offers().size();
        return x >= RIGHT[0] && x < RIGHT[1] && y >= PANEL[0] && y < PANEL[1] && i >= 0 && i < OFFER_ROWS && offerTop + i < offers
            ? offerTop + i : -1;
    }

    private static boolean on(int[] xs, double x, double y) {
        return x >= xs[0] && x < xs[1] && y >= BUTTON_Y && y < BUTTON_Y + 15;
    }

    public void hover(double x, double y) {
        final int i = itemAt(x, y), o = offerAt(x, y);
        if (i >= 0) {
            choose(i);
            focus = ITEMS;
        } else if (o >= 0) {
            offer = o;
            focus = OFFERS;
        } else if (on(BACK_X, x, y)) {
            focus = BACK;
        } else if (on(ENCHANT_X, x, y)) {
            focus = ENCHANT;
        }
    }

    public void click(double x, double y, boolean twice) {
        final int i = itemAt(x, y), o = offerAt(x, y);
        if (i >= 0) {
            choose(i);
            focus = ITEMS;
        } else if (o >= 0) {
            offer = o;
            focus = OFFERS;
            if (twice) {
                buy();
            }
        } else if (on(BACK_X, x, y)) {
            focus = BACK;
            leave = true;
        } else if (on(ENCHANT_X, x, y)) {
            focus = ENCHANT;
            buy();
        }
        keepInView();
    }

    public void scroll(double x, double y, double amount) {
        final int step = amount > 0 ? -1 : amount < 0 ? 1 : 0;
        if (x < RIGHT[0]) {
            itemTop = Math.max(0, Math.min(itemTop + step, entries.size() - ITEM_ROWS));
        } else {
            final int offers = selected() == null ? 0 : selected().offers().size();
            offerTop = Math.max(0, Math.min(offerTop + step, offers - OFFER_ROWS));
        }
    }
}
