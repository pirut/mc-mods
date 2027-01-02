package io.github.pirut.clamorworks.world;

import io.github.pirut.clamorworks.Clamorworks;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

/**
 * Chunks3, or the copy of it that is inside Earth Platform: the same classes in another package, so one piece of code finds its way into both by
 * their names. Neither is needed to build or to run Clamorworks. If a later version has changed, the log says what is missing, once, and its
 * levels are treated like any others.
 */
final class CubeEngine implements CubeLand {
    private static final String[][] HOMES = {{"Chunks3", "io.github.pirut.chunks3."}, {"Earth Platform", "io.earthplatform.minecraft.cubic."}};

    /** Those that are installed: none, in most games. */
    static CubeLand[] find() {
        List<CubeLand> found = new ArrayList<>();
        for (String[] home : HOMES) {
            try {
                found.add(new CubeEngine(home[0], home[1]));
                Clamorworks.LOG.info("Works in the tall worlds of {}", home[0]);
            } catch (ClassNotFoundException e) {
                // Not installed
            } catch (ReflectiveOperationException | LinkageError e) {
                Clamorworks.LOG.error("{} has changed: Clamorworks won't work in its worlds", home[0], e);
            }
        }
        return found.toArray(CubeLand[]::new);
    }

    private final String name;
    private final MethodHandle cubes, pack, cube, entities, section, tops, top, generator, ground, known, water, keep;
    /** Only Chunks3 has levels that are made of several lands. */
    @Nullable
    private final MethodHandle dimension, sky, low, high, bands;
    /** Nor does Earth Platform let others see its list of portals. */
    @Nullable
    private final MethodHandle portals, linked, nearest;

    private CubeEngine(String name, String home) throws ReflectiveOperationException {
        this.name = name;
        MethodHandles.Lookup look = MethodHandles.publicLookup();
        Class<?> cubicLevel = type(home + "CubicLevel"), world = type(home + "CubeWorld"), server = type(home + "ServerCubeWorld"), one = type(home + "Cube"),
                made = type(home + "gen.CubeGenerator");
        cubes = as(look.findStatic(cubicLevel, "of", MethodType.methodType(world, Level.class)), Object.class, Level.class);
        pack = look.findStatic(type(home + "CubeKey"), "pack", MethodType.methodType(long.class, int.class, int.class, int.class));
        cube = as(look.findVirtual(world, "cube", MethodType.methodType(one, long.class)), Object.class, Object.class, long.class);
        entities = as(look.findVirtual(one, "blockEntities", MethodType.methodType(Map.class)), Map.class, Object.class);
        section = as(look.findGetter(one, "section", LevelChunkSection.class), LevelChunkSection.class, Object.class);
        tops = as(look.findVirtual(world, "columnTops", MethodType.methodType(int[].class, int.class, int.class)), int[].class, Object.class, int.class, int.class);
        generator = as(look.findVirtual(server, "generator", MethodType.methodType(made)), Object.class, Object.class);
        ground = column(look, made, "surfaceY");
        known = column(look, made, "surfaceYIfKnown");
        water = column(look, made, "waterY");
        keep = as(look.findVirtual(server, "keepFor", MethodType.methodType(void.class, Object.class, int.class, long[].class)), void.class, Object.class, Object.class, int.class, long[].class);
        Class<?> index = maybe(home + "portal.PortalIndex");
        portals = index == null ? null : as(look.findStatic(index, "of", MethodType.methodType(index, ServerLevel.class)), Object.class, ServerLevel.class);
        linked = index == null ? null : as(look.findVirtual(index, "linked", MethodType.methodType(BlockPos.class, BlockPos.class)), BlockPos.class, Object.class, BlockPos.class);
        nearest = index == null ? null : as(look.findVirtual(index, "nearest", MethodType.methodType(BlockPos.class, BlockPos.class, int.class)), BlockPos.class, Object.class, BlockPos.class, int.class);
        Class<?> all = maybe(home + "Cubic"), kind = maybe(home + "CubicDimension"), policy = maybe(home + "SkylightPolicy");
        if (all == null || kind == null || policy == null) {
            top = dimension = sky = low = high = bands = null;
            return;
        }
        top = as(look.findVirtual(world, "heightTop", MethodType.methodType(int.class, Heightmap.Types.class, int.class, int.class, int.class, int.class)),
                int.class, Object.class, Heightmap.Types.class, int.class, int.class, int.class, int.class);
        dimension = as(look.findStatic(all, "dimension", MethodType.methodType(kind, ResourceKey.class)), Object.class, ResourceKey.class);
        sky = as(look.findVirtual(kind, "skylight", MethodType.methodType(policy)), Object.class, Object.class);
        low = as(look.findVirtual(policy, "skyMinY", MethodType.methodType(int.class)), int.class, Object.class);
        high = as(look.findVirtual(policy, "skyMaxY", MethodType.methodType(int.class)), int.class, Object.class);
        bands = as(look.findVirtual(kind, "spawnBands", MethodType.methodType(int[].class)), int[].class, Object.class);
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, CubeEngine.class.getClassLoader());
    }

    @Nullable
    private static Class<?> maybe(String name) {
        try {
            return type(name);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    private static MethodHandle column(MethodHandles.Lookup look, Class<?> made, String name) throws ReflectiveOperationException {
        return as(look.findVirtual(made, name, MethodType.methodType(int.class, int.class, int.class)), int.class, Object.class, int.class, int.class);
    }

    private static MethodHandle as(MethodHandle handle, Class<?> gives, Class<?>... takes) {
        return handle.asType(MethodType.methodType(gives, takes));
    }

    // ------------------------------------------------------------------ asking

    @Nullable
    private Object cubes(Level level) {
        try {
            return (Object) cubes.invokeExact(level);
        } catch (Throwable t) {
            throw broken(t);
        }
    }

    @Override
    public boolean holds(Level level) {
        return cubes(level) != null;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void things(Level level, int cx, int cy, int cz, Consumer<BlockEntity> out) {
        try {
            Object there = cubes(level), one = there == null ? null : (Object) cube.invokeExact(there, (long) pack.invokeExact(cx, cy, cz));
            if (one == null) return;
            Map<Object, BlockEntity> all = (Map<Object, BlockEntity>) (Map<?, ?>) (Map) entities.invokeExact(one);
            // A list of its own: whoever asks may change the land
            if (!all.isEmpty()) for (BlockEntity be : all.values().toArray(BlockEntity[]::new)) out.accept(be);
        } catch (Throwable t) {
            throw broken(t);
        }
    }

    @Override
    @Nullable
    public LevelChunkSection section(Level level, int cx, int cy, int cz) {
        try {
            Object there = cubes(level), one = there == null ? null : (Object) cube.invokeExact(there, (long) pack.invokeExact(cx, cy, cz));
            return one == null ? null : (LevelChunkSection) section.invokeExact(one);
        } catch (Throwable t) {
            throw broken(t);
        }
    }

    @Override
    public int top(Level level, Heightmap.Types type, int x, int z, int low, int high) {
        // Without parts that lie above one another there is only one answer
        if (top == null) return level.getHeight(type, x, z) - 1;
        try {
            Object there = cubes(level);
            return there == null ? low - 1 : (int) top.invokeExact(there, type, x, z, low, high);
        } catch (Throwable t) {
            throw broken(t);
        }
    }

    @Override
    public boolean measured(Level level, int x, int z) {
        try {
            Object there = cubes(level);
            return there != null && (int[]) tops.invokeExact(there, x >> 4, z >> 4) != null;
        } catch (Throwable t) {
            throw broken(t);
        }
    }

    @Override
    public int ground(ServerLevel level, int x, int z, boolean wait) {
        try {
            Object there = cubes(level);
            if (there == null) return NONE;
            Object by = (Object) generator.invokeExact(there);
            return wait ? (int) ground.invokeExact(by, x, z) : (int) known.invokeExact(by, x, z);
        } catch (Throwable t) {
            throw broken(t);
        }
    }

    @Override
    public int water(ServerLevel level, int x, int z) {
        try {
            Object there = cubes(level);
            if (there == null) return NONE;
            return (int) water.invokeExact((Object) generator.invokeExact(there), x, z);
        } catch (Throwable t) {
            throw broken(t);
        }
    }

    @Override
    public void keep(ServerLevel level, Object holder, int ticks, int x0, int y0, int z0, int x1, int y1, int z1) {
        try {
            Object there = cubes(level);
            if (there == null) return;
            long[] keys = new long[(x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1)];
            int n = 0;
            for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) keys[n++] = (long) pack.invokeExact(x, y, z);
            keep.invokeExact(there, holder, ticks, keys);
        } catch (Throwable t) {
            throw broken(t);
        }
    }

    @Override
    @Nullable
    public BlockPos linked(ServerLevel level, BlockPos corner) {
        if (linked == null || cubes(level) == null) return null;
        try {
            return (BlockPos) linked.invokeExact((Object) portals.invokeExact(level), corner);
        } catch (Throwable t) {
            throw broken(t);
        }
    }

    @Override
    @Nullable
    public BlockPos portal(ServerLevel level, BlockPos near, int reach) {
        if (nearest == null || cubes(level) == null) return null;
        try {
            return (BlockPos) nearest.invokeExact((Object) portals.invokeExact(level), near, reach);
        } catch (Throwable t) {
            throw broken(t);
        }
    }

    @Nullable
    private Object dimension(Level level) throws Throwable {
        return dimension == null ? null : (Object) dimension.invokeExact((ResourceKey) level.dimension());
    }

    @Override
    @Nullable
    public int[] sky(Level level) {
        try {
            Object d = dimension(level);
            if (d == null) return null;
            Object policy = (Object) sky.invokeExact(d);
            int from = (int) low.invokeExact(policy), to = (int) high.invokeExact(policy);
            return from <= LOWEST && to >= HIGHEST ? null : new int[] {Math.max(from, LOWEST), Math.min(to, HIGHEST)};
        } catch (Throwable t) {
            throw broken(t);
        }
    }

    @Override
    @Nullable
    public int[] bands(Level level) {
        try {
            Object d = dimension(level);
            return d == null ? null : (int[]) bands.invokeExact(d);
        } catch (Throwable t) {
            throw broken(t);
        }
    }

    @Override
    public String name() {
        return name;
    }

    /** What the engine itself throws, such as that its data is still on its way, goes on as it is. */
    private static RuntimeException broken(Throwable t) {
        if (t instanceof RuntimeException r) return r;
        if (t instanceof Error e) throw e;
        return new IllegalStateException(t);
    }
}
