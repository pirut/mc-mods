package io.github.pirut.clamorworks.world;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

/**
 * Heights, and which land of a level something lies in. Ask here instead of {@code getMinBuildHeight}, {@code getMaxBuildHeight} and
 * {@code getHeight}: in most worlds the answer is the game's own, but there are others.
 *
 * <ul>
 * <li>Worlds on Chunks3 and Earth Platform reach from -16384 to 16383, and say of themselves that they are 16 blocks high: {@link #bottom},
 *     {@link #top}, {@link #outside}.
 * <li>In Axis Mundi the Nether, the open land and the End lie over one another in one level: {@link #OPEN}, {@link #BELOW} and {@link #ABOVE}.
 *     What is kept for whole chunks, like noise, is kept for each land by itself: {@link #chunkX}.
 * <li>Under a roof, in the Nether, the highest block is not the ground: {@link #surface} takes the height one comes from.
 * </ul>
 */
public final class Lands {
    /** Under the open sky; the only one in an ordinary level, the Nether and the End included. */
    public static final int OPEN = 0;
    /** With and without a roof, deep under and high above the open land of the same level. */
    public static final int BELOW = 1, ABOVE = 2;

    private static final CubeLand[] ENGINES = CubeEngine.find();

    /** How a level with several lands is made up. {@code from} and {@code to}: the heights that are open land, and those at which its ground lies. */
    private record Shape(int from, int to, int groundFrom, int groundTo, int[] bands) {}

    private static final Shape PLAIN = new Shape(CubeLand.LOWEST, CubeLand.HIGHEST, CubeLand.LOWEST, CubeLand.HIGHEST, new int[0]);
    private static final Map<ResourceKey<Level>, Shape> SHAPES = new ConcurrentHashMap<>();

    /** What keeps a level's land, if that isn't the game itself. */
    @Nullable
    static CubeLand engine(Level level) {
        for (CubeLand e : ENGINES) if (e.holds(level)) return e;
        return null;
    }

    /**
     * Whether a level's land is kept in cubes: then its chunks are empty stand-ins, {@code getChunk(..).getBlockState} and the like tell nothing,
     * and a place can be loaded while the one above it isn't. Any thread; costs nothing where no such mod is installed.
     */
    public static boolean cubic(Level level) {
        return ENGINES.length > 0 && engine(level) != null;
    }

    private static Shape shape(CubeLand e, Level level) {
        return SHAPES.computeIfAbsent(level.dimension(), k -> {
            int[] sky = e.sky(level), bands = e.bands(level);
            if (sky == null) return PLAIN;
            int from = sky[0], to = sky[1];
            // Of the parts under the open sky the one at the height of the sea is the land itself; what lies round it are the ways to the others
            if (bands != null) for (int i = 0; i + 1 < bands.length; i++) if (bands[i] <= SEA && bands[i + 1] > SEA) return new Shape(sky[0], sky[1], bands[i], bands[i + 1] - 1, bands);
            return new Shape(from, to, from, to, bands == null ? new int[0] : bands);
        });
    }

    /** About where the ground lies in every open land. */
    private static final int SEA = 63;

    // ------------------------------------------------------------------ which land

    /** Which land of its level a height belongs to. */
    public static int at(Level level, double y) {
        CubeLand e = ENGINES.length == 0 ? null : engine(level);
        if (e == null) return OPEN;
        Shape s = shape(e, level);
        return y < s.from ? BELOW : y >= s.to + 1 ? ABOVE : OPEN;
    }

    public static int at(Level level, BlockPos pos) {
        return at(level, pos.getY());
    }

    /** Whether a level has more than one land, and so a Nether under its Overworld. */
    public static boolean stacked(Level level) {
        CubeLand e = ENGINES.length == 0 ? null : engine(level);
        return e != null && shape(e, level) != PLAIN;
    }

    /** Whether two places are in the same land. */
    public static boolean same(Level level, BlockPos a, BlockPos b) {
        return at(level, a) == at(level, b);
    }

    /** How far the lands of a level are from one another in {@link #chunkX}: wider than any world. */
    private static final int ASIDE = 4_000_000;

    /** A chunk's x for what is kept by chunk: in the land below and above it counts as far aside, so that they have nothing to do with each other. */
    public static int chunkX(int cx, int land) {
        return cx + land * ASIDE;
    }

    /** What {@link #chunkX} was made from. */
    public static int realX(int chunkX) {
        return chunkX - landOf(chunkX) * ASIDE;
    }

    public static int landOf(int chunkX) {
        return Math.floorDiv(chunkX + ASIDE / 2, ASIDE);
    }

    /** A height that lies in a land, near its ground: for asking {@link #surface} about it. */
    public static int height(Level level, int land) {
        CubeLand e = ENGINES.length == 0 ? null : engine(level);
        if (e == null || land == OPEN) return SEA;
        int[] b = shape(e, level).bands;
        if (b.length < 2) return SEA;
        // A third of the way up: in the Nether just over its lava, in the End about where the islands are
        return land == BELOW ? b[0] + (b[1] - b[0]) / 3 : b[b.length - 2] + (b[b.length - 1] - b[b.length - 2]) / 4;
    }

    // ------------------------------------------------------------------ how high

    /** The lowest block of a land of a level. */
    public static int lowest(Level level, int land) {
        CubeLand e = ENGINES.length == 0 ? null : engine(level);
        if (e == null) return level.getMinBuildHeight();
        Shape s = shape(e, level);
        if (land == OPEN) return s.groundFrom;
        return land == BELOW ? s.bands.length < 2 ? CubeLand.LOWEST : s.bands[0] : s.bands.length < 2 ? s.to + 1 : s.bands[s.bands.length - 2];
    }

    /** The lowest block of a level: in place of {@code getMinBuildHeight}. */
    public static int bottom(Level level) {
        return cubic(level) ? CubeLand.LOWEST : level.getMinBuildHeight();
    }

    /** The first height with no blocks any more: in place of {@code getMaxBuildHeight}. */
    public static int top(Level level) {
        return cubic(level) ? CubeLand.HIGHEST + 1 : level.getMaxBuildHeight();
    }

    /** In place of {@code isOutsideBuildHeight}. */
    public static boolean outside(Level level, BlockPos pos) {
        return pos.getY() < bottom(level) || pos.getY() >= top(level);
    }

    /** Whether the land at a height has a roof, so that the highest block of a column isn't its ground: the Nether, wherever it lies. */
    public static boolean roofed(Level level, double y) {
        if (cubic(level)) return at(level, y) == BELOW;
        return level.dimensionType().hasCeiling() && y < level.getMinBuildHeight() + level.dimensionType().logicalHeight();
    }

    /**
     * The first free height over the ground of a column, as {@code Level.getHeight} says it, in the land that {@code near} lies in. Under a roof:
     * over the floor that somebody at the height {@code near} would come down on.
     */
    public static int surface(Level level, Heightmap.Types type, int x, int z, double near) {
        CubeLand e = ENGINES.length == 0 ? null : engine(level);
        int y = (int) Math.floor(near);
        if (e == null) {
            int low = level.getMinBuildHeight();
            return roofed(level, near) ? floor(level, type, x, z, y, low, low + level.dimensionType().logicalHeight() - 1) : level.getHeight(type, x, z);
        }
        Shape s = shape(e, level);
        if (s == PLAIN) {
            if (e.measured(level, x, z)) return level.getHeight(type, x, z);
            // Not loaded. What the world will make there may be known all the same; but never wait for it
            int ground = level instanceof ServerLevel server ? e.ground(server, x, z, false) : NONE;
            if (ground == NONE) return CubeLand.LOWEST;
            return (type == Heightmap.Types.OCEAN_FLOOR || type == Heightmap.Types.OCEAN_FLOOR_WG ? ground : Math.max(ground, e.water((ServerLevel) level, x, z))) + 1;
        }
        int land = at(level, near);
        if (land == BELOW) return floor(level, type, x, z, y, s.bands.length < 2 ? CubeLand.LOWEST : s.bands[0], s.bands.length < 2 ? s.from - 1 : s.bands[1] - 1);
        if (land == ABOVE) return e.top(level, type, x, z, s.to + 1, s.bands.length == 0 ? CubeLand.HIGHEST : s.bands[s.bands.length - 1] - 1) + 1;
        // Somebody up on what hangs in the sky between the lands stays up there
        if (near > s.groundTo + 1) {
            int up = e.top(level, type, x, z, s.groundTo + 1, s.to);
            if (up > s.groundTo) return up + 1;
        }
        return e.top(level, type, x, z, s.groundFrom, s.groundTo) + 1;
    }

    /** How much higher than oneself one looks for the floor, under a roof. */
    private static final int OVERHEAD = 10;

    private static int floor(Level level, Heightmap.Types type, int x, int z, int near, int low, int high) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int from = Math.max(low + 1, Math.min(high, near + OVERHEAD)), y = from;
        // Out of the rock, then down through the cave
        while (y > low && type.isOpaque().test(level.getBlockState(p.set(x, y, z)))) y--;
        if (y == low) {
            // Nothing open below: then the next cave above, or none at all
            for (y = from; y < high && type.isOpaque().test(level.getBlockState(p.set(x, y, z))); ) y++;
            if (y == high) return near;
        }
        while (y > low && !type.isOpaque().test(level.getBlockState(p.set(x, y, z)))) y--;
        return y + 1;
    }

    // ------------------------------------------------------------------ land as the world made it

    /** For {@link #ground} and {@link #water}. */
    public static final int NONE = CubeLand.NONE;

    /**
     * Only for levels that are {@link #cubic}: the topmost ground block of a column as the world made it, whether loaded or not.
     *
     * @param wait false: {@link #NONE} if it isn't known yet. true: works it out, which may take long or throw while map data is on its way; never
     *             on the server's own thread
     */
    public static int ground(ServerLevel level, int x, int z, boolean wait) {
        CubeLand e = engine(level);
        return e == null ? NONE : e.ground(level, x, z, wait);
    }

    /** The same for the topmost water block over that ground; {@link #NONE} if it is dry. */
    public static int water(ServerLevel level, int x, int z) {
        CubeLand e = engine(level);
        return e == null ? NONE : e.water(level, x, z);
    }

    /**
     * About where the ground is, {@link #surface}'s way, also where the land isn't loaded: for sending something there. {@code otherwise} if nobody
     * can say, which is always so in ordinary levels.
     */
    public static int expected(ServerLevel level, int x, int z, double near, int otherwise) {
        if (!cubic(level)) return otherwise;
        int y = surface(level, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z, near);
        if (level.isLoaded(new BlockPos(x, y - 1, z))) return y;
        if (at(level, near) != OPEN) return (int) Math.floor(near);
        int ground = ground(level, x, z, false);
        return ground == NONE ? otherwise : Math.max(ground, water(level, x, z)) + 1;
    }

    /**
     * Only for levels that are {@link #cubic}, where the game's own notes of nether portals don't work: a block of the one that somebody comes out of who
     * walks into the portal with this lowest corner, if both are in this level. Null until somebody has gone through it.
     */
    @Nullable
    public static BlockPos linked(ServerLevel level, BlockPos corner) {
        CubeLand e = engine(level);
        return e == null ? null : e.linked(level, corner);
    }

    /** Likewise: a block of the nether portal nearest to a column, at most {@code reach} blocks away. */
    @Nullable
    public static BlockPos portal(ServerLevel level, BlockPos near, int reach) {
        CubeLand e = engine(level);
        return e == null ? null : e.portal(level, near, reach);
    }

    /** For people who look into a problem: what keeps a level's land, and which lands it has. */
    public static String describe(Level level) {
        CubeLand e = ENGINES.length == 0 ? null : engine(level);
        if (e == null) return "land=chunks heights=" + level.getMinBuildHeight() + ".." + (level.getMaxBuildHeight() - 1);
        Shape s = shape(e, level);
        return "land=cubes engine=" + e.name().replace(' ', '_') + " heights=" + CubeLand.LOWEST + ".." + CubeLand.HIGHEST
                + (s == PLAIN ? " lands=1" : " lands=3 open=" + s.from + ".." + s.to + " ground=" + s.groundFrom + ".." + s.groundTo + " parts=" + Arrays.toString(s.bands).replace(" ", ""));
    }

    private Lands() {}
}
