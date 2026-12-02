package io.github.pirut.axismundi.portal;

import io.github.pirut.axismundi.AxisMundi;
import io.github.pirut.axismundi.AxisWorlds;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;

/**
 * The hidden source levels ({@code minecraft:overworld}, {@code minecraft:the_nether}, {@code minecraft:the_end}) of an
 * Axis Mundi save never receive an entity (core review S1). Every vanilla portal path in {@code axismundi:world} is
 * replaced before vanilla looks up or builds an exit ({@link AxisNetherPortals}, {@link AxisEndPortals},
 * {@link AxisGateways}); this is the backstop under them: a dimension change into a source level, from a portal of
 * another mod or anything else, is refused before the entity moves, so no source chunk is promoted to FULL by it.
 */
public final class AxisSourceGuard {
    private static final AtomicLong REFUSED = new AtomicLong();

    private AxisSourceGuard() {}

    /** Dimension changes into a source level refused so far (the tests expect none from portals). */
    public static long refused() { return REFUSED.get(); }

    /** True when {@code transition} would take {@code entity} into a hidden source level of an Axis Mundi save. */
    public static boolean refuse(Entity entity, DimensionTransition transition) {
        if (transition == null || !AxisWorlds.isHiddenSourceLevel(transition.newLevel())) return false;
        REFUSED.incrementAndGet();
        AxisMundi.LOGGER.warn("Axis Mundi refused to move {} into hidden source level {}; source levels never hold entities",
                entity, transition.newLevel().dimension().location());
        return true;
    }
}
