package io.github.pirut.chunks3.far;

import io.github.pirut.chunks3.util.Java17;

/**
 * The Earth's curve as far terrain draws it, as plain math both sides can use: the client draws with it (see the
 * client's {@code EarthView}), and a server checking what a player could see from where they are (zoom patches) needs
 * the same drop. The world itself stays flat; this is only where things are drawn.
 */
public final class FarCurve {
    /** The Earth's mean radius, in metres. */
    public static final double RADIUS = 6_371_000;
    /** Web Mercator's equatorial radius, in metres (matches {@code FarRenderer.SPHERE_RADIUS}). */
    public static final double MERCATOR_RADIUS = 6_378_137.0;
    /** How far around the camera, in blocks, the ground stays flat; the drop starts from nothing at its edge. */
    public static final double FLAT = 2_000;

    private FarCurve() {}

    /**
     * Blocks per ground metre at block Z for a Web Mercator world of {@code metresPerBlock} at the equator;
     * 1 for flat worlds ({@code metresPerBlock <= 0}).
     */
    public static double blocksPerMetre(double metresPerBlock, double z) {
        return metresPerBlock > 0 && Double.isFinite(metresPerBlock) && Double.isFinite(z)
                ? Math.cosh(z * metresPerBlock / MERCATOR_RADIUS) / metresPerBlock : 1.0;
    }

    /**
     * The drop per square block past {@link #FLAT}, for a camera this high above the ground: none up to 1,500 blocks,
     * the Earth's own by 6,000, and none under a shader pack.
     */
    public static float curvature(double heightAboveGround, double blocksPerMetre, boolean shaderPack) {
        if (shaderPack || !Double.isFinite(heightAboveGround) || !(blocksPerMetre > 0)) return 0;
        double t = Java17.clamp((heightAboveGround - 1500) / 4500, 0, 1);
        return (float) (t * t * (3 - 2 * t)) * full(blocksPerMetre);
    }

    /**
     * Clamps a client-reported curvature to what a camera at {@code heightAboveGround} in a world with
     * {@code blocksPerMetre} could legitimately have ({@code [0, curvature(heightAboveGround, blocksPerMetre, false)]}).
     */
    public static float clamp(float requested, double heightAboveGround, double blocksPerMetre) {
        if (!Float.isFinite(requested) || requested <= 0) return 0;
        float max = curvature(heightAboveGround, blocksPerMetre, false);
        return Math.min(requested, max);
    }

    /** The Earth's own drop per square block: d²/2R metres at d metres, where both are blocksPerMetre times as many blocks. */
    public static float full(double blocksPerMetre) { return (float) (1 / (2 * RADIUS * blocksPerMetre)); }

    /** How far below its flat place a point this far across from the camera is drawn, in blocks. */
    public static double drop(double x, double z, float curvature) {
        double r = Math.max(0, Math.hypot(x, z) - FLAT);
        return curvature * r * r;
    }
}
