package io.github.pirut.clamorworks.core.swarm;

/** Which block somebody has to break next to get on where a {@link CaveField} says that a hole has to be dug. */
public final class Burrow {
    /**
     * @param x,y,z its feet
     * @param dx,dz the way it goes, a unit vector
     * @param lead  {@link CaveField#LEVEL}, {@link CaveField#UP} or {@link CaveField#DOWN}
     * @param half  half its width
     * @param tall  its height
     * @param out   gets the block
     * @return false if nothing is in the way, or nothing that can be broken
     */
    public static boolean next(Cave cave, double x, double y, double z, double dx, double dz, int lead, double half, double tall, int[] out) {
        int feet = floor(y + 0.01), ox = floor(x), oz = floor(z), head = (int) Math.ceil(tall);
        // To get up a step it takes room over its own head first
        if (lead == CaveField.UP && take(cave, ox, feet + head, oz, out)) return true;
        int lastX = ox, lastZ = oz;
        for (double ahead = half + 0.2; ahead < half + 1.3; ahead += 0.5) {
            int fx = floor(x + dx * ahead), fz = floor(z + dz * ahead);
            if (fx == lastX && fz == lastZ || fx == ox && fz == oz) continue;
            lastX = fx;
            lastZ = fz;
            // Two blocks high at least, whoever digs: others come after it
            int room = Math.max(2, head);
            if (lead == CaveField.UP) {
                // The lowest one stays: it is the step
                for (int i = 1; i <= room; i++) if (take(cave, fx, feet + i, fz, out)) return true;
            } else if (lead == CaveField.DOWN) {
                for (int i = room - 1; i >= -1; i--) if (take(cave, fx, feet + i, fz, out)) return true;
            } else {
                for (int i = 0; i < room; i++) if (take(cave, fx, feet + i, fz, out)) return true;
            }
            // One column at a time
            return false;
        }
        return false;
    }

    private static boolean take(Cave cave, int x, int y, int z, int[] out) {
        if (cave.at(x, y, z) != Cave.ROCK || !(cave.breaking(x, y, z) < CaveField.FAR)) return false;
        out[0] = x;
        out[1] = y;
        out[2] = z;
        return true;
    }

    private static int floor(double d) {
        return (int) Math.floor(d);
    }

    private Burrow() {}
}
