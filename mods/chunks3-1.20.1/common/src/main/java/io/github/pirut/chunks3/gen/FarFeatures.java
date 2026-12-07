package io.github.pirut.chunks3.gen;

import io.github.pirut.chunks3.util.Java17;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.far.FarBuilds;
import io.github.pirut.chunks3.far.FarOverlay;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.HugeMushroomFeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

/**
 * Trees for far terrain worked out from the seed, without generating chunks, for a generator whose far columns come
 * from noise (see {@link CubeGenerator#farColumnsApproximate}). Each biome's own vegetation features say which trees
 * grow there and how many per chunk: the tree configurations give the leaves, logs, trunk heights and crown sizes, and
 * the count and rarity placement modifiers the expected number per chunk, so modded biomes and trees work as vanilla's
 * do. Where trees stand is laid out from the seed per chunk, the way Distant Horizons SeedGen describes faking trees
 * realistically rather than placing vanilla's own: close in (2-block voxels) every tree is a crown of leaves on its
 * trunk; in wider voxels up to 16 blocks the same trees are drawn voxel column by voxel column (see {@link #trees}),
 * so a forest keeps its separate crowns and clearings as it recedes; past that each voxel column is canopy, in groves,
 * with the chance its share of the ground is under crowns, at the height those trees reach. No tree is guessed into cubes players have edited (see {@link FarColumn#edited}).
 */
public final class FarFeatures {
    private FarFeatures() {}

    private static final java.util.concurrent.atomic.AtomicLong PLANTED = new java.util.concurrent.atomic.AtomicLong(), CANOPY = new java.util.concurrent.atomic.AtomicLong();

    /** Trees planted and canopy voxel columns raised so far, for diagnostics and the play-test. */
    public static String stats() { return PLANTED.get() + " far trees planted, " + CANOPY.get() + " canopy voxel columns"; }

    /** One kind of tree: its leaves and log, trunk heights, crown radius and depth, and its share of the biome's trees. */
    public record Tree(BlockState leaves, BlockState log, int minHeight, int maxHeight, int radius, int crown, double weight) {
        int height(RandomSource random) { return minHeight + (maxHeight > minHeight ? random.nextInt(maxHeight - minHeight + 1) : 0); }
        double meanHeight() { return (minHeight + maxHeight) / 2.0; }
    }

    /** The trees of a biome and how many grow per chunk on average. */
    public record Profile(List<Tree> trees, double perChunk) {
        public static final Profile NONE = new Profile(List.of(), 0);
        public boolean any() { return perChunk > 0 && !trees.isEmpty(); }

        /** A tree kind picked by weight with {@code u} in [0, 1). */
        public Tree pick(double u) {
            double total = 0;
            for (Tree tree : trees) total += tree.weight;
            double at = u * total;
            for (Tree tree : trees) if ((at -= tree.weight) < 0) return tree;
            return trees.get(trees.size() - 1);
        }

        /** The weighted mean crown radius, in blocks. */
        public double radius() {
            double total = 0, sum = 0;
            for (Tree tree : trees) { total += tree.weight; sum += tree.weight * tree.radius; }
            return total == 0 ? 0 : sum / total;
        }

        /**
         * The share of the ground under crowns, as for trees scattered at random with this many per 16x16 chunk:
         * 1 - e^(-density x crown area), so sparse plains trees leave the ground mostly bare and a jungle closes over.
         */
        public double cover() {
            double r = radius() + 0.5;
            return any() ? 1 - Math.exp(-perChunk / 256.0 * Math.PI * r * r) : 0;
        }

        /**
         * The chance a coarse voxel column reads as canopy. From afar the gaps between crowns close (each crown hides
         * the ground behind it), so ground half under crowns already reads as forest, while ground a sixth or less under
         * them (plains with a scatter of trees) reads as open: a ramp from 15% to 50% cover, saturating above.
         */
        public double canopyChance() { return Java17.clamp((cover() - 0.15) / 0.35, 0.0, 1.0); }
    }

    /**
     * The trees of every biome a world can make, worked out once, up front, on the thread that owns the registries (the
     * server thread, as the world opens), and kept as plain values: far workers only look a biome up, never touching
     * a feature configuration, a block state provider or a registry. One per world, dropped with it.
     */
    public static final class Profiles {
        public static final Profiles NONE = new Profiles(Map.of());
        private final Map<Biome, Profile> byBiome;

        private Profiles(Map<Biome, Profile> byBiome) { this.byBiome = byBiome; }

        /** Works out the trees of {@code biomes}. On the thread that owns their registries only. */
        public static Profiles of(Iterable<Holder<Biome>> biomes) {
            Map<Biome, Profile> made = new IdentityHashMap<>();
            for (Holder<Biome> biome : biomes) {
                if (made.containsKey(biome.value())) continue;
                Profile profile;
                try { profile = read(biome.value()); }
                catch (RuntimeException failure) {
                    Cubic.LOGGER.debug("Could not read the trees of biome {} for far terrain ({})", biome.unwrapKey().map(Object::toString).orElse("?"), String.valueOf(failure));
                    profile = Profile.NONE;
                }
                made.put(biome.value(), profile);
            }
            return new Profiles(java.util.Collections.unmodifiableMap(made));
        }

        /** Profiles already worked out, biome by biome. */
        static Profiles of(Map<Biome, Profile> byBiome) { return new Profiles(new IdentityHashMap<>(byBiome)); }

        /** A biome's trees: none for a biome it was not made with. Any thread. */
        public Profile get(@Nullable Holder<Biome> biome) {
            if (biome == null) return Profile.NONE;
            Profile known = byBiome.get(biome.value());
            return known == null ? Profile.NONE : known;
        }

        public int size() { return byBiome.size(); }
    }

    private static Profile read(Biome biome) {
        List<HolderSet<PlacedFeature>> steps = biome.getGenerationSettings().features();
        int vegetal = GenerationStep.Decoration.VEGETAL_DECORATION.ordinal();
        if (steps.size() <= vegetal) return Profile.NONE;
        List<Tree> trees = new ArrayList<>();
        double perChunk = 0;
        for (Holder<PlacedFeature> holder : steps.get(vegetal)) {
            PlacedFeature placed = holder.value();
            List<Tree> kinds = new ArrayList<>();
            placed.getFeatures().forEach(feature -> { Tree tree = tree(feature); if (tree != null) kinds.add(tree); });
            if (kinds.isEmpty()) continue;
            double count = expectedCount(placed.placement());
            if (count <= 0) continue;
            perChunk += count;
            for (Tree kind : kinds) trees.add(new Tree(kind.leaves, kind.log, kind.minHeight, kind.maxHeight, kind.radius, kind.crown, count / kinds.size()));
        }
        return trees.isEmpty() ? Profile.NONE : new Profile(List.copyOf(trees), perChunk);
    }

    /** A tree kind from a configured feature, or null for anything that is not a tree. */
    @Nullable static Tree tree(ConfiguredFeature<?, ?> feature) {
        RandomSource random = RandomSource.create(42L);
        if (feature.config() instanceof TreeConfiguration tree) {
            BlockState leaves = tree.foliageProvider.getState(random, BlockPos.ZERO), log = tree.trunkProvider.getState(random, BlockPos.ZERO);
            int min = Integer.MAX_VALUE, max = 0, radius = 0, crown = 0;
            for (int i = 0; i < 16; i++) {
                int height = tree.trunkPlacer.getTreeHeight(random);
                min = Math.min(min, height);
                max = Math.max(max, height);
                radius += tree.foliagePlacer.foliageRadius(random, height);
                crown += tree.foliagePlacer.foliageHeight(random, height, tree);
            }
            return new Tree(leaves, log, min, max, Java17.clamp(Math.round(radius / 16f), 1, 8), Java17.clamp(Math.round(crown / 16f), 1, 16), 1);
        }
        if (feature.config() instanceof HugeMushroomFeatureConfiguration mushroom) {
            BlockState cap = mushroom.capProvider.getState(random, BlockPos.ZERO), stem = mushroom.stemProvider.getState(random, BlockPos.ZERO);
            return new Tree(cap, stem, 5, 7, Math.max(2, mushroom.foliageRadius), 2, 1);
        }
        return null;
    }

    /**
     * How many times a placed feature runs per chunk on average: its count and rarity modifiers sampled at many places
     * (noise counts vary with place); every other modifier (in square, heightmap, biome and survival filters) is taken
     * to pass. A modifier that fails without a level is taken to pass too.
     */
    static double expectedCount(List<PlacementModifier> modifiers) {
        RandomSource random = RandomSource.create(1729L);
        int samples = 64;
        long total = 0;
        for (int s = 0; s < samples; s++) {
            BlockPos origin = new BlockPos((s * 7919 % 211 - 105) * 640, 64, (s * 104729 % 199 - 99) * 640);
            Stream<BlockPos> positions = Stream.of(origin);
            for (PlacementModifier modifier : modifiers) {
                PlacementModifierType<?> type = modifier.type();
                if (type != PlacementModifierType.COUNT && type != PlacementModifierType.RARITY_FILTER
                        && type != PlacementModifierType.NOISE_THRESHOLD_COUNT && type != PlacementModifierType.NOISE_BASED_COUNT) continue;
                positions = positions.flatMap(pos -> {
                    try { return modifier.getPositions(null, random, pos).toList().stream(); }
                    catch (RuntimeException needsLevel) { return Stream.of(pos); }
                });
            }
            total += positions.count();
        }
        return total / (double) samples;
    }

    // Laying trees out ---------------------------------------------------------------------------

    /** The far ground at a block column: its top block's height, or {@link Integer#MIN_VALUE} where none grows (water, nothing). */
    @FunctionalInterface
    public interface Ground { int top(int x, int z); }

    /** The biome at a block column's surface. */
    @FunctionalInterface
    public interface Biomes { @Nullable Holder<Biome> at(int x, int z); }

    /** Most trees laid out per chunk, so a modded biome asking for hundreds costs no more than a jungle. */
    static final int MOST_PER_CHUNK = 64;
    /**
     * The widest voxels individual crowns are laid out for (2 blocks); wider ones show canopy (see {@link #canopy}), which
     * costs far fewer faces: a crown of 4-block voxels is one or two voxels with walls all round, a canopy patch one slab.
     */
    public static final int CROWN_LEVELS = 1;

    /**
     * Lays the trees of every chunk over and around a column into {@code overlay}, each as a crown of its leaves on a
     * trunk of its log, for levels up to {@link #CROWN_LEVELS}. A tree on no ground (water) is left out, and so is
     * every block column of one that stands in cubes players have edited. {@code ground} and {@code biomes} must give
     * the same answer for a block column whichever column asks (a rule from the seed, not the column's own samples),
     * since a crown over a column's edge is drawn by both columns and must match on both sides.
     */
    public static int plant(FarColumn column, FarOverlay overlay, Profiles profiles, long seed, Ground ground, Biomes biomes) {
        int level = overlay.level(), width = Far.width(level), planted = 0;
        int minChunkX = (overlay.baseX() >> 4) - 1, maxChunkX = (overlay.baseX() + width - 1 >> 4) + 1;
        int minChunkZ = (overlay.baseZ() >> 4) - 1, maxChunkZ = (overlay.baseZ() + width - 1 >> 4) + 1;
        RandomSource random = RandomSource.create(0);
        for (int cz = minChunkZ; cz <= maxChunkZ; cz++) for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            Profile profile = profiles.get(biomes.at((cx << 4) + 8, (cz << 4) + 8));
            if (!profile.any()) continue;
            random.setSeed(chunkSeed(seed, cx, cz));
            double expected = Math.min(MOST_PER_CHUNK, profile.perChunk);
            int count = (int) expected + (random.nextDouble() < expected - (int) expected ? 1 : 0);
            for (int i = 0; i < count; i++) {
                int x = (cx << 4) + random.nextInt(16), z = (cz << 4) + random.nextInt(16);
                Tree tree = profile.pick(random.nextDouble());
                int height = tree.height(random);
                // Only trees whose crowns reach this column; the rest belong to a neighbour's.
                if (x + tree.radius < overlay.baseX() || x - tree.radius >= overlay.baseX() + width
                        || z + tree.radius < overlay.baseZ() || z - tree.radius >= overlay.baseZ() + width) continue;
                int g = ground.top(x, z);
                if (g == Integer.MIN_VALUE) continue;
                stand(column, overlay, tree, x, z, g, height);
                planted++;
                PLANTED.incrementAndGet();
            }
        }
        return planted;
    }

    /**
     * One tree on ground {@code g}: a trunk up to its crown and a round crown of leaves over it. Each block column of
     * it is left out where players have edited the cubes (see {@link FarColumn#edited}), so a guessed crown never
     * stands in or reaches over into ground a player changed.
     */
    static void stand(FarColumn column, FarOverlay overlay, Tree tree, int x, int z, int g, int height) {
        int top = g + height + 1, crownBottom = Math.max(g + 1, top - tree.crown - 1), r = tree.radius;
        int reach = r * r + r;
        for (int dz = -r; dz <= r; dz++) for (int dx = -r; dx <= r; dx++) {
            int d = dx * dx + dz * dz;
            if (d > reach) continue;
            // The crown's edges sit a block lower, so a crown reads round rather than as a box.
            int columnTop = d > r * r - r ? top - 1 : top;
            if (column.editedAt(x + dx, z + dz)) continue;
            overlay.column(x + dx, z + dz, crownBottom, columnTop, tree.leaves, tree.leaves);
        }
        if (crownBottom > g + 1 && !column.editedAt(x, z)) overlay.column(x, z, g + 1, crownBottom - 1, tree.log, tree.log);
    }

    /**
     * Trees for levels past {@link #CROWN_LEVELS}: the seed's own trees up to {@link #TREE_LEVELS} (see {@link #trees}),
     * and past those canopy, voxel column by voxel column: one is under crowns with the chance
     * its biome's cover gives (see {@link Profile#canopyChance}), so a forest closes over and plains stay open;
     * its top then rises to the height those trees reach. Where the column's drop allows, the ground voxel itself turns
     * to leaves and the drop lifts it by the trees' height; otherwise a voxel of leaves stands on the ground voxel,
     * lowered so its top is the canopy's. Voxel columns under water, over edited cubes, and ones the overlay already built
     * on are left alone. Returns how many voxel columns turned to canopy.
     */
    public static int canopy(FarColumn column, int level, int columnX, int columnZ, Profiles profiles, long seed, Ground ground, Biomes biomes, FarBuilds.Sections sections, int ceiling) {
        if (level <= TREE_LEVELS) return trees(column, level, columnX, columnZ, profiles, seed, biomes, sections, ceiling);
        int voxel = 1 << level, baseX = columnX * Far.width(level), baseZ = columnZ * Far.width(level), made = 0;
        for (int at = 0; at < 256; at++) {
            int vx = at & 15, vz = at >> 4;
            int x = baseX + vx * voxel + voxel / 2, z = baseZ + vz * voxel + voxel / 2;
            Holder<Biome> biome = biomes.at(x, z);
            Profile profile = profiles.get(biome);
            if (!profile.any()) continue;
            if (patches(seed, x, z) >= profile.canopyChance()) continue;
            long hash = mix(seed, x, z, level);
            int g = ground.top(x, z);
            if (g == Integer.MIN_VALUE) continue;
            Tree tree = profile.pick(unit(hash * 0x9E3779B97F4A7C15L + 1));
            if (column.editedIn(baseX + vx * voxel, baseZ + vz * voxel, voxel)) continue;
            if (raise(column, vx, vz, voxel, (int) Math.round(tree.meanHeight()) + 1, tree.leaves, sections, ceiling)) { made++; CANOPY.incrementAndGet(); }
        }
        if (made > 0) for (LevelChunkSection section : column.sections) if (section != null) section.recalcBlockCounts();
        return made;
    }

    /**
     * The widest voxels the seed's own trees are still drawn for (16 blocks). Wider ones cannot tell one crown from the
     * next and show canopy by the biome's cover instead.
     */
    public static final int TREE_LEVELS = 4;

    /**
     * The same trees {@link #plant} stands at the finest level, drawn into wider voxels, so a forest stays a forest of
     * separate crowns as it recedes and no tree moves as the levels change. Every tree of every chunk over the column is
     * laid out by the same rule from the seed; each voxel column then counts the share of its ground under their crowns
     * and the height the tallest of them reaches. A voxel column mostly under crowns turns to leaves at that height, one
     * partly under them does so with that chance (weighted up a little with the level, since from afar crowns hide the
     * gaps behind them), and one under none stays ground: clearings, single trees on plains and uneven tree tops all
     * come from the trees themselves. Returns how many voxel columns turned to leaves.
     */
    static int trees(FarColumn column, int level, int columnX, int columnZ, Profiles profiles, long seed, Biomes biomes, FarBuilds.Sections sections, int ceiling) {
        int voxel = 1 << level, width = Far.width(level), baseX = columnX * width, baseZ = columnZ * width, made = 0;
        int[] cover = new int[256], reach = new int[256];
        BlockState[] leaves = new BlockState[256];
        int minChunkX = (baseX >> 4) - 1, maxChunkX = (baseX + width - 1 >> 4) + 1;
        int minChunkZ = (baseZ >> 4) - 1, maxChunkZ = (baseZ + width - 1 >> 4) + 1;
        RandomSource random = RandomSource.create(0);
        boolean any = false;
        for (int cz = minChunkZ; cz <= maxChunkZ; cz++) for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            Profile profile = profiles.get(biomes.at((cx << 4) + 8, (cz << 4) + 8));
            if (!profile.any()) continue;
            // The same draws in the same order as plant(), so these are the trees the finest level shows.
            random.setSeed(chunkSeed(seed, cx, cz));
            double expected = Math.min(MOST_PER_CHUNK, profile.perChunk);
            int count = (int) expected + (random.nextDouble() < expected - (int) expected ? 1 : 0);
            for (int i = 0; i < count; i++) {
                int x = (cx << 4) + random.nextInt(16) - baseX, z = (cz << 4) + random.nextInt(16) - baseZ;
                Tree tree = profile.pick(random.nextDouble());
                int height = tree.height(random) + 1, r = tree.radius, within = r * r + r;
                if (x + r < 0 || x - r >= width || z + r < 0 || z - r >= width) continue;
                for (int dz = -r; dz <= r; dz++) for (int dx = -r; dx <= r; dx++) {
                    if (dx * dx + dz * dz > within) continue;
                    int bx = x + dx, bz = z + dz;
                    if (bx < 0 || bx >= width || bz < 0 || bz >= width) continue;
                    int at = bx >> level | bz >> level << 4;
                    cover[at]++;
                    if (height > reach[at]) { reach[at] = height; leaves[at] = tree.leaves; }
                    any = true;
                }
            }
        }
        if (!any) return 0;
        double weight = 1 + 0.25 * (level - 1);
        for (int at = 0; at < 256; at++) {
            if (cover[at] == 0) continue;
            int vx = at & 15, vz = at >> 4;
            double chance = cover[at] * weight / (voxel * voxel);
            if (chance < 1 && unit(mix(seed, baseX + vx * voxel, baseZ + vz * voxel, 64 + level)) >= chance) continue;
            if (column.editedIn(baseX + vx * voxel, baseZ + vz * voxel, voxel)) continue;
            if (raise(column, vx, vz, voxel, reach[at], leaves[at], sections, ceiling)) { made++; CANOPY.incrementAndGet(); }
        }
        if (made > 0) for (LevelChunkSection section : column.sections) if (section != null) section.recalcBlockCounts();
        return made;
    }

    /**
     * Lifts voxel column vx, vz's top by {@code height} blocks of {@code state}: the top voxel turns to it and the
     * drop shrinks, or one voxel of it is added on top with the drop that puts its top there. False where the top is
     * not dry ground (water, a build, nothing) or the height cannot be reached within one voxel.
     */
    static boolean raise(FarColumn column, int vx, int vz, int voxel, int height, BlockState state, FarBuilds.Sections sections, int ceiling) {
        int top = topVoxel(column, vx, vz, ceiling == Integer.MAX_VALUE ? Integer.MAX_VALUE : Math.floorDiv(ceiling, voxel));
        if (top == Integer.MIN_VALUE) return false;
        int index = (top >> 4) - column.bottom;
        BlockState was = column.sections.get(index).getBlockState(vx, top & 15, vz);
        if (!ground(was)) return false;
        int at = vx | vz << 4;
        double drop = Short.toUnsignedInt(column.drops[at]) / (double) Far.DROP_UNIT;
        if (ceiling != Integer.MAX_VALUE && layerAbove(column, vx, vz, Math.floorDiv(ceiling, voxel))) {
            // Another layer stands over this ground (Axis Mundi's End) and shares its drop: moving the drop would move
            // that layer too. The canopy lies on the ground voxel instead, at the ground's height.
            column.sections.get(index).setBlockState(vx, top & 15, vz, state, false);
            return true;
        }
        if (drop >= height) {
            column.sections.get(index).setBlockState(vx, top & 15, vz, state, false);
            column.drops[at] = drop(drop - height);
            return true;
        }
        // More voxels on top, as many as the height needs: the highest one's top must reach the canopy,
        // (top + 1 + more) * voxel - drop' = (top + 1) * voxel - drop + height.
        double lacking = height - drop;
        int more = Java17.clamp((int) Math.ceil(lacking / voxel), 1, 16);
        double raised = Math.max(0, more * voxel - lacking);
        int limit = ceiling == Integer.MAX_VALUE ? Integer.MAX_VALUE : Math.floorDiv(ceiling, voxel);
        for (int k = 1; k <= more; k++) {
            int above = top + k, aboveIndex = (above >> 4) - column.bottom;
            if (aboveIndex >= Far.MAX_SECTIONS || above >= limit) return false;
            if (aboveIndex < column.sections.size() && column.sections.get(aboveIndex) != null && !column.sections.get(aboveIndex).getBlockState(vx, above & 15, vz).isAir()) return false;
        }
        for (int k = 1; k <= more; k++) {
            int above = top + k;
            sections.section(column, (above >> 4) - column.bottom).setBlockState(vx, above & 15, vz, state, false);
        }
        column.drops[at] = drop(raised);
        return true;
    }

    /** Whether a voxel column holds anything at or above voxel layer {@code ceiling}. */
    static boolean layerAbove(FarColumn column, int vx, int vz, int ceiling) {
        for (int i = column.sections.size() - 1; i >= 0; i--) {
            LevelChunkSection section = column.sections.get(i);
            if (section == null || section.hasOnlyAir()) continue;
            for (int y = 15; y >= 0; y--) {
                int k = ((column.bottom + i) << 4) + y;
                if (k < ceiling) return false;
                if (!section.getBlockState(vx, y, vz).isAir()) return true;
            }
        }
        return false;
    }

    private static short drop(double blocks) { return (short) Java17.clamp(Math.round(blocks * Far.DROP_UNIT), 0, 65535); }

    /** The highest voxel of a voxel column that is not air below voxel layer {@code ceiling}, as an absolute voxel layer, or MIN_VALUE. */
    private static int topVoxel(FarColumn column, int vx, int vz, int ceiling) {
        for (int i = column.sections.size() - 1; i >= 0; i--) {
            LevelChunkSection section = column.sections.get(i);
            if (section == null || section.hasOnlyAir()) continue;
            for (int y = 15; y >= 0; y--) {
                int k = ((column.bottom + i) << 4) + y;
                if (k < ceiling && !section.getBlockState(vx, y, vz).isAir()) return k;
            }
        }
        return Integer.MIN_VALUE;
    }

    /** Ground canopy can stand on: not water, ice, leaves or a build. */
    static boolean ground(BlockState state) {
        if (state.isAir() || state.getBlock() instanceof LiquidBlock || state.getBlock() instanceof LeavesBlock) return false;
        return state.is(net.minecraft.tags.BlockTags.DIRT) || state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.PODZOL)
                || state.is(Blocks.MYCELIUM) || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.MUD) || state.is(Blocks.MOSS_BLOCK);
    }

    /**
     * Where canopy stands within a biome whose cover is partial: value noise in world space, on a 48-block lattice
     * with an 12-block one over it, so trees gather in groves and clearings rather than a speckle of single voxels.
     * Groves have far fewer edges to draw walls for than a speckle, and every level reads the same noise, so a grove
     * keeps its place as the levels change. Roughly uniform in [0, 1).
     */
    static double patches(long seed, int x, int z) {
        double v = 0.75 * lattice(seed, x, z, 48) + 0.25 * lattice(seed ^ 0x2545F4914F6CDD1DL, x, z, 12);
        // Sums of smoothed lattice values bunch round the middle; spread them back towards uniform.
        return Java17.clamp(0.5 + (v - 0.5) * 1.9, 0.0, 0.999999);
    }

    private static double lattice(long seed, int x, int z, int cell) {
        int cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell);
        double fx = smooth((x - cx * cell) / (double) cell), fz = smooth((z - cz * cell) / (double) cell);
        double a = unit(mix(seed, cx, cz, cell)), b = unit(mix(seed, cx + 1, cz, cell));
        double c = unit(mix(seed, cx, cz + 1, cell)), d = unit(mix(seed, cx + 1, cz + 1, cell));
        return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fz;
    }

    private static double smooth(double t) { return t * t * (3 - 2 * t); }

    // Seeds --------------------------------------------------------------------------------------

    static long chunkSeed(long seed, int cx, int cz) { return mix(seed ^ 0x5DEECE66DL, cx, cz, 0); }

    static long mix(long seed, int x, int z, int salt) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL) ^ ((long) salt << 56);
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return h ^ (h >>> 31);
    }

    /** A hash as a uniform double in [0, 1). */
    static double unit(long hash) { return (hash >>> 11) * 0x1.0p-53; }
}
