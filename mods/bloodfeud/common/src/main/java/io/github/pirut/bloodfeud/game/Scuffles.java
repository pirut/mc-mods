package io.github.pirut.bloodfeud.game;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Fights between one plain mob and one player, kept just long enough to see whether the mob earned a name.
 *
 * <p>A mob rises only from its own fight: it has to land {@code hitsToRise} hits on the player itself, take at least
 * one hit from that player, and still be standing when it's over. Nothing another mob did or saw counts. A fight is
 * forgotten once neither side has hit the other for {@link #FORGET} ticks, or when the mob dies.
 */
final class Scuffles {
    /** Ticks without a hit either way before a fight is over and forgotten. */
    static final long FORGET = 20L * 30;

    /** One mob's fight with one player. */
    static final class Fight {
        final UUID player;
        int hitsLanded;
        boolean wasHit;
        long lastAt;

        Fight(UUID player, long at) {
            this.player = player;
            this.lastAt = at;
        }

        boolean earned(int hitsToRise) {
            return wasHit && hitsLanded >= hitsToRise;
        }
    }

    private final Map<UUID, Fight> fights = new HashMap<>();

    /**
     * The mob hit the player.
     *
     * @return whether the mob has now earned its rise
     */
    boolean mobHit(UUID mob, UUID player, long at, int hitsToRise) {
        Fight f = fight(mob, player, at);
        f.hitsLanded++;
        return f.earned(hitsToRise);
    }

    /**
     * The player hit the mob.
     *
     * @return whether the mob has now earned its rise
     */
    boolean playerHit(UUID mob, UUID player, long at, int hitsToRise) {
        Fight f = fight(mob, player, at);
        f.wasHit = true;
        return f.earned(hitsToRise);
    }

    /** A mob fights one player at a time: a new player starts the count over. */
    private Fight fight(UUID mob, UUID player, long at) {
        Fight f = fights.get(mob);
        if (f == null || !f.player.equals(player) || at - f.lastAt > FORGET) {
            f = new Fight(player, at);
            fights.put(mob, f);
        }
        f.lastAt = at;
        return f;
    }

    Fight get(UUID mob) {
        return fights.get(mob);
    }

    /** The mob died, rose, or was marked to rise: its fight is settled. */
    void forget(UUID mob) {
        fights.remove(mob);
    }

    /** Drops fights nobody has touched for a while. */
    void tick(long at) {
        for (Iterator<Fight> it = fights.values().iterator(); it.hasNext(); ) {
            if (at - it.next().lastAt > FORGET) it.remove();
        }
    }

    void clear() {
        fights.clear();
    }

    int size() {
        return fights.size();
    }
}
