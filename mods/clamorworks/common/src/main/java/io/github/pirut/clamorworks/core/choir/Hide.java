package io.github.pirut.clamorworks.core.choir;

/**
 * What a blow does to the Colossus. Its health is a share, 1 to 0, of an amount that grows with the number of people who fight it, so somebody who
 * joins late makes it tougher but not healthier. Basalt swallows a little of every hit, its back half of it, and a hail of blows from forty
 * turrets wears it down faster than ten, but not four times as fast: the fight can't be skipped.
 */
public final class Hide {
    /** Its health for one person, and how much more for each one after that. */
    public static final double HEALTH = 20_000, EACH = 0.6;
    /** What the basalt takes off every hit, and the least that is left of one. */
    public static final double PLATE = 4, LEAST = 0.25;
    /** What is left of a hit from behind or aside; from who knows where (turrets, shells); and while it is down on its knee. */
    public static final double BEHIND = 0.5, SOMEWHERE = 0.7, KNEELING = 2;
    /** Half the width of the side its seam is on, in degrees. */
    public static final double FRONT = 65;
    /** Share of its health it can lose in a second before each further blow does only half as much. */
    private static final double KNEE = 0.012;
    /** It changes its ways when it has this much left. */
    public static final double[] PHASES = {2 / 3.0, 1 / 3.0};

    /** What it lost lately, as a share a second, evened out. */
    private double lately;
    private double health = 1;
    private int people = 1;
    private double strength = 1;
    /** The part of the fight it is in: it can't lose more than belongs to that. */
    private int part = 1;

    public double health() {
        return health;
    }

    /** As it was saved. */
    public void health(double share) {
        health = Math.max(0, Math.min(1, share));
    }

    /** How many fight it: it never gets weaker again while it is up. {@code strength}: the setting. */
    public void against(int people, double strength) {
        this.people = Math.max(this.people, Math.max(1, people));
        this.strength = Math.max(0.05, strength);
    }

    public int people() {
        return people;
    }

    /** All of its health in points. */
    public double points() {
        return points(people, strength);
    }

    public static double points(int people, double strength) {
        return HEALTH * (1 + EACH * (Math.max(1, people) - 1)) * strength;
    }

    /** It has gone down on its knee, or got up, for this part of the fight. */
    public void part(int phase) {
        part = Math.max(1, Math.min(3, phase));
    }

    /** The part of the fight its health stands for: 1, 2 or 3. Once that is more than what it is in, it is time to kneel. */
    public int phase() {
        return health > PHASES[0] + 1e-9 ? 1 : health > PHASES[1] + 1e-9 ? 2 : 3;
    }

    /** Once a tick. */
    public void tick() {
        lately *= 0.95;
    }

    /**
     * What is left of a hit by where it comes from.
     *
     * @param aside degrees off the way it looks; NaN if nobody knows where it came from
     */
    public static double side(double aside) {
        return Double.isNaN(aside) ? SOMEWHERE : Math.abs(aside) <= FRONT ? 1 : BEHIND;
    }

    /**
     * Takes a hit. It never carries over from one part of the fight into the next: there it stops, and the giant goes down on its knee.
     *
     * @param amount  damage as anybody else would take it
     * @param kneels  it is down
     * @return points of damage it really took
     */
    public double hit(double amount, double aside, boolean kneels) {
        if (!(amount > 0) || health <= 0) return 0;
        double felt = Math.max(amount * LEAST, amount - PLATE) * side(aside) * (kneels ? KNEELING : 1);
        double share = felt / points() / (1 + lately / KNEE), floor = part > PHASES.length ? 0 : PHASES[part - 1];
        share = Math.max(0, Math.min(share, health - floor));
        health = health - share < 1e-9 ? 0 : health - share;
        lately += share;
        return share * points();
    }

    /** Seconds it is left alone before it begins to mend, and the share it gets back in each one after that. */
    public static final int GRACE = 60;
    public static final double MENDS = 1 / 200.0;

    /** Nobody was there for so many seconds, seen or not. */
    public void mend(double seconds) {
        health(health + Math.max(0, seconds) * MENDS);
    }

    /** It lies down: whoever comes next starts afresh. */
    public void rest() {
        health = 1;
        people = part = 1;
        lately = 0;
    }
}
