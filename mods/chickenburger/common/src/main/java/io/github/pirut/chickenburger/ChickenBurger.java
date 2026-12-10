package io.github.pirut.chickenburger;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

/** Code shared by both loaders. */
public final class ChickenBurger {
    public static final String MOD_ID = "chickenburger";

    /**
     * Played when a Chicken Burger is eaten. Ships as a chicken cluck (assets/chickenburger/sounds.json); a resource
     * pack can swap in any clip by overriding the "chicken_burgah" entry.
     */
    public static final SoundEvent CHICKEN_BURGAH = SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "chicken_burgah"));

    private ChickenBurger() {}
}
