package io.github.pirut.microcosm;

import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.microcosm.gen.MicroGenerator;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The entire landing search, including headroom, support and a margin for neighbouring collision shapes. */
final class TravelSite {
    enum Search {
        ENTRY(3, 4, InPlace.RELIEF + 2), GROW(1, 2, 1), CROSS(3, 8, 8), RETURN(2, 3, 2), SPAWN(6, 12, 12);

        final int radius, down, up;
        Search(int radius, int down, int up) {
            this.radius = radius;
            this.down = down;
            this.up = up;
        }
    }

    final Vec3 at;
    final Search search;
    private final long[] keys;
    private static final double EPS = 1.0E-6;

    static @Nullable TravelSite inSlot(Slots slots, Slots.Slot slot, double x, double y, double z, Search search) {
        // Both the landing request and the first view after teleport can cross a seam before the next player
        // tick. An unmapped cube generates as air and stays loaded even after the slot is assigned.
        if (!slots.prepareView(slot, Mth.floor(x), Mth.floor(z))) return null;
        return new TravelSite(new Vec3(slot.toRealX(x), slot.toRealY(y), slot.toRealZ(z)), search);
    }

    TravelSite(Vec3 at, Search search) {
        this.at = at;
        this.search = search;
        int pad = search.radius + 3;
        int x0 = Mth.floor(at.x - pad) >> 4, x1 = Mth.floor(at.x + pad) >> 4;
        int z0 = Mth.floor(at.z - pad) >> 4, z1 = Mth.floor(at.z + pad) >> 4;
        int y0 = Math.max(CubeWorld.MIN_Y, Mth.floor(at.y) - search.down - 3) >> 4;
        int y1 = Math.min(CubeWorld.MAX_Y, Mth.floor(at.y) + search.up + 4) >> 4;
        keys = new long[(x1 - x0 + 1) * (z1 - z0 + 1) * Math.max(0, y1 - y0 + 1)];
        int i = 0;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++)
            for (int y = y0; y <= y1; y++) keys[i++] = CubeKey.pack(x, y, z);
    }

    // keepFor asks the workers for missing cubes too. Unlike readyAround, it can cover the full
    // relief of a block and never asks for non-existent cubes beyond either end of a vertical slot.
    void request(ServerCubeWorld world, int ticks) {
        world.keepFor(this, ticks, keys);
    }

    boolean ready(ServerCubeWorld world) {
        return ready(key -> world.cube(key) != null);
    }

    boolean ready(LongPredicate loaded) {
        for (long key : keys) if (!loaded.test(key)) return false;
        return keys.length != 0;
    }

    boolean clearAt(ServerPlayer player, Vec3 feet, double scale) {
        ServerLevel level = player.serverLevel();
        return level.getWorldBorder().getDistanceToBorder(feet.x, feet.z) >= 0.3 * scale
                && clear(level, body -> level.noCollision(player, body), feet, scale);
    }

    @Nullable Vec3 find(ServerPlayer player, boolean flying) {
        ServerLevel level = player.serverLevel();
        return find(level, body -> level.getWorldBorder().getDistanceToBorder(body.getCenter().x, body.getCenter().z) >= 0.3
                && level.noCollision(player, body), flying, Microcosm.generator(level));
    }

    /** Recheck a previously chosen landing. A newly opened hole is as unsafe as a newly closed roof. */
    boolean stillSafe(ServerPlayer player, Vec3 feet, boolean flying) {
        ServerLevel level = player.serverLevel();
        return (flying || Math.abs(surface(level, feet.x, feet.z, Microcosm.generator(level)) - feet.y) < EPS)
                && clearAt(player, feet, 1);
    }

    @Nullable Vec3 find(BlockGetter level, Predicate<AABB> free, boolean flying) {
        return find(level, free, flying, null);
    }

    @Nullable Vec3 find(BlockGetter level, Predicate<AABB> free, boolean flying, @Nullable MicroGenerator generator) {
        if (flying && clear(level, free, at)) return at;
        Vec3 best = null;
        double nearest = Double.POSITIVE_INFINITY;
        // Small adjustments beside a normal wall. For the real cubes try the exact point, then
        // the centres of nearby columns so a foot straddling two heights can settle on one.
        boolean fine = search == Search.GROW;
        int steps = fine ? 8 : search.radius;
        for (int ring = 0; ring <= steps; ring++) {
            for (int dx = -ring; dx <= ring; dx++) for (int dz = -ring; dz <= ring; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                double x = fine ? at.x + dx / 8.0 : Mth.floor(at.x) + dx + 0.5;
                double z = fine ? at.z + dz / 8.0 : Mth.floor(at.z) + dz + 0.5;
                if (!fine && ring == 0) {
                    Vec3 exact = new Vec3(at.x, surface(level, at.x, at.z, generator), at.z);
                    if (clear(level, free, exact)) return exact;
                }
                double horizontal = Mth.square(x - at.x) + Mth.square(z - at.z);
                if (horizontal >= nearest || horizontal > Mth.square(search.radius)) continue;
                double y = surface(level, x, z, generator);
                double distance = horizontal + Mth.square(y - at.y);
                if (!(distance < nearest)) continue;
                Vec3 feet = new Vec3(x, y, z);
                if (clear(level, free, feet)) {
                    nearest = distance;
                    best = feet;
                }
            }
        }
        return best;
    }

    /**
     * Follow contiguous ground up from the mapped point, or look down to the first surface.
     * Once there is air over it we must fit under any roof there. Never climb through that roof
     * to stand on its top, or look through an unsafe floor for a cave underneath.
     */
    private double surface(BlockGetter level, double x, double z, @Nullable MicroGenerator generator) {
        int start = Mth.floor(at.y);
        // Standing on a full-size leaf maps to the hollow space below its raised crown.
        // Check the actual block at the predicted surface. Never scan up through air for a roof.
        if (search == Search.ENTRY && generator != null && MicroSpace.local(start) == 0 && Math.abs(at.y - start) < EPS) {
            int floor = generator.crownFloor(Mth.floor(x), start, Mth.floor(z));
            if (floor > start && CubeWorld.inRange(floor)) {
                double height = top(level, x, floor, z);
                return height <= at.y + search.up + EPS ? height : Double.NaN;
            }
        }
        double top = Double.NaN;
        for (int y = start; y <= start + search.up && CubeWorld.inRange(y); y++) {
            double height = top(level, x, y, z);
            if (height == Double.POSITIVE_INFINITY) return Double.NaN;
            if (!(height > y)) break;
            top = height;
            if (height < y + 1 - EPS) break;
        }
        if (Double.isNaN(top)) {
            for (int y = start - 1; y >= start - search.down - 1 && CubeWorld.inRange(y); y--) {
                top = top(level, x, y, z);
                if (!Double.isNaN(top)) break;
            }
        }
        return top >= at.y - search.down - EPS && top <= at.y + search.up + EPS ? top : Double.NaN;
    }

    private static double top(BlockGetter level, double x, int y, double z) {
        BlockPos pos = BlockPos.containing(x, y, z);
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) return Double.NaN;
        if (unsafe(state)) return Double.POSITIVE_INFINITY;
        var shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) return Double.NaN;
        double u = x - pos.getX(), v = z - pos.getZ(), height = 0;
        for (AABB part : shape.toAabbs()) {
            if (u >= part.minX && u < part.maxX && v >= part.minZ && v < part.maxZ) height = Math.max(height, part.maxY);
        }
        return height > 0 ? y + height : Double.NaN;
    }

    private static boolean clear(BlockGetter level, Predicate<AABB> free, Vec3 feet) {
        return clear(level, free, feet, 1);
    }

    private static boolean clear(BlockGetter level, Predicate<AABB> free, Vec3 feet, double scale) {
        double half = 0.3 * scale, height = 1.8 * scale;
        if (!Double.isFinite(feet.y) || feet.y < CubeWorld.MIN_Y || feet.y + height > CubeWorld.MAX_Y + 1.0) return false;
        AABB body = new AABB(feet.x - half, feet.y, feet.z - half, feet.x + half, feet.y + height, feet.z + half).deflate(EPS);
        if (!free.test(body)) return false;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(body.minX, body.minY, body.minZ),
                BlockPos.containing(body.maxX, body.maxY, body.maxZ))) {
            if (unsafe(level.getBlockState(pos))) return false;
        }
        return true;
    }

    private static boolean unsafe(BlockState state) {
        return !state.getFluidState().isEmpty() || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.WITHER_ROSE);
    }
}
