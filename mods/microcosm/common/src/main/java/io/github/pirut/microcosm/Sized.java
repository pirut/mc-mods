package io.github.pirut.microcosm;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * A thing that is not alive and so has no size of its own in the game, but came from a small hand: an item a small
 * player threw down, a snowball they threw, an arrow they shot. It is as small as they were, falls and flies as a thing
 * that size does, and lands on the small ground.
 */
public interface Sized {
    /** One for a thing of the usual size. */
    float microcosm$size();

    void microcosm$size(float size);

    /** How big anything is beside its usual size: a living thing's own scale, a thing from a small hand's size. */
    static float of(Entity entity) {
        if (entity instanceof LivingEntity living) return living.getScale();
        if (entity instanceof Sized sized) return sized.microcosm$size();
        return 1.0F;
    }
}
