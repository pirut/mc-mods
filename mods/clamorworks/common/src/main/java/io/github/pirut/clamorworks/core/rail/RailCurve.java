package io.github.pirut.clamorworks.core.rail;

/** Where a point of the track is: bends are quarter circles round a corner of the block, slopes straight lines. */
public final class RailCurve {
    /** The top of the rails above the bottom of their block. */
    public static final float TOP = 1 / 16f;
    private static final float[] SX = {0.5f, 1, 0.5f, 0}, SZ = {0, 0.5f, 1, 0.5f};

    /**
     * @param in    the side of the block the way comes in by (0 north, 1 east, 2 south, 3 west)
     * @param out   the side it leaves by
     * @param climb 0 level, 1 up, 2 down
     * @param t     0..1 along it
     * @param to    gets x, y, z inside the block, from its lower north-west corner
     */
    public static void sample(int in, int out, int climb, float t, float[] to) {
        float ax = SX[in], az = SZ[in], bx = SX[out], bz = SZ[out];
        if ((in ^ out) == 2) {
            to[0] = ax + (bx - ax) * t;
            to[2] = az + (bz - az) * t;
        } else {
            // The corner both sides share
            float cx = ax == 0.5f ? bx : ax, cz = az == 0.5f ? bz : az;
            double turn = t * Math.PI / 2;
            float c = (float) Math.cos(turn), s = (float) Math.sin(turn);
            to[0] = cx + (ax - cx) * c + (bx - cx) * s;
            to[2] = cz + (az - cz) * c + (bz - cz) * s;
        }
        to[1] = TOP + (climb == 1 ? t : climb == 2 ? 1 - t : 0);
    }

    private RailCurve() {}
}
