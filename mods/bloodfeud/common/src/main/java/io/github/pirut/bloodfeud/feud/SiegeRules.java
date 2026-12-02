package io.github.pirut.bloodfeud.feud;

/** The rules of a siege that need no game to check: what a pack's mobs may break, how long it takes, and which way. */
public final class SiegeRules {
    private SiegeRules() {
    }

    /** The hardest block a mob of a pack at {@code tier} (1 a camp or a lone Brute, 4 a Town) breaks. */
    public static float maxHardness(int tier) {
        return switch (Math.max(1, Math.min(4, tier))) {
            case 1 -> 2.0f;  // planks, logs, dirt, glass, stone, cobblestone, bricks
            case 2 -> 3.5f;  // and deepslate, cobbled deepslate, end stone
            case 3 -> 5.0f;  // and iron doors, iron bars, metal blocks
            default -> 30f;  // and end stone, reinforced things: anything short of obsidian
        };
    }

    /** Whether a mob of a pack at {@code tier} may break a block that hard. Unbreakable blocks have hardness below 0. */
    public static boolean breakable(float hardness, boolean holdsSomething, boolean liquid, int tier) {
        return !holdsSomething && !liquid && hardness >= 0 && hardness <= maxHardness(tier);
    }

    /** Ticks one mob takes to break a block: about 3 seconds for planks at a camp, a third faster at a Town. */
    public static int ticksToBreak(float hardness, int tier) {
        double speed = 1 + 0.15 * (Math.max(1, Math.min(4, tier)) - 1);
        return Math.max(20, (int) Math.round(Math.max(0.1f, hardness) * 30 / speed));
    }

    /**
     * The blocks to clear, in order, for a mob standing at the origin to take one step toward a target {@code dy}
     * blocks above it, stepping {@code (sx, sz)}: a doorway ahead on the level, steps up when the target is above,
     * steps down when it is below, straight down when it is right underneath. Each is {@code {dx, dy, dz}} from
     * the mob's feet.
     */
    public static int[][] wayThrough(int sx, int sz, double dy) {
        if (sx == 0 && sz == 0) return dy < -1.5 ? new int[][]{{0, -1, 0}} : new int[0][];
        if (dy > 1.5) return new int[][]{{0, 2, 0}, {sx, 2, sz}, {sx, 1, sz}};
        if (dy < -1.5) return new int[][]{{sx, 1, sz}, {sx, 0, sz}, {sx, -1, sz}};
        return new int[][]{{sx, 1, sz}, {sx, 0, sz}};
    }

    /** One step along the longer of the two horizontal distances to the target; {@code {0, 0}} when right above or below. */
    public static int[] step(double dx, double dz, boolean other) {
        if (Math.abs(dx) < 0.8 && Math.abs(dz) < 0.8) return new int[]{0, 0};
        boolean alongX = Math.abs(dx) >= Math.abs(dz);
        if (other) alongX = !alongX;
        int sx = alongX ? (int) Math.signum(dx) : 0, sz = alongX ? 0 : (int) Math.signum(dz);
        return new int[]{sx, sz};
    }
}
