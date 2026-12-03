package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.far.FarCurve;

/**
 * The Earth's curve, for the eye only: high above the ground, far terrain and its water are drawn
 * dropping away from the camera as they would on a globe of the Earth's mean radius. The world
 * itself stays flat, and so do its collisions and saves. On unless
 * {@code -Dchunks3.far.curvature=false}, and never under a shader pack, whose own water and
 * positions would no longer meet far terrain's.
 */
final class EarthView {
    static final boolean ENABLED = !"false".equals(System.getProperty("chunks3.far.curvature"));
    /** The Earth's mean radius, in meters (see {@link FarCurve}, where the curve's math lives for both sides). */
    static final double RADIUS = FarCurve.RADIUS;
    /** How far around the camera, in blocks, the ground stays flat; the drop starts from nothing at its edge. */
    static final double FLAT = FarCurve.FLAT;
    /**
     * The widest flat water face drawn under curvature, in blocks. Its corners follow the curve and
     * its middle does not: a 1,024-block face's diagonal sags at most about 4.2 cm below it.
     */
    static final int WATER_GRID = 1024;

    private EarthView() {}

    /**
     * Whether far water is meshed cut at {@link #WATER_GRID}, for the curve: not under a shader pack,
     * which never curves. A pack coming or going meshes far water again (see FarRenderer#shadersChanged).
     */
    static boolean cutsWater(boolean shaderPack) { return ENABLED && !shaderPack; }

    /**
     * The drop per square block past {@link #FLAT}, for a camera this high above the ground: none up
     * to 1,500 blocks, the Earth's own by 6,000, and none under a shader pack.
     */
    static float curvature(double heightAboveGround, double blocksPerMetre, boolean shaderPack) {
        return FarCurve.curvature(heightAboveGround, blocksPerMetre, shaderPack);
    }

    /** The Earth's own drop per square block: d²/2R metres at d metres, where both are blocksPerMetre times as many blocks. */
    static float full(double blocksPerMetre) { return FarCurve.full(blocksPerMetre); }

    /** How far below its flat place a point this far across from the camera is drawn, in blocks. */
    static double drop(double x, double z, float curvature) { return FarCurve.drop(x, z, curvature); }

    /**
     * How far below its flat place a box's farthest corner from a camera at (camX, camZ), or anywhere
     * within {@code grow} blocks of it, is drawn: the most any of the box drops, for culling it.
     */
    static double drop(double minX, double maxX, double minZ, double maxZ, double camX, double camZ, double grow, float curvature) {
        if (curvature == 0) return 0;
        return drop(Math.max(Math.abs(minX - camX), Math.abs(maxX - camX)) + grow,
                Math.max(Math.abs(minZ - camZ), Math.abs(maxZ - camZ)) + grow, curvature);
    }
}
