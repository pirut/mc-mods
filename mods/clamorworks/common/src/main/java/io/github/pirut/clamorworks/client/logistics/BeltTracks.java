package io.github.pirut.clamorworks.client.logistics;

import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.core.belt.BeltPath;

/** Tables of where items run and where the moving surface lies, for every kind of belt and direction. Worked out once. */
final class BeltTracks {
    static final int STRAIGHT = 0, LEFT = 1, RIGHT = 2, UP = 3, DOWN = 4, DIVE_IN = 5, DIVE_OUT = 6,
            /** Through a divider and out on one side. */
            TURN_LEFT = 7, TURN_RIGHT = 8;
    /** The surface inside a divider: between its corner posts, and only as far as the painted arrows at the ways out. */
    static final int CROSSING = TURN_LEFT;
    private static final int KINDS = 9;

    /** Floats per point of a track: x, y, z, forward x, y, z, right x, z. */
    static final int POINT = 8;
    /** Tracks start this many units before the block, and end as many after it: as far as the fastest belt goes in a tick. */
    static final int LEAD = 128;
    private static final int POINTS = BeltGraph.UNIT + 2 * LEAD + 1;

    /** Floats per row of a surface: left edge x, y, z, right edge x, y, z, and how far along it is (0..1). */
    static final int ROW = 7;
    private static final int CURVE_STEPS = 6;
    private static final float Y = (float) BeltPath.SURFACE;
    /** Where along its block a dive's belt begins to go down: 10 pixels in, as its model has it. */
    private static final double BRINK = 10 / 16.0, STEEP = 0.65;
    private static final int DIVE_END = 208;
    /** How tight the corner is that items take inside a divider: they have to pass between its posts. */
    private static final double CORNER = 2 / 16.0;

    private static final float[][] TRACKS = new float[KINDS * 8][], SURFACES = new float[KINDS * 4][];

    static int kind(BeltGraph.Cell<?> cell) {
        return switch (cell.spec.kind()) {
            case BELT -> switch (cell.spec.slope()) {
                case UP -> UP;
                case DOWN -> DOWN;
                case FLAT -> cell.shape() == BeltGraph.Shape.LEFT ? LEFT : cell.shape() == BeltGraph.Shape.RIGHT ? RIGHT : STRAIGHT;
            };
            case DIVE_IN -> DIVE_IN;
            case DIVE_OUT -> DIVE_OUT;
            case DIVIDER -> STRAIGHT;
        };
    }

    /** First and last position at which items are drawn. In the mouth of a dive they go before they reach through its back. */
    static int from(int kind) {
        return kind == DIVE_OUT ? BeltGraph.UNIT - DIVE_END : -LEAD;
    }

    static int to(int kind) {
        return kind == DIVE_IN ? DIVE_END : BeltGraph.UNIT + LEAD - 1;
    }

    // ------------------------------------------------------------------ items

    static float[] track(int kind, int dir, int lane) {
        int i = kind * 8 + dir * 2 + lane;
        float[] t = TRACKS[i];
        return t != null ? t : (TRACKS[i] = makeTrack(kind, dir, lane));
    }

    private static float[] makeTrack(int kind, int dir, int lane) {
        float[] out = new float[POINTS * POINT], p = new float[5];
        for (int i = 0; i < POINTS; i++) {
            sample(kind, lane, (i - LEAD) / (double) BeltGraph.UNIT, p);
            BeltPath.turn(dir, p);
            double yaw = Math.toRadians(p[3]), pitch = Math.toRadians(p[4]);
            int at = i * POINT;
            out[at] = p[0];
            out[at + 1] = p[1];
            out[at + 2] = p[2];
            out[at + 3] = (float) (-Math.sin(yaw) * Math.cos(pitch));
            out[at + 4] = (float) Math.sin(pitch);
            out[at + 5] = (float) (-Math.cos(yaw) * Math.cos(pitch));
            out[at + 6] = (float) Math.cos(yaw);
            out[at + 7] = (float) -Math.sin(yaw);
        }
        return out;
    }

    private static void sample(int kind, int lane, double t, float[] out) {
        switch (kind) {
            case LEFT -> BeltPath.sample(BeltGraph.Shape.LEFT, BeltGraph.Slope.FLAT, lane, t, out);
            case RIGHT -> BeltPath.sample(BeltGraph.Shape.RIGHT, BeltGraph.Slope.FLAT, lane, t, out);
            case UP -> BeltPath.sample(BeltGraph.Shape.STRAIGHT, BeltGraph.Slope.UP, lane, t, out);
            case DOWN -> BeltPath.sample(BeltGraph.Shape.STRAIGHT, BeltGraph.Slope.DOWN, lane, t, out);
            default -> {
                BeltPath.sample(BeltGraph.Shape.STRAIGHT, BeltGraph.Slope.FLAT, lane, t, out);
                if (kind == DIVE_IN || kind == DIVE_OUT) {
                    double down = ramp(kind, t);
                    out[1] -= (float) down;
                    if (down > 0) out[4] = (float) Math.toDegrees(Math.atan(kind == DIVE_IN ? -STEEP : STEEP));
                } else if (kind == TURN_LEFT || kind == TURN_RIGHT) {
                    // Straight in, round a small corner, straight out. Worked out for the left side, mirrored for the right
                    boolean left = kind == TURN_LEFT;
                    double side = left ? out[0] : 1 - out[0], leg = side - CORNER, bend = CORNER * Math.PI / 2;
                    double way = t <= 0 ? t : t >= 1 ? 2 * leg + bend + t - 1 : t * (2 * leg + bend);
                    double turned = Math.max(0, Math.min(1, (way - leg) / bend)) * Math.PI / 2;
                    double x = leg + CORNER * Math.cos(turned) - Math.max(0, way - leg - bend);
                    double z = 1 - Math.min(leg, way) - CORNER * Math.sin(turned);
                    out[0] = (float) (left ? x : 1 - x);
                    out[2] = (float) z;
                    out[3] = (float) Math.toDegrees(left ? turned : -turned);
                }
            }
        }
    }

    /** How far a dive's belt has gone down. */
    private static double ramp(int kind, double t) {
        return Math.max(0, (kind == DIVE_IN ? t : 1 - t) - BRINK) * STEEP;
    }

    // ------------------------------------------------------------------ surfaces

    /** From the side of the block to the side of the surface, in pixels; its texture starts as far in. */
    static float margin(int kind) {
        return kind == CROSSING ? 4 : 2;
    }

    static float[] surface(int kind, int dir) {
        int i = kind * 4 + dir;
        float[] s = SURFACES[i];
        return s != null ? s : (SURFACES[i] = makeSurface(kind, dir));
    }

    private static float[] makeSurface(int kind, int dir) {
        double[] steps = switch (kind) {
            case LEFT, RIGHT -> {
                double[] s = new double[CURVE_STEPS + 1];
                for (int i = 0; i <= CURVE_STEPS; i++) s[i] = i / (double) CURVE_STEPS;
                yield s;
            }
            case DIVE_IN -> new double[] {0, BRINK, 0.96};
            case DIVE_OUT -> new double[] {0.04, 1 - BRINK, 1};
            case CROSSING -> new double[] {0, 0.75};
            default -> new double[] {0, 1};
        };
        float[] out = new float[steps.length * ROW];
        for (int i = 0; i < steps.length; i++) {
            float t = (float) steps[i];
            edge(kind, dir, t, margin(kind) / 16, out, i * ROW);
            edge(kind, dir, t, 1 - margin(kind) / 16, out, i * ROW + 3);
            out[i * ROW + 6] = t;
        }
        return out;
    }

    private static void edge(int kind, int dir, float t, float x, float[] out, int at) {
        float[] p = {x, Y, 1 - t, 0, 0};
        switch (kind) {
            case UP -> p[1] += t;
            case DOWN -> p[1] += 1 - t;
            case DIVE_IN, DIVE_OUT -> p[1] -= (float) ramp(kind, t);
            case LEFT, RIGHT -> {
                double r = kind == LEFT ? x : 1 - x, a = t * Math.PI / 2;
                p[0] = (float) (r * Math.sin(a));
                p[2] = (float) (r * Math.cos(a));
                if (kind == RIGHT) p[0] = 1 - p[0];
            }
            default -> {
            }
        }
        BeltPath.turn(dir, p);
        System.arraycopy(p, 0, out, at, 3);
    }

    private BeltTracks() {}
}
