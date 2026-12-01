package io.github.pirut.chunks3;

import javax.annotation.Nullable;
import net.minecraft.world.level.Level;

/** Projection for one client level session. All lookups must be nonblocking. */
public interface ClientGeography {
    /** Metres per ground block at (x,z), or NaN to use the engine's ordinary scale. */
    double groundMetresPerBlock(double x, double z);

    /** Geographic coordinates, or null outside the projection. */
    @Nullable Point point(double x, double z);
    record Point(double latitude, double longitude) {}

    int seaLevel();

    /** Blocks per ground metre for the far renderer, retaining Mercator and flat-world defaults. */
    static float hazeScale(@Nullable ClientGeography geography, double equatorialScale, double x, double z) {
        if (geography != null) {
            double metres = geography.groundMetresPerBlock(x, z);
            if (Double.isFinite(metres) && metres > 0) return (float) (1.0 / metres);
        }
        return (float) io.github.pirut.chunks3.far.FarCurve.blocksPerMetre(equatorialScale, z);
    }

    /** The provider for this client level, if its integration has received the projection. */
    static @Nullable ClientGeography of(Level level) {
        if (!level.isClientSide()) return null;
        CubicDimension dimension = Cubic.dimension(level.dimension());
        return dimension == null ? null : dimension.geography(level);
    }
}
