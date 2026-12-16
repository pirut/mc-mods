package io.github.pirut.microcosm;

import io.github.pirut.microcosm.gen.MicroTerrain;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Where a small thing in flight meets the small world. The game looks along a flying thing's path for its own blocks
 * only, so a small snowball or arrow would pass through the small ground and stop on the full-size block under it.
 */
public final class SmallShots {
    private SmallShots() {}

    /** The size of the creature leaving experience behind just now (the server's thread only): one when none small is. */
    public static float leaving = 1.0F;

    /** The first point of this tick's flight that is inside a solid small block, or null when the way is clear. */
    public static @Nullable Vec3 hit(Entity shot) {
        if (Sized.of(shot) > InPlace.WALKS) return null;
        MicroTerrain terrain = InPlace.terrain(shot.level(), shot.getX(), shot.getZ());
        if (terrain == null) return null;
        Vec3 from = shot.position(), by = shot.getDeltaMovement();
        int scale = MicroSpace.SCALE;
        int steps = Mth.clamp((int) Math.ceil(by.length() * scale * 2), 1, 96);
        try {
            for (int i = 0; i <= steps; i++) {
                double t = (double) i / steps;
                double x = from.x + by.x * t, y = from.y + by.y * t, z = from.z + by.z * t;
                if (InPlace.solid(shot.level(), terrain, MicroSpace.small(x), Mth.floor(y * scale), MicroSpace.small(z))) {
                    // Just outside the block, on the side it came from.
                    double back = i == 0 ? 0 : (double) (i - 1) / steps;
                    return new Vec3(from.x + by.x * back, from.y + by.y * back, from.z + by.z * back);
                }
            }
        } catch (RuntimeException failure) {
            return null;
        }
        return null;
    }

    /** Whether a small thing lies against a solid small block: an arrow stuck in the small ground stays stuck. */
    public static boolean held(Entity shot) {
        if (Sized.of(shot) > InPlace.WALKS) return false;
        MicroTerrain terrain = InPlace.terrain(shot.level(), shot.getX(), shot.getZ());
        if (terrain == null) return false;
        int scale = MicroSpace.SCALE;
        int ix = MicroSpace.small(shot.getX()), iy = Mth.floor(shot.getY() * scale), iz = MicroSpace.small(shot.getZ());
        try {
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                if (InPlace.solid(shot.level(), terrain, ix + dx, iy + dy, iz + dz)) return true;
            }
        } catch (RuntimeException failure) {
            return false;
        }
        return false;
    }
}
