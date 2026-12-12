package com.blackwithersteve.lattedoom.run;

import com.blackwithersteve.lattedoom.picker.DoomCanvas;
import com.blackwithersteve.lattedoom.picker.PickerArt;

import java.util.List;

public final class AltarFrame {
    public static final int W = DoomCanvas.W, H = DoomCanvas.H;
    public static final int ICON_X = 26, BAR_X = 69, BAR_Y = 183;
    static final String FLAT = "FLOOR7_2";

    private AltarFrame() {
    }

    public static void draw(Altar a, PickerArt art, int skullFrame, int[] out) {
        final DoomCanvas c = new DoomCanvas(art, out);
        c.flat(art.flat(FLAT), 0.75);
        c.centred("ALTAR", 0, W, 6, DoomCanvas.GOLD);
        c.shade(Altar.LEFT[0], Altar.PANEL[0], Altar.LEFT[1], Altar.PANEL[1], 0.42);
        c.shade(Altar.RIGHT[0], Altar.PANEL[0], Altar.RIGHT[1], Altar.PANEL[1], 0.42);
        final List<Altar.Entry> entries = a.entries();
        for (int i = 0; i < Altar.ITEM_ROWS && a.itemTop() + i < entries.size(); i++) {
            final int r = a.itemTop() + i, y = Altar.ITEM_Y + i * Altar.ITEM_STEP;
            c.text(c.fit(entries.get(r).name(), Altar.LEFT[1] - 45), 45, y + 5, r == a.item() ? DoomCanvas.GREEN : DoomCanvas.GRAY);
            if (r == a.item()) {
                c.patch(art.skull[skullFrame & 1], 7, y - 1, a.focus() == Altar.ITEMS ? null : DoomCanvas.GRAY);
            }
        }
        c.scrollbar(Altar.LEFT[1] + 2, Altar.PANEL[0] + 3, Altar.PANEL[1] - 3, entries.size(), a.itemTop(), Altar.ITEM_ROWS);
        final Altar.Entry e = a.selected();
        final List<Altar.Offer> offers = e == null ? List.of() : e.offers();
        if (offers.isEmpty()) {
            c.centred("NOTHING TO OFFER", Altar.RIGHT[0], Altar.RIGHT[1], 90, DoomCanvas.DIM);
        }
        for (int i = 0; i < Altar.OFFER_ROWS && a.offerTop() + i < offers.size(); i++) {
            final int r = a.offerTop() + i, y = Altar.OFFER_Y + i * Altar.OFFER_STEP;
            final Altar.Offer o = offers.get(r);
            final boolean chosen = r == a.offer();
            if (chosen && a.focus() == Altar.OFFERS) {
                c.shade(Altar.RIGHT[0] + 2, y - 4, Altar.RIGHT[1] - 2, y + 11, 1.9);
            }
            final int[] tint = o.state() == Altar.State.CONFLICT ? DoomCanvas.DIM : chosen ? DoomCanvas.GREEN
                : o.state() == Altar.State.POOR ? DoomCanvas.RED : o.state() == Altar.State.MAX ? DoomCanvas.GRAY : DoomCanvas.WHITE;
            final boolean levels = !o.key().equals("repair");
            c.text(c.shorten(o.name(), (levels && o.state() != Altar.State.CONFLICT ? 236 : 286) - 136), 136, y, tint);
            if (o.state() == Altar.State.CONFLICT) {
                continue;
            }
            if (levels) {
                c.text(o.now() > 0 ? DoomCanvas.roman(o.now()) : "-", 238, y, DoomCanvas.GRAY);
            }
            if (o.state() == Altar.State.MAX) {
                c.right("MAX", 306, y, DoomCanvas.GRAY);
                continue;
            }
            if (levels) {
                c.text(">", 256, y, DoomCanvas.GRAY);
                c.text(DoomCanvas.roman(o.next()), 266, y, DoomCanvas.WHITE);
            }
            c.right(Integer.toString(o.price()), 306, y, o.state() == Altar.State.POOR ? DoomCanvas.RED : DoomCanvas.GREEN);
        }
        c.scrollbar(Altar.RIGHT[1] + 3, Altar.PANEL[0] + 3, Altar.PANEL[1] - 3, offers.size(), a.offerTop(), Altar.OFFER_ROWS);
        c.centred(Integer.toString(a.level()), BAR_X, BAR_X + 182, BAR_Y - 9, DoomCanvas.GREEN);
        c.button("BACK", Altar.BACK_X[0], Altar.BACK_X[1], Altar.BUTTON_Y, a.focus() == Altar.BACK ? DoomCanvas.WHITE : DoomCanvas.GOLD);
        c.button("ENCHANT", Altar.ENCHANT_X[0], Altar.ENCHANT_X[1], Altar.BUTTON_Y,
            !a.canBuy() ? DoomCanvas.DIM : a.focus() == Altar.ENCHANT ? DoomCanvas.WHITE : DoomCanvas.RED);
    }
}
