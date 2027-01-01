package io.github.pirut.clamorworks.core.gear;

/** The body of the Skyship, and how it gets along between things: never into them, along them where it can, and out again if somebody has built into it. */
public final class Hull {
    /** The world: whether nothing is in a box. */
    public interface Room {
        boolean free(double x0, double y0, double z0, double x1, double y1, double z1);
    }

    /**
     * What it runs into things with, {along its length, half its width, from, to} in blocks from the middle of its keel: the box that the game knows, four
     * pieces of the boat, the heart's cage, four of the balloon. Each stays square to the world, whichever way the ship looks.
     */
    public static final double[][] BODY = {{0, 1.45, 0.05, 2.15}, {-3.1, 1, 0.25, 2.5}, {-1.3, 1.25, 0.05, 2.5}, {1.3, 1.25, 0.05, 2.5}, {3.1, 1, 0.05, 2.6},
            {0, 0.4, 2.5, 4.8}, {-4.3, 1.5, 5.4, 8.2}, {-1.5, 2.3, 4.8, 8.7}, {1.5, 2.3, 4.8, 8.7}, {4.3, 1.5, 5.4, 8.2}};

    /** Set by {@link #go}: how far it gets, and how much it turns. */
    public double dx, dy, dz, turned;
    /** It ran into something, hard. */
    public boolean bumped;

    private static boolean free(Room room, double[] b, double x, double y, double z, double yaw) {
        double a = Math.toRadians(yaw), cx = x + Math.sin(a) * b[0], cz = z - Math.cos(a) * b[0];
        return room.free(cx - b[1], y + b[2], cz - b[1], cx + b[1], y + b[3], cz + b[1]);
    }

    /** Whether the whole of it has room at a place. */
    public static boolean fits(Room room, double x, double y, double z, double yaw) {
        for (double[] b : BODY) if (!free(room, b, x, y, z, yaw)) return false;
        return true;
    }

    /** Whether it can be there, coming from a place. A piece that is stuck in something already may go where it likes. */
    public static boolean free(Room room, double x, double y, double z, double yaw, double tx, double ty, double tz, double toYaw) {
        for (double[] b : BODY) if (!free(room, b, tx, ty, tz, toYaw) && free(room, b, x, y, z, yaw)) return false;
        return true;
    }

    /**
     * One tick from a place: as far as there is room of what {@link Flight#tick} wants. Takes the way off the ship that it can't go.
     *
     * @param rise what it wants to rise by, if not what {@code f} says: in water
     */
    public void go(Flight f, Room room, double x, double y, double z, double yaw, double rise) {
        dx = f.moveX;
        dy = rise;
        dz = f.moveZ;
        turned = f.turned;
        bumped = false;
        if (dx == 0 && dy == 0 && dz == 0 && turned == 0) return;
        if (free(room, x, y, z, yaw, x + dx, y + dy, z + dz, yaw + turned)) return;
        double wanted = Math.hypot(dx, dz);
        if (!free(room, x, y, z, yaw, x, y, z, yaw + turned)) turned = f.turned = 0;
        double to = yaw + turned;
        // Down or up, as far as there is room
        int tries = 0;
        while (dy != 0 && !free(room, x, y, z, yaw, x, y + dy, z, to)) dy = ++tries < 5 ? dy / 2 : 0;
        if (tries > 0) {
            // The keel drags
            if (rise < 0) f.bumped(0.9);
            f.rise = dy;
        }
        if (free(room, x, y, z, yaw, x + dx, y + dy, z + dz, to)) return;
        if (free(room, x, y, z, yaw, x + dx, y + dy, z, to)) dz = 0;
        else if (free(room, x, y, z, yaw, x, y + dy, z + dz, to)) dx = 0;
        else dx = dz = 0;
        double went = Math.hypot(dx, dz);
        bumped = wanted > 0.12 && went < wanted * 0.5;
        f.held(dx, dz, to);
    }
}
