package io.github.pirut.chunks3.gen;

import it.unimi.dsi.fastutil.shorts.ShortArrayList;
import it.unimi.dsi.fastutil.shorts.ShortList;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.SavedTick;

/**
 * What a freshly generated cube owes the live world beyond its blocks, block entities and entities, as a vanilla proto
 * chunk carries it: scheduled block and fluid ticks, and post-processing marks (blocks to settle against their
 * neighbors, as {@code LevelChunk.postProcessGeneration} does). A generator fills it in
 * {@link CubeGenerator#generate(int, int, int, List, List, CubeExtras)}. The engine keeps it with the cube, saved with
 * it through {@code pregenerate}, unloads and reloads, until the cube is first ready (its 26 neighbors loaded and its
 * carrier chunk ticking blocks). Then, once, on the server thread: post-processing runs, and each tick is scheduled
 * through the level's own tick lists (held and saved by the carrier chunk, like every other scheduled tick), and the
 * cube is saved owing nothing.
 *
 * <p>Tick positions are absolute block positions inside the cube; a delay counts game ticks from when it is scheduled.
 * Post-processing marks are packed as vanilla packs them, {@code x | y << 4 | z << 8} with cube-local coordinates
 * ({@code ProtoChunk.packOffsetCoordinates}).
 *
 * <p>Block entity tags whose id is {@code "DUMMY"}, as vanilla generation leaves for blocks placed without their block
 * entity, are made through the block's own entity factory when the cube is adopted.
 */
public final class CubeExtras {
    /** The id of a block entity tag to be made through the block's own factory, as vanilla's proto chunks use it. */
    public static final String DUMMY = "DUMMY";

    private final List<SavedTick<Block>> blockTicks = new ArrayList<>();
    private final List<SavedTick<Fluid>> fluidTicks = new ArrayList<>();
    private final ShortList postProcess = new ShortArrayList();

    /** Scheduled block ticks, at absolute positions inside the cube. Mutable. */
    public List<SavedTick<Block>> blockTicks() { return blockTicks; }
    /** Scheduled fluid ticks, at absolute positions inside the cube. Mutable. */
    public List<SavedTick<Fluid>> fluidTicks() { return fluidTicks; }
    /** Post-processing marks, packed {@code x | y << 4 | z << 8} in cube-local coordinates. Mutable. */
    public ShortList postProcess() { return postProcess; }

    /** Marks a block (absolute position) for post-processing. */
    public CubeExtras postProcess(BlockPos pos) { postProcess.add(pack(pos)); return this; }

    public boolean isEmpty() { return blockTicks.isEmpty() && fluidTicks.isEmpty() && postProcess.isEmpty(); }

    public static short pack(BlockPos pos) { return (short) (pos.getX() & 15 | (pos.getY() & 15) << 4 | (pos.getZ() & 15) << 8); }

    /** A packed post-processing mark of the cube at cube coordinates {@code cx, cy, cz}, as an absolute position. */
    public static BlockPos unpack(short packed, int cx, int cy, int cz) {
        return new BlockPos((cx << 4) + (packed & 15), (cy << 4) + (packed >>> 4 & 15), (cz << 4) + (packed >>> 8 & 15));
    }

    // Saving --------------------------------------------------------------------------------------

    private static final String BLOCK_TICKS = "block_ticks", FLUID_TICKS = "fluid_ticks", POST_PROCESS = "post_process";

    /** The extras as a tag, for saving with a cube that still owes them. */
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        if (!blockTicks.isEmpty()) {
            ListTag list = new ListTag();
            for (SavedTick<Block> tick : blockTicks) list.add(tick.save(block -> BuiltInRegistries.BLOCK.getKey(block).toString()));
            tag.put(BLOCK_TICKS, list);
        }
        if (!fluidTicks.isEmpty()) {
            ListTag list = new ListTag();
            for (SavedTick<Fluid> tick : fluidTicks) list.add(tick.save(fluid -> BuiltInRegistries.FLUID.getKey(fluid).toString()));
            tag.put(FLUID_TICKS, list);
        }
        if (!postProcess.isEmpty()) {
            int[] packed = new int[postProcess.size()];
            for (int i = 0; i < packed.length; i++) packed[i] = postProcess.getShort(i) & 0xFFFF;
            tag.putIntArray(POST_PROCESS, packed);
        }
        return tag;
    }

    /** Extras saved by {@link #save}; ticks of blocks or fluids no longer registered are dropped. */
    public static CubeExtras load(CompoundTag tag) {
        CubeExtras extras = new CubeExtras();
        for (Tag entry : tag.getList(BLOCK_TICKS, Tag.TAG_COMPOUND)) {
            SavedTick.loadTick((CompoundTag) entry, id -> registered(BuiltInRegistries.BLOCK, id)).ifPresent(extras.blockTicks::add);
        }
        for (Tag entry : tag.getList(FLUID_TICKS, Tag.TAG_COMPOUND)) {
            SavedTick.loadTick((CompoundTag) entry, id -> registered(BuiltInRegistries.FLUID, id)).ifPresent(extras.fluidTicks::add);
        }
        for (int packed : tag.getIntArray(POST_PROCESS)) extras.postProcess.add((short) packed);
        return extras;
    }

    private static <T> Optional<T> registered(net.minecraft.core.DefaultedRegistry<T> registry, String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        return key == null || !registry.containsKey(key) ? Optional.empty() : Optional.of(registry.get(key));
    }
}
