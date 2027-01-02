package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.drone.ItemKey;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.FillerBlock;
import io.github.pirut.clamorworks.skarn.GeodeBlock;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.skarn.SeepBlock;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/** What it takes to build a block, of any mod: which state to plan, which item it costs, and which block stands for one that has several parts. */
public final class Parts {
    /** One kind of item, and how many. */
    public record Cost(ItemKey item, int count) {}

    /** What a block is doing or holding rather than how it was placed. Planned at its default, or a plan could make charged anchors and full composters out of nothing. */
    private static final Set<String> DOING = Set.of("lit", "powered", "extended", "triggered", "power", "has_book", "has_record", "has_bottle_0", "has_bottle_1", "has_bottle_2",
            "slot_0_occupied", "slot_1_occupied", "slot_2_occupied", "slot_3_occupied", "slot_4_occupied", "slot_5_occupied", "age", "charges", "bites", "honey_level", "berries", "occupied",
            "moisture", "stage", "hatch", "dusted", "cracked", "enabled", "crafting", "ominous", "trial_spawner_state", "vault_state", "sculk_sensor_phase", "tip", "distance", "level",
            "attached", "disarmed", "unstable", "signal_fire", "waterlogged", "bloom", "can_summon", "shrieking", "tilt", "working", "fluid", "eye");
    /** How a block lies, which costs nothing to change after it is there. */
    private static final Set<String> LIE = Set.of("facing", "axis", "half", "shape", "rotation", "face", "hinge", "attachment", "orientation", "delay", "mode");
    /** How many of an item are in one block. */
    private static final Set<String> COUNTS = Set.of("candles", "pickles", "layers", "flower_amount", "eggs", "segment_amount");

    private static final Map<BlockState, Cost> COSTS = new ConcurrentHashMap<>();
    private static final Cost NOTHING = new Cost(null, 0);

    /**
     * A state as it is planned: as somebody would place it, and at rest. Null for what isn't built by itself: air, fluids, the second halves of doors
     * and beds, filler, and what only operators may place.
     */
    @Nullable
    public static BlockState plain(BlockState s) {
        Block b = s.getBlock();
        if (s.isAir() || b instanceof FillerBlock || b instanceof LiquidBlock || b instanceof GameMasterBlock || b instanceof PistonHeadBlock || b instanceof MovingPistonBlock) return null;
        // What nobody can break nobody can build either: bedrock, the frames of an end portal
        if (wild(s) || b.defaultDestroyTime() < 0) return null;
        if ((b instanceof DoorBlock || b instanceof DoublePlantBlock) && s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) return null;
        if (b instanceof BedBlock && s.getValue(BedBlock.PART) == BedPart.HEAD) return null;
        // What grew or was poured into something: the thing itself
        if (b instanceof FlowerPotBlock) return Blocks.FLOWER_POT.defaultBlockState();
        if (b == Blocks.WATER_CAULDRON || b == Blocks.LAVA_CAULDRON || b == Blocks.POWDER_SNOW_CAULDRON) return Blocks.CAULDRON.defaultBlockState();
        if (b == Blocks.FARMLAND || b == Blocks.DIRT_PATH) return Blocks.DIRT.defaultBlockState();
        if (b.asItem() == Items.AIR) return null;
        BlockState rest = b.defaultBlockState();
        for (Property<?> p : s.getProperties()) if (DOING.contains(p.getName())) s = copy(s, rest, p);
        // Or it would rot away from under its builder
        if (s.hasProperty(LeavesBlock.PERSISTENT)) s = s.setValue(LeavesBlock.PERSISTENT, true);
        return s;
    }

    /** What the land brings: lodes, oil seeps and nests. No plan makes them, and no marker takes them away. */
    static boolean wild(BlockState s) {
        Block b = s.getBlock();
        return b instanceof LodeBlock || b instanceof SeepBlock || b instanceof GeodeBlock;
    }

    /** A block that somebody put down, turned the way it was planned. Only how it lies changes: how many there are, and what it holds, has its price. */
    static BlockState turned(BlockState there, BlockState planned) {
        if (there.hasProperty(BlockStateProperties.EXTENDED) && there.getValue(BlockStateProperties.EXTENDED)) return there;
        for (Property<?> p : there.getProperties()) {
            if (planned.hasProperty(p) && (LIE.contains(p.getName()) || p == SlabBlock.TYPE)) there = copy(there, planned, p);
        }
        return there;
    }

    /** What a block that is always wet (kelp, seagrass) has to stand in; null for any other. */
    @Nullable
    static Fluid needs(BlockState s) {
        if (s.hasProperty(BlockStateProperties.WATERLOGGED)) s = s.setValue(BlockStateProperties.WATERLOGGED, false);
        return s.getFluidState().isEmpty() ? null : s.getFluidState().getType();
    }

    private static <T extends Comparable<T>> BlockState copy(BlockState to, BlockState from, Property<T> p) {
        return to.setValue(p, from.getValue(p));
    }

    /** What a state from {@link #plain} costs; null if nothing is known that places it. */
    @Nullable
    public static Cost cost(BlockState s) {
        Cost c = COSTS.get(s);
        if (c == null) COSTS.put(s, c = work(s));
        return c == NOTHING ? null : c;
    }

    private static Cost work(BlockState s) {
        Item item = s.getBlock().asItem();
        if (item == Items.AIR) return NOTHING;
        int n = 1;
        if (s.getBlock() instanceof SlabBlock && s.getValue(SlabBlock.TYPE) == SlabType.DOUBLE) n = 2;
        boolean faces = s.getBlock() instanceof MultifaceBlock || s.getBlock() instanceof VineBlock;
        int on = 0;
        for (Property<?> p : s.getProperties()) {
            if (COUNTS.contains(p.getName()) && p instanceof IntegerProperty i) n = Math.max(1, s.getValue(i));
            if (faces && p instanceof BooleanProperty b && Direction.byName(p.getName()) != null && s.getValue(b)) on++;
        }
        return new Cost(ItemKey.of(item), faces ? Math.max(1, on) : n);
    }

    /** The position that stands for the whole of a door, a bed, a tall plant or a big machine: where its plan is, and what a mark goes on. */
    public static BlockPos anchor(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        Block b = s.getBlock();
        if (b instanceof FillerBlock) return BigBlock.resolve(level, pos).immutable();
        if ((b instanceof DoorBlock || b instanceof DoublePlantBlock) && s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) return pos.below();
        if (b instanceof BedBlock && s.getValue(BedBlock.PART) == BedPart.HEAD) return pos.relative(s.getValue(BedBlock.FACING).getOpposite());
        return pos.immutable();
    }

    /** The second block of something that takes up two, from its {@link #anchor}; null for anything else. */
    @Nullable
    public static BlockPos second(BlockState s, BlockPos pos) {
        Block b = s.getBlock();
        if (b instanceof DoorBlock || b instanceof DoublePlantBlock) return pos.above();
        return b instanceof BedBlock ? pos.relative(s.getValue(BedBlock.FACING)) : null;
    }

    /** Earth, stone and plants as they lie about: not what somebody means who copies or takes down a factory. */
    public static boolean natural(BlockState s) {
        if (s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.BASE_STONE_NETHER) || s.is(BlockTags.REPLACEABLE)
                || s.is(BlockTags.FLOWERS) || s.is(BlockTags.COAL_ORES) || s.is(BlockTags.IRON_ORES) || s.is(BlockTags.COPPER_ORES) || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY)
                || s.is(Blocks.SANDSTONE) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.BEDROCK)
                || s.is(BlockTags.GOLD_ORES) || s.is(BlockTags.REDSTONE_ORES) || s.is(BlockTags.LAPIS_ORES) || s.is(BlockTags.DIAMOND_ORES) || s.is(BlockTags.EMERALD_ORES)
                || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.ICE) || s.is(Blocks.PACKED_ICE) || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.END_STONE) || nether(s)) return true;
        return s.is(BlockTags.LEAVES) && !(s.hasProperty(LeavesBlock.PERSISTENT) && s.getValue(LeavesBlock.PERSISTENT));
    }

    /** What the land of the Nether is made of, besides its rock. */
    private static boolean nether(BlockState s) {
        return s.is(BlockTags.NYLIUM) || s.is(BlockTags.WART_BLOCKS) || s.is(Blocks.SOUL_SAND) || s.is(Blocks.SOUL_SOIL) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.GLOWSTONE)
                || s.is(Blocks.SHROOMLIGHT) || s.is(Blocks.NETHER_QUARTZ_ORE) || s.is(Blocks.ANCIENT_DEBRIS) || s.is(Blocks.CRIMSON_FUNGUS) || s.is(Blocks.WARPED_FUNGUS)
                || s.is(Blocks.WEEPING_VINES) || s.is(Blocks.WEEPING_VINES_PLANT) || s.is(Blocks.TWISTING_VINES) || s.is(Blocks.TWISTING_VINES_PLANT);
    }

    /** What ground that was broken is mended with, where something has to lie on it: earth for earth, rubble for rock. */
    static BlockState patch(BlockState ground) {
        if (ground.is(BlockTags.DIRT)) return Blocks.DIRT.defaultBlockState();
        if (ground.is(BlockTags.BASE_STONE_NETHER) || nether(ground)) return Blocks.NETHERRACK.defaultBlockState();
        return ground.is(BlockTags.SAND) || ground.is(Blocks.GRAVEL) ? ground.getBlock().defaultBlockState() : Blocks.COBBLESTONE.defaultBlockState();
    }

    /** Whether what stands there is what is planned, but for what it is doing. */
    public static boolean same(BlockState there, BlockState planned) {
        if (there == planned) return true;
        if (!there.is(planned.getBlock())) return false;
        BlockState p = plain(there);
        return p != null && p == plain(planned);
    }

    private Parts() {}
}
