package io.github.pirut.microcosm.fabric;

import io.github.pirut.microcosm.BellBlock;
import io.github.pirut.microcosm.BellStalkBlock;
import io.github.pirut.microcosm.Discovery;
import io.github.pirut.microcosm.FieldJournal;
import io.github.pirut.microcosm.FieldLanternBlock;
import io.github.pirut.microcosm.Giants;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.SailItem;
import io.github.pirut.microcosm.ShrinkRayItem;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.TinyWorld;
import io.github.pirut.microcosm.net.GiantsPayload;
import io.github.pirut.microcosm.net.JournalPayload;
import io.github.pirut.microcosm.net.TinyBuildPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;

public final class MicrocosmFabric implements ModInitializer {
    static final BellBlock DEWBELL = new BellBlock(false);
    static final BellBlock SUNBELL = new BellBlock(true);
    static final BellStalkBlock DEWBELL_STALK = new BellStalkBlock(false);
    static final BellStalkBlock SUNBELL_STALK = new BellStalkBlock(true);
    static final FieldLanternBlock FIELD_LANTERN = new FieldLanternBlock();
    static final SailItem PETAL_SAIL = new SailItem(new Item.Properties(), false);
    static final SailItem SUN_SAIL = new SailItem(new Item.Properties(), true);

    @Override
    public void onInitialize() {
        Registry.register(BuiltInRegistries.BLOCK, Microcosm.id("dewbell"), DEWBELL);
        Registry.register(BuiltInRegistries.BLOCK, Microcosm.id("sunbell"), SUNBELL);
        Registry.register(BuiltInRegistries.BLOCK, Microcosm.id("dewbell_stalk"), DEWBELL_STALK);
        Registry.register(BuiltInRegistries.BLOCK, Microcosm.id("sunbell_stalk"), SUNBELL_STALK);
        Registry.register(BuiltInRegistries.BLOCK, Microcosm.id("field_lantern"), FIELD_LANTERN);
        Item shrinkRay = Registry.register(BuiltInRegistries.ITEM, Microcosm.id("shrink_ray"), new ShrinkRayItem(new Item.Properties()));
        Item silk = Registry.register(BuiltInRegistries.ITEM, Microcosm.id("dew_silk"), new Item(new Item.Properties()));
        Item resin = Registry.register(BuiltInRegistries.ITEM, Microcosm.id("sun_resin"), new Item(new Item.Properties()));
        Registry.register(BuiltInRegistries.ITEM, Microcosm.id("petal_sail"), PETAL_SAIL);
        Registry.register(BuiltInRegistries.ITEM, Microcosm.id("sun_sail"), SUN_SAIL);
        Item lantern = Registry.register(BuiltInRegistries.ITEM, Microcosm.id("field_lantern"),
                new BlockItem(FIELD_LANTERN, new Item.Properties()));
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.INGREDIENTS).register(entries -> {
            entries.accept(silk);
            entries.accept(resin);
        });
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(entries -> entries.accept(lantern));
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(entries -> {
            entries.accept(shrinkRay);
            entries.accept(PETAL_SAIL);
            entries.accept(SUN_SAIL);
        });
        ServerTickEvents.END_SERVER_TICK.register(Shrinking::tick);
        ServerTickEvents.END_SERVER_TICK.register(Discovery::tick);
        ServerTickEvents.END_SERVER_TICK.register(io.github.pirut.microcosm.ZoneLight::tick);
        PayloadTypeRegistry.playS2C().register(io.github.pirut.microcosm.net.ZoneLightPayload.TYPE, io.github.pirut.microcosm.net.ZoneLightPayload.CODEC);
        io.github.pirut.microcosm.ZoneLight.sender = (player, payload) -> {
            if (ServerPlayNetworking.canSend(player, io.github.pirut.microcosm.net.ZoneLightPayload.TYPE)) ServerPlayNetworking.send(player, payload);
        };
        PayloadTypeRegistry.playS2C().register(JournalPayload.TYPE, JournalPayload.CODEC);
        FieldJournal.sender = (player, payload) -> {
            if (ServerPlayNetworking.canSend(player, JournalPayload.TYPE)) ServerPlayNetworking.send(player, payload);
        };
        PayloadTypeRegistry.playS2C().register(GiantsPayload.TYPE, GiantsPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(TinyBuildPayload.TYPE, TinyBuildPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(io.github.pirut.microcosm.net.SeedPayload.TYPE, io.github.pirut.microcosm.net.SeedPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(io.github.pirut.microcosm.net.TinyEditPayload.TYPE, io.github.pirut.microcosm.net.TinyEditPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(io.github.pirut.microcosm.net.TinyEditPayload.TYPE, (payload, context) -> context.server().execute(
                () -> io.github.pirut.microcosm.InPlace.edit(context.player(), payload)));
        TinyWorld.seedSender = (player, payload) -> {
            if (!ServerPlayNetworking.canSend(player, io.github.pirut.microcosm.net.SeedPayload.TYPE)) return false;
            ServerPlayNetworking.send(player, payload);
            return true;
        };
        TinyWorld.sender = (player, payload) -> {
            if (ServerPlayNetworking.canSend(player, TinyBuildPayload.TYPE)) ServerPlayNetworking.send(player, payload);
        };
        Giants.sender = (player, payload) -> {
            if (ServerPlayNetworking.canSend(player, GiantsPayload.TYPE)) ServerPlayNetworking.send(player, payload);
        };
        Microcosm.init("fabric");
    }
}
