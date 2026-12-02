package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Brute;
import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Memory;
import io.github.pirut.bloodfeud.feud.Relation;
import io.github.pirut.bloodfeud.feud.Trait;
import java.util.Random;

/**
 * A pack's character, from 0 to 1 on each axis. It starts from where the pack came from (its family, its Boss's
 * traits, what it has done to players) and moves slowly with what happens to it.
 */
public final class Profile {
    /** Likes a fight. */
    public double aggression;
    /** Weighs the cost of losing. */
    public double caution;
    /** Wants what others have. */
    public double greed;
    /** Keeps its word. */
    public double honor;
    /** Wants to rule others. */
    public double ambition;

    public Profile copy() {
        Profile p = new Profile();
        p.aggression = aggression;
        p.caution = caution;
        p.greed = greed;
        p.honor = honor;
        p.ambition = ambition;
        return p;
    }

    public void clamp() {
        aggression = c(aggression);
        caution = c(caution);
        greed = c(greed);
        honor = c(honor);
        ambition = c(ambition);
    }

    private static double c(double v) {
        return Math.max(0.05, Math.min(0.95, v));
    }

    /**
     * The character a pack is born with. Same inputs, same character: the jitter comes from {@code seed}, not from
     * the feud's dice, so seeding a pack never disturbs anything else.
     *
     * @param boss        its Boss, or null
     * @param playerKills how many players the pack has killed
     * @param seed        a stable number for this pack (its id)
     */
    public static Profile seed(Family family, Brute boss, int playerKills, long seed) {
        Profile p = new Profile();
        switch (family) {
            case ROTTEN -> set(p, 0.60, 0.30, 0.40, 0.30, 0.50);
            case BONES -> set(p, 0.50, 0.60, 0.30, 0.50, 0.40);
            case ILLAGERS -> set(p, 0.60, 0.50, 0.60, 0.40, 0.70);
            case NETHER -> set(p, 0.80, 0.30, 0.50, 0.20, 0.70);
            case SPIDERS -> set(p, 0.50, 0.40, 0.70, 0.10, 0.30);
            case WITCHES -> set(p, 0.30, 0.70, 0.60, 0.60, 0.50);
        }
        if (boss != null) {
            for (Trait t : boss.traits) {
                switch (t) {
                    case BERSERKER -> p.aggression += 0.15;
                    case SHIELDBEARER, WATCHFUL -> p.caution += 0.10;
                    case THIEF -> p.greed += 0.15;
                    case PACKCALLER -> p.ambition += 0.15;
                    case DEATHLESS -> p.aggression += 0.10;
                    case FEARS_FIRE, FEARS_WOLVES, FEARS_CATS, FEARS_BELLS -> p.caution += 0.08;
                    default -> {
                    }
                }
            }
            p.ambition += 0.02 * boss.level;
            // Where the Boss came from: what it went through with players marks the pack it leads.
            int nemeses = 0, sawKills = 0, fled = 0, drove = 0;
            for (Relation r : boss.relations.values()) {
                if (r.nemesis) nemeses++;
                for (Memory m : r.memories) {
                    switch (m.kind()) {
                        case SAW_KILLS, WRECKED_CAMP, WRECKED_WORKS -> sawKills++;
                        case IT_FLED -> fled++;
                        case PLAYER_FLED -> drove++;
                        default -> {
                        }
                    }
                }
            }
            if (nemeses > 0) { // a Nemesis: rancour and ambition
                p.aggression += 0.10;
                p.ambition += 0.10;
            }
            p.aggression += Math.min(0.15, 0.05 * sawKills); // it watched its kind die: rancour
            p.caution += Math.min(0.15, 0.08 * fled);        // it ran for its life once: caution
            p.ambition += Math.min(0.10, 0.04 * drove);      // it drove players off: ambition
        }
        // A pack born from killing players is bolder.
        p.aggression += Math.min(0.2, 0.04 * playerKills);
        Random r = new Random(seed ^ 0x9E3779B97F4A7C15L);
        p.aggression += (r.nextDouble() - 0.5) * 0.2;
        p.caution += (r.nextDouble() - 0.5) * 0.2;
        p.greed += (r.nextDouble() - 0.5) * 0.2;
        p.honor += (r.nextDouble() - 0.5) * 0.2;
        p.ambition += (r.nextDouble() - 0.5) * 0.2;
        p.clamp();
        return p;
    }

    /** Moves this character a share {@code k} of the way toward {@code other} (a new Boss's). */
    public void blend(Profile other, double k) {
        double w = Math.max(0, Math.min(1, k));
        aggression = (1 - w) * aggression + w * other.aggression;
        caution = (1 - w) * caution + w * other.caution;
        greed = (1 - w) * greed + w * other.greed;
        honor = (1 - w) * honor + w * other.honor;
        ambition = (1 - w) * ambition + w * other.ambition;
        clamp();
    }

    public double[] weights() {
        return new double[]{aggression, caution, greed, honor, ambition};
    }

    /** "bold, greedy": its two strongest leanings, for the Ledger. */
    public String describe() {
        String[] names = {"bold", "wary", "greedy", "honourable", "ambitious"};
        double[] w = weights();
        int a = 0, b = 1;
        if (w[b] > w[a]) { a = 1; b = 0; }
        for (int i = 2; i < w.length; i++) {
            if (w[i] > w[a]) { b = a; a = i; } else if (w[i] > w[b]) b = i;
        }
        return names[a] + ", " + names[b];
    }

    private static void set(Profile p, double a, double c, double g, double h, double m) {
        p.aggression = a;
        p.caution = c;
        p.greed = g;
        p.honor = h;
        p.ambition = m;
    }
}
