package io.github.pirut.clamorworks.core.swarm;

/** Land with a roof over it, floors above floors and rock in between: what a {@link CaveField} and a {@link Burrow} know about each block. */
public interface Cave {
    /**
     * Nothing in the way; something flat underfoot, like a belt; water or lava, in which they wade at the surface; something solid; land that
     * isn't loaded.
     */
    int OPEN = 0, LOW = 1, LIQUID = 2, ROCK = 3, NONE = 4;

    int at(int x, int y, int z);

    /** What breaking a {@link #ROCK} is worth in blocks of walking; infinite: it can't be broken. */
    float breaking(int x, int y, int z);

    /** Whether a {@link #ROCK} is as the world made it. On that they climb; what somebody has built they can't get a hold on. */
    boolean grown(int x, int y, int z);

    /** The lowest block there is, and the first above the highest. */
    int lowest();

    int highest();
}
