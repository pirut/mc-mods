package io.github.pirut.microcosm.client;

import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.MicroTerrain;
import javax.annotation.Nullable;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Third-person camera and local player in the same coordinates as the rising ground. */
public final class SmallCamera {
    private SmallCamera() {}

    public interface View {
        @Nullable AABB microcosm$model();
    }

    /** The local player's bounds in this frame, shared by the entity renderer and the near pass. */
    public static AABB project(AABB bounds, Vec3 position, Vec3 feet, double lift) {
        return bounds.move(feet.x - position.x, feet.y - position.y + lift, feet.z - position.z);
    }

    public static @Nullable AABB model(Camera camera) {
        return camera.isDetached() && camera instanceof View view ? view.microcosm$model() : null;
    }

    /**
     * During a hand-off the server pins the player to the starting point. Between ticks the rendered feet can
     * be anywhere between that point and the risen surface. Only feet already on the final terrain can take
     * the entire negative camera lift. Keep the player and pivot together, respecting holes and builds.
     */
    public static double lift(Level level, Vec3 feet, double lift, double sink) {
        MicroTerrain terrain = InPlace.terrain(level, feet.x, feet.z);
        if (terrain == null) return lift;
        int scale = MicroSpace.SCALE, x = MicroSpace.small(feet.x), z = MicroSpace.small(feet.z);
        int layer = (int) Math.floor(feet.y), base = MicroSpace.microY(layer);
        int ground = terrain.groundY(MicroSpace.ORIGIN_X + x, z, base + 1);
        if (ground == Integer.MIN_VALUE || ground >= base) return lift;
        int top = layer * scale + InPlace.RELIEF + ground + 1 - base;
        double surface = Math.max(layer, (double) top / scale - sink);
        if (feet.y + lift >= surface) return lift;
        // Stop at the first edit. A mined top lowers the floor, and a tunnel stays underground.
        for (int y = (int) Math.floor((feet.y + lift + sink) * scale); y < top; y++) {
            if (InPlace.changed(level, terrain, x, y, z) != null) {
                return Math.max(lift, (double) y / scale - sink - feet.y);
            }
        }
        return surface - feet.y;
    }

    public static @Nullable Vec3 clip(Level level, Vec3 eye, Vec3 camera) {
        return clip(level, eye, camera, 0);
    }

    /** Follow the vanilla boom, including its existing wall limit. A null result leaves the camera alone. */
    public static @Nullable Vec3 clip(Level level, Vec3 eye, Vec3 camera, double sink) {
        MicroTerrain terrain = InPlace.terrain(level, eye.x, eye.z);
        if (terrain == null) return null;
        try {
            return trace(eye, camera, sink, (x, y, z) -> {
                var state = InPlace.block(level, terrain, x, y, z);
                if (state == null || state.isAir()) return null;
                return state.getVisualShape(EmptyBlockGetter.INSTANCE, new BlockPos(x, y, z), CollisionContext.empty());
            });
        } catch (RuntimeException failure) {
            // Retain vanilla's wall limit if the client cannot sample the terrain during a level change.
            return null;
        }
    }

    interface Obstacles {
        @Nullable VoxelShape at(int x, int y, int z);
    }

    static @Nullable Vec3 trace(Vec3 eye, Vec3 camera, double sink, Obstacles obstacles) {
        int scale = MicroSpace.SCALE;
        Vec3 way = camera.subtract(eye).scale(scale);
        double length = way.length();
        if (length < 1.0E-7) return null;

        // Traverse a local grid. Only the terrain lookup wraps, even when the ray crosses the signed int seam.
        double x = eye.x * scale, z = eye.z * scale;
        int ox = MicroSpace.wrap(x), oz = MicroSpace.wrap(z);
        Vec3 start = new Vec3(x - Math.floor(x), (eye.y + sink) * scale, z - Math.floor(z));
        double limit = length;
        // At walking sizes also trace the eight corners of vanilla's scaled camera clearance box.
        double radius = Math.max(0.1, length * 0.1 / 4);
        int corners = length <= 4 * InPlace.WALKS * scale ? 8 : 0;
        for (int i = -1; i < corners; i++) {
            Vec3 from = i < 0 ? start : start.add((i & 1) == 0 ? radius : -radius,
                    (i & 2) == 0 ? radius : -radius, (i & 4) == 0 ? radius : -radius);
            Vec3 to = from.add(way.scale(limit / length));
            Vec3 hit = BlockGetter.traverseBlocks(from, to, obstacles, (blocks, pos) -> {
                VoxelShape shape = blocks.at(ox + pos.getX(), pos.getY(), oz + pos.getZ());
                if (shape == null) return null;
                var result = shape.clip(from, to, pos);
                if (result == null) return null;
                return result.isInside() ? from : result.getLocation();
            }, blocks -> null);
            if (hit != null) {
                limit = Math.min(limit, from.distanceTo(hit) - 0.01);
                if (limit <= 0) return eye;
            }
        }
        return limit < length ? eye.lerp(camera, limit / length) : null;
    }
}
