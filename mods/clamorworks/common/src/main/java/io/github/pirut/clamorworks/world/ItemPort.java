package io.github.pirut.clamorworks.world;

import java.util.function.Predicate;
import net.minecraft.world.item.ItemStack;

/** Anything a loader arm can take from or drop into: belts, machines, turrets, reckoners. Implemented by block entities. */
public interface ItemPort {
    /** Takes up to {@code max} items that match. With simulate, nothing changes. Returns EMPTY if there is nothing. */
    ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate);

    /** Offers a stack; returns what did not fit. {@code fromX/Z} is the horizontal step from the arm to this block (belts use it to pick the far lane). */
    ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate);

    /** How many of a kind an arm should bring at once, {@code most} at the highest. */
    default int room(ItemStack kind, int most, int stepX, int stepZ) {
        return most - insert(kind.copyWithCount(most), stepX, stepZ, true).getCount();
    }
}
