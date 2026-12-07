package io.github.pirut.chunks3;

/**
 * The heights of terrain a camera sees, for a dimension stacked from layers that should each look like a world of
 * their own from inside (see {@link CubicDimension#verticalView}). Terrain between {@link #shownFrom} and
 * {@link #shownTo} is drawn as usual. Below {@link #shownFrom} it fades into the fog colour, down to
 * {@link #hiddenBelow}, under which it is not drawn at all. Above {@link #shownTo} it fades the same way up to
 * {@link #hiddenAbove}. The sky or fog behind shows where nothing is drawn.
 *
 * <p>World block heights; infinite bounds are allowed. {@code hiddenBelow <= shownFrom <= shownTo <= hiddenAbove}.
 */
public record VerticalView(double hiddenBelow, double shownFrom, double shownTo, double hiddenAbove) {
    /** Everything shown: the default for a dimension with no policy. */
    public static final VerticalView ALL = new VerticalView(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY,
            Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);

    public VerticalView {
        if (Double.isNaN(hiddenBelow) || Double.isNaN(shownFrom) || Double.isNaN(shownTo) || Double.isNaN(hiddenAbove)
                || hiddenBelow > shownFrom || shownFrom > shownTo || shownTo > hiddenAbove) {
            throw new IllegalArgumentException("A vertical view needs hiddenBelow <= shownFrom <= shownTo <= hiddenAbove, not "
                    + hiddenBelow + ", " + shownFrom + ", " + shownTo + ", " + hiddenAbove);
        }
    }

    /** Shown from {@code from} to {@code to}, fading out over {@code fade} blocks past each. */
    public static VerticalView between(double from, double to, double fade) {
        return new VerticalView(from - fade, from, to, to + fade);
    }

    /**
     * The policy a dimension sets: the view for a camera at a height, for the near cubes and for the far terrain. The
     * far view defaults to the near one. Called on the render thread every frame, so keep it cheap; it must change
     * smoothly with the camera's height, or terrain pops in and out as the camera moves.
     */
    @FunctionalInterface
    public interface Policy {
        VerticalView near(double cameraY);

        default VerticalView far(double cameraY) { return near(cameraY); }
    }

    /** Whether it shows every height (no fading or hiding anywhere). */
    public boolean all() {
        return hiddenBelow == Double.NEGATIVE_INFINITY && shownFrom == Double.NEGATIVE_INFINITY
                && shownTo == Double.POSITIVE_INFINITY && hiddenAbove == Double.POSITIVE_INFINITY;
    }

    /** How much of the terrain at a height shows: 1 inside the shown range, 0 where it is hidden, linear between. */
    public double seen(double y) {
        if (y <= hiddenBelow || y >= hiddenAbove) return 0.0;
        double below = y >= shownFrom ? 1.0 : (y - hiddenBelow) / (shownFrom - hiddenBelow);
        double above = y <= shownTo ? 1.0 : (hiddenAbove - y) / (hiddenAbove - shownTo);
        return Math.min(below, above);
    }

    /** Whether any of the heights from {@code minY} to {@code maxY} shows at all. */
    public boolean anySeen(double minY, double maxY) {
        return maxY > hiddenBelow && minY < hiddenAbove;
    }
}
