package io.github.pirut.clamorworks.core.gear;

import java.util.List;

/** What a player can fire, by hand or from a vehicle, and what goes in it. Times are in ticks, distances in blocks. */
public enum Gun {
    /** One bolt after another. */
    REPEATER("repeater_rifle", 3, 1.1, 48, 0.9f, 0.35, List.of(
            new Load("bolt_clip", 40, 5, 1, 1), new Load("hard_clip", 40, 9, 1, 2), new Load("diamond_clip", 40, 15, 1, 3),
            new Load("netherite_clip", 40, 24, 1, 5))),
    /** A wall of shot: short, wide and heavy. */
    SCATTER("scatter_gun", 13, 6.5, 20, 4.5f, 0.9, List.of(
            new Load("scatter_shell", 1, 5.5, 10, 2), new Load("bolt_clip", 6, 4.5, 7, 1), new Load("hard_clip", 6, 7.5, 7, 2), new Load("diamond_clip", 6, 12, 7, 3),
            new Load("netherite_clip", 6, 19, 7, 5))),
    /** Throws a shell that bursts where it lands. The ember shell is the one that whoever fires it has to run from, too. */
    LAUNCHER("blast_launcher", 24, 0.6, 64, 5.5f, 1.6, List.of(new Load("blast_shell", 1, 34, 1, 0), new Load("ember_shell", 1, 260, 1, 0))),
    /** A cone of burning oil. One flask lasts five seconds; damage is per lick, one every four ticks. */
    LANCE("flame_lance", 4, 15, 10, 0.25f, 0.3, List.of(new Load("fire_flask", 25, 5, 1, 0)));

    /**
     * One kind of ammunition.
     *
     * @param item bare id
     * @param shots what one of it is good for
     * @param damage of one bolt, pellet, lick, or of a burst at its middle
     * @param pellets flying at once
     * @param pierce how many more it goes through after the first
     */
    public record Load(String item, int shots, double damage, int pellets, int pierce) {}

    /** Item id. */
    public final String id;
    /** Ticks between shots. */
    public final int every;
    /** Degrees a shot may stray from the aim; for the lance, half the width of its cone. */
    public final double spread;
    public final double range;
    /** Degrees the view jumps up. */
    public final float kick;
    /** Noise of one shot. */
    public final double din;
    public final List<Load> loads;

    Gun(String id, int every, double spread, double range, float kick, double din, List<Load> loads) {
        this.id = id;
        this.every = every;
        this.spread = spread;
        this.range = range;
        this.kick = kick;
        this.din = din;
        this.loads = loads;
    }

    /** What an item is worth in this gun; null if it doesn't fit. */
    public Load load(String item) {
        for (Load l : loads) if (l.item.equals(item)) return l;
        return null;
    }

    /** What a bolt or pellet still does to the n-th thing it goes through: 1 for the first. */
    public static double through(int n) {
        return Math.pow(0.7, n);
    }

    /** Shot loses force over the last part of its way. */
    public double atDistance(double d) {
        if (this != SCATTER) return 1;
        return d <= range * 0.4 ? 1 : Math.max(0.35, 1 - 0.65 * (d - range * 0.4) / (range * 0.6));
    }

    /**
     * Where pellet {@code i} goes: degrees right and up of the aim. The first always flies true, the others lie on rings round it, so a blast
     * covers its circle evenly instead of by luck.
     */
    public static void stray(int i, int pellets, double spread, double roll, double[] out) {
        if (pellets <= 1) {
            double a = roll * 2 * Math.PI, r = spread * Math.sqrt(frac(roll * 7919));
            out[0] = Math.cos(a) * r;
            out[1] = Math.sin(a) * r;
            return;
        }
        if (i == 0) {
            out[0] = out[1] = 0;
            return;
        }
        double a = (i * 0.618034 + roll) * 2 * Math.PI, r = spread * Math.sqrt((i - 0.3) / (pellets - 1));
        out[0] = Math.cos(a) * r;
        // Skarn stand on the ground: a flat oval wastes less in the sky
        out[1] = Math.sin(a) * r * 0.7;
    }

    private static double frac(double v) {
        return v - Math.floor(v);
    }

    public static Gun byId(String id) {
        for (Gun g : values()) if (g.id.equals(id)) return g;
        return null;
    }
}
