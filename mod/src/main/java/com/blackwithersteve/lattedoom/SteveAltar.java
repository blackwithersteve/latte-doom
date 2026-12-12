package com.blackwithersteve.lattedoom;

import com.blackwithersteve.lattedoom.run.Altar;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class SteveAltar {
    public static final int STEVE = -1;
    public static final String VITALITY = "vitality", PLATING = "plating", REPAIR = "repair";

    public static int price(Holder<Enchantment> e, int next) {
        return SteveSpoils.level.price(e.getRegisteredName(), next);
    }

    public static int rankPrice(int next) {
        return SteveSpoils.level.rankPrice(next);
    }

    // -1: not mended
    public static int repairPrice(ItemStack s) {
        return SteveSpoils.level.repairPrice(s.getDamageValue(), s.getMaxDamage());
    }

    public static List<Altar.Entry> entries(Player p) {
        final List<Altar.Entry> out = new ArrayList<>();
        final int vitality = p.getAttachedOrElse(SteveGuard.VITALITY, 0), plating = p.getAttachedOrElse(SteveGuard.PLATING, 0);
        out.add(new Altar.Entry(STEVE, "STEVE", null, List.of(rank(p, VITALITY, vitality), rank(p, PLATING, plating))));
        final Inventory inv = p.getInventory();
        for (int slot : slots()) {
            final ItemStack s = inv.getItem(slot);
            if (s.isEmpty()) {
                continue;
            }
            final List<Altar.Offer> offers = offers(p, s);
            if (!offers.isEmpty()) {
                out.add(new Altar.Entry(slot, name(s), s, offers));
            }
        }
        return out;
    }

    private static int[] slots() {
        final int[] order = new int[41];
        int n = 0;
        for (int s = 39; s >= 36; s--) {
            order[n++] = s;
        }
        order[n++] = Inventory.SLOT_OFFHAND;
        for (int s = 0; s < Inventory.INVENTORY_SIZE; s++) {
            order[n++] = s;
        }
        return order;
    }

    private static Altar.Offer rank(Player p, String key, int now) {
        final int next = now + 1, price = rankPrice(next), most = SteveSpoils.level.rankMost;
        final Altar.State st = now >= most ? Altar.State.MAX : affords(p, price) ? Altar.State.OK : Altar.State.POOR;
        return new Altar.Offer(key, key.toUpperCase(Locale.ROOT), now, now >= most ? 0 : next, price, st);
    }

    private static boolean affords(Player p, int price) {
        return p.hasInfiniteMaterials() || p.experienceLevel >= price;
    }

    private static List<Holder<Enchantment>> ordered(Registry<Enchantment> reg) {
        final Set<Holder<Enchantment>> all = new LinkedHashSet<>();
        reg.getTagOrEmpty(EnchantmentTags.TOOLTIP_ORDER).forEach(all::add);
        reg.listElements().sorted((a, b) -> a.getRegisteredName().compareTo(b.getRegisteredName())).forEach(all::add);
        return new ArrayList<>(all);
    }

    static List<Altar.Offer> offers(Player p, ItemStack s) {
        final List<Altar.Offer> out = new ArrayList<>();
        final ItemEnchantments has = s.getEnchantments();
        for (Holder<Enchantment> h : ordered(p.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT))) {
            if (h.is(EnchantmentTags.CURSE) || !h.value().isSupportedItem(s) || !SteveSpoils.level.sells(h.getRegisteredName())) {
                continue;
            }
            final int now = has.getLevel(h), max = SteveSpoils.level.most(h.getRegisteredName(), h.value().getMaxLevel());
            final int price = price(h, now + 1);
            Altar.State st = now >= max ? Altar.State.MAX : affords(p, price) ? Altar.State.OK : Altar.State.POOR;
            for (Holder<Enchantment> other : has.keySet()) {
                if (!other.equals(h) && !Enchantment.areCompatible(h, other)) {
                    st = Altar.State.CONFLICT;
                }
            }
            out.add(new Altar.Offer(h.getRegisteredName(), words(h.getRegisteredName()), now, now >= max ? 0 : now + 1, price, st));
        }
        final int mend = s.isDamageableItem() && s.isDamaged() ? repairPrice(s) : -1;
        if (mend >= 0) {
            out.add(new Altar.Offer(REPAIR, "REPAIR", 0, 0, mend, affords(p, mend) ? Altar.State.OK : Altar.State.POOR));
        }
        return out;
    }

    static String words(String id) {
        return id.substring(id.indexOf(':') + 1).replace('_', ' ').replace('/', ' ').toUpperCase(Locale.ROOT);
    }

    static String name(ItemStack s) {
        if (s.getCustomName() != null) {
            final String own = s.getCustomName().getString().toUpperCase(Locale.ROOT).replaceAll("[^ -_]", "").trim();
            if (!own.isEmpty()) {
                return own;
            }
        }
        final String[] w = words(BuiltInRegistries.ITEM.getKey(s.getItem()).toString()).split(" ");
        return w[w.length - 1];
    }

    public static String buy(ServerPlayer sp, int slot, String key) {
        if (slot == STEVE) {
            final boolean vitality = key.equals(VITALITY);
            if (!vitality && !key.equals(PLATING)) {
                return "no such rank";
            }
            final var type = vitality ? SteveGuard.VITALITY : SteveGuard.PLATING;
            final int now = sp.getAttachedOrElse(type, 0), price = rankPrice(now + 1);
            if (now >= SteveSpoils.level.rankMost) {
                return "at his most";
            }
            if (!affords(sp, price)) {
                return "short of levels";
            }
            sp.setAttached(type, now + 1);
            pay(sp, price);
            return null;
        }
        if (slot < 0 || slot > Inventory.SLOT_OFFHAND) {
            return "no such slot";
        }
        final ItemStack s = sp.getInventory().getItem(slot);
        if (s.isEmpty()) {
            return "nothing there";
        }
        for (Altar.Offer o : offers(sp, s)) {
            if (!o.key().equals(key)) {
                continue;
            }
            if (o.state() != Altar.State.OK) {
                return o.state().name().toLowerCase(Locale.ROOT);
            }
            if (key.equals(REPAIR)) {
                s.setDamageValue(0);
            } else {
                final Holder<Enchantment> h = sp.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).listElements()
                    .filter(e -> e.getRegisteredName().equals(key)).findFirst().orElse(null);
                if (h == null) {
                    return "no such enchantment";
                }
                s.enchant(h, o.next());
            }
            pay(sp, o.price());
            sp.getInventory().setChanged();
            return null;
        }
        return "not offered";
    }

    private static void pay(ServerPlayer sp, int price) {
        if (!sp.hasInfiniteMaterials()) {
            sp.giveExperienceLevels(-price);
        }
    }

    private SteveAltar() {
    }
}
