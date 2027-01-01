package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.machine.BigBlockItem;
import io.github.pirut.clamorworks.world.BlockUse;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/** Belts, dives, dividers, arms, posts, pipes and the tank: blocks, their items, block entities, and what runs each tick. */
public final class LogisticsContent {
    /** The block items, in the order of the creative tab. */
    public static final List<Reg<? extends Item>> ITEMS = new ArrayList<>();

    public static final Map<BeltTier, Reg<BeltBlock>> BELTS = new EnumMap<>(BeltTier.class);
    public static final Map<BeltTier, Reg<DiveBlock>> DIVES = new EnumMap<>(BeltTier.class);
    public static final Map<BeltTier, Reg<DividerBlock>> DIVIDERS = new EnumMap<>(BeltTier.class);
    public static final Map<ArmKind, Reg<ArmBlock>> ARMS = new EnumMap<>(ArmKind.class);
    public static final Map<PostKind, Reg<PostBlock>> POSTS = new EnumMap<>(PostKind.class);

    static {
        for (BeltTier t : BeltTier.values()) {
            // Like everything else of netherite, its items don't burn
            BiFunction<Block, Item.Properties, FlowItem> item = (b, p) -> new FlowItem(b, t == BeltTier.NETHERITE ? p.fireResistant() : p);
            BELTS.put(t, block(t.id + "_belt", () -> new BeltBlock(t, beltProperties(t)), item));
            DIVES.put(t, block(t.id + "_dive", () -> new DiveBlock(t, beltProperties(t)), item));
            DIVIDERS.put(t, block(t.id + "_divider", () -> new DividerBlock(t, beltProperties(t)), item));
        }
        for (ArmKind k : ArmKind.values()) ARMS.put(k, block(k.id, () -> new ArmBlock(k, metal().strength(1, 4)), BlockItem::new));
        for (PostKind k : PostKind.values()) {
            POSTS.put(k, block(k.id, () -> new PostBlock(k, k == PostKind.LINE ? wood() : metal().strength(2, 6)), BigBlockItem::new));
        }
    }

    public static final Reg<PipeBlock> PIPE_BLOCK = block("pipe", () -> new PipeBlock(metal().strength(1, 4)), BlockItem::new);
    public static final Reg<TankBlock> TANK_BLOCK = block("tank", () -> new TankBlock(metal().strength(2.5f, 6)), BigBlockItem::new);

    public static final Reg<GateBlock> GATE_BLOCK = block("echo_gate", () -> new GateBlock(metal().mapColor(MapColor.COLOR_BLACK).strength(5, 30).sound(SoundType.POLISHED_DEEPSLATE).lightLevel(s -> 6)),
            (b, p) -> new BigBlockItem(b, p.fireResistant()));
    public static final Reg<GateFiller> GATE_FILLER = Reg.of(Registries.BLOCK, "echo_gate_part", GateFiller::new);

    public static final Reg<BlockEntityType<BeltBlockEntity>> BELT = entity("belt", BeltBlockEntity::new, () -> {
        List<Block> all = new ArrayList<>();
        for (BeltTier t : BeltTier.values()) all.addAll(List.of(BELTS.get(t).get(), DIVES.get(t).get(), DIVIDERS.get(t).get()));
        return all;
    });
    public static final Reg<BlockEntityType<ArmBlockEntity>> ARM = entity("arm", ArmBlockEntity::new, () -> ARMS.values().stream().map(Reg::get).toList());
    public static final Reg<BlockEntityType<PostBlockEntity>> POST = entity("post", PostBlockEntity::new, () -> POSTS.values().stream().map(Reg::get).toList());
    public static final Reg<BlockEntityType<PipeBlockEntity>> PIPE = entity("pipe", PipeBlockEntity::new, () -> List.of(PIPE_BLOCK.get()));
    public static final Reg<BlockEntityType<TankBlockEntity>> TANK = entity("tank", TankBlockEntity::new, () -> List.of(TANK_BLOCK.get()));

    public static final Reg<BlockEntityType<GateBlockEntity>> GATE = entity("echo_gate", GateBlockEntity::new, () -> List.of(GATE_BLOCK.get()));

    public static void init() {
        BeltSync.init();
        GateNet.init();
        BlockUse.listen(PoleSpanner::use);
        ServerEvents.onTick(server -> {
            BeltWorld.tickServer(server);
            PowerGrid.tickAll(server);
            FluidGrid.tickAll(server);
            GateTrip.tickAll(server);
        });
        ServerEvents.onStopped(server -> {
            BeltWorld.clear();
            PowerGrid.clear();
            FluidGrid.clear();
            PoleSpanner.clear();
            GateTrip.clear();
            GateNet.clear();
        });
    }

    /** For the client's start-up code: what to do with messages about what lies on belts. See {@link BeltWorld#receive}. */
    public static void onBeltMessage(Consumer<CompoundTag> handler) {
        BeltSync.clientHandler = handler;
    }

    private static BlockBehaviour.Properties beltProperties(BeltTier tier) {
        BlockBehaviour.Properties p = BlockBehaviour.Properties.of().strength(0.6f, 3).noOcclusion().pushReaction(PushReaction.BLOCK);
        return switch (tier) {
            case STONE -> p.mapColor(MapColor.STONE).sound(SoundType.STONE);
            case IRON -> p.mapColor(MapColor.METAL).sound(SoundType.METAL);
            case DIAMOND -> p.mapColor(MapColor.DIAMOND).sound(SoundType.METAL);
            case NETHERITE -> p.mapColor(MapColor.COLOR_BLACK).sound(SoundType.NETHERITE_BLOCK);
        };
    }

    private static BlockBehaviour.Properties metal() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).sound(SoundType.COPPER).noOcclusion().pushReaction(PushReaction.BLOCK);
    }

    private static BlockBehaviour.Properties wood() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).strength(1, 4).sound(SoundType.WOOD).noOcclusion().pushReaction(PushReaction.BLOCK);
    }

    private static <B extends Block> Reg<B> block(String id, Supplier<B> block, BiFunction<Block, Item.Properties, ? extends Item> item) {
        Reg<B> reg = Reg.of(Registries.BLOCK, id, block);
        Reg<Item> made = Reg.of(Registries.ITEM, id, () -> item.apply(reg.get(), new Item.Properties()));
        ITEMS.add(made);
        return reg;
    }

    private static <T extends BlockEntity> Reg<BlockEntityType<T>> entity(String id, BiFunction<BlockPos, BlockState, T> factory,
                                                                          Supplier<Collection<? extends Block>> blocks) {
        return Reg.of(Registries.BLOCK_ENTITY_TYPE, id, () -> Platform.get().blockEntityType(factory, blocks.get()));
    }

    private LogisticsContent() {}
}
