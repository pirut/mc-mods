package io.github.pirut.microcosm.gen;

import io.github.pirut.microcosm.MicroSpace;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.TallFlowerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * The plants of the normal world, to someone small: a tuft of grass is a stand of blades as tall as towers, a poppy
 * is a stalk as thick as a tree with a red head the size of a house on top, a mushroom is a roof to shelter under.
 * Each plant block of the normal world grows, in the small world, as a thing of small blocks of its own shape and
 * colour, standing where the plant stands and as tall as it is: real blocks, to climb, dig and build on.
 *
 * <p>Worked out from the plant, its place and the terrain's seed alone, so client and server agree.
 */
public final class Flora {
    private Flora() {}

    private static final int SCALE = MicroSpace.SCALE, LAST = SCALE - 1;
    private static final long FLORA = 0xF107AL;
    private static final BlockState MOSS = Blocks.MOSS_BLOCK.defaultBlockState(), STALK = Blocks.BAMBOO_BLOCK.defaultBlockState(),
            WOOD = Blocks.OAK_WOOD.defaultBlockState(), HAY = Blocks.HAY_BLOCK.defaultBlockState();

    /** One plant block of the normal world as small blocks, by {@code x | z << 7 | y << 14} in its own block space. */
    public static final class Grown {
        final BlockState plant;
        final long seed;
        final int below;
        public final Int2ObjectOpenHashMap<BlockState> blocks = new Int2ObjectOpenHashMap<>();

        Grown(BlockState plant, long seed, int below) {
            this.plant = plant;
            this.seed = seed;
            this.below = below;
        }
    }

    private static final ConcurrentHashMap<Long, Grown> KEPT = new ConcurrentHashMap<>();

    /** The small block of the plant in a plant's block space at a small block, or null where there is none of it. */
    public static @Nullable BlockState at(MicroTerrain terrain, int ix, int iy, int iz) {
        Grown grown = of(terrain, terrain.spaceX(ix), iy >> 7, terrain.spaceZ(iz));
        return grown == null ? null : grown.blocks.get(ix & LAST | (iz & LAST) << 7 | (iy & LAST) << 14);
    }

    /** What grows in a plant's block space; null where the block is no plant. */
    public static @Nullable Grown of(MicroTerrain terrain, int bx, int by, int bz) {
        if (!io.github.pirut.microcosm.Extras.GROWN_PLANTS.on()) return null;
        Cells cells = terrain.cells();
        Cells.Cell cell = cells.at(bx, by, bz);
        if (cell.kind() != Cells.Kind.PLANT) return null;
        BlockState plant = cell.bulk();
        // How many blocks of the same plant stand under this one: a tall flower's top, a cane's upper lengths.
        int below = 0;
        while (below < 4) {
            Cells.Cell under = cells.at(bx, by - below - 1, bz);
            if (under.kind() != Cells.Kind.PLANT || under.bulk().getBlock() != plant.getBlock()) break;
            below++;
        }
        long key = BlockPos.asLong(bx, by, bz);
        Grown grown = KEPT.get(key);
        if (grown != null && grown.plant == plant && grown.seed == terrain.seed() && grown.below == below) return grown;
        grown = new Grown(plant, terrain.seed(), below);
        Cells.Cell over = cells.at(bx, by + 1, bz);
        boolean topmost = over.kind() != Cells.Kind.PLANT || over.bulk().getBlock() != plant.getBlock();
        try {
            new Grower(grown, bx, by - below, bz, below * SCALE, topmost).grow();
        } catch (RuntimeException failure) {
            // A plant that cannot say what it is: nothing grows of it.
            grown.blocks.clear();
        }
        if (KEPT.size() > 2048) KEPT.clear();
        KEPT.put(key, grown);
        return grown;
    }

    /** Grows one plant from its root block, keeping the part that lies in one of its block spaces. */
    private static final class Grower {
        final Grown out;
        final Random random;
        /** How far up the plant, in small blocks, the block space kept begins. */
        final int from;
        final boolean topmost;

        Grower(Grown out, int rootX, int rootY, int rootZ, int from, boolean topmost) {
            this.out = out;
            this.from = from;
            this.topmost = topmost;
            random = new Random(Noise.hash(out.seed ^ FLORA, rootX, rootY, rootZ));
        }

        void put(int x, int y, int z, BlockState state) {
            y -= from;
            if (x < 0 || x > LAST || z < 0 || z > LAST || y < 0 || y > LAST) return;
            out.blocks.put(x | z << 7 | y << 14, state);
        }

        void putIfFree(int x, int y, int z, BlockState state) {
            int ly = y - from;
            if (x < 0 || x > LAST || z < 0 || z > LAST || ly < 0 || ly > LAST) return;
            out.blocks.putIfAbsent(x | z << 7 | ly << 14, state);
        }

        double span(double low, double high) { return low + random.nextDouble() * (high - low); }

        void grow() {
            BlockState plant = out.plant;
            Block block = plant.getBlock();
            String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
            boolean tall = block instanceof DoublePlantBlock;
            if (tall && plant.hasProperty(DoublePlantBlock.HALF) && plant.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER && from == 0) {
                // The top half with no bottom half under it (the blocks do not match): nothing to stand on.
                return;
            }
            if (block instanceof SugarCaneBlock) {
                cane();
            } else if (block == Blocks.LILY_PAD) {
                pad();
            } else if (block == Blocks.SUNFLOWER) {
                sunflower();
            } else if (block == Blocks.ROSE_BUSH || block == Blocks.PEONY || block == Blocks.LILAC || block == Blocks.SWEET_BERRY_BUSH) {
                bush(block == Blocks.ROSE_BUSH || block == Blocks.SWEET_BERRY_BUSH ? Blocks.RED_WOOL : block == Blocks.PEONY ? Blocks.PINK_WOOL : Blocks.MAGENTA_WOOL,
                        block == Blocks.SWEET_BERRY_BUSH ? 34 : 86);
            } else if (block instanceof FlowerBlock || block instanceof TallFlowerBlock) {
                flower(block, tall ? 170 : 0);
            } else if (block == Blocks.RED_MUSHROOM || block == Blocks.BROWN_MUSHROOM || name.endsWith("_fungus")) {
                mushroom(block);
            } else if (block instanceof SaplingBlock || name.endsWith("_sapling") || name.endsWith("_propagule")) {
                sapling(name);
            } else if (block instanceof CropBlock crop) {
                int age = crop.getAge(plant), most = Math.max(1, crop.getMaxAge());
                double height = 22 + 84.0 * age / most;
                boolean ripe = age >= most && block == Blocks.WHEAT;
                for (int row = 0; row < 4; row++) for (int col = 0; col < 4; col++) {
                    blade(18 + col * 30 + span(-5, 5), 18 + row * 30 + span(-5, 5), height * span(0.85, 1.1), span(2, 9), 2, MOSS, ripe ? HAY : MOSS, ripe ? 0.62 : 2, false);
                }
            } else if (block == Blocks.DEAD_BUSH) {
                for (int i = 0; i < 6; i++) blade(64 + span(-6, 6), 64 + span(-6, 6), span(40, 78), span(26, 52), 2, WOOD, WOOD, 2, false);
            } else if (name.contains("fern")) {
                int blades = tall ? 9 : 7;
                for (int i = 0; i < blades; i++) blade(64 + span(-10, 10), 64 + span(-10, 10), tall ? span(120, 215) : span(60, 104), span(24, 52), 2, MOSS, MOSS, 2, true);
            } else if (name.contains("nether") || name.contains("crimson") || name.contains("warped")) {
                BlockState wart = (name.contains("warped") ? Blocks.WARPED_WART_BLOCK : Blocks.NETHER_WART_BLOCK).defaultBlockState();
                for (int i = 0; i < 9; i++) blade(64 + span(-40, 40), 64 + span(-40, 40), span(26, 70), span(4, 22), 2, wart, wart, 2, false);
            } else {
                // Grass, and whatever else is a tuft of something.
                int blades = tall ? 12 : 9;
                for (int i = 0; i < blades; i++) {
                    blade(64 + span(-34, 34), 64 + span(-34, 34), tall ? span(120, 228) : span(52, 112), span(8, 40), 3, MOSS, MOSS, 2, false);
                }
            }
        }

        /**
         * One blade or stalk: up from the ground, leaning further over the higher it goes, thinning to a point.
         *
         * @param lean  how far its tip is from over its foot, in small blocks
         * @param thick how thick it is at the foot, in small blocks
         * @param head  what it is made of from {@code headFrom} of the way up (over 1 for never)
         * @param fronds whether leaflets stand out from it, as a fern's do
         * @return where its tip is: x, y, z
         */
        int[] blade(double x0, double z0, double height, double lean, int thick, BlockState body, BlockState head, double headFrom, boolean fronds) {
            double angle = random.nextDouble() * Math.PI * 2, cos = Math.cos(angle), sin = Math.sin(angle);
            int top = (int) height, tx = 0, tz = 0;
            for (int y = 0; y <= top; y++) {
                double t = y / Math.max(1.0, height), out = lean * t * t;
                int cx = (int) Math.round(x0 + cos * out), cz = (int) Math.round(z0 + sin * out);
                int wide = t < 0.45 ? thick : t < 0.8 ? Math.max(1, thick - 1) : 1;
                BlockState state = t >= headFrom ? head : body;
                for (int dx = 0; dx < wide; dx++) for (int dz = 0; dz < wide; dz++) put(cx + dx - wide / 2, y, cz + dz - wide / 2, state);
                if (fronds && y > 8 && y % 5 == 0 && t < 0.95) {
                    // Leaflets to both sides, across the way it leans, shorter towards the tip.
                    int reach = (int) Math.round((1 - t) * 11) + 1;
                    for (int side = -1; side <= 1; side += 2) for (int r = 1; r <= reach; r++) {
                        putIfFree((int) Math.round(cx - sin * r * side), y - r / 4, (int) Math.round(cz + cos * r * side), body);
                    }
                }
                tx = cx;
                tz = cz;
            }
            return new int[] {tx, top, tz};
        }

        /** A leaf standing out from a stalk: a flat pointed oval, drooping a little. */
        void leaf(int x, int y, int z, double length) {
            double angle = random.nextDouble() * Math.PI * 2, cos = Math.cos(angle), sin = Math.sin(angle);
            for (int along = 1; along <= length; along++) {
                double t = along / length, half = Math.sin(t * Math.PI) * length * 0.22;
                for (int across = (int) -half; across <= half; across++) {
                    putIfFree((int) Math.round(x + cos * along - sin * across), y + (int) Math.round(Math.sin(t * Math.PI) * 3 - t * 3), (int) Math.round(z + sin * along + cos * across), MOSS);
                }
            }
        }

        void flower(Block block, int taller) {
            BlockState petal = wool(block), heart = Blocks.YELLOW_WOOL.defaultBlockState();
            // 0 a flat head of petals round a heart, 1 a cup, 2 a ball, 3 a spike of small bells.
            int form = 0, size = 11, petals = 8;
            if (block == Blocks.POPPY) { heart = Blocks.BLACK_WOOL.defaultBlockState(); petals = 4; size = 12; }
            else if (block == Blocks.DANDELION) { petals = 0; size = 9; }
            else if (block == Blocks.BLUE_ORCHID) { heart = Blocks.WHITE_WOOL.defaultBlockState(); petals = 3; size = 10; }
            else if (block == Blocks.ALLIUM) form = 2;
            else if (block == Blocks.AZURE_BLUET) { petals = 5; size = 8; }
            else if (block == Blocks.OXEYE_DAISY) { petals = 10; size = 13; }
            else if (block == Blocks.CORNFLOWER) { heart = petal; petals = 12; size = 9; }
            else if (block == Blocks.WITHER_ROSE) { heart = petal; petals = 5; size = 9; }
            else if (block == Blocks.LILY_OF_THE_VALLEY || block == Blocks.TORCHFLOWER) form = 3;
            else if (block == Blocks.PITCHER_PLANT) { form = 1; size = 15; }
            else if (BuiltInRegistries.BLOCK.getKey(block).getPath().endsWith("_tulip")) form = 1;
            int[] tip = blade(64 + span(-4, 4), 64 + span(-4, 4), (taller > 0 ? taller : span(58, 82)), span(2, 10), 2, STALK, STALK, 2, false);
            int x = tip[0], y = tip[1], z = tip[2];
            leaf(64, (int) (y * 0.3), 64, 15);
            leaf(64, (int) (y * 0.5), 64, 12);
            if (taller > 0) leaf(64, (int) (y * 0.7), 64, 14);
            if (form == 1) {
                // A cup of petals, open at the top.
                for (int up = 0; up <= size + 3; up++) {
                    double wide = 2.5 + (size * 0.5) * Math.sin(Math.PI * (up + 2.0) / (size + 6.0));
                    for (int dx = (int) -wide - 1; dx <= wide + 1; dx++) for (int dz = (int) -wide - 1; dz <= wide + 1; dz++) {
                        double d = Math.sqrt(dx * dx + dz * dz);
                        if (d <= wide && (up == 0 || d > wide - 1.6)) put(x + dx, y + up, z + dz, petal);
                    }
                }
            } else if (form == 2) {
                ball(x, y + size - 3, z, size - 2, size - 2, petal, 1);
            } else if (form == 3) {
                for (int up = -14; up <= 6; up += 4) {
                    int out = 2 + (up + 14) % 3;
                    double angle = random.nextDouble() * Math.PI * 2;
                    ball(x + (int) Math.round(Math.cos(angle) * out), y + up, z + (int) Math.round(Math.sin(angle) * out), 2.4, 2.4, petal, 1);
                }
            } else {
                // A flat head: a heart, and petals standing out round it, lifted a little at their tips.
                double turn = random.nextDouble() * Math.PI;
                for (int dx = -size; dx <= size; dx++) for (int dz = -size; dz <= size; dz++) {
                    double d = Math.sqrt(dx * dx + dz * dz);
                    if (d > size) continue;
                    boolean inner = d <= size * 0.32;
                    if (!inner && petals > 0 && Math.cos((Math.atan2(dz, dx) + turn) * petals) < -0.45) continue;
                    int lift = (int) Math.round(d / size * d / size * 3);
                    put(x + dx, y + lift, z + dz, inner ? heart : petal);
                    put(x + dx, y + lift + 1, z + dz, inner ? heart : petal);
                }
            }
        }

        void sunflower() {
            int[] tip = blade(64, 64, 196, 6, 3, STALK, STALK, 2, false);
            int x = tip[0], y = tip[1] - 6, z = tip[2];
            for (int at = 30; at < 170; at += 34) leaf(64, at, 64, 26);
            BlockState petal = Blocks.YELLOW_WOOL.defaultBlockState(), heart = Blocks.BROWN_WOOL.defaultBlockState();
            // The head faces east, as every sunflower does.
            int size = 24;
            for (int dy = -size; dy <= size; dy++) for (int dz = -size; dz <= size; dz++) {
                double d = Math.sqrt(dy * dy + dz * dz);
                if (d > size) continue;
                boolean inner = d <= size * 0.5;
                if (!inner && Math.cos(Math.atan2(dz, dy) * 14) < -0.3) continue;
                put(x + 2, y + dy, z + dz, inner ? heart : petal);
                put(x + 3, y + dy, z + dz, inner ? heart : petal);
                if (inner) put(x + 4, y + dy, z + dz, heart);
            }
        }

        /** A solid shape like a ball, flattened or stretched: {@code one in} of its blocks are left in. */
        void ball(int x, int y, int z, double wide, double high, BlockState state, int oneIn) {
            int w = (int) Math.ceil(wide), h = (int) Math.ceil(high);
            for (int dx = -w; dx <= w; dx++) for (int dy = -h; dy <= h; dy++) for (int dz = -w; dz <= w; dz++) {
                double d = (dx * dx + dz * dz) / (wide * wide) + dy * dy / (high * high);
                if (d > 1) continue;
                if (oneIn > 1 && d < 0.55) continue;
                if (oneIn > 1 && Noise.hash(out.seed ^ FLORA, x + dx, y + dy, z + dz) % oneIn != 0) continue;
                put(x + dx, y + dy, z + dz, state);
            }
        }

        void bush(Block bloom, int height) {
            BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true), flower = bloom.defaultBlockState();
            for (int i = 0; i < 5; i++) blade(64 + span(-8, 8), 64 + span(-8, 8), height * span(0.5, 0.8), span(8, 24), 2, WOOD, WOOD, 2, false);
            int blobs = height > 60 ? 9 : 5;
            for (int i = 0; i < blobs; i++) {
                int x = 64 + (int) span(-26, 26), z = 64 + (int) span(-26, 26), y = (int) (height * span(0.35, 0.85));
                double wide = span(14, 22);
                // A shell of leaves, with blooms sitting on it.
                ball(x, y, z, wide, wide * 0.8, leaves, 2);
                for (int b = 0; b < 4; b++) {
                    double angle = random.nextDouble() * Math.PI * 2, up = span(-0.2, 0.9);
                    double flat = Math.sqrt(Math.max(0, 1 - up * up));
                    ball(x + (int) Math.round(Math.cos(angle) * wide * flat), y + (int) Math.round(up * wide * 0.8), z + (int) Math.round(Math.sin(angle) * wide * flat), 3.2, 3.2, flower, 1);
                }
            }
        }

        void mushroom(Block block) {
            String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
            boolean brown = block == Blocks.BROWN_MUSHROOM;
            BlockState stem = (name.startsWith("crimson") ? Blocks.CRIMSON_STEM : name.startsWith("warped") ? Blocks.WARPED_STEM : Blocks.MUSHROOM_STEM).defaultBlockState();
            BlockState cap = (name.startsWith("crimson") ? Blocks.NETHER_WART_BLOCK : name.startsWith("warped") ? Blocks.WARPED_WART_BLOCK
                    : brown ? Blocks.BROWN_MUSHROOM_BLOCK : Blocks.RED_MUSHROOM_BLOCK).defaultBlockState();
            int height = (int) span(40, 54), x = 64 + (int) span(-5, 5), z = 64 + (int) span(-5, 5);
            for (int y = 0; y < height; y++) for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                if (dx * dx + dz * dz <= 11) put(x + dx, y, z + dz, stem);
            }
            if (brown) {
                // A wide flat cap, its rim turned down.
                int size = 27;
                for (int dx = -size; dx <= size; dx++) for (int dz = -size; dz <= size; dz++) {
                    double d = Math.sqrt(dx * dx + dz * dz);
                    if (d > size) continue;
                    int droop = d > size - 4 ? 2 : 0;
                    for (int up = 0; up < 5; up++) put(x + dx, height + up - droop, z + dz, cap);
                }
            } else {
                // A dome, hollow underneath: room to stand under.
                int size = 21, high = 17;
                for (int up = 0; up <= high; up++) {
                    double wide = size * Math.sqrt(Math.max(0, 1 - (double) up * up / (high * high)));
                    for (int dx = (int) -wide - 1; dx <= wide + 1; dx++) for (int dz = (int) -wide - 1; dz <= wide + 1; dz++) {
                        double d = Math.sqrt(dx * dx + dz * dz);
                        if (d <= wide && (d > wide - 3.2 || up >= high - 3)) put(x + dx, height - 6 + up, z + dz, cap);
                    }
                }
            }
        }

        void sapling(String name) {
            String wood = name.replace("_sapling", "").replace("_propagule", "");
            BlockState log = state(wood + "_log", Blocks.OAK_LOG), leaves = state(wood + "_leaves", Blocks.OAK_LEAVES);
            if (leaves.hasProperty(LeavesBlock.PERSISTENT)) leaves = leaves.setValue(LeavesBlock.PERSISTENT, true);
            int[] tip = blade(64, 64, span(54, 70), span(0, 5), 3, log, log, 2, false);
            ball(tip[0], tip[1] + 6, tip[2], 23, 19, leaves, 2);
            ball(tip[0], tip[1] + 6, tip[2], 13, 10, leaves, 1);
        }

        void cane() {
            // The same canes in every block of a stand, so they run on up through it.
            Random stand = new Random(random.nextLong());
            for (int i = 0; i < 5; i++) {
                int x = 24 + stand.nextInt(80), z = 24 + stand.nextInt(80);
                for (int y = from; y < from + SCALE; y++) {
                    for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) put(x + dx, y, z + dz, STALK);
                    // A leaf at each joint, turning as the cane goes up.
                    if (y % 26 == 12 + i) {
                        double angle = y * 0.7 + i, cos = Math.cos(angle), sin = Math.sin(angle);
                        for (int r = 2; r < 16; r++) putIfFree((int) Math.round(x + cos * r), y + r / 2, (int) Math.round(z + sin * r), MOSS);
                    }
                }
                if (topmost) {
                    for (int r = 0; r < 14; r++) for (int side = 0; side < 4; side++) {
                        double angle = side * Math.PI / 2 + i;
                        put((int) Math.round(x + Math.cos(angle) * r), from + LAST - 13 + r, (int) Math.round(z + Math.sin(angle) * r), MOSS);
                    }
                }
            }
        }

        void pad() {
            double notch = random.nextDouble() * Math.PI * 2;
            int size = 57;
            for (int dx = -size; dx <= size; dx++) for (int dz = -size; dz <= size; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > size) continue;
                double off = Math.abs(Math.IEEEremainder(Math.atan2(dz, dx) - notch, Math.PI * 2));
                if (d > 6 && off < 0.2) continue;
                put(64 + dx, 0, 64 + dz, MOSS);
                put(64 + dx, 1, 64 + dz, MOSS);
                // A raised rim.
                if (d > size - 2) put(64 + dx, 2, 64 + dz, MOSS);
            }
        }

        private static BlockState state(String path, Block otherwise) {
            Block found = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.withDefaultNamespace(path)).orElse(otherwise);
            return found.defaultBlockState();
        }

        private static BlockState wool(Block flower) {
            Block wool = flower == Blocks.DANDELION ? Blocks.YELLOW_WOOL : flower == Blocks.POPPY || flower == Blocks.RED_TULIP ? Blocks.RED_WOOL
                    : flower == Blocks.BLUE_ORCHID ? Blocks.LIGHT_BLUE_WOOL : flower == Blocks.ALLIUM || flower == Blocks.LILAC ? Blocks.MAGENTA_WOOL
                    : flower == Blocks.ORANGE_TULIP || flower == Blocks.TORCHFLOWER ? Blocks.ORANGE_WOOL : flower == Blocks.PINK_TULIP || flower == Blocks.PEONY ? Blocks.PINK_WOOL
                    : flower == Blocks.CORNFLOWER ? Blocks.BLUE_WOOL : flower == Blocks.WITHER_ROSE ? Blocks.BLACK_WOOL
                    : flower == Blocks.PITCHER_PLANT ? Blocks.CYAN_WOOL : Blocks.WHITE_WOOL;
            return wool.defaultBlockState();
        }
    }
}
