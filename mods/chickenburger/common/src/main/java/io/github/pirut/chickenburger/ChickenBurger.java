package io.github.pirut.chickenburger;

import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;

/** Code shared by both loaders. */
public final class ChickenBurger {
    public static final String MOD_ID = "chickenburger";

    /** Nutrition 20 and saturation 20 (20 x 0.5 x 2): one burger fills an empty hunger bar all the way. */
    public static final FoodProperties FOOD = new FoodProperties.Builder().nutrition(20).saturationModifier(0.5f).build();

    public static Item create() {
        return new Item(new Item.Properties().food(FOOD));
    }

    private ChickenBurger() {}
}
