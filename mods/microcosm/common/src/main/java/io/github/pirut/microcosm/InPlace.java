package io.github.pirut.microcosm;

import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.MicroGenerator;
import io.github.pirut.microcosm.gen.MicroTerrain;
import io.github.pirut.microcosm.gen.Profile;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The small world where it is: on the blocks of the normal world, 128 times smaller. A small player never leaves
 * the spot they shrank on. The ground, the trees and the rest of a block's small world stand on the block's top, and
 * are solid to anyone small enough to walk on them.
 *
 * <p>A place of the small world is counted in small blocks from the normal world's own origin: small block
 * {@code (ix, iy, iz)} is the 1/128-block cube whose low corner is at {@code (ix, iy, iz) / 128}.
 */
public final class InPlace {
    private InPlace() {}

    /** The size of a small player. */
    public static final double SMALL = 1.0 / MicroSpace.SCALE;
    /** Anything this size or smaller walks on the small world; anything bigger walks through it. */
    public static final double WALKS = 1.0 / 32;
    /** How many small blocks the small ground stands up from a block's top at the most. */
    public static final int RELIEF = Profile.DEEPEST;
    private static final int SHIFT = Integer.numberOfTrailingZeros(MicroSpace.SCALE), MASK = MicroSpace.SCALE - 1;

    /** The client's own terrain for the level it is in, set by the client; null where it has none. */
    public static volatile Function<Level, MicroTerrain> clientTerrain = level -> null;

    /** The small world's terrain for a level, or null where it has none. */
    public static @Nullable MicroTerrain terrain(Level level) {
        if (level instanceof ServerLevel server) {
            MicroGenerator generator = Microcosm.generator(server);
            return generator == null ? null : generator.terrain();
        }
        return clientTerrain.apply(level);
    }

    /** Whether a small block is solid. Only in the open: inside a block of the normal world there is no small world. */
    public static boolean solid(MicroTerrain terrain, int ix, int iy, int iz) {
        int bx = ix >> SHIFT, by = iy >> SHIFT, bz = iz >> SHIFT, ly = iy & MASK;
        if (!MicroSpace.covers(bx, by, bz) || !MicroSpace.covers(bx, by - 1, bz)) return false;
        Cells cells = terrain.cells();
        Cells.Kind kind = cells.at(bx, by, bz).kind();
        if (kind != Cells.Kind.AIR && kind != Cells.Kind.PLANT) return false;
        if (ly < RELIEF) {
            // The ground of the block underneath, standing up from its top.
            Cells.Cell below = cells.at(bx, by - 1, bz);
            if (below.kind() != Cells.Kind.SOLID || !below.openTop() || below.profile() == null) return false;
        }
        return terrain.at(MicroSpace.microX(bx) + (ix & MASK), MicroSpace.microY(by) + ly - RELIEF, MicroSpace.microZ(bz) + (iz & MASK), false).blocksMotion();
    }

    /** What an entity moving through a box can run into, with the small world's blocks added for one small enough. */
    public static List<VoxelShape> shapes(Entity entity, AABB box, List<VoxelShape> others) {
        if (!(entity instanceof LivingEntity living) || living.getScale() > WALKS) return others;
        MicroTerrain terrain = terrain(entity.level());
        if (terrain == null) return others;
        int scale = MicroSpace.SCALE;
        int x0 = (int) Math.floor(box.minX * scale), y0 = (int) Math.floor(box.minY * scale), z0 = (int) Math.floor(box.minZ * scale);
        int x1 = (int) Math.floor(box.maxX * scale), y1 = (int) Math.floor(box.maxY * scale), z1 = (int) Math.floor(box.maxZ * scale);
        if ((long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > 32_768) return others;
        List<VoxelShape> all = null;
        try {
            for (int ix = x0; ix <= x1; ix++) for (int iz = z0; iz <= z1; iz++) for (int iy = y0; iy <= y1; iy++) {
                if (!solid(terrain, ix, iy, iz)) continue;
                if (all == null) all = new ArrayList<>(others);
                all.add(Shapes.create((double) ix / scale, (double) iy / scale, (double) iz / scale,
                        (double) (ix + 1) / scale, (double) (iy + 1) / scale, (double) (iz + 1) / scale));
            }
        } catch (RuntimeException failure) {
            return others;
        }
        return all == null ? others : all;
    }

    /** The height to stand at in a spot: on the highest small block at or a little over the feet, or where the feet are. */
    public static double floor(MicroTerrain terrain, double x, double y, double z) {
        int scale = MicroSpace.SCALE;
        int ix = (int) Math.floor(x * scale), iz = (int) Math.floor(z * scale), feet = (int) Math.floor(y * scale);
        for (int iy = feet + RELIEF + 2; iy >= feet - 2; iy--) {
            if (solid(terrain, ix, iy, iz)) return (double) (iy + 1) / scale;
        }
        return y;
    }
}
