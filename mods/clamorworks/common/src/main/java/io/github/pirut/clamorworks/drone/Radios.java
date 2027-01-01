package io.github.pirut.clamorworks.drone;

import io.github.pirut.lib.Stores;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

/** What each player asked for over their Drone Radio, and what they threw in its bin. Saved with the world; lasts through deaths and lost radios. */
final class Radios extends SavedData {
    private static final String NAME = "clamorworks_radios";
    static final int BIN = 9;

    final class Radio {
        final Wishes wishes = new Wishes(Radios.this::setDirty);
        final SimpleContainer bin = new SimpleContainer(BIN) {
            @Override
            public void setChanged() {
                super.setChanged();
                Radios.this.setDirty();
            }
        };

        /** For a drone. */
        int take(ItemKey item, int n) {
            int got = 0;
            for (int i = 0; i < BIN && got < n; i++) {
                if (item.matches(bin.getItem(i))) got += bin.removeItem(i, n - got).getCount();
            }
            return got;
        }
    }

    private final Map<UUID, Radio> radios = new LinkedHashMap<>();

    static Radio of(ServerPlayer p) {
        return get(p.server).radios.computeIfAbsent(p.getUUID(), k -> get(p.server).new Radio());
    }

    private static Radios get(MinecraftServer server) {
        return Stores.get(server, NAME, Radios::new, Radios::load);
    }

    /** On top of what a player has or has asked for already. Returns what there was no place for. */
    static int ask(ServerPlayer p, Map<Item, Integer> things) {
        Wishes w = of(p).wishes;
        int left = 0;
        for (Map.Entry<Item, Integer> e : things.entrySet()) {
            ItemStack what = new ItemStack(e.getKey());
            int at = -1, free = -1;
            for (int i = Wishes.SIZE - 1; i >= 0; i--) {
                if (w.getItem(i).isEmpty()) free = i;
                else if (ItemStack.isSameItemSameComponents(w.getItem(i), what)) at = i;
            }
            int have = p.getInventory().countItem(e.getKey()), had = at < 0 ? 0 : w.amount(at);
            if (at < 0) at = free;
            if (at < 0) left++;
            else w.set(at, what, (int) Math.min(Wishes.MOST, (long) Math.max(have, had) + e.getValue()));
        }
        return left;
    }

    /** Only somebody with a radio in their pockets gets visits. */
    static boolean carries(ServerPlayer p) {
        Inventory in = p.getInventory();
        for (int i = 0; i < in.getContainerSize(); i++) if (in.getItem(i).is(DroneContent.RADIO.get())) return true;
        return false;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        for (Map.Entry<UUID, Radio> e : radios.entrySet()) {
            Radio r = e.getValue();
            CompoundTag c = r.wishes.save(registries);
            if (!r.bin.isEmpty()) {
                NonNullList<ItemStack> in = NonNullList.withSize(BIN, ItemStack.EMPTY);
                for (int i = 0; i < BIN; i++) in.set(i, r.bin.getItem(i));
                c.put("bin", ContainerHelper.saveAllItems(new CompoundTag(), in, registries));
            }
            if (!c.isEmpty()) tag.put(e.getKey().toString(), c);
        }
        return tag;
    }

    private static Radios load(CompoundTag tag, HolderLookup.Provider registries) {
        Radios all = new Radios();
        for (String key : tag.getAllKeys()) {
            UUID who;
            try {
                who = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            CompoundTag c = tag.getCompound(key);
            Radio r = all.new Radio();
            r.wishes.load(c, registries);
            if (c.contains("bin", Tag.TAG_COMPOUND)) {
                NonNullList<ItemStack> in = NonNullList.withSize(BIN, ItemStack.EMPTY);
                ContainerHelper.loadAllItems(c.getCompound("bin"), in, registries);
                for (int i = 0; i < BIN; i++) r.bin.setItem(i, in.get(i));
            }
            all.radios.put(who, r);
        }
        return all;
    }
}
