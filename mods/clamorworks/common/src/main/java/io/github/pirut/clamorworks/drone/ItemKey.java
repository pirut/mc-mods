package io.github.pirut.clamorworks.drone;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** A kind of item, with its components but without a count: what drones tell things apart by. */
public final class ItemKey {
    private static final Map<Item, ItemKey> PLAIN = new ConcurrentHashMap<>();

    private final ItemStack one;
    private final int hash;

    private ItemKey(ItemStack one) {
        this.one = one;
        hash = ItemStack.hashItemAndComponents(one);
    }

    /** The stack isn't kept. Don't ask for an empty one. */
    public static ItemKey of(ItemStack stack) {
        return stack.getComponentsPatch().isEmpty() ? of(stack.getItem()) : new ItemKey(stack.copyWithCount(1));
    }

    public static ItemKey of(Item item) {
        ItemKey k = PLAIN.get(item);
        if (k == null) PLAIN.put(item, k = new ItemKey(new ItemStack(item)));
        return k;
    }

    public boolean matches(ItemStack stack) {
        return ItemStack.isSameItemSameComponents(one, stack);
    }

    public ItemStack stack(int n) {
        return one.copyWithCount(n);
    }

    /** Nothing but the item: no components of its own. */
    boolean plain() {
        return one.getComponentsPatch().isEmpty();
    }

    public Item item() {
        return one.getItem();
    }

    public int maxStack() {
        return one.getMaxStackSize();
    }

    @Override
    public boolean equals(Object o) {
        return o == this || o instanceof ItemKey k && k.hash == hash && ItemStack.isSameItemSameComponents(one, k.one);
    }

    @Override
    public int hashCode() {
        return hash;
    }

    @Override
    public String toString() {
        return one.toString();
    }
}
