package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.machine.BigBlockItem;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Mending;
import io.github.pirut.clamorworks.world.EntityPorts;
import io.github.pirut.clamorworks.world.Works;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/** Trains on vanilla rails: cars, the posts beside the track, and what runs each tick. */
public final class RailContent {
    /** For the creative tab, in order. */
    public static final List<Reg<? extends Item>> ITEMS = new ArrayList<>();

    public static final Reg<EntityType<BoxCarEntity>> ENGINE = car("engine", BoxCarEntity::new, 1.3f);
    public static final Reg<EntityType<BoxCarEntity>> CARGO_CAR = car("cargo_car", BoxCarEntity::new, 1.15f);
    public static final Reg<EntityType<CarEntity>> TANK_CAR = car("tank_car", CarEntity::new, 1.3f);
    public static final Reg<EntityType<GunCarEntity>> GUN_CAR = car("gun_car", GunCarEntity::new, 1.6f);
    public static final Reg<EntityType<WagonEntity>> GUN_WAGON = car("gun_wagon", WagonEntity::new, 1.3f);
    /** One of the game's own minecarts while it is part of a train. */
    public static final Reg<EntityType<BoxCarEntity>> COUPLED_CART = car("coupled_cart", BoxCarEntity::new, 0.9f);

    public static final Reg<Item> ENGINE_ITEM = item("engine", () -> new CarItem(CarKind.ENGINE, new Item.Properties().stacksTo(16)));
    public static final Reg<Item> CARGO_CAR_ITEM = item("cargo_car", () -> new CarItem(CarKind.CARGO, new Item.Properties().stacksTo(16)));
    public static final Reg<Item> TANK_CAR_ITEM = item("tank_car", () -> new CarItem(CarKind.TANK, new Item.Properties().stacksTo(16)));

    public static final Reg<Item> GUN_WAGON_ITEM = item("gun_wagon", () -> new CarItem(CarKind.WAGON, new Item.Properties().stacksTo(16)));
    public static final Reg<Item> GUN_CAR_ITEM = item("gun_car", () -> new CarItem(CarKind.GUN, new Item.Properties().stacksTo(16)));

    public static final Reg<HighSpeedRailBlock> HIGH_SPEED_RAIL = Reg.of(Registries.BLOCK, "high_speed_rail", () -> new HighSpeedRailBlock(
            BlockBehaviour.Properties.of().noCollission().strength(0.8f).sound(SoundType.METAL)));
    public static final Reg<Item> HIGH_SPEED_RAIL_ITEM = item("high_speed_rail", () -> new HighSpeedRailBlock.Laid(HIGH_SPEED_RAIL.get(), new Item.Properties()));
    public static final Reg<StationPostBlock> STATION_POST = block("station_post", () -> new StationPostBlock(
            post(MapColor.COLOR_BROWN, SoundType.WOOD).lightLevel(s -> 9)));
    public static final Reg<SignalBlock> RAIL_SIGNAL = block("rail_signal", () -> new SignalBlock(post(MapColor.METAL, SoundType.METAL).lightLevel(s -> 4), false));
    public static final Reg<SignalBlock> CHAIN_SIGNAL = block("chain_signal", () -> new SignalBlock(post(MapColor.METAL, SoundType.METAL).lightLevel(s -> 4), true));

    public static final Reg<BlockEntityType<StationPostBlockEntity>> STATION_POST_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "station_post",
            () -> Platform.get().blockEntityType(StationPostBlockEntity::new, List.of(STATION_POST.get())));
    public static final Reg<MenuType<TrainMenu>> TRAIN_MENU = Reg.of(Registries.MENU, "train", () -> Platform.get().menuType(TrainMenu::new));

    /** Loading the class declares the content; this adds the hooks. */
    public static void init() {
        RailConfig.load();
        RailMsg.init();
        ServerEvents.onStarted(Railway::started);
        ServerEvents.onTick(Railway::tickAll);
        ServerEvents.onStopped(server -> Railway.clear());
        EntityPorts.add(RailWorld::portAt);
        Mending.add(RailWorld.PATIENTS);
        Works.mapLayer("trains", Txt.of("map.trains", "Trains"), "minecraft:rail", Railway::marks);
    }

    static EntityType<? extends CarEntity> type(CarKind kind) {
        return switch (kind) {
            case ENGINE -> ENGINE.get();
            case CARGO -> CARGO_CAR.get();
            case TANK -> TANK_CAR.get();
            case GUN -> GUN_CAR.get();
            case WAGON -> GUN_WAGON.get();
            case CHEST_CART, HOPPER_CART, CART -> COUPLED_CART.get();
        };
    }

    /** Cars are made by their train and never saved themselves. Where they are, clients mostly work out from the train. */
    private static <E extends CarEntity> Reg<EntityType<E>> car(String id, EntityType.EntityFactory<E> factory, float height) {
        return Reg.of(Registries.ENTITY_TYPE, id, () -> EntityType.Builder.of(factory, MobCategory.MISC).noSave().noSummon().fireImmune()
                .sized(0.96f, height).clientTrackingRange(10).updateInterval(20).build(id));
    }

    private static BlockBehaviour.Properties post(MapColor color, SoundType sound) {
        return BlockBehaviour.Properties.of().mapColor(color).strength(1.2f, 5).sound(sound).noOcclusion().pushReaction(PushReaction.BLOCK);
    }

    private static <B extends Block> Reg<B> block(String id, Supplier<B> factory) {
        Reg<B> block = Reg.of(Registries.BLOCK, id, factory);
        item(id, () -> new BigBlockItem(block.get(), new Item.Properties()));
        return block;
    }

    private static Reg<Item> item(String id, Supplier<Item> factory) {
        Reg<Item> item = Reg.of(Registries.ITEM, id, factory);
        ITEMS.add(item);
        return item;
    }

    private RailContent() {}
}
