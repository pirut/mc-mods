package io.github.pirut.microcosm.client;

/** A read-only view in small blocks. Missing cells and the far side of a slot boundary are blocked. */
@FunctionalInterface
interface WildlifeHabitat {
    enum Cell { BLOCKED, WATER, AIR, FLOWER, GREEN }

    Cell at(int x, int y, int z);

    static boolean daylight(long ticks) {
        return Math.floorMod(ticks, 24000) < 12000;
    }

    /** Include every cell swept between ticks, including corners crossed during diagonal motion.
     * Horizontal coordinates can wrap past signed int in the in-place view. */
    default boolean clear(Cell medium, double x, double y, double z, double dx, double dy, double dz) {
        // Allow for a salmon's tail as it turns, and the gap above a surface water source.
        double radius = medium == Cell.WATER ? 0.8 : 0.45;
        double height = medium == Cell.WATER ? 1.1 : 0.85;
        long x0 = (long) Math.floor(x + Math.min(0, dx) - radius), x1 = (long) Math.floor(x + Math.max(0, dx) + radius);
        long z0 = (long) Math.floor(z + Math.min(0, dz) - radius), z1 = (long) Math.floor(z + Math.max(0, dz) + radius);
        int y0 = (int) Math.floor(y + Math.min(0, dy)), y1 = (int) Math.floor(y + Math.max(0, dy) + height);
        for (long i = x0; i <= x1; i++) for (long k = z0; k <= z1; k++) for (int j = y0; j <= y1; j++) {
            if (at((int) i, j, (int) k) != medium) return false;
        }
        return true;
    }

    /** First exposed bloom in a short column. */
    default int flower(int x, int y, int z) {
        for (int h = y + 4; h >= y - 7; h--) {
            Cell cell = at(x, h, z);
            if (cell == Cell.FLOWER) return h;
            if (cell != Cell.AIR) break;
        }
        return Integer.MIN_VALUE;
    }

    default boolean firefly(int x, int y, int z) {
        for (int down = 1; down <= 4; down++) {
            Cell cell = at(x, y - down, z);
            if (cell != Cell.AIR) return cell == Cell.GREEN || cell == Cell.FLOWER;
        }
        return false;
    }
}
