package io.github.pirut.chickenburger.fabric;

import io.github.pirut.chickenburger.ChickenBurger;
import io.github.pirut.chickenburger.ChickenBurgerItem;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;

public final class ChickenBurgerFabric implements ModInitializer {
    public static final Item CHICKEN_BURGER = new ChickenBurgerItem();

    @Override
    public void onInitialize() {
        Registry.register(BuiltInRegistries.ITEM, ResourceLocation.fromNamespaceAndPath(ChickenBurger.MOD_ID, "chicken_burger"), CHICKEN_BURGER);
        Registry.register(BuiltInRegistries.SOUND_EVENT, ChickenBurger.CHICKEN_BURGAH.getLocation(), ChickenBurger.CHICKEN_BURGAH);
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FOOD_AND_DRINKS).register(entries -> entries.accept(CHICKEN_BURGER));
    }
}
