package io.github.pirut.microcosm;

/**
 * Where the micro-world lies and how places in it map to the normal world. The micro-world is the normal world
 * scaled up {@link #SCALE} times, kept in a far zone of the same cubic world: one normal block is a region of
 * {@code SCALE} blocks each way. Plain arithmetic, no Minecraft classes.
 *
 * <p>The zone is where the world's own generator leaves room for it (Chunks3's {@code CubeGenerator.zoneArea}): bands
 * north and south of the world's own ground, see {@link Slots#layout}. The coordinates below are the terrain's own
 * numbering of small blocks (the same for a small block wherever it is kept), not places in the zone.
 *
 * <p>Normal block X maps to micro X {@code ORIGIN_X + x * SCALE}, Z to {@code z * SCALE}, and Y to
 * {@code (y - 64) * SCALE}, so the 256 normal heights from {@link #NORMAL_MIN_Y} to {@link #NORMAL_MAX_Y} fill a cubic
 * world's 32,768 blocks of height exactly.
 */
public final class MicroSpace {
    /** Micro blocks to one normal block, and its power of two. */
    public static final int SCALE = 128, SHIFT = 7;
    /** Micro X of normal X 0: a power of two, so far terrain columns of every level line up in both worlds. */
    public static final int ORIGIN_X = 1 << 24;
    /**
     * Normal blocks from X 0 and Z 0, each way, that have a micro-world: the whole of a world, out to where the game
     * itself ends (and Z only up to the zone). Small-block numbers are ints and wrap round every 2^25 normal blocks,
     * so past 2^24 a small block's number alone no longer says which normal block it lies in: {@link #near} does,
     * given any normal block within 2^24 of the right one.
     */
    public static final int REACH = 30_000_000;
    /** The normal heights that have a micro-world. */
    public static final int NORMAL_MIN_Y = -64, NORMAL_MAX_Y = 191;
    /** The normal height whose block starts at micro Y 0. */
    private static final int Y_ZERO = 64;

    private MicroSpace() {}

    /** Whether a block column lies in the micro-world's zone: the bands the world keeps free, north and south. */
    public static boolean inZone(double x, double z) { return Slots.inZone(z); }

    /** Whether a normal column has a micro-world. */
    public static boolean covers(int normalX, int normalZ) {
        return normalX >= -REACH && normalX < REACH && normalZ >= -REACH && normalZ < REACH && !Slots.inZone(normalZ);
    }

    /**
     * The heights that have a small world where they are: every height a block space can be filed under
     * ({@code BlockPos.asLong} keeps twelve bits of Y), so deep caves and high peaks of a Cubic world have theirs too.
     */
    public static final int PLACE_MIN_Y = -2048, PLACE_MAX_Y = 2047;

    /** Whether a normal block has a small world on and in it. */
    public static boolean covers(int normalX, int normalY, int normalZ) {
        return covers(normalX, normalZ) && normalY >= PLACE_MIN_Y && normalY <= PLACE_MAX_Y;
    }

    /** The normal block a micro block lies in. */
    public static int normalX(int microX) { return (microX - ORIGIN_X) >> SHIFT; }
    public static int normalY(int microY) { return (microY >> SHIFT) + Y_ZERO; }
    public static int normalZ(int microZ) { return microZ >> SHIFT; }

    /**
     * The normal coordinate a wrapped one stands for: {@code wrapped} is right only in its low 25 bits (it was worked
     * out from a small-block int, which wraps every 2^32 small blocks), {@code near} is any normal coordinate less
     * than 2^24 from the true one.
     */
    public static int near(int wrapped, int near) { return near + (wrapped - near << SHIFT >> SHIFT); }

    /** The small-block number of a point of the normal world along one axis, as an int: it wraps, and does not stick at the largest int. */
    public static int small(double normal) { return wrap(normal * SCALE); }

    /** The small block a point measured in small blocks lies in, as an int that wraps. */
    public static int wrap(double small) { return (int) (long) Math.floor(small); }

    /** The lowest micro coordinate of a normal block's region. */
    public static int microX(int normalX) { return ORIGIN_X + (normalX << SHIFT); }
    public static int microY(int normalY) { return (normalY - Y_ZERO) << SHIFT; }
    public static int microZ(int normalZ) { return normalZ << SHIFT; }

    /** A micro block's place inside its normal block's region, 0 to {@code SCALE - 1}. */
    public static int local(int micro) { return micro & (SCALE - 1); }

    /** An exact point of the normal world as a point of the micro-world. */
    public static double toMicroX(double normalX) { return ORIGIN_X + normalX * SCALE; }
    public static double toMicroY(double normalY) { return (normalY - Y_ZERO) * SCALE; }
    public static double toMicroZ(double normalZ) { return normalZ * SCALE; }

    /** An exact point of the micro-world as a point of the normal world. */
    public static double toNormalX(double microX) { return (microX - ORIGIN_X) / SCALE; }
    public static double toNormalY(double microY) { return microY / SCALE + Y_ZERO; }
    public static double toNormalZ(double microZ) { return microZ / SCALE; }
}
