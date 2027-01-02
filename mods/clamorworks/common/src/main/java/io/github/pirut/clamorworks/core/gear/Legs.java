package io.github.pirut.clamorworks.core.gear;

/**
 * Four long legs that find their own footing. Each client works out the steps of every walker it sees from where the body goes, so nothing
 * about them has to be sent. Blocks, in world space; the body's place is the middle of the cabin's underside.
 */
public final class Legs {
    /** What the feet stand on. */
    public interface Land {
        /** Height of the ground at a spot, looking down from {@code from}. */
        double height(double x, double z, double from);
    }

    /** As in the art: hips 1 block out from the middle each way and a quarter above the underside; thigh and shin 3 blocks each; the ankle a quarter up. */
    public static final double HIP_OUT = 1, HIP_UP = 0.25, THIGH = 3, SHIN = 3, ANKLE = 0.25;
    /** How far out from the middle a foot likes to stand, each way, and how far from there before it steps. */
    private static final double STANCE = 2.1, SLACK = 0.7;
    private static final int STEP_TICKS = 7;

    private static final int[] SX = {-1, 1, -1, 1}, SZ = {-1, -1, 1, 1};

    /** Feet now and a tick ago: x, y, z of leg i from i * 3. */
    public final double[] foot = new double[12], before = new double[12];
    private final double[] from = new double[12], to = new double[12];
    private final int[] step = new int[4];
    private boolean placed;
    /** Leg that came down this tick, or -1: for the thud. */
    public int landed = -1;

    /** Cabin over the highest thing it has to clear, at least. */
    public static final double CLEARS = 0.7;

    /** Where the underside should be: as high as it stands over what the feet find, and clear of whatever it strides over. */
    public static double ride(double highest, double average) {
        return Math.max(average + Rig.STANDS, highest + CLEARS);
    }

    /** Where a hip is. {@code yaw} as in the game. */
    public static void hip(int leg, double x, double y, double z, double yaw, double[] out) {
        corner(leg, HIP_OUT, x, z, yaw, out);
        out[2] = out[1];
        out[1] = y + HIP_UP;
    }

    private static void corner(int leg, double far, double x, double z, double yaw, double[] out) {
        // The model looks north; a yaw of 180 is north
        double a = Math.toRadians(yaw + 180), c = Math.cos(a), s = Math.sin(a);
        double lx = SX[leg] * far, lz = SZ[leg] * far;
        out[0] = x + lx * c - lz * s;
        out[1] = z + lx * s + lz * c;
    }

    /** One tick. {@code vx, vz}: how far the body moved. */
    public void tick(double x, double y, double z, double yaw, double vx, double vz, Land land) {
        landed = -1;
        System.arraycopy(foot, 0, before, 0, 12);
        double[] at = new double[3];
        double pace = Math.sqrt(vx * vx + vz * vz);
        int up = 0;
        for (int s : step) if (s > 0) up++;
        // It was moved, not walked
        if (placed && Math.abs(foot[0] - x) + Math.abs(foot[2] - z) > 14) {
            placed = false;
            java.util.Arrays.fill(step, 0);
        }
        for (int i = 0; i < 4; i++) {
            int k = i * 3;
            corner(i, STANCE, x, z, yaw, at);
            // Ahead of where it will be wanted
            double wx = at[0] + vx * (STEP_TICKS + 4), wz = at[1] + vz * (STEP_TICKS + 4);
            if (!placed) {
                foot[k] = at[0];
                foot[k + 2] = at[1];
                foot[k + 1] = land.height(at[0], at[1], y + 2);
                continue;
            }
            if (step[i] > 0) {
                double t = 1 - --step[i] / (double) STEP_TICKS, e = t * t * (3 - 2 * t);
                double high = Math.max(from[k + 1], to[k + 1]) + 0.9 + 0.35 * Math.abs(to[k + 1] - from[k + 1]);
                foot[k] = from[k] + (to[k] - from[k]) * e;
                foot[k + 2] = from[k + 2] + (to[k + 2] - from[k + 2]) * e;
                double base = from[k + 1] + (to[k + 1] - from[k + 1]) * e, arch = 4 * t * (1 - t);
                foot[k + 1] = base + Math.max(0, high - Math.max(from[k + 1], to[k + 1])) * arch;
                if (step[i] == 0) landed = i;
                continue;
            }
            double dx = foot[k] - at[0], dz = foot[k + 2] - at[1], off = Math.sqrt(dx * dx + dz * dz);
            hip(i, x, y, z, yaw, at);
            double hx = foot[k] - at[0], hy = foot[k + 1] + ANKLE - at[1], hz = foot[k + 2] - at[2];
            boolean stretched = Math.sqrt(hx * hx + hy * hy + hz * hz) > (THIGH + SHIN) * 0.97;
            // Never two neighbours at once, unless it is that or falling over
            boolean free = step[i ^ 1] == 0 && step[i ^ 2] == 0;
            if (stretched && off > 0.3 && up < 3 || off > SLACK + Math.min(0.5, pace * 2) && free && up < 2) {
                from[k] = foot[k];
                from[k + 1] = foot[k + 1];
                from[k + 2] = foot[k + 2];
                to[k] = wx;
                to[k + 2] = wz;
                to[k + 1] = land.height(wx, wz, y + 2);
                step[i] = STEP_TICKS;
                up++;
            }
        }
        if (!placed) {
            placed = true;
            System.arraycopy(foot, 0, before, 0, 12);
        }
    }

    /**
     * Bends a leg. {@code dx, dy, dz}: from hip to ankle.
     *
     * @param out {yaw, thigh, shin} in degrees for the model: turn the leg about y by yaw so that its -z points outwards, then the thigh
     *            about x, then the shin about x. A straight leg hangs down with all at 0
     */
    public static void bend(double dx, double dy, double dz, double[] out) {
        double flat = Math.sqrt(dx * dx + dz * dz), d = Math.sqrt(flat * flat + dy * dy);
        out[0] = flat < 1e-6 ? 0 : Math.toDegrees(Math.atan2(-dx, -dz));
        d = Math.max(Math.abs(THIGH - SHIN) + 0.05, Math.min(THIGH + SHIN - 1e-3, d));
        // Out from straight down
        double lean = Math.atan2(flat, -dy);
        double atHip = Math.acos(clamp((THIGH * THIGH + d * d - SHIN * SHIN) / (2 * THIGH * d)));
        double atKnee = Math.acos(clamp((THIGH * THIGH + SHIN * SHIN - d * d) / (2 * THIGH * SHIN)));
        // The knee goes out and up; about x a positive angle takes what hangs down towards -z
        out[1] = Math.toDegrees(lean + atHip);
        out[2] = -(180 - Math.toDegrees(atKnee));
    }

    private static double clamp(double v) {
        return Math.max(-1, Math.min(1, v));
    }
}
