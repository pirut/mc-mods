package io.github.pirut.clamorworks.world;

import io.github.pirut.clamorworks.core.plate.Tuning;
import net.minecraft.world.item.ItemStack;

/**
 * A block entity with slots for tuning plates ({@link io.github.pirut.clamorworks.core.plate.Plate}). Every machine is one; {@link #plateSlots()} is 0
 * for those that take none. The items are {@code heat.PlateItem}s; {@code heat.Plates} has the helpers.
 */
public interface PlateHolder {
    /** How many plates fit. */
    int plateSlots();

    /** The plate in a slot, or EMPTY. */
    ItemStack plate(int slot);

    /** Puts a plate (one, or EMPTY) into a slot, as it is: what was there is gone. */
    void setPlate(int slot, ItemStack plate);

    /** What its plates, the masts round it and research make of it right now. Server side. */
    default Tuning tuning() {
        return Tuning.NONE;
    }
}
