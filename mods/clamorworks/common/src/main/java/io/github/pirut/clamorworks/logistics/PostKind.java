package io.github.pirut.clamorworks.logistics;

/** The two power poles. The model and where its wires hang are in tools/gen/belts.py. */
public enum PostKind {
    LINE("line_post", 8, 3, 3, 5, new float[][] {{5.5f, 44}}),
    PYLON("pylon", 20, 5, 4, 1.5, new float[][] {{10.5f, 40.6f}, {7.5f, 52.6f}});

    public final String id;
    /** Longest wire, in blocks. Between two kinds the shorter one counts. */
    public final int reach;
    /** Blocks around it that get power. */
    public final int supply;
    /** Blocks. */
    public final int height;
    /** Pixels from the block's edge to the foot. */
    final double inset;
    /** Pairs of insulators, lowest first: {pixels to either side of the middle, height}. */
    public final float[][] insulators;

    PostKind(String id, int reach, int supply, int height, double inset, float[][] insulators) {
        this.id = id;
        this.reach = reach;
        this.supply = supply;
        this.height = height;
        this.inset = inset;
        this.insulators = insulators;
    }
}
