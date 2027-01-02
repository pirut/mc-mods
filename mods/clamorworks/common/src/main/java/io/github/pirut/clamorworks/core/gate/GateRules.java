package io.github.pirut.clamorworks.core.gate;

/** The Echo Gate's sums: what a trip costs, who has gone through the ring and which way, and where they come out. Plain numbers, so that checks can play it through. */
public final class GateRules {
    /** What the battery in its foot holds, and how much it draws a tick while it isn't full: two thirds of a steam engine, for a hundred seconds. */
    public static final double HOLDS = 80000, DRAWS = 40;
    /** A trip costs at least this much (five seconds of filling), this much more a block, and this much more into another land. */
    private static final double BASE = 4000, BLOCK = 2, OTHER_LAND = 8000;
    /** Every companion, mount and led animal makes it dearer by this share. */
    private static final double COMPANY = 0.25;

    /** Half the free width of the ring, its free height, and how high the platform is. In blocks; agreed with the model. */
    public static final double HALF = 30 / 16.0, HIGH = 72 / 16.0, FLOOR = 4 / 16.0;
    /** From the middle of the platform to its edge. */
    public static final double EDGE = 2.5;
    /** Half as thick as the ring, and a bit. */
    private static final double RING = 0.35;

    /**
     * @param blocks    how far it is, along the ground, as the near land counts
     * @param otherLand the far gate lies in another world, or in another land of this one
     * @param company   who goes besides the first
     * @param bonus     of {@code gate_cost}
     */
    public static double price(double blocks, boolean otherLand, int company, double bonus) {
        double p = (BASE + BLOCK * Math.max(0, blocks) + (otherLand ? OTHER_LAND : 0)) * (1 + COMPANY * Math.max(0, company)) / (1 + Math.max(0, bonus));
        // Whatever it takes, a full battery is enough
        return Math.min(HOLDS, Math.ceil(p));
    }

    /** How far apart two places are along the ground, each measured in its own world: a block in the Nether is eight of the Overworld's. */
    public static double distance(double x, double z, double scale, double farX, double farZ, double farScale) {
        return Math.hypot(farX * farScale / scale - x, farZ * farScale / scale - z);
    }

    /**
     * Whether somebody went through the ring's plane since the last look.
     *
     * @param before where they were, in blocks in front of it (negative: behind). @param now where they are
     * @param aside  how far from the middle they are now, and {@code up}: above the ground the gate stands on
     * @return 1 if they came out at the front, -1 at the back, 0 if they didn't go through
     */
    public static int through(double before, double now, double aside, double up) {
        if (Math.abs(aside) > HALF || up < -0.5 || up > HIGH || before == now) return 0;
        if (before < 0 && now >= 0) return 1;
        return before > 0 && now <= 0 ? -1 : 0;
    }

    /** How far from the ring's plane somebody this wide has to be put down, so that they stand clear of it. */
    public static double clear(double width) {
        return Math.max(1.3, RING + width / 2 + 0.1);
    }

    /** Whether somebody this big fits through the ring at all. */
    public static boolean fits(double width, double height) {
        return width <= 2 * HALF - 0.1 && height <= HIGH - FLOOR;
    }

    /** Degrees to turn by, so that whoever goes into one gate comes out of the other still walking the same way through it. Both in degrees, as yaw. */
    public static float turn(float nearFront, float farFront, boolean back) {
        float d = (farFront - nearFront + (back ? 180 : 0)) % 360;
        return d >= 180 ? d - 360 : d < -180 ? d + 360 : d;
    }

    /** A speed turned by {@link #turn}: {x, z}. */
    public static double[] turned(double x, double z, float degrees) {
        double a = Math.toRadians(degrees), sin = Math.sin(a), cos = Math.cos(a);
        return new double[] {x * cos - z * sin, x * sin + z * cos};
    }

    private GateRules() {}
}
