package io.github.pirut.clamorworks.core.swarm;

/** What a {@link FlowField} knows about the land: one column at a time. It is asked once per column, and again after {@link FlowField#changed}. */
public interface Ground {
    /** Height where nothing can stand (no ground, not loaded). */
    int NONE = Integer.MIN_VALUE;

    /** The y a walker stands at in this column. For a wall that has to be broken: the floor the wall stands on. */
    int height(int x, int z);

    /**
     * What it costs to cross the column, in blocks of open ground: 1 is plain, 3 is like three blocks of walking. For something breakable
     * add the walking worth the time it takes to break. 0 or less, or infinite: never. Kept between 1 and {@link FlowField#MAX_COST}.
     */
    float cost(int x, int z);
}
