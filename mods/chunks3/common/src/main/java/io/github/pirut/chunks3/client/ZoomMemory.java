package io.github.pirut.chunks3.client;

/**
 * The zoom patch's memory budget: what its tiles' meshes hold ({@link #used}) and what tiles being made have set aside
 * for their decoded cubes, compile inputs and meshes to come ({@link #reserved}). A tile reserves before it is asked
 * for, so the budget holds whatever comes; once its meshes are in, its reservation turns into what they hold. A tile
 * still drawn keeps its meshes while the one replacing it is made, so a handoff never needs room the budget lacks.
 */
final class ZoomMemory {
    private final long budget;
    private long used, reserved;

    ZoomMemory(long budget) { this.budget = budget; }

    long budget() { return budget; }

    long used() { return used; }

    long reserved() { return reserved; }

    /** Whether {@code bytes} more fit in the budget now. */
    boolean fits(long bytes) { return used + reserved + bytes <= budget; }

    /** Sets {@code bytes} aside if they fit; false leaves everything as it was. */
    boolean reserve(long bytes) {
        if (!fits(bytes)) return false;
        reserved += bytes;
        return true;
    }

    /** Gives back a reservation made earlier, whether or not it was used. */
    void release(long bytes) { reserved = Math.max(0, reserved - bytes); }

    /** Counts meshes now held: they may pass the budget only by what the reservation they came from already counted. */
    void hold(long bytes) { used += bytes; }

    /** Meshes let go. */
    void free(long bytes) { used = Math.max(0, used - bytes); }
}
