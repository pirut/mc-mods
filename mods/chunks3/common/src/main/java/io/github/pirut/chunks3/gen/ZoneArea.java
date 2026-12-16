package io.github.pirut.chunks3.gen;

/**
 * The part of a world its generator leaves free for a {@linkplain ZonedGenerator zone} of another generator's terrain:
 * two bands, one north and one south, of every column whose block Z is {@link #minAbsZ} or more from Z 0 (so Z
 * {@code minAbsZ} and beyond, and Z below {@code -minAbsZ}), at every X. The world's own terrain is everything between
 * them. A generator says where its bands start with {@link CubeGenerator#zoneArea}: a world that reaches further from
 * Z 0 than the default (a Web Mercator Earth reaches about 20,037,508 blocks at the scale of one metre a block at the
 * equator) declares bands that start past its own edge.
 *
 * <p>{@code minAbsZ} must be a multiple of {@link #GRID} blocks, so no far column of any level straddles the edge.
 * Plain arithmetic, no Minecraft classes.
 */
public record ZoneArea(int minAbsZ) {
    /** The edge's grid: the width of the coarsest far column. */
    public static final int GRID = 16 << io.github.pirut.chunks3.far.Far.MAX_LEVEL;
    /** The last block a world has each way: vanilla's world border. */
    public static final int WORLD_EDGE = 29_999_984;
    /** The bands of a world that says nothing else: from Z 16,777,216 out, each way. */
    public static final ZoneArea DEFAULT = new ZoneArea(1 << 24);

    public ZoneArea {
        if (minAbsZ <= 0 || Math.floorMod(minAbsZ, GRID) != 0) throw new IllegalArgumentException("A zone must start on a multiple of " + GRID + " blocks from Z 0, not " + minAbsZ);
        if (minAbsZ >= WORLD_EDGE) throw new IllegalArgumentException("A zone must start inside the world, not at " + minAbsZ);
    }

    /** The bands that start {@code minAbsZ} blocks north and south of Z 0. */
    public static ZoneArea bands(int minAbsZ) { return new ZoneArea(minAbsZ); }

    /**
     * The nearest bands that leave a world's own terrain alone: they start on the first {@link #GRID} line at or past
     * {@code reach}, the furthest block from Z 0 (either way) the world's own terrain comes to.
     */
    public static ZoneArea beyond(int reach) {
        if (reach < 0) throw new IllegalArgumentException("A world's reach is not negative: " + reach);
        return new ZoneArea(Math.max(GRID, Math.toIntExact(((long) reach + GRID - 1) / GRID * GRID)));
    }

    /** Whether a block column lies in the bands. */
    public boolean contains(int x, int z) { return z >= minAbsZ || z < -minAbsZ; }
    public boolean contains(double x, double z) { return z >= minAbsZ || z < -minAbsZ; }
    /** Whether a cube column (or chunk) lies in the bands. */
    public boolean containsCube(int cubeX, int cubeZ) { return contains(cubeX << 4, cubeZ << 4); }
    /** Whether a far column of a level lies in the bands: wholly or not at all, as the edge is on the grid. */
    public boolean containsFar(int level, int columnX, int columnZ) {
        long z = (long) columnZ << (level + 4);
        return z >= minAbsZ || z < -minAbsZ;
    }
}
