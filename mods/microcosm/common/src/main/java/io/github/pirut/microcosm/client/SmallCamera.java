package io.github.pirut.microcosm.client;

import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.MicroTerrain;
import javax.annotation.Nullable;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A small player's third-person camera stops at the small world's blocks, as the game's stops at its own: the game only
 * knows its own blocks, so behind or in front of a small player it would sit inside the small ground and show a wall
 * of dirt.
 */
public final class SmallCamera {
    private SmallCamera() {}

    /** Where the camera may be, coming from the eye towards where the game put it; null to leave it where it is. */
    public static @Nullable Vec3 clip(Level level, Vec3 eye, Vec3 camera) {
        return clip(level, eye, camera, 0);
    }

    /**
     * The same, while the small world is drawn {@code sink} blocks below where it will stand (still rising, the player
     * shrinking): its blocks are met where they are seen.
     */
    public static @Nullable Vec3 clip(Level level, Vec3 eye, Vec3 camera, double sink) {
        MicroTerrain terrain = InPlace.terrain(level);
        if (terrain == null) return null;
        Vec3 way = camera.subtract(eye);
        double length = way.length();
        if (length < 1.0E-7) return null;
        double scale = MicroSpace.SCALE, step = Math.max(0.2 / scale, length / 600), margin = 0.5 / scale;
        try {
            for (double d = step; d <= length + margin; d += step) {
                Vec3 at = eye.add(way.scale(d / length));
                if (InPlace.solid(level, terrain, (int) Math.floor(at.x * scale), (int) Math.floor((at.y + sink) * scale), (int) Math.floor(at.z * scale))) {
                    return eye.add(way.scale(Math.max(0, d - margin) / length));
                }
            }
        } catch (RuntimeException failure) {
            return null;
        }
        return null;
    }
}
