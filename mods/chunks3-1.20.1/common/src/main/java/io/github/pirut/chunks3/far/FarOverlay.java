package io.github.pirut.chunks3.far;

import io.github.pirut.chunks3.gen.FarColumn;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What stands on a far column's ground (tree crowns, anything above the generated surface), gathered
 * block column by block column and then laid over the column's voxels at its level. It is how the far terrain
 * keeps vertical features at every level: a voxel above the ground fills once the blocks standing in it fill at
 * least 1/{@link #FILL} of it, so a lone tree shows as a crown of 2- or 4-block voxels near by and a forest as a
 * canopy of 8-block ones further out, while a single tree never swells into a 32-block cube. The topmost voxel of
 * each feature takes the block its tops are mostly made of, the voxels under it the feature's body, so from a hill
 * a forest reads as its leaves over its trunks.
 *
 * <p>Each block is placed in the voxel it falls in once its voxel column is lowered by the column's drop (see
 * {@link Far}), as {@link FarBuilds#fold} places builds, so features stand on the far ground at their real
 * height. Only voxels above the ground the generator made change: features never cut into the ground.
 *
 * <p>Not thread-safe; one per column being made.
 */
public final class FarOverlay {
    /** How much of a voxel the blocks in it must fill to show it, as 1/this; the same rule builds follow. */
    public static final int FILL = FarBuilds.FILL;

    private final FarColumn column;
    private final int voxel, level, baseX, baseZ;
    /** Each voxel column's highest ground voxel, as an absolute voxel layer, and its drop in blocks. */
    private final int[] grounds = new int[256];
    private final float[] drops = new float[256];
    /** Blocks standing in each (voxel column, voxel layer) bin; keyed by {@link #bin}. */
    private final Long2LongOpenHashMap counts = new Long2LongOpenHashMap();
    /** The blocks the features in each bin are made of, and, apart, the blocks their tops in it are. */
    private final Long2ObjectOpenHashMap<Object2IntOpenHashMap<BlockState>> bodies = new Long2ObjectOpenHashMap<>(), tops = new Long2ObjectOpenHashMap<>();

    /** An overlay for a column whose ground the generator has made: the ground is read now, before anything stands on it. */
    public FarOverlay(FarColumn column, int level, int columnX, int columnZ) { this(column, level, columnX, columnZ, Integer.MAX_VALUE); }

    /** The same, with ground only below block height {@code ceiling} (see {@code CubeGenerator#farGroundCeiling}). */
    public FarOverlay(FarColumn column, int level, int columnX, int columnZ, int ceiling) {
        this.column = column;
        this.level = level;
        this.voxel = 1 << level;
        this.baseX = columnX * Far.width(level);
        this.baseZ = columnZ * Far.width(level);
        for (int at = 0; at < 256; at++) {
            grounds[at] = groundTop(column, at & 15, at >> 4, ceiling == Integer.MAX_VALUE ? Integer.MAX_VALUE : Math.floorDiv(ceiling, voxel));
            // Drops run to a whole voxel, past a short at the coarsest level, so they are read unsigned as the client reads them.
            drops[at] = Short.toUnsignedInt(column.drops[at]) / (float) Far.DROP_UNIT;
        }
    }

    /**
     * The highest voxel of a voxel column holding ground (anything but air and liquid) below voxel layer
     * {@code ceiling}, as an absolute voxel layer; below the column's bottom when there is none.
     */
    public static int groundTop(FarColumn column, int vx, int vz, int ceiling) {
        for (int i = column.sections.size() - 1; i >= 0; i--) {
            net.minecraft.world.level.chunk.LevelChunkSection section = column.sections.get(i);
            if (section == null) continue;
            for (int y = 15; y >= 0; y--) {
                int k = ((column.bottom + i) << 4) + y;
                if (k >= ceiling) continue;
                BlockState state = section.getBlockState(vx, y, vz);
                if (!state.isAir() && !(state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)) return k;
            }
        }
        return (column.bottom << 4) - 1;
    }

    public int level() { return level; }
    public int baseX() { return baseX; }
    public int baseZ() { return baseZ; }
    public boolean isEmpty() { return counts.isEmpty(); }

    /** The highest world block of ground the far column shows at block x, z: the top of its ground voxel, lowered by its drop. */
    public int groundY(int x, int z) {
        int at = at(x, z);
        return at < 0 ? Integer.MIN_VALUE : (int) Math.ceil((grounds[at] + 1) * (double) voxel - drops[at] - 0.5) - 1;
    }

    /** The voxel column (x + 16 z) holding block x, z, or -1 when it is outside this column. */
    private int at(int x, int z) {
        int vx = (x - baseX) >> level, vz = (z - baseZ) >> level;
        return vx < 0 || vx > 15 || vz < 0 || vz > 15 ? -1 : vx | vz << 4;
    }

    private static long bin(int at, int k) { return (long) at << 32 | (k & 0xFFFFFFFFL); }

    /**
     * Block column x, z holds a feature from {@code bottom} to {@code top} (world heights, inclusive): {@code body}
     * all the way, with {@code top} block {@code topState}. Only the part above the far ground counts; a column
     * outside this far column is ignored.
     */
    public void column(int x, int z, int bottom, int top, BlockState body, BlockState topState) {
        int at = at(x, z);
        if (at < 0 || top < bottom) return;
        float drop = drops[at];
        // The lowest block above the far ground: the first one in the voxel above the ground's.
        int above = (int) Math.ceil((grounds[at] + 1) * (double) voxel - drop - 0.5);
        int from = Math.max(bottom, above);
        if (top < from) return;
        // Block y is in voxel floor((y + 0.5 + drop) / voxel).
        int first = Math.floorDiv((int) Math.floor(from + 0.5 + drop), voxel), last = Math.floorDiv((int) Math.floor(top + 0.5 + drop), voxel);
        for (int k = first; k <= last; k++) {
            int low = Math.max(from, (int) Math.ceil(k * (double) voxel - drop - 0.5));
            int high = Math.min(top, (int) Math.ceil((k + 1) * (double) voxel - drop - 0.5) - 1);
            if (high < low) continue;
            long bin = bin(at, k);
            counts.addTo(bin, high - low + 1);
            bodies.computeIfAbsent(bin, b -> new Object2IntOpenHashMap<>()).addTo(body, high - low + 1);
            if (k == last) tops.computeIfAbsent(bin, b -> new Object2IntOpenHashMap<>()).addTo(topState, 1);
        }
    }

    /** The share of a voxel's volume, in blocks, its blocks must fill to show. */
    public static long needed(int level) {
        long voxel = 1L << level;
        return Math.max(1, voxel * voxel * voxel / FILL);
    }

    /** Lays the gathered features over the column; how many voxels it set. */
    public int apply(FarBuilds.Sections sections) {
        long needed = needed(level);
        int shown = 0;
        for (var entry : counts.long2LongEntrySet()) {
            if (entry.getLongValue() < needed) continue;
            long bin = entry.getLongKey();
            int at = (int) (bin >>> 32), k = (int) bin;
            if (k <= grounds[at]) continue;
            int index = (k >> 4) - column.bottom;
            if (index < 0 || index >= Far.MAX_SECTIONS) continue;
            Object2IntOpenHashMap<BlockState> top = tops.get(bin);
            BlockState state = most(top != null ? top : bodies.get(bin));
            if (state == null) continue;
            sections.section(column, index).setBlockState(at & 15, k & 15, at >> 4, state, false);
            shown++;
        }
        if (shown > 0) {
            for (var section : column.sections) if (section != null) section.recalcBlockCounts();
        }
        return shown;
    }

    /**
     * Makes a column's missing sections as a far column's own are made: air, in the biome of its first section, or
     * {@code fallback} when it has none.
     */
    public static FarBuilds.Sections sections(net.minecraft.core.IdMap<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>> biomeIds,
                                             net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> fallback) {
        return (column, index) -> {
            while (column.sections.size() <= index) column.sections.add(null);
            net.minecraft.world.level.chunk.LevelChunkSection section = column.sections.get(index);
            if (section != null) return section;
            net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome = fallback;
            for (var other : column.sections) if (other != null) { biome = other.getBiomes().get(2, 2, 2); break; }
            section = new net.minecraft.world.level.chunk.LevelChunkSection(
                    new net.minecraft.world.level.chunk.PalettedContainer<>(net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY,
                            net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), net.minecraft.world.level.chunk.PalettedContainer.Strategy.SECTION_STATES),
                    new net.minecraft.world.level.chunk.PalettedContainer<>(biomeIds, biome, net.minecraft.world.level.chunk.PalettedContainer.Strategy.SECTION_BIOMES));
            column.sections.set(index, section);
            return section;
        };
    }

    /**
     * The block weighed most; between equal weights, the one with the lowest block state id, so the same features give
     * the same voxels on every run whatever order the hash map holds them in.
     */
    static BlockState most(Object2IntOpenHashMap<BlockState> weights) {
        BlockState best = null;
        int most = 0, bestId = Integer.MAX_VALUE;
        for (Object2IntMap.Entry<BlockState> e : weights.object2IntEntrySet()) {
            int weight = e.getIntValue(), id = net.minecraft.world.level.block.Block.getId(e.getKey());
            if (weight > most || weight == most && id < bestId) { most = weight; best = e.getKey(); bestId = id; }
        }
        return best;
    }
}
