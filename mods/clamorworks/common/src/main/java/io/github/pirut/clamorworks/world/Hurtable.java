package io.github.pirut.clamorworks.world;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * An entity that is no creature and can be wrecked all the same: a car of a train. The Skarn go for it as they go for a machine: those close
 * by bite and ram it, lobbers throw at it from afar. Implemented by the entity itself. Server thread only.
 */
public interface Hurtable {
    /** Slower than this, in blocks a tick, it can be caught: the swarm goes for it. What is faster runs over the small ones. */
    double CATCHABLE = 0.25;

    /**
     * A blow. What breaking means (the cargo, what hangs behind it, the alert) is up to the one who is hit.
     *
     * @param damage as for a creature: a chipper bites with 1.4 to 4, a ram hits with 6 to 18, a monolith with 14 to 42
     * @return whether that broke it
     */
    boolean wreck(ServerLevel level, float damage, @Nullable Entity by);

    /** Whether there is still something to hit: neither broken nor on its way out of this level. */
    boolean intact();

    /** Blocks it moves in a tick just now, whichever way. */
    double pace();

    /** The same number for all that hang together: a train's own. */
    int crew();
}
