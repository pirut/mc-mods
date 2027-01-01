package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.choir.ChoirContent;
import io.github.pirut.clamorworks.machine.BigBlockItem;
import io.github.pirut.lib.Net;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/** Everything the Skarn side of the mod registers: the ground, the defences, the creatures and their nests. */
public final class SkarnContent {
    /** Every item this area adds, in the order of the creative tab. */
    public static final List<Reg<Item>> ITEMS = new ArrayList<>();

    // ------------------------------------------------------------------ ground

    public static final Reg<LodeBlock> LODE_IRON = lode("lode_iron", () -> Items.RAW_IRON, MapColor.RAW_IRON);
    public static final Reg<LodeBlock> LODE_COPPER = lode("lode_copper", () -> Items.RAW_COPPER, MapColor.COLOR_ORANGE);
    public static final Reg<LodeBlock> LODE_COAL = lode("lode_coal", () -> Items.COAL, MapColor.COLOR_BLACK);
    public static final Reg<LodeBlock> LODE_STONE = lode("lode_stone", () -> Items.COBBLESTONE, MapColor.STONE);
    public static final Reg<SeepBlock> SEEP = block("seep", () -> new SeepBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(3f, 12f).speedFactor(0.6f).sound(SoundType.MUD)));

    // ------------------------------------------------------------------ defence

    public static final Reg<TurretBlock> BOLT_TURRET = block("bolt_turret", () -> new TurretBlock(turret(), false));
    public static final Reg<TurretBlock> LENS_TURRET = block("lens_turret", () -> new TurretBlock(turret(), true));
    public static final Reg<GeodeBlock> GEODE = block("geode", () -> new GeodeBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(30f, 9f).sound(SoundType.DEEPSLATE)
                    .lightLevel(s -> 4).noOcclusion().pushReaction(PushReaction.BLOCK)));

    public static final Reg<BlockEntityType<BoltTurretBlockEntity>> BOLT_TURRET_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "bolt_turret",
            () -> Platform.get().blockEntityType(BoltTurretBlockEntity::new, List.of(BOLT_TURRET.get())));
    public static final Reg<BlockEntityType<LensTurretBlockEntity>> LENS_TURRET_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "lens_turret",
            () -> Platform.get().blockEntityType(LensTurretBlockEntity::new, List.of(LENS_TURRET.get())));
    public static final Reg<BlockEntityType<GeodeBlockEntity>> GEODE_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "geode",
            () -> Platform.get().blockEntityType(GeodeBlockEntity::new, List.of(GEODE.get())));

    // ------------------------------------------------------------------ creatures

    /** Ticks between two words from the server about where a Skarn is. Vanilla's 3 would be a flood of packets for hundreds. */
    static final int TELL_EVERY = 5;

    public static final Reg<EntityType<SkarnChipper>> CHIPPER = creature(SkarnKind.CHIPPER, SkarnChipper::new);
    public static final Reg<EntityType<SkarnRam>> RAM = creature(SkarnKind.RAM, SkarnRam::new);
    public static final Reg<EntityType<SkarnLobber>> LOBBER = creature(SkarnKind.LOBBER, SkarnLobber::new);
    public static final Reg<EntityType<SkarnMonolith>> MONOLITH = creature(SkarnKind.MONOLITH, SkarnMonolith::new);
    public static final Reg<EntityType<SkarnSpire>> SPIRE = creature(SkarnKind.SPIRE, SkarnSpire::new);
    public static final Reg<EntityType<SpireShard>> SPIRE_SHARD = Reg.of(Registries.ENTITY_TYPE, "spire_shard",
            () -> EntityType.Builder.<SpireShard>of(SpireShard::new, MobCategory.MISC).sized(0.4f, 0.4f).clientTrackingRange(6).updateInterval(3)
                    .build("spire_shard"));
    public static final Reg<EntityType<SkarnShot>> SHOT = Reg.of(Registries.ENTITY_TYPE, "skarn_shot",
            () -> EntityType.Builder.<SkarnShot>of(SkarnShot::new, MobCategory.MISC).sized(0.5f, 0.5f).clientTrackingRange(6).updateInterval(4)
                    .build("skarn_shot"));

    public static final Reg<Item> CHIPPER_EGG = egg(SkarnKind.CHIPPER);
    public static final Reg<Item> RAM_EGG = egg(SkarnKind.RAM);
    public static final Reg<Item> LOBBER_EGG = egg(SkarnKind.LOBBER);
    public static final Reg<Item> MONOLITH_EGG = egg(SkarnKind.MONOLITH);
    public static final Reg<Item> SPIRE_EGG = egg(SkarnKind.SPIRE);
    public static final Reg<Item> CINDER_CHIPPER_EGG = cinderEgg(SkarnKind.CHIPPER);
    public static final Reg<Item> CINDER_RAM_EGG = cinderEgg(SkarnKind.RAM);
    public static final Reg<Item> CINDER_LOBBER_EGG = cinderEgg(SkarnKind.LOBBER);
    public static final Reg<Item> CINDER_MONOLITH_EGG = cinderEgg(SkarnKind.MONOLITH);
    public static final Reg<Item> CINDER_SPIRE_EGG = cinderEgg(SkarnKind.SPIRE);

    // ------------------------------------------------------------------ worldgen

    public static final Reg<HomeLodeFeature> HOME_LODE_FEATURE = Reg.of(Registries.FEATURE, "home_lodes", HomeLodeFeature::new);
    public static final Reg<LodeFeature> LODE_FEATURE = Reg.of(Registries.FEATURE, "lode", LodeFeature::new);
    public static final Reg<CaveLodeFeature> CAVE_LODE_FEATURE = Reg.of(Registries.FEATURE, "cave_lode", CaveLodeFeature::new);
    public static final Reg<SeepFeature> SEEP_FEATURE = Reg.of(Registries.FEATURE, "seep", SeepFeature::new);
    public static final Reg<GeodeFeature> GEODE_FEATURE = Reg.of(Registries.FEATURE, "geode", GeodeFeature::new);

    /** A placed feature from our data pack and the generation step it belongs to. */
    public record Placed(ResourceKey<PlacedFeature> key, GenerationStep.Decoration step) {}

    /**
     * What to add to every Overworld biome, in this order. NeoForge reads the same list from
     * {@code data/clamorworks/neoforge/biome_modifier/ground.json}.
     */
    public static List<Placed> placedFeatures() {
        List<Placed> out = new ArrayList<>();
        for (String id : List.of("home_lodes", "lode_iron", "lode_copper", "lode_coal", "lode_stone", "lode_ember", "seep", "geode")) {
            out.add(new Placed(ResourceKey.create(Registries.PLACED_FEATURE, Clamorworks.id(id)), GenerationStep.Decoration.UNDERGROUND_ORES));
        }
        return out;
    }

    /** What to add to every biome of the Nether, in this order; NeoForge has it in {@code under.json}. After what is built there, so that nobody builds over a nest. */
    public static List<Placed> netherFeatures() {
        List<Placed> out = new ArrayList<>();
        for (String id : List.of("cinder_nest", "lode_quartz", "lode_glow", "lode_ancient")) {
            out.add(new Placed(ResourceKey.create(Registries.PLACED_FEATURE, Clamorworks.id(id)), GenerationStep.Decoration.UNDERGROUND_DECORATION));
        }
        return out;
    }

    // ------------------------------------------------------------------ hooks

    /** Loading the class declares the content; this adds the server hooks. */
    public static void init() {
        ServerEvents.onTick(SkarnWorld::tickAll);
        ServerEvents.onTick(Sowing::tickAll);
        Net.toServer(DinMap.ASK, DinMap::answer);
        Net.toClient(DinMap.DATA, DinMap::receive);
        Net.toClient(DinMap.WAVE, DinMap::receiveWave);
    }

    /** Living entities need their attributes registered by the loader: call {@code out} once for each type. */
    public static void attributes(BiConsumer<EntityType<? extends LivingEntity>, AttributeSupplier.Builder> out) {
        out.accept(CHIPPER.get(), SkarnEntity.attributes(SkarnKind.CHIPPER));
        out.accept(RAM.get(), SkarnEntity.attributes(SkarnKind.RAM));
        out.accept(LOBBER.get(), SkarnEntity.attributes(SkarnKind.LOBBER));
        out.accept(MONOLITH.get(), SkarnEntity.attributes(SkarnKind.MONOLITH));
        out.accept(SPIRE.get(), SkarnEntity.attributes(SkarnKind.SPIRE));
        ChoirContent.attributes(out);
    }

    public static EntityType<? extends SkarnEntity> type(SkarnKind kind) {
        return switch (kind) {
            case CHIPPER -> CHIPPER.get();
            case RAM -> RAM.get();
            case LOBBER -> LOBBER.get();
            case MONOLITH -> MONOLITH.get();
            case SPIRE -> SPIRE.get();
            case COLOSSUS -> ChoirContent.COLOSSUS.get();
        };
    }

    // ------------------------------------------------------------------ helpers

    private static BlockBehaviour.Properties turret() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_GRAY).strength(4f, 12f).sound(SoundType.METAL).noOcclusion()
                .pushReaction(PushReaction.BLOCK);
    }

    private static Reg<LodeBlock> lode(String id, Supplier<Item> unit, MapColor color) {
        return block(id, () -> new LodeBlock(unit, BlockBehaviour.Properties.of().mapColor(color).strength(4f, 6f).sound(SoundType.STONE)));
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

    private static Reg<Item> egg(SkarnKind kind) {
        return item(kind.id + "_egg", () -> new SkarnEggItem(kind, false, new Item.Properties()));
    }

    private static Reg<Item> cinderEgg(SkarnKind kind) {
        return item(kind.id + "_cinder_egg", () -> new SkarnEggItem(kind, true, new Item.Properties()));
    }

    private static <E extends SkarnEntity> Reg<EntityType<E>> creature(SkarnKind kind, EntityType.EntityFactory<E> factory) {
        return Reg.of(Registries.ENTITY_TYPE, kind.id, () -> EntityType.Builder.of(factory, MobCategory.MONSTER)
                .sized(kind.width, kind.height).fireImmune().clientTrackingRange(9).updateInterval(TELL_EVERY).build(kind.id));
    }

    private SkarnContent() {}
}
