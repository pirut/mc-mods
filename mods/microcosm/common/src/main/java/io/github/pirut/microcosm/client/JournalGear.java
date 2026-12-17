package io.github.pirut.microcosm.client;

import io.github.pirut.microcosm.Microcosm;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Illustrated examples in plate order. Each ingredient occupies one inventory crafting slot. */
record JournalGear(ItemStack result, List<ItemStack> ingredients, Component instructions) {
    // Resolve stacks only when the journal opens, after registration on either loader.
    static List<JournalGear> pages() {
        ItemStack silk = stack("dew_silk"), resin = stack("sun_resin");
        ItemStack petal = stack("petal_sail"), copper = Items.COPPER_INGOT.getDefaultInstance();
        return List.of(
                new JournalGear(petal, List.of(silk, Items.STRING.getDefaultInstance(),
                        Items.STICK.getDefaultInstance(), Items.STICK.getDefaultInstance()), use("petal_sail")),
                new JournalGear(stack("sun_sail"), List.of(petal, resin, copper), use("sun_sail")),
                new JournalGear(stack("field_lantern"), List.of(silk, resin, copper, Items.GLASS.getDefaultInstance()),
                        use("field_lantern")));
    }

    Component recipe() {
        return Component.translatable("microcosm.journal.gear.recipe", result.getHoverName(),
                ComponentUtils.formatList(ingredients, ItemStack::getHoverName));
    }

    private static ItemStack stack(String name) {
        return BuiltInRegistries.ITEM.get(Microcosm.id(name)).getDefaultInstance();
    }

    private static Component use(String name) {
        return Component.translatable("microcosm.journal.gear." + name);
    }
}
