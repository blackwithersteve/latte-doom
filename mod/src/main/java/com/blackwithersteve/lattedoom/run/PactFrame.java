package com.blackwithersteve.lattedoom.run;

import com.blackwithersteve.lattedoom.picker.DoomCanvas;
import com.blackwithersteve.lattedoom.picker.DoomPatch;
import com.blackwithersteve.lattedoom.picker.PickerArt;

public final class PactFrame {
    public static final int W = DoomCanvas.W, H = DoomCanvas.H;

    private PactFrame() {
    }

    public static void draw(Pact p, PickerArt art, String next, int[] out) {
        final DoomCanvas c = new DoomCanvas(art, out);
        final DoomPatch back = art.patch("INTERPIC");
        if (back != null) {
            c.fill(0, 0, W, H, new int[]{0, 0, 0});
            c.patch(back, (W - back.width()) / 2, 0, null);
        } else {
            c.flat(art.flat(AltarFrame.FLAT), 1.0);
        }
        c.shade(0, 0, W, H, 0.55);
        final DoomPatch enter = art.patch("WIENTER"), name = next == null ? null : art.patch(next);
        if (enter != null) {
            c.patch(enter, (W - enter.width()) / 2, 2, null);
        }
        if (name != null) {
            c.patch(name, (W - name.width()) / 2, 2 + (enter == null ? 0 : enter.height() * 5 / 4), null);
        }
        for (int i = 0; i < p.hand().size(); i++) {
            final Pact.Card card = p.hand().get(i);
            final int x0 = Pact.cardX(i, p.hand().size()), x1 = x0 + Pact.CARD_W;
            c.shade(x0, Pact.CARD_Y0, x1, Pact.CARD_Y1, 0.35);
            if (i == p.chosen()) {
                c.fill(x0, Pact.CARD_Y0, x1, Pact.CARD_Y0 + 1, DoomCanvas.GOLD);
                c.fill(x0, Pact.CARD_Y1 - 1, x1, Pact.CARD_Y1, DoomCanvas.GOLD);
                c.fill(x0, Pact.CARD_Y0, x0 + 1, Pact.CARD_Y1, DoomCanvas.GOLD);
                c.fill(x1 - 1, Pact.CARD_Y0, x1, Pact.CARD_Y1, DoomCanvas.GOLD);
            }
            DoomPatch sprite = null;
            for (String s : card.sprites()) {
                if (sprite == null) {
                    sprite = art.patch(s);
                }
            }
            if (sprite != null) {
                final double k = Math.min(1.0, Math.min(64.0 / sprite.height(), 84.0 / sprite.width()));
                c.scaled(sprite, x0 + 46 - (int) (sprite.width() * k) / 2, 112 - (int) (sprite.height() * k), k);
            }
            c.centred(card.name(), x0, x1, 118, DoomCanvas.GOLD);
            if (card.burden() != null) {
                c.centred(card.burden(), x0, x1, 132, DoomCanvas.GRAY);
            }
            if (card.gift() != null) {
                c.centred(card.gift(), x0, x1, 144, DoomCanvas.WHITE);
            }
            if (card.xp() != null) {
                c.centred(card.xp(), x0, x1, 154, DoomCanvas.GREEN);
            }
        }
        c.button("NO PACT", Pact.NONE_X[0], Pact.NONE_X[1], Pact.BUTTON_Y, p.focus() == Pact.NONE ? DoomCanvas.WHITE : DoomCanvas.GOLD);
        c.button("TAKE", Pact.TAKE_X[0], Pact.TAKE_X[1], Pact.BUTTON_Y, p.focus() == Pact.TAKE ? DoomCanvas.WHITE : DoomCanvas.RED);
    }
}
