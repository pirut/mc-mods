package io.github.pirut.microcosm.gen;

import io.github.pirut.microcosm.MicroSpace;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * Things to find in the small world: on the top of about one block in six stands something somebody small once
 * built, or something somebody big once lost. A ring of standing stones with something buried under its altar, the
 * broken walls of a ruin, a camp of tents round a fire, a village of houses round a well, a tower as tall as the
 * block space it stands in with a stair to its top, and now and then the sword of a giant, stuck in the ground with
 * its hilt in the sky.
 *
 * <p>All of small blocks like the ground they stand on: walked in, climbed, dug out and built on. Worked out from
 * the block, the ground under it and the terrain's seed alone, so client and server agree.
 */
public final class Wonders {
    private Wonders() {}

    public enum Kind { STONES, RUIN, CAMP, VILLAGE, TOWER, SWORD, PYRAMID, CASTLE }

    private static final int SCALE = MicroSpace.SCALE, LAST = SCALE - 1, MID = SCALE / 2;
    private static final long WONDERS = 0x30D3E5L;
    /** One open block top in this many has a wonder on it. */
    private static final int ONE_IN = 6;
    /** How near a block space's edge anything of a wonder may come: the cliffs of the blocks beside it stand there. */
    private static final int EDGE = 12;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    /** What stands in one block space, by {@code x | z << 7 | y << 14} in the space. */
    public static final class Built {
        final int bx, by, bz;
        final long seed;
        volatile int epoch;
        /** The top small block of the ground at the middle of the space, in the space's own heights; the least int where nothing can stand. */
        final int base;
        final @Nullable Profile profile;
        public @Nullable Kind kind;
        /** Small blocks that are there whatever the ground is. */
        public final Int2ObjectOpenHashMap<BlockState> hard = new Int2ObjectOpenHashMap<>();
        /** Small blocks that are there only where the ground leaves room: footings under a floor on a slope. */
        public final Int2ObjectOpenHashMap<BlockState> soft = new Int2ObjectOpenHashMap<>();
        /** By {@code x | z << 7}: one more than the height from which a column is open air but for what is built in it; nothing for a column left alone. */
        public @Nullable byte[] clear;

        Built(int bx, int by, int bz, long seed, int epoch, int base, @Nullable Profile profile) {
            this.bx = bx;
            this.by = by;
            this.bz = bz;
            this.seed = seed;
            this.epoch = epoch;
            this.base = base;
            this.profile = profile;
        }

        /** The small block that is here whatever the ground is: air where the ground was cleared; null where the ground is left as it is. */
        public @Nullable BlockState hard(int at) {
            BlockState state = hard.get(at);
            if (state != null || clear == null) return state;
            int from = clear[at & 0x3FFF] & 255;
            return from != 0 && (at >> 14) >= from - 1 ? AIR : null;
        }

        /** Where a small thing would look at it from: the middle of what was built, a little over its floor. */
        public int floor() { return base + 1; }
    }

    private static final ConcurrentHashMap<Long, Built> KEPT = new ConcurrentHashMap<>();
    private static final ThreadLocal<Built> LATEST = new ThreadLocal<>();

    /** Whether a block space is one of those that have a wonder if the ground allows: by its place and the seed alone. */
    public static boolean chosen(long seed, int bx, int by, int bz) {
        return Noise.hash(seed ^ WONDERS, bx, by, bz) % ONE_IN == 0;
    }

    /** What stands in a block space; null for nothing. */
    public static @Nullable Built of(MicroTerrain terrain, int bx, int by, int bz) {
        long seed = terrain.seed();
        if (!chosen(seed, bx, by, bz)) return null;
        Cells cells = terrain.cells();
        int epoch = cells.epoch();
        Built built = LATEST.get();
        if (built != null && built.bx == bx && built.by == by && built.bz == bz && built.seed == seed && built.epoch == epoch) return built.kind == null ? null : built;
        long key = BlockPos.asLong(bx, by, bz);
        built = KEPT.get(key);
        if (built == null || built.seed != seed || built.epoch != epoch) {
            // Something of the normal world changed: the ground here may have, and what stands on it with it.
            Cells.Cell here = cells.at(bx, by, bz), below = cells.at(bx, by - 1, bz);
            Profile profile = here.kind() == Cells.Kind.AIR && below.kind() == Cells.Kind.SOLID && below.openTop() ? below.profile() : null;
            int base = profile == null ? Integer.MIN_VALUE : ground(terrain, bx, by, bz, MID, MID);
            if (built != null && built.seed == seed && built.base == base && built.profile == profile) {
                built.epoch = epoch;
            } else {
                built = new Built(bx, by, bz, seed, epoch, base, profile);
                if (profile != null && base != Integer.MIN_VALUE) {
                    try {
                        new Builder(built, terrain).build();
                    } catch (RuntimeException failure) {
                        built.hard.clear();
                        built.soft.clear();
                        built.clear = null;
                        built.kind = null;
                    }
                }
                if (KEPT.size() > 512) KEPT.clear();
                KEPT.put(key, built);
            }
        }
        LATEST.set(built);
        return built.kind == null ? null : built;
    }

    /** The top small block of the ground of a column of a block space, in the space's own heights; the least int for none. */
    private static int ground(MicroTerrain terrain, int bx, int by, int bz, int x, int z) {
        int y = terrain.groundY(MicroSpace.microX(bx) + x, MicroSpace.microZ(bz) + z, MicroSpace.microY(by) + SCALE - 1);
        return y == Integer.MIN_VALUE ? y : y - MicroSpace.microY(by) + Profile.DEEPEST;
    }

    /** What a wonder is built of, by the ground it stands on. */
    private record Stuff(BlockState wall, BlockState worn, BlockState mossy, BlockState floor, BlockState wood, BlockState log, BlockState roof,
            BlockState path, BlockState light, BlockState slab) {}

    private static BlockState of(net.minecraft.world.level.block.Block block) { return block.defaultBlockState(); }

    private static final Stuff STONE = new Stuff(of(Blocks.STONE_BRICKS), of(Blocks.CRACKED_STONE_BRICKS), of(Blocks.MOSSY_STONE_BRICKS), of(Blocks.POLISHED_ANDESITE),
            of(Blocks.OAK_PLANKS), of(Blocks.OAK_LOG), of(Blocks.DARK_OAK_PLANKS), of(Blocks.GRAVEL), of(Blocks.GLOWSTONE), of(Blocks.STONE_BRICK_SLAB));
    private static final Stuff SAND = new Stuff(of(Blocks.CUT_SANDSTONE), of(Blocks.SANDSTONE), of(Blocks.CHISELED_SANDSTONE), of(Blocks.SMOOTH_SANDSTONE),
            of(Blocks.ACACIA_PLANKS), of(Blocks.ACACIA_LOG), of(Blocks.TERRACOTTA), of(Blocks.SMOOTH_SANDSTONE), of(Blocks.GLOWSTONE), of(Blocks.SANDSTONE_SLAB));
    private static final Stuff COLD = new Stuff(of(Blocks.STONE_BRICKS), of(Blocks.COBBLESTONE), of(Blocks.PACKED_ICE), of(Blocks.SPRUCE_PLANKS),
            of(Blocks.SPRUCE_PLANKS), of(Blocks.SPRUCE_LOG), of(Blocks.SNOW_BLOCK), of(Blocks.PACKED_ICE), of(Blocks.SEA_LANTERN), of(Blocks.STONE_BRICK_SLAB));
    private static final Stuff NETHER = new Stuff(of(Blocks.NETHER_BRICKS), of(Blocks.CRACKED_NETHER_BRICKS), of(Blocks.RED_NETHER_BRICKS), of(Blocks.BLACKSTONE),
            of(Blocks.CRIMSON_PLANKS), of(Blocks.CRIMSON_STEM), of(Blocks.WARPED_PLANKS), of(Blocks.SOUL_SOIL), of(Blocks.SHROOMLIGHT), of(Blocks.NETHER_BRICK_SLAB));
    private static final Stuff END = new Stuff(of(Blocks.END_STONE_BRICKS), of(Blocks.PURPUR_BLOCK), of(Blocks.PURPUR_PILLAR), of(Blocks.PURPUR_BLOCK),
            of(Blocks.PURPUR_BLOCK), of(Blocks.PURPUR_PILLAR), of(Blocks.PURPUR_BLOCK), of(Blocks.END_STONE_BRICKS), of(Blocks.PEARLESCENT_FROGLIGHT), of(Blocks.PURPUR_SLAB));
    private static final Stuff DEEP = new Stuff(of(Blocks.DEEPSLATE_BRICKS), of(Blocks.CRACKED_DEEPSLATE_BRICKS), of(Blocks.DEEPSLATE_TILES), of(Blocks.POLISHED_DEEPSLATE),
            of(Blocks.DARK_OAK_PLANKS), of(Blocks.DARK_OAK_LOG), of(Blocks.DEEPSLATE_TILES), of(Blocks.POLISHED_DEEPSLATE), of(Blocks.SEA_LANTERN), of(Blocks.DEEPSLATE_BRICK_SLAB));

    private static Stuff stuff(Profile profile) {
        return switch (profile.name()) {
            case "desert", "beach", "badlands", "canyon", "red_canyon" -> SAND;
            case "tundra", "glacier" -> COLD;
            case "nether", "crimson", "warped", "souls" -> NETHER;
            case "end" -> END;
            case "deep", "sculk" -> DEEP;
            default -> STONE;
        };
    }

    /** What lies buried or stands at the heart of a wonder, to be dug out with the right pick: one small block of it. */
    private static final BlockState[] TREASURE = {of(Blocks.IRON_ORE), of(Blocks.COPPER_ORE), of(Blocks.COAL_ORE), of(Blocks.IRON_ORE), of(Blocks.GOLD_ORE),
            of(Blocks.REDSTONE_ORE), of(Blocks.LAPIS_ORE), of(Blocks.GOLD_ORE), of(Blocks.EMERALD_ORE), of(Blocks.DIAMOND_ORE)};

    private static final class Builder {
        final Built out;
        final MicroTerrain terrain;
        final Random random;
        final Stuff stuff;
        /** The height of the first small block over the levelled ground. */
        final int floor;

        Builder(Built out, MicroTerrain terrain) {
            this.out = out;
            this.terrain = terrain;
            long hash = Noise.hash(out.seed ^ WONDERS, out.bx, out.by, out.bz);
            random = new Random(hash);
            stuff = stuff(out.profile);
            floor = out.base + 1;
        }

        static boolean inside(int x, int y, int z) {
            return x >= EDGE && x <= LAST - EDGE && z >= EDGE && z <= LAST - EDGE && y >= 0 && y <= LAST;
        }

        void put(int x, int y, int z, BlockState state) {
            if (inside(x, y, z)) out.hard.put(x | z << 7 | y << 14, state);
        }

        void soft(int x, int y, int z, BlockState state) {
            if (inside(x, y, z)) out.soft.put(x | z << 7 | y << 14, state);
        }

        /** Opens a column to the sky from a height up, but for what is built in it. */
        void clear(int x, int z, int from) {
            if (!inside(x, Math.max(from, 0), z)) return;
            if (out.clear == null) out.clear = new byte[SCALE * SCALE];
            out.clear[x | z << 7] = (byte) (Math.max(from, 0) + 1);
        }

        /** Levels a column to the floor: a top block, footings under it where the ground falls away, open air over it. */
        void level(int x, int z, BlockState top) {
            put(x, floor - 1, z, top);
            for (int down = 2; down <= 9; down++) soft(x, floor - down, z, out.profile.filler());
            clear(x, z, floor);
        }

        /** How far out from levelled ground the land is eased back to its own height, in small blocks. */
        static final int SKIRT = 7;

        void disc(int cx, int cz, double radius, BlockState top) {
            int reach = (int) Math.ceil(radius) + SKIRT;
            for (int dz = -reach; dz <= reach; dz++) for (int dx = -reach; dx <= reach; dx++) {
                double far = Math.sqrt(dx * dx + dz * dz);
                if (far <= radius) {
                    level(cx + dx, cz + dz, top);
                    continue;
                }
                if (far > radius + SKIRT) continue;
                // Round the level ground the land comes up or down to meet it, a step at a time: no wall or pit at its rim.
                int x = cx + dx, z = cz + dz, own = ground(x, z);
                if (own == Integer.MIN_VALUE) continue;
                double out = (far - radius) / SKIRT;
                int high = (int) Math.round((floor - 1) * (1 - out) + own * out);
                if (high == own) continue;
                put(x, high, z, top);
                for (int down = 1; down <= 9; down++) soft(x, high - down, z, this.out.profile.filler());
                clear(x, z, high + 1);
            }
        }

        int ground(int x, int z) { return Wonders.ground(terrain, out.bx, out.by, out.bz, x, z); }

        int roll(int below) { return random.nextInt(below); }

        /** Stone of a wall as old as this: mostly sound, some of it cracked, some of it mossed over. */
        BlockState old() {
            int roll = roll(10);
            return roll < 6 ? stuff.wall : roll < 8 ? stuff.worn : stuff.mossy;
        }

        /** Mostly the common ores; the best of them seldom. */
        BlockState treasure() { return TREASURE[(int) (Math.pow(random.nextDouble(), 1.7) * TREASURE.length)]; }

        void build() {
            int roll = (int) (Noise.hash(out.seed ^ WONDERS ^ 1, out.bx, out.by, out.bz) % 100);
            // Nothing tall where the ground is so high already that there is no room over it.
            if (floor < 1 || floor > 34) return;
            // What is turned off leaves its place empty: nothing else moves for it.
            if (roll < 26) {
                if (io.github.pirut.microcosm.Extras.STANDING_STONES.on()) stones();
            } else if (roll < 42) {
                if (io.github.pirut.microcosm.Extras.RUINS.on()) ruin();
            } else if (roll < 54) {
                if (io.github.pirut.microcosm.Extras.CAMPS.on()) camp();
            } else if (roll < 70) {
                if (io.github.pirut.microcosm.Extras.VILLAGES.on()) village();
            } else if (roll < 79) {
                if (io.github.pirut.microcosm.Extras.TOWERS.on()) tower();
            } else if (roll < 87) {
                if (io.github.pirut.microcosm.Extras.PYRAMIDS.on()) pyramid();
            } else if (roll < 95) {
                if (io.github.pirut.microcosm.Extras.CASTLES.on()) castle();
            } else if (io.github.pirut.microcosm.Extras.GIANT_SWORDS.on()) sword();
        }

        /** A ring of standing stones, each on its own ground, round a low altar with something buried under it. */
        void stones() {
            out.kind = Kind.STONES;
            int count = 6 + roll(6);
            double radius = 10 + roll(8), turn = random.nextDouble() * Math.PI;
            for (int i = 0; i < count; i++) {
                // One or two of the ring have fallen or were never raised.
                if (roll(7) == 0) continue;
                double angle = turn + i * Math.PI * 2 / count;
                int x = MID + (int) Math.round(Math.cos(angle) * radius), z = MID + (int) Math.round(Math.sin(angle) * radius);
                int wide = 2 + roll(2), high = 6 + roll(8), ground = ground(x, z);
                if (ground == Integer.MIN_VALUE) continue;
                for (int dz = 0; dz < wide; dz++) for (int dx = 0; dx < wide; dx++) {
                    // A stone's top is not cut square.
                    int top = high - roll(2) - (dx == wide - 1 && dz == wide - 1 ? 1 : 0);
                    for (int y = -2; y < top; y++) put(x + dx, ground + 1 + y, z + dz, old());
                }
            }
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                put(MID + dx, floor - 1, MID + dz, stuff.floor);
                put(MID + dx, floor, MID + dz, dx == 0 && dz == 0 ? stuff.light : stuff.slab);
                clear(MID + dx, MID + dz, floor);
            }
            put(MID, floor - 2, MID, treasure());
        }

        /** What is left of a hall: a floor of tiles with the grass coming through, walls broken down to different heights, corners that still stand. */
        void ruin() {
            out.kind = Kind.RUIN;
            int halfX = 6 + roll(5), halfZ = 6 + roll(5);
            long grain = out.seed ^ WONDERS ^ 2;
            for (int dz = -halfZ; dz <= halfZ; dz++) for (int dx = -halfX; dx <= halfX; dx++) {
                int x = MID + dx, z = MID + dz;
                boolean wall = Math.abs(dx) == halfX || Math.abs(dz) == halfZ, corner = Math.abs(dx) == halfX && Math.abs(dz) == halfZ;
                level(x, z, roll(4) == 0 ? out.profile.top() : roll(5) == 0 ? stuff.mossy : stuff.floor);
                if (wall) {
                    // The doorway, in the middle of one long side.
                    if (dz == -halfZ && Math.abs(dx) <= 1) continue;
                    double stands = Noise.smooth(grain, (out.bx * SCALE + x) / 5.0, (out.bz * SCALE + z) / 5.0);
                    int high = corner ? 7 + roll(4) : (int) Math.round(stands * 9 - 1.5) + roll(2);
                    // Windows in what still stands that high.
                    boolean window = !corner && (dx + dz & 3) == 0;
                    for (int y = 0; y < high; y++) if (!(window && (y == 2 || y == 3))) put(x, floor + y, z, old());
                } else if (roll(40) == 0) {
                    // Stones that came down.
                    put(x, floor, z, stuff.worn);
                }
            }
            // A plinth in the middle, with what the hall was built to keep under it.
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) put(MID + dx, floor, MID + dz, dx == 0 && dz == 0 ? stuff.mossy : stuff.slab);
            put(MID, floor + 1, MID, stuff.light);
            put(MID, floor - 2, MID, treasure());
            if (roll(2) == 0) put(MID + 1, floor - 2, MID, treasure());
        }

        /** A camp somebody small left a moment ago: a fire still lit, logs to sit on round it, tents, a few stores. */
        void camp() {
            out.kind = Kind.CAMP;
            disc(MID, MID, 11, out.profile.top());
            put(MID, floor, MID, of(Blocks.CAMPFIRE));
            for (int[] seat : new int[][] {{3, 0}, {-3, 0}, {0, 3}, {0, -3}}) if (roll(4) != 0) put(MID + seat[0], floor, MID + seat[1], stuff.log);
            BlockState[] cloths = {of(Blocks.WHITE_WOOL), of(Blocks.RED_WOOL), of(Blocks.YELLOW_WOOL), of(Blocks.LIGHT_BLUE_WOOL), of(Blocks.LIME_WOOL)};
            int tents = 2 + roll(2), first = roll(4);
            for (int i = 0; i < tents; i++) {
                // Tents on different sides of the fire, each with its open end toward it.
                int side = first + i & 3, ax = side == 0 ? 1 : side == 2 ? -1 : 0, az = side == 1 ? 1 : side == 3 ? -1 : 0;
                BlockState cloth = cloths[roll(cloths.length)];
                for (int along = 5; along <= 10; along++) for (int across = -2; across <= 2; across++) {
                    int x = MID + ax * along + az * across, z = MID + az * along + ax * across, high = 3 - Math.abs(across);
                    put(x, floor + high - 1, z, cloth);
                    // The back of the tent is closed.
                    if (along == 10) for (int y = 0; y < high - 1; y++) put(x, floor + y, z, cloth);
                }
                // Somewhere to sleep.
                put(MID + ax * 8, floor, MID + az * 8, of(Blocks.HAY_BLOCK));
            }
            put(MID + 5, floor, MID + 5, of(Blocks.BARREL));
            put(MID + 5, floor + 1, MID + 5, of(Blocks.BARREL));
            put(MID + 6, floor, MID + 5, of(Blocks.HAY_BLOCK));
            put(MID - 5, floor, MID - 5, of(Blocks.CRAFTING_TABLE));
            put(MID - 5, floor, MID - 6, treasure());
        }

        /** A village: houses with their doors toward a well, paths between, lamps, a patch of pumpkins and melons. */
        void village() {
            out.kind = Kind.VILLAGE;
            double radius = 31;
            disc(MID, MID, radius, out.profile.top());
            int houses = 4 + roll(3);
            double turn = random.nextDouble() * Math.PI * 2;
            int[][] doors = new int[houses][];
            for (int i = 0; i < houses; i++) {
                double angle = turn + (i + (random.nextDouble() - 0.5) * 0.25) * Math.PI * 2 / houses;
                int far = 18 + roll(4), cx = MID + (int) Math.round(Math.cos(angle) * far), cz = MID + (int) Math.round(Math.sin(angle) * far);
                // A path from the well to where the house will stand, laid first so the house stands on it.
                for (int step = 3; step < far; step++) {
                    int x = MID + (int) Math.round(Math.cos(angle) * step), z = MID + (int) Math.round(Math.sin(angle) * step);
                    put(x, floor - 1, z, stuff.path);
                    put(x + 1, floor - 1, z, stuff.path);
                    put(x, floor - 1, z + 1, stuff.path);
                }
                doors[i] = new int[] {cx, cz};
            }
            for (int[] door : doors) house(door[0], door[1]);
            for (int i = 0; i < houses; i++) {
                // A lamp between each two houses.
                double angle = turn + (i + 0.5) * Math.PI * 2 / houses;
                int x = MID + (int) Math.round(Math.cos(angle) * 11), z = MID + (int) Math.round(Math.sin(angle) * 11);
                for (int y = 0; y < 3; y++) put(x, floor + y, z, of(Blocks.OAK_FENCE));
                put(x, floor + 3, z, stuff.light);
                // Things grown, further out.
                int gx = MID + (int) Math.round(Math.cos(angle) * 24), gz = MID + (int) Math.round(Math.sin(angle) * 24);
                for (int n = 0; n < 5; n++) put(gx + roll(7) - 3, floor, gz + roll(7) - 3, of(n == 0 ? Blocks.HAY_BLOCK : roll(2) == 0 ? Blocks.PUMPKIN : Blocks.MELON));
            }
            well();
        }

        void well() {
            for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) {
                boolean rim = Math.abs(dx) == 2 || Math.abs(dz) == 2, post = Math.abs(dx) == 2 && Math.abs(dz) == 2;
                int x = MID + dx, z = MID + dz;
                put(x, floor - 4, z, stuff.worn);
                for (int y = -3; y <= -1; y++) put(x, floor + y, z, rim ? stuff.worn : of(Blocks.WATER));
                if (rim) put(x, floor, z, stuff.wall);
                if (post) for (int y = 1; y <= 2; y++) put(x, floor + y, z, of(Blocks.OAK_FENCE));
                put(x, floor + 3, z, rim ? stuff.slab : stuff.roof);
            }
        }

        /** A house of seven by seven or nine by seven with its door toward the well: log corners, plank walls, windows, a stepped roof, a lamp and stores inside. */
        void house(int cx, int cz) {
            // The house lies along the side it shows the well.
            boolean alongX = Math.abs(cz - MID) > Math.abs(cx - MID);
            int halfLong = 3 + roll(2), halfShort = 3, hx = alongX ? halfLong : halfShort, hz = alongX ? halfShort : halfLong, walls = 4;
            int doorX = alongX ? 0 : cx > MID ? -hx : hx, doorZ = alongX ? cz > MID ? -hz : hz : 0;
            for (int dz = -hz; dz <= hz; dz++) for (int dx = -hx; dx <= hx; dx++) {
                int x = cx + dx, z = cz + dz;
                boolean wall = Math.abs(dx) == hx || Math.abs(dz) == hz, corner = Math.abs(dx) == hx && Math.abs(dz) == hz;
                put(x, floor - 1, z, wall ? stuff.worn : stuff.wood);
                if (!wall) continue;
                boolean door = dx == doorX && dz == doorZ;
                // A window in the middle of each wall but the door's.
                boolean window = !door && !corner && (dx == 0 || dz == 0 || Math.abs(dx) == hx && Math.abs(dz) == 2 && hz > 3 || Math.abs(dz) == hz && Math.abs(dx) == 2 && hx > 3);
                for (int y = 0; y < walls; y++) {
                    if (door && y < 2) continue;
                    put(x, floor + y, z, corner ? stuff.log : window && (y == 1 || y == 2) ? of(Blocks.GLASS) : stuff.wood);
                }
            }
            // The roof: steps in from the long sides to a ridge, with the gable ends closed under it.
            int shortHalf = alongX ? hz : hx, longHalf = alongX ? hx : hz;
            for (int up = 0; up <= shortHalf + 1; up++) {
                int row = shortHalf + 1 - up;
                for (int along = -longHalf - 1; along <= longHalf + 1; along++) for (int sign = -1; sign <= 1; sign += 2) {
                    int across = row * sign;
                    put(cx + (alongX ? along : across), floor + walls + up, cz + (alongX ? across : along), stuff.roof);
                }
                for (int across = -row + 1; across <= row - 1; across++) for (int sign = -1; sign <= 1; sign += 2) {
                    int along = longHalf * sign;
                    if (up > 0) put(cx + (alongX ? along : across), floor + walls + up - 1, cz + (alongX ? across : along), stuff.wood);
                }
            }
            // Inside: a lamp from the ridge, and stores in the corners away from the door.
            put(cx, floor + walls + shortHalf, cz, stuff.light);
            int backX = doorX == 0 ? hx - 1 : -Integer.signum(doorX) * (hx - 1), backZ = doorZ == 0 ? hz - 1 : -Integer.signum(doorZ) * (hz - 1);
            put(cx + backX, floor, cz + backZ, of(Blocks.CRAFTING_TABLE));
            put(cx + (doorX == 0 ? -backX : backX), floor, cz + (doorZ == 0 ? -backZ : backZ), of(Blocks.BARREL));
            put(cx + (doorX == 0 ? -backX : backX), floor + 1, cz + (doorZ == 0 ? -backZ : backZ), of(Blocks.BOOKSHELF));
            if (roll(3) == 0) put(cx + backX, floor + 1, cz + backZ, treasure());
        }

        /** A round tower as tall as the block space allows, a stair winding up inside it to a walk round the top, a light there to be seen from far off. */
        void tower() {
            out.kind = Kind.TOWER;
            int high = Math.min(48 + roll(36), LAST - 6 - floor);
            double outer = 6.4, inner = 5.2;
            disc(MID, MID, 9, out.profile.top());
            int steps = high * 2 + 1;
            double pace = 0.25, start = random.nextDouble() * Math.PI * 2;
            for (int dz = -8; dz <= 8; dz++) for (int dx = -8; dx <= 8; dx++) {
                double far = Math.sqrt(dx * dx + dz * dz);
                int x = MID + dx, z = MID + dz;
                if (far <= outer) put(x, floor - 1, z, stuff.floor);
                if (far > inner && far <= outer) {
                    for (int y = 0; y <= high; y++) {
                        // The door, and a slit of a window on each side every so often.
                        if (dx > 0 && dz == 0 && y < 3) continue;
                        if ((dx == 0 || dz == 0) && y % 12 >= 8 && y % 12 <= 9 && y > 4) continue;
                        // Moss low down, where it is damp.
                        put(x, floor + y, z, roll(high) > y * 3 && roll(3) == 0 ? stuff.mossy : roll(7) == 0 ? stuff.worn : stuff.wall);
                    }
                } else if (far < 1.2) {
                    // The post the stair winds round.
                    for (int y = 0; y <= high; y++) put(x, floor + y, z, stuff.wall);
                } else if (far <= inner) {
                    // The floor of the walk round the top, left open where the stair comes up.
                    double angle = Math.atan2(dz, dx), end = start + steps * pace, behind = ((end - angle) % (Math.PI * 2) + Math.PI * 2) % (Math.PI * 2);
                    if (behind > 2.2) put(x, floor + high, z, stuff.floor);
                }
            }
            for (int step = 0; step < steps; step++) {
                double angle = start + step * pace;
                BlockState tread = stuff.slab.setValue(SlabBlock.TYPE, (step & 1) == 0 ? SlabType.BOTTOM : SlabType.TOP);
                for (double far = 1.7; far <= 4.8; far += 0.5) {
                    put(MID + (int) Math.round(Math.cos(angle) * far), floor + (step >> 1), MID + (int) Math.round(Math.sin(angle) * far), tread);
                }
            }
            // The wall round the walk, with gaps to look out of, and the light on the post.
            for (int dz = -8; dz <= 8; dz++) for (int dx = -8; dx <= 8; dx++) {
                double far = Math.sqrt(dx * dx + dz * dz);
                if (far <= outer + 1 && far > outer - 0.2) {
                    put(MID + dx, floor + high, MID + dz, stuff.wall);
                    put(MID + dx, floor + high + 1, MID + dz, stuff.wall);
                    if ((int) Math.floor(Math.atan2(dz, dx) * 4.5 + 100) % 2 == 0) put(MID + dx, floor + high + 2, MID + dz, stuff.wall);
                }
            }
            put(MID, floor + high + 1, MID, treasure());
            put(MID, floor + high + 2, MID, stuff.light);
            put(MID, floor + high + 3, MID, stuff.light);
        }

        /** A stepped pyramid, hollow, with a way in on one side, lamps in its corners and what it was raised over under a plinth; its top stone shines. */
        void pyramid() {
            out.kind = Kind.PYRAMID;
            int half = 18 + roll(5), high = half - 1;
            disc(MID, MID, half * 1.45 + 2, stuff.path);
            for (int y = 0; y <= high; y++) {
                int reach = half - y;
                for (int dz = -reach; dz <= reach; dz++) for (int dx = -reach; dx <= reach; dx++) {
                    int ring = Math.max(Math.abs(dx), Math.abs(dz));
                    // A shell two thick: each step stands on the one under it.
                    if (ring < reach - 1) continue;
                    // The way in: a passage through the steps of one side.
                    if (dz < 0 && Math.abs(dx) <= 1 && y <= 3) continue;
                    put(MID + dx, floor + y, MID + dz, y == high ? stuff.light : ring == reach && (dx + dz + y & 7) == 0 ? stuff.mossy : old());
                }
            }
            // The sides of the passage, so that it is a passage and not a gap.
            for (int dz = -half; dz <= -half + 5; dz++) for (int y = 0; y <= 4; y++) for (int dx = -2; dx <= 2; dx++) {
                if (Math.abs(dx) == 2 || y == 4) put(MID + dx, floor + y, MID + dz, stuff.wall);
            }
            for (int dz = -half + 2; dz <= half - 2; dz++) for (int dx = -half + 2; dx <= half - 2; dx++) put(MID + dx, floor - 1, MID + dz, stuff.floor);
            for (int sz = -1; sz <= 1; sz += 2) for (int sx = -1; sx <= 1; sx += 2) {
                int x = MID + sx * (half - 5), z = MID + sz * (half - 5);
                put(x, floor, z, stuff.wall);
                put(x, floor + 1, z, stuff.light);
            }
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) put(MID + dx, floor, MID + dz, dx == 0 && dz == 0 ? stuff.wall : stuff.slab);
            put(MID, floor + 1, MID, stuff.light);
            put(MID, floor - 2, MID, treasure());
            put(MID, floor - 3, MID, treasure());
        }

        /** A castle: a curtain wall with a walk along it and a tower at each corner, a gate, and a keep in the yard with lit windows. */
        void castle() {
            out.kind = Kind.CASTLE;
            int half = 22 + roll(5), wall = 7, towers = 12, keep = 6 + roll(2), storeys = 15 + roll(4);
            disc(MID, MID, half * 1.42 + 5, out.profile.top());
            for (int dz = -half; dz <= half; dz++) for (int dx = -half; dx <= half; dx++) {
                int ring = Math.max(Math.abs(dx), Math.abs(dz));
                if (ring < half - 2) {
                    // The yard: a path from the gate to the keep.
                    if (Math.abs(dx) <= 1 && dz < 0) put(MID + dx, floor - 1, MID + dz, stuff.path);
                    continue;
                }
                boolean gate = dz < 0 && Math.abs(dx) <= 2;
                for (int y = 0; y < wall; y++) {
                    if (gate && y < 5 && !(y == 4 && Math.abs(dx) == 2)) continue;
                    // The wall is two thick and has a walk on top of it, with a third course under the walk.
                    if (ring == half - 2 && y < wall - 1) continue;
                    put(MID + dx, floor + y, MID + dz, ring == half - 2 ? stuff.slab : old());
                }
                // Merlons along the outer edge.
                if (ring == half) {
                    put(MID + dx, floor + wall, MID + dz, old());
                    if ((dx + dz & 1) == 0) put(MID + dx, floor + wall + 1, MID + dz, stuff.wall);
                }
                if (ring == half - 1 && (dx + dz) % 9 == 0 && !gate) put(MID + dx, floor + wall, MID + dz, stuff.light);
            }
            for (int sz = -1; sz <= 1; sz += 2) for (int sx = -1; sx <= 1; sx += 2) {
                int cx = MID + sx * half, cz = MID + sz * half;
                for (int dz = -4; dz <= 4; dz++) for (int dx = -4; dx <= 4; dx++) {
                    double far = Math.sqrt(dx * dx + dz * dz);
                    if (far > 4.5) continue;
                    boolean rim = far > 3.4;
                    for (int y = -1; y < towers; y++) if (rim || y == -1 || y == towers - 1) put(cx + dx, floor + y, cz + dz, y == towers - 1 && !rim ? stuff.wood : old());
                    if (rim && (dx + dz & 1) == 0) put(cx + dx, floor + towers, cz + dz, stuff.wall);
                    // Arrow slits.
                    if (rim && (dx == 0 || dz == 0)) for (int y = 5; y <= 6; y++) put(cx + dx, floor + y, cz + dz, AIR);
                }
                put(cx, floor + towers, cz, stuff.light);
            }
            // The keep.
            for (int dz = -keep; dz <= keep; dz++) for (int dx = -keep; dx <= keep; dx++) {
                int x = MID + dx, z = MID + dz + 4, ring = Math.max(Math.abs(dx), Math.abs(dz));
                boolean side = ring == keep, corner = Math.abs(dx) == keep && Math.abs(dz) == keep;
                put(x, floor - 1, z, stuff.floor);
                for (int y = 0; y < storeys; y++) {
                    if (!side) {
                        if (y % 5 == 4 && !(dx > keep - 4 && dz > keep - 4)) put(x, floor + y, z, stuff.wood);
                        continue;
                    }
                    boolean door = dz == -keep && dx == 0 && y < 3;
                    boolean window = !corner && y % 5 == 2 && (dx == 0 || dz == 0 || Math.abs(dx) == keep / 2 && Math.abs(dz) == keep || Math.abs(dz) == keep / 2 && Math.abs(dx) == keep);
                    if (door) continue;
                    put(x, floor + y, z, window ? stuff.light : corner ? stuff.wall : old());
                }
                if (side && ((dx + dz & 1) == 0 || corner)) put(x, floor + storeys, z, stuff.wall);
                if (!side) put(x, floor + storeys - 1, z, stuff.floor);
            }
            // A roof of the land's own kind over the middle of the keep, and what the keep keeps under its floor.
            for (int y = 0; y < keep - 1; y++) for (int dz = -keep + 2 + y; dz <= keep - 2 - y; dz++) for (int dx = -keep + 2 + y; dx <= keep - 2 - y; dx++) {
                put(MID + dx, floor + storeys + y, MID + dz + 4, stuff.roof);
            }
            put(MID, floor - 2, MID + 4, treasure());
            put(MID + 1, floor - 2, MID + 4, treasure());
        }

        /** The sword of somebody who is not small, lost long ago: point down in the ground and leaning, its hilt far overhead. */
        void sword() {
            out.kind = Kind.SWORD;
            boolean alongX = roll(2) == 0;
            double lean = (random.nextDouble() - 0.5) * 0.36;
            BlockState steel = of(Blocks.LIGHT_GRAY_CONCRETE), edge = of(Blocks.WHITE_CONCRETE), groove = of(Blocks.GRAY_CONCRETE), gold = of(Blocks.YELLOW_CONCRETE),
                    grip = of(Blocks.BROWN_TERRACOTTA);
            int blade = Math.min(44 + roll(10), LAST - 26 - floor), guard = 4, hilt = 12;
            for (int y = -6; y < blade + guard + hilt + 5; y++) {
                int shift = (int) Math.round(y * lean), half;
                BlockState middle, sides;
                if (y < blade) {
                    half = 3;
                    middle = groove;
                    sides = steel;
                } else if (y < blade + guard) {
                    half = 10 - (y - blade == guard - 1 ? 1 : 0);
                    middle = sides = gold;
                } else if (y < blade + guard + hilt) {
                    half = 1;
                    middle = sides = (y & 3) == 0 ? gold : grip;
                } else {
                    int into = y - blade - guard - hilt;
                    half = into == 0 || into == 4 ? 2 : 3;
                    middle = into == 2 ? treasure() : gold;
                    sides = gold;
                }
                for (int across = -half; across <= half; across++) for (int thick = 0; thick < 2; thick++) {
                    BlockState state = across == 0 ? middle : y < blade && Math.abs(across) == half ? edge : sides;
                    // Rust and dirt on the blade near the ground.
                    if (y < blade && y < 6 && roll(3) == 0) state = of(Blocks.COARSE_DIRT);
                    int along = across + shift;
                    put(MID + (alongX ? along : thick), floor + y, MID + (alongX ? thick : along), state);
                }
            }
            // The ground it went into, thrown up round it.
            for (int n = 0; n < 24; n++) {
                int x = MID + roll(13) - 6, z = MID + roll(13) - 6, ground = ground(x, z);
                if (ground != Integer.MIN_VALUE) put(x, ground + 1, z, of(Blocks.COARSE_DIRT));
            }
        }
    }
}
