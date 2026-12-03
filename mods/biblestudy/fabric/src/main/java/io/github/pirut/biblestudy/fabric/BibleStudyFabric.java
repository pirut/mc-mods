package io.github.pirut.biblestudy.fabric;

import io.github.pirut.biblestudy.BibleItem;
import io.github.pirut.biblestudy.BibleStudy;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;

public final class BibleStudyFabric implements ModInitializer {
    public static final Item BIBLE = new BibleItem();

    @Override
    public void onInitialize() {
        Registry.register(BuiltInRegistries.ITEM, ResourceLocation.fromNamespaceAndPath(BibleStudy.MOD_ID, "bible"), BIBLE);
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(entries -> entries.accept(BIBLE));
    }
}
