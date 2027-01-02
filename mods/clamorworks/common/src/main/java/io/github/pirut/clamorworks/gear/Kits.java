package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.core.gear.Suit;
import io.github.pirut.clamorworks.core.gear.Trigger;
import io.github.pirut.lib.Stores;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * What each player's gear remembers between ticks: the charge and shield of the armour, and the opened clip of each gun. It is kept
 * here and not on the items, because an item that changes every tick would be sent, and lowered and raised in the hand, every tick.
 */
public final class Kits extends SavedData {
    /** An opened clip: what it was, and what is left of it. */
    static final class Chamber {
        String item = "";
        int left;
    }

    /** One player's. */
    static final class Kit {
        final Suit suit = new Suit();
        final Map<Gun, Chamber> chambers = new EnumMap<>(Gun.class);
        final Trigger trigger = new Trigger();
        Gun gun;
        /** Hits of this tick, told to the shooter at its end. */
        int hits, kills;
        /** What the HUD was last told. */
        long told;
        int lit, pulseIn, zapIn;
        /** A clip is being changed: ticks it takes, until the HUD has been told. */
        int opening;
        boolean suitOn, hopped;
        /** The cinder lining works: fire is nothing to them, and lava carries them. */
        boolean lined;
        /** When this player was last told that something does not burn. */
        long coldTold;

        Chamber chamber(Gun g) {
            return chambers.computeIfAbsent(g, k -> new Chamber());
        }
    }

    private final Map<UUID, Kit> kits = new HashMap<>();

    public static Kits of(MinecraftServer server) {
        return Stores.get(server, "clamorworks_kits", Kits::new, Kits::load);
    }

    static Kit of(ServerPlayer player) {
        Kits k = of(player.server);
        k.setDirty();
        return k.kits.computeIfAbsent(player.getUUID(), id -> new Kit());
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        for (Map.Entry<UUID, Kit> e : kits.entrySet()) {
            Kit k = e.getValue();
            CompoundTag t = new CompoundTag();
            if (k.suit.charge > 0) t.putDouble("charge", k.suit.charge);
            if (k.suit.shield > 0) t.putDouble("shield", k.suit.shield);
            for (Map.Entry<Gun, Chamber> c : k.chambers.entrySet()) {
                if (c.getValue().left <= 0) continue;
                t.putString(c.getKey().id, c.getValue().item);
                t.putInt(c.getKey().id + "_left", c.getValue().left);
            }
            if (!t.isEmpty()) tag.put(e.getKey().toString(), t);
        }
        return tag;
    }

    private static Kits load(CompoundTag tag, HolderLookup.Provider registries) {
        Kits out = new Kits();
        for (String id : tag.getAllKeys()) {
            CompoundTag t = tag.getCompound(id);
            Kit k = new Kit();
            k.suit.charge = t.getDouble("charge");
            k.suit.shield = t.getDouble("shield");
            for (Gun g : Gun.values()) {
                if (!t.contains(g.id) || g.load(t.getString(g.id)) == null) continue;
                Chamber c = k.chamber(g);
                c.item = t.getString(g.id);
                c.left = Math.min(t.getInt(g.id + "_left"), g.load(c.item).shots());
            }
            try {
                out.kits.put(UUID.fromString(id), k);
            } catch (IllegalArgumentException e) {
                // Not a player's id: leave it
            }
        }
        return out;
    }
}
