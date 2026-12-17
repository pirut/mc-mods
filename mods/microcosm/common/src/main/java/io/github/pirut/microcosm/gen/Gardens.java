package io.github.pirut.microcosm.gen;

import io.github.pirut.microcosm.BellStalkBlock;
import io.github.pirut.microcosm.BellStalkBlock.Part;
import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.BitSet;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReferenceArray;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Bell clusters rooted in the existing ground. All coordinates in a layout are local to the AIR space above it. */
public final class Gardens {
    private static final int MID = MicroSpace.SCALE / 2, INSET = InPlace.CLIFF + 2;
    /** The standing trees already set the ceiling for uniform cubes and far sampling. */
    public static final int LIMIT = InPlace.RELIEF + MicroTerrain.TREE_HEIGHT;
    private static final long BELLS = 0x42454C4C53L;
    private static final int KEPT = 512;

    @FunctionalInterface
    interface Stalk {
        BlockState state(Part part, Direction facing);
    }

    /** Resolved when a world opens, after both loaders have registered their blocks. Vanilla tests may supply substitutes. */
    record Heads(@Nullable BlockState dew, @Nullable BlockState sun, @Nullable Stalk dewStalk, @Nullable Stalk sunStalk) {
        static Heads registered() {
            return new Heads(lookup("dewbell"), lookup("sunbell"), stalk("dewbell_stalk"), stalk("sunbell_stalk"));
        }

        private static @Nullable Stalk stalk(String path) {
            BlockState state = lookup(path);
            return state != null && state.getBlock() instanceof BellStalkBlock block ? block::state : null;
        }

        private static @Nullable BlockState lookup(String path) {
            Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("microcosm", path));
            return block == null || block == Blocks.AIR ? null : block.defaultBlockState();
        }
    }

    /** The actual local coordinates, plus the height of the first stem block for the flat, full-size preview. */
    public interface Visitor {
        void block(int x, int y, int z, int foot, BlockState state);
    }

    /** Published only after all plantings have been checked. Heads come first so a coarse voxel can keep the light. */
    public static final class Layout {
        private record Placement(int foot, BlockState state) {}
        private final Int2ObjectLinkedOpenHashMap<Placement> blocks = new Int2ObjectLinkedOpenHashMap<>();
        // One bit per 16x16 column in each cube layer that the garden can reach.
        private final long[] cubes = new long[(LIMIT + 15) >> 4];

        public @Nullable BlockState at(int local) {
            Placement part = blocks.get(local);
            return part == null ? null : part.state;
        }

        public void each(Visitor out) {
            for (var entry : blocks.int2ObjectEntrySet()) {
                int at = entry.getIntKey();
                Placement part = entry.getValue();
                out.block(at & 127, at >> 14, at >> 7 & 127, part.foot, part.state);
            }
        }

        boolean touches(int x, int y, int z) {
            return y < LIMIT && (cubes[y >> 4] & 1L << ((x >> 4) + (z >> 4) * 8)) != 0;
        }

        private void add(int at, int foot, BlockState state, boolean head) {
            Placement part = new Placement(foot, state);
            if (head) blocks.putAndMoveToFirst(at, part);
            else blocks.put(at, part);
            cubes[at >> 18] |= 1L << ((at >> 4 & 7) + (at >> 11 & 7) * 8);
        }
    }

    private static final Layout EMPTY = new Layout();
    private record Entry(long space, int epoch, Layout layout) {}

    // Owned by one terrain (and its wrapped views). The last lookup on each worker handles the inner voxel loop.
    private final Heads heads;
    private final AtomicReferenceArray<Entry> cache = new AtomicReferenceArray<>(KEPT);
    private final ThreadLocal<Entry> last = new ThreadLocal<>();

    Gardens(Heads heads) { this.heads = heads; }

    Layout of(MicroTerrain terrain, int bx, int by, int bz) {
        if (heads.dew == null && heads.sun == null || !MicroSpace.covers(bx, by, bz) || by == MicroSpace.PLACE_MIN_Y) return EMPTY;
        long space = BlockPos.asLong(bx, by, bz);
        int epoch = terrain.cells().epoch();
        Entry entry = last.get();
        if (entry != null && entry.space == space && entry.epoch == epoch) return entry.layout;
        long seed = Noise.hash(terrain.seed() ^ BELLS, bx, by, bz);
        int index = (int) seed & (KEPT - 1);
        entry = cache.get(index);
        if (entry == null || entry.space != space || entry.epoch != epoch) {
            entry = new Entry(space, epoch, grow(terrain.near(bx, bz), bx, by, bz, seed));
            if (terrain.cells().epoch() == epoch) cache.set(index, entry);
        }
        last.set(entry);
        return entry.layout;
    }

    public static boolean supports(Block block) {
        return block == Blocks.GRASS_BLOCK || block == Blocks.DIRT || block == Blocks.SAND || block == Blocks.RED_SAND;
    }

    private Layout grow(MicroTerrain terrain, int bx, int by, int bz, long seed) {
        Cells cells = terrain.cells();
        Cells.Cell soil = cells.at(bx, by - 1, bz);
        if (!soil.openTop() || !supports(soil.original()) || !cells.clearAir(bx, by, bz)) return EMPTY;
        Block source = soil.original();
        boolean sun = source == Blocks.SAND || source == Blocks.RED_SAND;
        BlockState head = sun ? heads.sun : heads.dew;
        Stalk stalk = sun ? heads.sunStalk : heads.dewStalk;
        if (head == null || head.isAir() || stalk == null) return EMPTY;
        return new Patch(terrain, bx, by, bz, sun, head, stalk).grow(seed);
    }

    private static final class Patch {
        private final MicroTerrain terrain;
        private final int x0, y0, z0;
        private final boolean sun;
        private final BlockState head;
        private final Stalk stalk;
        private final IntOpenHashSet clearance = new IntOpenHashSet();
        private final Layout layout = new Layout();
        private final BitSet shade = new BitSet(MicroSpace.SCALE * MicroSpace.SCALE);
        private final int[] parts = new int[16];
        private final BlockState[] states = new BlockState[parts.length];
        private int count;

        Patch(MicroTerrain terrain, int bx, int by, int bz, boolean sun, BlockState head, Stalk stalk) {
            this.terrain = terrain;
            this.x0 = MicroSpace.microX(bx);
            this.y0 = MicroSpace.microY(by) - InPlace.RELIEF;
            this.z0 = MicroSpace.microZ(bz);
            this.sun = sun;
            this.head = head;
            this.stalk = stalk;
            // Avoid the whole canopy, including air under branches. A solid neighbour would break a cactus.
            terrain.trees(bx, by - 1, bz, (x, up, z, state) -> {
                int column = x | z << 7;
                shade.set(column);
                if (state.is(Blocks.CACTUS) && x > 0 && x < 127 && z > 0 && z < 127) {
                    shade.set(column - 1);
                    shade.set(column + 1);
                    shade.set(column - 128);
                    shade.set(column + 128);
                }
            });
        }

        Layout grow(long seed) {
            // A clump within sight of the middle, then five around it. Leave lanes between clumps.
            Random random = new Random(seed);
            double start = random.nextDouble() * Math.TAU;
            for (int i = 0; i < 6; i++) {
                // Rejections near one changed edge cannot move any other cluster.
                random.setSeed(Noise.hash(seed, i, 0));
                double angle = start + i * Math.TAU / 5 + random.nextDouble(-0.22, 0.22);
                int radius = i == 0 ? 12 : random.nextInt(35, 44);
                int cx = MID + (int) Math.round(StrictMath.cos(angle) * radius);
                int cz = MID + (int) Math.round(StrictMath.sin(angle) * radius);
                int tall = random.nextInt(4);
                for (int j = 0; j < 4; j++) {
                    int height = switch ((j + tall) & 3) {
                        case 0 -> 6;
                        case 1 -> 3;
                        default -> random.nextInt(4, 6);
                    };
                    // Retry on clear ground in this quarter of the clump. Never clear a tree or even short grass.
                    for (int attempt = 0; attempt < 12; attempt++) {
                        int x = cx + (j < 2 ? -1 : 1) * random.nextInt(2, 7);
                        int z = cz + ((j & 1) == 0 ? -1 : 1) * random.nextInt(2, 7);
                        if (plant(random, x, z, height)) break;
                    }
                }
            }
            return layout;
        }

        private boolean plant(Random random, int x, int z, int height) {
            int ground = terrain.groundY(x0 + x, z0 + z, y0 + InPlace.RELIEF);
            if (ground == Integer.MIN_VALUE) return false;
            BlockState soil = terrain.at(x0 + x, ground, z0 + z, true);
            if (sun ? !soil.is(Blocks.SAND) && !soil.is(Blocks.RED_SAND) : !soil.is(Blocks.GRASS_BLOCK) && !soil.is(Blocks.DIRT)) return false;
            int y = ground - y0;
            if (!clear(x, y + 1, z)) return false;
            boolean alongX = random.nextBoolean();
            boolean positive = random.nextBoolean();
            Direction lean = alongX ? (positive ? Direction.EAST : Direction.WEST)
                    : (positive ? Direction.SOUTH : Direction.NORTH);
            Direction side = random.nextBoolean() ? lean.getClockWise() : lean.getCounterClockWise();
            int sx = side.getStepX(), sz = side.getStepZ();
            count = 0;
            add(x, y + 1, z, stalk.state(Part.ROOT, side));
            add(x + sx, y + 1, z + sz, stalk.state(Part.LEAF, side));

            // Keep the old blade clearances even where the smaller leaves now fit inside the bend.
            // This preserves the seeded retries on sloping ground and the spacing between neighbours.
            reserve(x - sx, y + 2, z - sz);
            if (sun) reserve(x - sx, y + 3, z - sz);
            else reserve(x - 2 * sx, y + 2, z - 2 * sz);
            for (int up = 2; up < height; up++) {
                if (up == 3 || up == 5) {
                    add(x, y + up, z, stalk.state(Part.SHAFT, up == 3 ? side.getOpposite() : side));
                    continue;
                }
                if (up == 4) {
                    reserve(x + sx, y + up, z + sz);
                    if (sun) lean = side.getOpposite();
                }
                add(x, y + up, z, stalk.state(Part.BEND, lean));
                x += lean.getStepX();
                z += lean.getStepZ();
                add(x, y + up, z, stalk.state(Part.NECK, lean));
            }
            add(x, y + height, z, head);
            if (!clear(x, y + height + 1, z)) return false;
            for (int i = 1; i < count; i++) {
                int at = parts[i];
                if (!clear(at & 127, at >> 14, at >> 7 & 127)) return false;
            }
            for (int i = 0; i < count; i++) {
                if (states[i] == null) clearance.add(parts[i]);
                else layout.add(parts[i], y + 1, states[i], states[i] == head);
            }
            return true;
        }

        private void reserve(int x, int y, int z) {
            add(x, y, z, null);
        }

        private void add(int x, int y, int z, @Nullable BlockState state) {
            parts[count] = Builds.local(x, y, z);
            states[count++] = state;
        }

        private boolean clear(int x, int y, int z) {
            return x >= INSET && z >= INSET && x < MicroSpace.SCALE - INSET && z < MicroSpace.SCALE - INSET
                    && !shade.get(x | z << 7) && y >= 0 && y < LIMIT && layout.at(Builds.local(x, y, z)) == null
                    && !clearance.contains(Builds.local(x, y, z)) && terrain.at(x0 + x, y0 + y, z0 + z, true).isAir();
        }
    }
}
