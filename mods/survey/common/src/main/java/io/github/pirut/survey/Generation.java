package io.github.pirut.survey;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntBinaryOperator;

/**
 * Builds sites into Earth's terrain as it is generated, so a player who arrives sees the site from the first frame
 * instead of watching the ground load and then change. Only a site's shapes are built this way; its structures,
 * lecterns and shelves are still placed once the ground is loaded (see {@link Placer}).
 *
 * <p>A site is built this way when it stands on its own (no anchor) and is always there (no {@code after} date and
 * no finds to wait on), and it comes from a datapack, so every cube is made the same way each time it is generated.
 */
public final class Generation {
    /** Each generated site's base in each level, once its ground is known; cleared on reload. */
    private static final Map<String, BlockPos> BASES = new ConcurrentHashMap<>();
    /** Each site's reach relative to its base: {minX, minY, minZ, maxX, maxY, maxZ}; keyed by id, checked by identity. */
    private static final Map<String, Extent> EXTENTS = new ConcurrentHashMap<>();

    /** A site's reach and the blocks of each of its shapes (by step), worked out once. */
    private record Extent(Discrepancy point, int[] box, List<List<BlockState>> blocks) {
    }

    private Generation() {
    }

    public static void reset() {
        BASES.clear();
        EXTENTS.clear();
    }

    /** Asks Earth Platform to run {@link #decorate} on every cube it generates. */
    public static void register() {
        if (Earth.decorateCubes(Generation::decorate)) Survey.LOG.info("Sites will be built into Earth's terrain as it generates");
    }

    /** Whether this point's shapes are built as its ground generates (when Earth Platform can do that). */
    public static boolean generated(Discrepancy d) {
        return d.kind() == Discrepancy.Kind.SITE && d.anchor() == null && d.conditions().after() == null
                && d.conditions().found().isEmpty() && Discrepancies.isLocal(d);
    }

    /**
     * A generated site's base: the block above the generated ground at its latitude and longitude, or at its
     * elevation; null while the ground is not known. The same answer whoever asks, so the runtime and the cube
     * workers agree.
     */
    static @Nullable BlockPos base(Level level, Discrepancy d, IntBinaryOperator groundY) {
        String key = level.dimension().location() + "|" + d.id();
        BlockPos known = BASES.get(key);
        if (known != null) return known;
        double[] xz = Earth.toBlock(level, d.latitude(), d.longitude());
        if (xz == null) return null;
        int x = (int) Math.floor(xz[0]), z = (int) Math.floor(xz[1]);
        int y;
        if (d.elevation().isPresent()) {
            y = Earth.seaLevel(level) + (int) Math.round(d.elevation().getAsDouble());
        } else {
            int ground = groundY.applyAsInt(x, z);
            if (ground == Integer.MIN_VALUE) return null;
            y = ground + 1;
        }
        BlockPos base = new BlockPos(x, y, z);
        BASES.put(key, base);
        return base;
    }

    private static Extent extent(Discrepancy d) {
        Extent e = EXTENTS.get(d.id());
        if (e != null && e.point() == d) return e;
        List<List<BlockState>> blocks = new ArrayList<>();
        for (Site.Step step : d.steps()) blocks.add(step instanceof Site.Shape s ? s.blocks() : List.of());
        int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (Site.Step step : d.steps()) {
            if (!(step instanceof Site.Shape s)) continue;
            BlockPos lo = s.min(), hi = s.max();
            box[0] = Math.min(box[0], lo.getX());
            box[1] = Math.min(box[1], s.fillBelow() ? lo.getY() - Site.MAX_REACH : lo.getY());
            box[2] = Math.min(box[2], lo.getZ());
            box[3] = Math.max(box[3], hi.getX());
            box[4] = Math.max(box[4], hi.getY());
            box[5] = Math.max(box[5], hi.getZ());
        }
        e = new Extent(d, box, List.copyOf(blocks));
        EXTENTS.put(d.id(), e);
        return e;
    }

    /** One cube's blocks, by position in the cube (0 to 15 on each axis). */
    interface Cube {
        BlockState get(int x, int y, int z);

        void set(int x, int y, int z, BlockState state);
    }

    /** Lays the shapes of every generated site that reach into this cube, in step order. */
    static void decorate(ServerLevel level, int cubeX, int cubeY, int cubeZ, LevelChunkSection section, List<CompoundTag> blockEntities,
                         IntBinaryOperator groundY) {
        Cube cube = new Cube() {
            @Override
            public BlockState get(int x, int y, int z) {
                return section.getBlockState(x, y, z);
            }

            @Override
            public void set(int x, int y, int z, BlockState state) {
                section.setBlockState(x, y, z, state, false);
            }
        };
        for (Discrepancy d : Discrepancies.local()) {
            if (!generated(d)) continue;
            BlockPos base = base(level, d, groundY);
            if (base != null) decorate(d, base, cubeX, cubeY, cubeZ, cube, groundY);
        }
    }

    /** Lays one site's shapes that reach into this cube, in step order. */
    static void decorate(Discrepancy d, BlockPos base, int cubeX, int cubeY, int cubeZ, Cube cube, IntBinaryOperator groundY) {
        int x0 = cubeX << 4, y0 = cubeY << 4, z0 = cubeZ << 4;
        Extent e = extent(d);
        int[] box = e.box();
        if (box[0] > box[3]) return; // no shapes
        if (base.getX() + box[3] < x0 || base.getX() + box[0] > x0 + 15
                || base.getY() + box[4] < y0 || base.getY() + box[1] > y0 + 15
                || base.getZ() + box[5] < z0 || base.getZ() + box[2] > z0 + 15) return;
        List<Site.Step> steps = d.steps();
        for (int k = 0; k < steps.size(); k++) {
            if (steps.get(k) instanceof Site.Shape s) lay(e, k, s, base, x0, y0, z0, cube, groundY);
        }
    }

    /** The same blocks {@link Site.Job} lays for a shape, for the part of it inside one cube. */
    private static void lay(Extent e, int k, Site.Shape s, BlockPos base, int x0, int y0, int z0, Cube section,
                    IntBinaryOperator groundY) {
        BlockPos lo = base.offset(s.min()), hi = base.offset(s.max());
        int ax = Math.max(x0, lo.getX()), bx = Math.min(x0 + 15, hi.getX());
        int az = Math.max(z0, lo.getZ()), bz = Math.min(z0 + 15, hi.getZ());
        if (ax > bx || az > bz) return;
        List<BlockState> blocks = e.blocks().get(k);
        int ay = Math.max(y0, lo.getY()), by = Math.min(y0 + 15, hi.getY());
        for (int wx = ax; wx <= bx; wx++) {
            for (int wz = az; wz <= bz; wz++) {
                for (int wy = ay; wy <= by; wy++) {
                    if (!s.contains(wx - base.getX(), wy - base.getY(), wz - base.getZ())) continue;
                    if (s.decay() > 0 && Site.noise(wx, wy, wz, 1) < s.decay()) continue;
                    if (s.mode() == Site.Mode.REPLACE_SOLID && section.get(wx & 15, wy & 15, wz & 15).isAir()) continue;
                    section.set(wx & 15, wy & 15, wz & 15, pick(blocks, wx, wy, wz));
                }
                if (s.fillBelow() && lo.getY() > y0) fillBelow(e, k, s, base, lo.getY(), wx, wz, y0, section, groundY, blocks);
            }
        }
    }

    /**
     * Fills a column under a shape's lowest row down to whatever is solid there, as a built site does: through air
     * and water, stopping at the ground or at anything solid an earlier step laid.
     */
    private static void fillBelow(Extent e, int k, Site.Shape s, BlockPos base, int bottom, int wx, int wz, int y0,
                                  Cube section, IntBinaryOperator groundY, List<BlockState> blocks) {
        int rx = wx - base.getX(), rz = wz - base.getZ(), ry = bottom - base.getY();
        if (!s.contains(rx, ry, rz)) return;
        if (s.decay() > 0 && Site.noise(wx, bottom, wz, 1) < s.decay()) return;
        if (s.mode() == Site.Mode.REPLACE_SOLID) return; // can't tell from here whether its bottom row was laid
        int ground = groundY.applyAsInt(wx, wz);
        if (ground == Integer.MIN_VALUE) return;
        int floor = Math.max(Math.max(ground + 1, bottom - Site.MAX_REACH), y0);
        // Above this cube: stop if the terrain or an earlier step makes the column solid on the way down.
        for (int wy = bottom - 1; wy > y0 + 15; wy--) {
            if (wy < floor) return;
            if (solidBefore(e, k, base, wx, wy, wz, ground)) return;
        }
        BlockState block = pick(blocks, wx, bottom, wz);
        for (int wy = Math.min(bottom - 1, y0 + 15); wy >= floor; wy--) {
            if (section.get(wx & 15, wy & 15, wz & 15).blocksMotion()) return;
            section.set(wx & 15, wy & 15, wz & 15, block);
        }
    }

    /** Whether a block outside this cube is solid once the steps before step {@code k} are laid (terrain as generated). */
    private static boolean solidBefore(Extent e, int k, BlockPos base, int wx, int wy, int wz, int ground) {
        boolean solid = wy <= ground;
        List<Site.Step> steps = e.point().steps();
        for (int j = 0; j < k; j++) {
            if (!(steps.get(j) instanceof Site.Shape s)) continue;
            BlockPos lo = s.min(), hi = s.max();
            int rx = wx - base.getX(), ry = wy - base.getY(), rz = wz - base.getZ();
            if (rx < lo.getX() || rx > hi.getX() || ry < lo.getY() || ry > hi.getY() || rz < lo.getZ() || rz > hi.getZ()) continue;
            if (!s.contains(rx, ry, rz)) continue;
            if (s.decay() > 0 && Site.noise(wx, wy, wz, 1) < s.decay()) continue;
            if (s.mode() == Site.Mode.REPLACE_SOLID && !solid) continue;
            solid = s.mode() != Site.Mode.CARVE && pick(e.blocks().get(j), wx, wy, wz).blocksMotion();
        }
        return solid;
    }

    private static BlockState pick(List<BlockState> blocks, int wx, int wy, int wz) {
        return blocks.size() == 1 ? blocks.get(0) : blocks.get((int) (Site.noise(wx, wy, wz, 2) * blocks.size()));
    }
}
