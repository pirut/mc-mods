package io.github.pirut.chunks3.zoom;

import io.github.pirut.chunks3.far.FarCurve;
import javax.annotation.Nullable;

/**
 * Server-side look-ray march against generated terrain ({@code max(surfaceY, waterY, skyTopY)} plus optional
 * tree-canopy margin), accounting for the clamped {@link FarCurve} visual drop when Earth curvature is active.
 * Uses clearance-aware adaptive stepping and binary refinement so narrow mountain ridges and peaks remain crisp
 * targets out to the full 397 km far reach. Runs on a worker thread so the server thread never blocks on surface
 * height queries.
 */
public final class ZoomRay {
    /** Default farthest distance marched, in blocks (400 km, covering the full 397 km far reach). */
    public static final double MAX_REACH = 400_000.0;
    /** Vertical clearance below which canopy headroom is consulted and ray steps tighten over ridges. */
    private static final double CANOPY_MARGIN = 24.0;
    private static final double GRAZE_CLEARANCE = 96.0;

    private ZoomRay() {}

    /** Returns {@code max(surfaceY(x, z), waterY(x, z))} (and optionally sky top) for a block column. */
    @FunctionalInterface
    public interface SurfaceLookup {
        int topAt(int x, int z);

        /**
         * Optional canopy/structure headroom above {@link #topAt} when the ray grazes within {@value #CANOPY_MARGIN}
         * blocks of terrain. Default leaves {@code baseTop} unchanged.
         */
        default int canopyAt(int x, int z, int baseTop) { return baseTop; }
    }

    /** Where the look ray meets terrain, in world block coordinates (true uncurved world Y). */
    public record Hit(double x, double y, double z, double distance) {}

    /**
     * Marches from {@code (eyeX, eyeY, eyeZ)} along unit direction {@code (lookX, lookY, lookZ)} up to {@code maxReach}
     * blocks, returning the first terrain hit or null if the ray clears all terrain (e.g. looking at the sky).
     */
    @Nullable
    public static Hit march(SurfaceLookup surface, double eyeX, double eyeY, double eyeZ,
                            double lookX, double lookY, double lookZ, float curvature,
                            double maxReach, int highestPossibleY) {
        if (!Double.isFinite(eyeX) || !Double.isFinite(eyeY) || !Double.isFinite(eyeZ)
                || !Double.isFinite(lookX) || !Double.isFinite(lookY) || !Double.isFinite(lookZ)
                || !(maxReach > 0)) {
            return null;
        }
        double reach = Math.min(maxReach, MAX_REACH);
        double hSpeed = Math.hypot(lookX, lookZ);
        double prevT = 0;
        for (double t = 16; t <= reach; ) {
            double dx = lookX * t, dz = lookZ * t;
            double px = eyeX + dx, py = eyeY + lookY * t, pz = eyeZ + dz;
            double drop = curvature > 0 ? FarCurve.drop(dx, dz, curvature) : 0;
            double effectiveY = py + drop;
            // Looking level/upward (or curving upward past Earth's horizon) above the world's highest possible terrain can never hit ground.
            double hDist = hSpeed * t;
            double slopeY = lookY + (curvature > 0 && hDist > FarCurve.FLAT ? 2.0 * curvature * (hDist - FarCurve.FLAT) * hSpeed : 0.0);
            if (slopeY >= 0 && effectiveY > highestPossibleY + 64.0) return null;
            int bx = (int) Math.floor(px), bz = (int) Math.floor(pz);
            int ground = surface.topAt(bx, bz);
            if (effectiveY <= ground + CANOPY_MARGIN) {
                ground = Math.max(ground, surface.canopyAt(bx, bz, ground));
            }
            if (effectiveY <= ground) {
                double hitT = refine(surface, eyeX, eyeY, eyeZ, lookX, lookY, lookZ, curvature, prevT, t);
                double hitDx = lookX * hitT, hitDz = lookZ * hitT;
                double hitDrop = curvature > 0 ? FarCurve.drop(hitDx, hitDz, curvature) : 0;
                return new Hit(eyeX + hitDx, eyeY + lookY * hitT + hitDrop, eyeZ + hitDz, hitT);
            }
            double clearance = effectiveY - ground;
            double baseStep = effectiveY > highestPossibleY + 32.0
                    ? Math.max(8.0, Math.min(256.0, t / 128.0))
                    : Math.max(4.0, Math.min(64.0, t / 256.0));
            double step = clearance < GRAZE_CLEARANCE
                    ? Math.max(4.0, Math.min(baseStep, clearance * 0.5))
                    : baseStep;
            prevT = t;
            t += step;
        }
        return null;
    }

    private static double refine(SurfaceLookup surface, double eyeX, double eyeY, double eyeZ,
                                 double lookX, double lookY, double lookZ, float curvature,
                                 double lo, double hi) {
        double a = lo, b = hi;
        for (int i = 0; i < 10 && b - a > 0.5; i++) {
            double mid = 0.5 * (a + b);
            double dx = lookX * mid, dz = lookZ * mid;
            double py = eyeY + lookY * mid + (curvature > 0 ? FarCurve.drop(dx, dz, curvature) : 0);
            int bx = (int) Math.floor(eyeX + dx), bz = (int) Math.floor(eyeZ + dz);
            int ground = surface.topAt(bx, bz);
            if (py <= ground + CANOPY_MARGIN) {
                ground = Math.max(ground, surface.canopyAt(bx, bz, ground));
            }
            if (py <= ground) b = mid;
            else a = mid;
        }
        return b;
    }
}
