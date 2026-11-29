package io.github.pirut.chunks3;

import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.PlayerMotion;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Drives {@link CubeGenerator#prepareAround}: every {@link CubeGenerator#prepareAroundTicks} ticks, each player's
 * position, velocity (from where they were at the last call), look and the reach cubes are made in. Nothing at all for
 * a generator that leaves {@code prepareAround} out. Server thread.
 */
final class NearPrefetch {
    private static final int LOG_EVERY_TICKS = 200;

    private record Last(double x, double y, double z, int tick) {}

    private final CubeGenerator generator;
    private final boolean enabled;
    private final int every;
    private final Map<UUID, Last> last = new HashMap<>();
    private int lastLog = Integer.MIN_VALUE / 2;

    NearPrefetch(CubeGenerator generator) {
        this.generator = generator;
        this.enabled = overrides(generator);
        this.every = enabled ? Math.max(1, generator.prepareAroundTicks()) : 1;
    }

    /** Whether the generator's class has its own {@code prepareAround}. */
    static boolean overrides(CubeGenerator generator) {
        try {
            return generator.getClass().getMethod("prepareAround", PlayerMotion.class).getDeclaringClass() != CubeGenerator.class;
        } catch (NoSuchMethodException | SecurityException failure) {
            return false;
        }
    }

    boolean enabled() { return enabled; }

    /** Whether this tick calls the generator; the same tick for every player. */
    boolean due(int tick) { return enabled && tick % every == 0; }

    /**
     * One player, on a tick {@link #due}: calls the generator. {@code x, y, z} are the player's (or their vehicle's)
     * block position and {@code look} their unit look vector.
     */
    void around(int tick, UUID player, double x, double y, double z, double lookX, double lookY, double lookZ, int horizontal, int vertical) {
        if (!enabled) return;
        Last before = last.put(player, new Last(x, y, z, tick));
        double vx = 0, vy = 0, vz = 0;
        if (before != null && tick > before.tick) {
            int dt = tick - before.tick;
            vx = (x - before.x) / dt; vy = (y - before.y) / dt; vz = (z - before.z) / dt;
        }
        PlayerMotion motion = new PlayerMotion(player, (int) Math.floor(x) >> 4, (int) Math.floor(y) >> 4, (int) Math.floor(z) >> 4, x, y, z,
                vx, vy, vz, lookX, lookY, lookZ, horizontal, vertical);
        try {
            generator.prepareAround(motion);
        } catch (RuntimeException failure) {
            if (tick - lastLog >= LOG_EVERY_TICKS) {
                lastLog = tick;
                Cubic.LOGGER.warn("Cube generator {} failed to prepare around a player", generator.id(), failure);
            }
        }
    }

    /** Forgets the players no longer here; one who comes back starts from rest. */
    void retain(Set<UUID> present) {
        if (!last.isEmpty()) last.keySet().retainAll(present);
    }

    /** A player who skipped a call (in transit, say) starts from rest at the next. */
    void forget(UUID player) { last.remove(player); }
}
