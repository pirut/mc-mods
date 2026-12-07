package io.github.pirut.chunks3;

/**
 * Where a cubic dimension has skylight, set with {@link CubicDimension#skylight(SkylightPolicy)}. Skylight exists only
 * from {@code skyMinY} to {@code skyMaxY}: it is seeded above each column's sky top inside that band and spreads only
 * inside it, so it never leaks past either end, even down an open shaft. Blocks above {@code skyTopMaxY} never count
 * as a column's sky top, so terrain stacked above the band (another world's floor, say) doesn't shade the band.
 * Block light is not affected anywhere.
 *
 * <p>With a ceiling, the generator's {@code skyTopY} must answer the highest sky-blocking block at or below
 * {@code skyTopMaxY} (or below the band when there is none): a top above it counts as no top in the band.
 *
 * <p>{@link #DEFAULT} is unbounded: the engine's behavior before policies existed.
 */
public record SkylightPolicy(int skyMinY, int skyMaxY, int skyTopMaxY) {
    /** Skylight at every height, and every block counts for sky tops. */
    public static final SkylightPolicy DEFAULT = new SkylightPolicy(Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);

    public SkylightPolicy {
        if (skyMinY > skyMaxY) throw new IllegalArgumentException("skyMinY " + skyMinY + " is above skyMaxY " + skyMaxY);
    }

    /** Whether skylight can exist at this height. */
    public boolean hasSkylight(int y) { return y >= skyMinY && y <= skyMaxY; }

    /** Whether a block at this height can be a column's sky top. */
    public boolean countsForTops(int y) { return y <= skyTopMaxY; }

    public boolean isDefault() { return skyMinY == Integer.MIN_VALUE && skyMaxY == Integer.MAX_VALUE && skyTopMaxY == Integer.MAX_VALUE; }
}
