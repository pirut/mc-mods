package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.world.BlockUse;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/**
 * Tuning plates, oil in depth and the ember reactor. The mast, the pump, the reactor, the exchanger and the turbine are machines like
 * the others: MachineSpec has their numbers, the machine package their work. Here is the rest: plates, drums, ember, pipes.
 */
public final class HeatContent {
    /** For the creative tab, in order. */
    public static final List<Reg<? extends Item>> ITEMS = new ArrayList<>();

    public static final Reg<HeatPipeBlock> HEAT_PIPE = block("heat_pipe", () -> new HeatPipeBlock(metal()
            .lightLevel(s -> 5 * s.getValue(HeatPipeBlock.GLOW))));
    public static final Reg<PipeDiveBlock> PIPE_DIVE = block("pipe_dive", () -> new PipeDiveBlock(metal()));
    public static final Reg<EmberLodeBlock> LODE_EMBER = block("lode_ember", () -> new EmberLodeBlock(HeatContent::rawEmber,
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(6f, 12f).sound(SoundType.BASALT)
                    .lightLevel(s -> 3 + s.getValue(LodeBlock.RICHNESS) / 2)));

    public static final Reg<BlockEntityType<HeatPipeBlockEntity>> HEAT_PIPE_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "heat_pipe",
            () -> Platform.get().blockEntityType(HeatPipeBlockEntity::new, List.of(HEAT_PIPE.get())));
    public static final Reg<BlockEntityType<PipeDiveBlockEntity>> PIPE_DIVE_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "pipe_dive",
            () -> Platform.get().blockEntityType(PipeDiveBlockEntity::new, List.of(PIPE_DIVE.get())));

    public static final Reg<EmberFeature> EMBER_FEATURE = Reg.of(Registries.FEATURE, "ember_lode", EmberFeature::new);

    static {
        for (Plate p : Plate.values()) item(p.id(), () -> new PlateItem(p, new Item.Properties().stacksTo(16)));
    }

    public static final Reg<Item> RAW_EMBER = plain("raw_ember");
    public static final Reg<Item> EMBER_GRAIN = plain("ember_grain");
    public static final Reg<Item> EMBER_CELL = plain("ember_cell");
    public static final Reg<Item> SPENT_CELL = plain("spent_cell");
    public static final Reg<Item> GLOWING_CELL = plain("glowing_cell");
    public static final Reg<Item> BRIGHT_EMBER = item("bright_ember", () -> new TipItem(new Item.Properties().rarity(Rarity.UNCOMMON)));
    public static final Reg<Item> BRIGHT_CELL = item("bright_cell", () -> new TipItem(new Item.Properties().rarity(Rarity.UNCOMMON)));
    public static final Reg<Item> FUEL_BRICK = plain("fuel_brick");
    /** Ticks a fuel brick burns: two pieces of coal. Loaders tell the game's own furnaces (NeoForge by a data map). */
    public static final int FUEL_BRICK_TICKS = 3200;

    static {
        item("drum", () -> new TipItem(new Item.Properties().stacksTo(16)));
        for (String fluid : Drums.FLUIDS) item("drum_" + fluid, () -> new TipItem(new Item.Properties().stacksTo(16)));
    }

    /** Loading the class declares the content; this adds the server hooks. */
    public static void init() {
        HeatConfig.load();
        BlockUse.listen(FurnacePlates::use);
        ServerEvents.onTick(server -> {
            HeatGrid.tickAll(server);
            FurnacePlates.tickAll(server);
        });
        ServerEvents.onStopped(server -> {
            HeatGrid.clear();
            Masts.clear();
        });
    }

    /** Ticks one of our own fuels burns, 0 for anything else. */
    public static int burns(ItemStack stack) {
        return stack.is(FUEL_BRICK.get()) ? FUEL_BRICK_TICKS : 0;
    }

    private static Item rawEmber() {
        return RAW_EMBER.get();
    }

    private static BlockBehaviour.Properties metal() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.5f, 6f).sound(SoundType.METAL).noOcclusion().pushReaction(PushReaction.BLOCK);
    }

    private static <B extends Block> Reg<B> block(String id, Supplier<B> factory) {
        Reg<B> block = Reg.of(Registries.BLOCK, id, factory);
        item(id, () -> new BlockItem(block.get(), new Item.Properties()));
        return block;
    }

    private static Reg<Item> plain(String id) {
        return item(id, () -> new TipItem(new Item.Properties()));
    }

    private static Reg<Item> item(String id, Supplier<Item> factory) {
        Reg<Item> r = Reg.of(Registries.ITEM, id, factory);
        ITEMS.add(r);
        return r;
    }

    private HeatContent() {}
}
