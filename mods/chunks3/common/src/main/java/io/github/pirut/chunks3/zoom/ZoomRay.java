package io.github.pirut.chunks3.zoom;

import io.github.pirut.chunks3.far.FarCurve;
import javax.annotation.Nullable;

/**
 * Server-side look-ray march against generated terrain ({@code max(surfaceY, waterY)}), accounting for the clamped
 * {@link FarCurve} visual drop when Earth curvature is active. Runs on a worker thread so the server thread never
 * blocks on surface height queries.
 */
public final class ZoomRay {
    /** Default farthest distance marched, in blocks (16 km). */
    public static final double MAX_REACH = 16_384.0;

    private ZoomRay() {}

    /** Returns {@code max(surfaceY(x, z), waterY(x, z))} for a block column. */
    @FunctionalInterface
    public interface SurfaceLookup {
        int topAt(int x, int z);
    }

    /** Where the look ray meets terrain, in world block coordinates. */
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
        double prevT = 0;
        for (double t = 16; t <= reach; ) {
            double dx = lookX * t, dz = lookZ * t;
            double px = eyeX + dx, py = eyeY + lookY * t, pz = eyeZ + dz;
            double drop = curvature > 0 ? FarCurve.drop(dx, dz, curvature) : 0;
            double effectiveY = py + drop;
            // Looking level or upward while already above the world's highest possible terrain can never hit ground.
            if (lookY >= 0 && effectiveY > highestPossibleY + 64.0) return null;
            int bx = (int) Math.floor(px), bz = (int) Math.floor(pz);
            int ground = surface.topAt(bx, bz);
            if (effectiveY <= ground) {
                double hitT = refine(surface, eyeX, eyeY, eyeZ, lookX, lookY, lookZ, curvature, prevT, t);
                return new Hit(eyeX + lookX * hitT, eyeY + lookY * hitT, eyeZ + lookZ * hitT, hitT);
            }
            prevT = t;
            t += Math.max(8.0, t / 64.0);
        }
        return null;
    }

    private static double refine(SurfaceLookup surface, double eyeX, double eyeY, double eyeZ,
                                 double lookX, double lookY, double lookZ, float curvature,
                                 double lo, double hi) {
        double a = lo, b = hi;
        for (int i = 0; i < 4; i++) {
            double mid = 0.5 * (a + b);
            double dx = lookX * mid, dz = lookZ * mid;
            double py = eyeY + lookY * mid + (curvature > 0 ? FarCurve.drop(dx, dz, curvature) : 0);
            int ground = surface.topAt((int) Math.floor(eyeX + dx), (int) Math.floor(eyeZ + dz));
            if (py <= ground) b = mid;
            else a = mid;
        }
        return b;
    }
}
