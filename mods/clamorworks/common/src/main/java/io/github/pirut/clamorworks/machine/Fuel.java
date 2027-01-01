package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.Platform;
import net.minecraft.world.item.ItemStack;

/** What burns, and how long: one answer for machines, furnaces, arms, vehicles and trains. */
public final class Fuel {
    /** Ticks one of these items burns, 0 if it doesn't. Knows our own fuels and other mods' on both loaders, on either side. */
    public static int ticks(ItemStack stack) {
        return stack.isEmpty() ? 0 : Platform.get().burnTicks(stack);
    }

    private Fuel() {}
}
