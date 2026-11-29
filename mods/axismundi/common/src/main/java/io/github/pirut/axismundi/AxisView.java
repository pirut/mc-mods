package io.github.pirut.axismundi;

import io.github.pirut.chunks3.VerticalView;

/**
 * Which heights of terrain the camera sees (Chunks3's {@link VerticalView}), so each layer looks like its vanilla
 * dimension from inside and the transitions blend as the camera moves through them.
 *
 * <ul>
 *   <li>In the Overworld band the camera sees the Overworld's heights, -64 to 320, as vanilla has nothing else: the
 *       upper transition's islets and the End stay out of its sky, and the lower transition out of its caves.</li>
 *   <li>In the End band it sees the End from 640 up, over the void, as vanilla's End.</li>
 *   <li>In the Nether band it sees the Nether up to its roof (-272).</li>
 *   <li>Climbing through the upper transition, what it sees above rises with it (the islets come into view, and the
 *       End by 640), and the floor of what it sees rises faster, until at 640 it is the End floor: the Overworld drops
 *       out of view from the bottom up, the plains first and the peaks last. Going down through the lower transition
 *       is the same the other way. Both bounds always hold the camera's own height, and both change smoothly with it,
 *       so nothing jumps as it moves.</li>
 * </ul>
 * Terrain fades into the fog over {@link #FADE} blocks past each bound, then is not drawn, so the sky behind shows.
 * Far terrain sees the same heights, never above 640: the far End silhouettes stay out of view (vanilla's End has no
 * far view, and from below they read as flat slabs).
 */
public final class AxisView implements VerticalView.Policy {
    public static final AxisView INSTANCE = new AxisView();

    /** Blocks over which terrain past a bound fades into the fog. */
    public static final double FADE = 8.0;

    /** The heights each layer's blocks fill (a block at Y covers Y to Y + 1). */
    static final double NETHER_TOP = AxisBands.NETHER_MAX_Y + 1;          // -272
    static final double NETHER_BOTTOM = AxisBands.NETHER_MIN_Y;          // -400
    static final double OVERWORLD_BOTTOM = AxisBands.OVERWORLD_MIN_Y;    // -64
    static final double OVERWORLD_TOP = AxisBands.OVERWORLD_MAX_Y + 1;   // 320
    static final double END_BOTTOM = AxisBands.END_MIN_Y;                // 640
    static final double END_TOP = AxisBands.END_MAX_Y + 1;               // 896

    private AxisView() {}

    @Override
    public VerticalView near(double y) {
        double[] r = range(y);
        return new VerticalView(r[0] - FADE, r[0], r[1], r[1] + FADE);
    }

    @Override
    public VerticalView far(double y) {
        double[] r = range(y);
        // Never the End: hidden from 640 up, fading out over the FADE blocks below.
        double hiddenAbove = Math.min(r[1] + FADE, END_BOTTOM);
        double shownTo = Math.min(r[1], hiddenAbove - FADE);
        double shownFrom = Math.min(r[0], shownTo);
        return new VerticalView(Math.min(r[0] - FADE, shownFrom), shownFrom, shownTo, hiddenAbove);
    }

    /**
     * Camera heights in the upper / lower transitions where the far bound reaches the natural End top (896) or Nether
     * floor (-400), after which it ramps C1-continuously to +/-Infinity by the layer seam so player builds above 896
     * or below -400 never pop in when crossing Y 640 or Y -272.
     */
    private static final double UPPER_RAMP_Y = 560.0;
    private static final double LOWER_RAMP_Y = -220.0;

    /** The heights fully shown to a camera at {@code y}: {bottom, top}. */
    static double[] range(double y) {
        if (y >= END_BOTTOM) return new double[]{END_BOTTOM, Double.POSITIVE_INFINITY};
        if (y <= NETHER_TOP) return new double[]{Double.NEGATIVE_INFINITY, NETHER_TOP};
        if (y > OVERWORLD_TOP) {
            // 0 at the Overworld's top, 1 at the End floor.
            double t = (y - OVERWORLD_TOP) / (END_BOTTOM - OVERWORLD_TOP);
            double bottom = OVERWORLD_BOTTOM + (END_BOTTOM - OVERWORLD_BOTTOM) * t * t;
            double top;
            if (y <= UPPER_RAMP_Y) {
                top = OVERWORLD_TOP + (END_TOP - OVERWORLD_TOP) * ((y - OVERWORLD_TOP) / (UPPER_RAMP_Y - OVERWORLD_TOP));
            } else {
                double slope = (END_TOP - OVERWORLD_TOP) / (UPPER_RAMP_Y - OVERWORLD_TOP);
                double span = END_BOTTOM - UPPER_RAMP_Y;
                double u = (y - UPPER_RAMP_Y) / span;
                top = END_TOP + slope * span * u / (1.0 - u);
            }
            return new double[]{bottom, top};
        }
        if (y < OVERWORLD_BOTTOM) {
            // 0 at the Overworld's floor, 1 at the Nether roof.
            double s = (OVERWORLD_BOTTOM - y) / (OVERWORLD_BOTTOM - NETHER_TOP);
            double top = OVERWORLD_TOP + (NETHER_TOP - OVERWORLD_TOP) * s;
            double bottom;
            if (y >= LOWER_RAMP_Y) {
                bottom = OVERWORLD_BOTTOM + (NETHER_BOTTOM - OVERWORLD_BOTTOM) * ((OVERWORLD_BOTTOM - y) / (OVERWORLD_BOTTOM - LOWER_RAMP_Y));
            } else {
                double slope = (OVERWORLD_BOTTOM - NETHER_BOTTOM) / (OVERWORLD_BOTTOM - LOWER_RAMP_Y);
                double span = LOWER_RAMP_Y - NETHER_TOP;
                double u = (LOWER_RAMP_Y - y) / span;
                bottom = NETHER_BOTTOM - slope * span * u / (1.0 - u);
            }
            return new double[]{bottom, top};
        }
        return new double[]{OVERWORLD_BOTTOM, OVERWORLD_TOP};
    }
}
