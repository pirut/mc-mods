package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.world.Stacks;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** What somebody wants from the drones: up to 18 kinds of item, each with an amount; and one switch. Shown in a menu as slots with pictures in them. */
public final class Wishes implements Container {
    public static final int SIZE = 18, MOST = 9999;

    private final ItemStack[] what = new ItemStack[SIZE];
    private final int[] n = new int[SIZE];
    private boolean on;
    private final Runnable changed;

    Wishes(Runnable changed) {
        this.changed = changed;
        Arrays.fill(what, ItemStack.EMPTY);
    }

    int amount(int i) {
        return n[i];
    }

    /** SUPPLY: empty it into the Stores. */
    boolean on() {
        return on;
    }

    void on(boolean on) {
        if (this.on == on) return;
        this.on = on;
        changed.run();
    }

    void set(int i, ItemStack item, int amount) {
        if (i < 0 || i >= SIZE) return;
        // The same thing twice would be asked for twice
        if (!item.isEmpty()) for (int k = 0; k < SIZE; k++) if (k != i && ItemStack.isSameItemSameComponents(what[k], item)) return;
        what[i] = item.isEmpty() ? ItemStack.EMPTY : item.copyWithCount(1);
        n[i] = item.isEmpty() ? 0 : Mth.clamp(amount, 1, MOST);
        changed.run();
    }

    /** Into the first empty place, or on top of the amount there is already. */
    boolean add(ItemStack item) {
        int free = -1;
        for (int i = SIZE - 1; i >= 0; i--) {
            if (what[i].isEmpty()) free = i;
            if (!ItemStack.isSameItemSameComponents(what[i], item)) continue;
            set(i, item, n[i] + item.getCount());
            return true;
        }
        if (free < 0) return false;
        set(free, item, item.getCount());
        return true;
    }

    Map<ItemKey, Integer> map() {
        Map<ItemKey, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < SIZE; i++) if (!what[i].isEmpty()) out.put(ItemKey.of(what[i]), n[i]);
        return out;
    }

    CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (int i = 0; i < SIZE; i++) {
            if (what[i].isEmpty()) continue;
            CompoundTag t = new CompoundTag();
            t.putByte("at", (byte) i);
            t.putInt("n", n[i]);
            t.put("item", what[i].save(registries));
            list.add(t);
        }
        if (!list.isEmpty()) tag.put("items", list);
        if (on) tag.putBoolean("on", true);
        return tag;
    }

    /** Doesn't call {@code changed}. Takes any tag: also one from a plan that somebody sent around. */
    void load(CompoundTag tag, HolderLookup.Provider registries) {
        Arrays.fill(what, ItemStack.EMPTY);
        Arrays.fill(n, 0);
        on = tag.getBoolean("on");
        ListTag list = tag.getList("items", Tag.TAG_COMPOUND);
        for (int k = 0; k < Math.min(SIZE, list.size()); k++) {
            CompoundTag t = list.getCompound(k);
            int i = t.getByte("at");
            ItemStack s = i < 0 || i >= SIZE ? ItemStack.EMPTY : Stacks.quietly(registries, t.getCompound("item"));
            if (s.isEmpty()) continue;
            what[i] = s.copyWithCount(1);
            n[i] = Mth.clamp(t.getInt("n"), 1, MOST);
        }
    }

    // ------------------------------------------------------------------ as slots, which only show

    @Override
    public int getContainerSize() {
        return SIZE;
    }

    @Override
    public boolean isEmpty() {
        return List.of(what).stream().allMatch(ItemStack::isEmpty);
    }

    @Override
    public ItemStack getItem(int slot) {
        return what[slot];
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {}

    @Override
    public void setChanged() {}

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public void clearContent() {}
}
