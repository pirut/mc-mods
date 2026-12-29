package io.github.pirut.chunks3.compat;

import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.client.ClientCubeWorld;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Grassier Grass (Shorter Grass) meshes its blades a section at a time from the chunk's section array, which in a cubic
 * level holds only the 16-block carrier: every section of the ground looked empty, and stayed so. Its two questions,
 * whether a section has grass and what its blocks are, are answered from the cube instead, and it is told when cubes
 * come, go and are lit, which it otherwise learns from chunk packets. Does nothing without the mod.
 */
public final class GrassierGrassCompat {
    private static final Logger LOG = LoggerFactory.getLogger("chunks3/Compat");
    private static final String PACKAGE = "com.leonardoinc22.shortgrass.client.render.";
    @Nullable private static final Handles HANDLES = Handles.find();
    /** What the worker reads instead of each region made by {@link #region}, until it asks for it. */
    private static final Map<Object, Supplier<BlockAndTintGetter>> VIEWS = Collections.synchronizedMap(new WeakHashMap<>());
    /** Which blocks the mod draws; read from it at its first question, when it has started. */
    @Nullable private static Predicate<BlockState> drawn;
    @Nullable private static Constructor<?> regions;
    private static volatile boolean failed;

    private GrassierGrassCompat() {}

    /** The mod's ways to say the blocks of the section a block is in, or only the light of a section and the one below, changed. */
    private record Handles(MethodHandle blocksChanged, MethodHandle lightChanged) {
        @Nullable static Handles find() {
            try {
                ClassLoader loader = GrassierGrassCompat.class.getClassLoader();
                Class<?> pass = Class.forName(PACKAGE + "GrassRenderPass", false, loader);
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Handles found = new Handles(
                        lookup.findStatic(pass, "invalidateBlock", MethodType.methodType(void.class, ClientLevel.class, BlockPos.class)),
                        lookup.findStatic(pass, "invalidateRenderSection", MethodType.methodType(void.class, ClientLevel.class, int.class, int.class, int.class)));
                // Without the place the region is swapped in, a section said to have grass would be read past the chunk's end.
                needs(Class.forName(PACKAGE + "GrassSectionCache", false, loader), "submitBuild");
                needs(Class.forName(PACKAGE + "GrassSectionBuilder", false, loader), "emit");
                return found;
            } catch (ClassNotFoundException absent) {
                return null;
            } catch (ReflectiveOperationException | LinkageError changed) {
                LOG.warn("Grassier Grass is installed but its code changed; it will draw no grass in cubic dimensions", changed);
                return null;
            }
        }

        private static void needs(Class<?> owner, String method) throws NoSuchMethodException {
            if (Arrays.stream(owner.getDeclaredMethods()).noneMatch(each -> each.getName().equals(method)))
                throw new NoSuchMethodException(owner.getName() + "." + method);
        }
    }

    /** Whether the cube at a section has blocks the mod draws, or null to leave the answer to the mod. */
    @Nullable public static Boolean mayHaveGrass(ClientLevel level, long section) {
        CubeWorld cubes = cubes(level, section);
        if (cubes == null) return null;
        Cube cube = cubes.cube(CubeKey.pack(SectionPos.x(section), SectionPos.y(section), SectionPos.z(section)));
        if (cube == null || cube.isEmpty() || HANDLES == null || failed) return false;
        try {
            if (drawn == null) drawn = drawnBlocks();
            if (regions == null) regions = regionConstructor();
            return cube.section.maybeHas(drawn);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError changed) {
            fail(changed);
            return false;
        }
    }

    /** Whether {@link #region} answers for a section, rather than the chunk's own sections. */
    public static boolean inCubes(net.minecraft.world.level.Level level, SectionPos section) {
        return CubicLevel.at(level, section.minBlockX(), section.minBlockZ()) instanceof ClientCubeWorld;
    }

    /**
     * What the mod hands its worker for a cube: a region with no chunks in it, which only stands for the cube's blocks
     * until the worker asks {@link #view} for them. Null when the cube is gone; the mod then asks again next frame.
     */
    @Nullable public static RenderChunkRegion region(net.minecraft.world.level.Level level, SectionPos section) {
        if (failed || !(CubicLevel.at(level, section.minBlockX(), section.minBlockZ()) instanceof ClientCubeWorld cubes)) return null;
        Supplier<BlockAndTintGetter> view = cubes.renderer().neighbourhood(CubeKey.pack(section.x(), section.y(), section.z()));
        return view == null ? null : region(level, view);
    }

    @Nullable static RenderChunkRegion region(@Nullable net.minecraft.world.level.Level level, Supplier<BlockAndTintGetter> view) {
        try {
            if (regions == null) regions = regionConstructor();
            Class<?>[] types = regions.getParameterTypes();
            Object[] values = new Object[types.length];
            for (int i = 0; i < types.length; i++)
                values[i] = types[i] == int.class ? (Object) 0 : types[i] == net.minecraft.world.level.Level.class ? level : null;
            RenderChunkRegion region = (RenderChunkRegion) regions.newInstance(values);
            VIEWS.put(region, view);
            return region;
        } catch (ReflectiveOperationException | RuntimeException changed) {
            fail(changed);
            return null;
        }
    }

    /** On the mod's worker: the cube's blocks if {@link #region} made this getter, else the getter itself. */
    public static BlockAndTintGetter view(BlockAndTintGetter given) {
        Supplier<BlockAndTintGetter> view = VIEWS.remove(given);
        return view == null ? given : view.get();
    }

    /**
     * A cube came or was rewritten: its grass is made again, and that of the cube below, whose top blocks it may cover.
     * So is that of the cubes beside it where the biomes differ, since the colour blends across the border.
     */
    public static void cubeArrived(ClientCubeWorld cubes, long key) {
        if (HANDLES == null || failed) return;
        int x = CubeKey.x(key), y = CubeKey.y(key), z = CubeKey.z(key);
        blocksChanged(cubes.client(), x, y, z);
        blocksChanged(cubes.client(), x, y - 1, z);
        Cube cube = cubes.cube(key);
        if (cube == null) return;
        for (int side = 0; side < 4; side++) {
            int dx = side == 0 ? 1 : side == 1 ? -1 : 0, dz = side == 2 ? 1 : side == 3 ? -1 : 0;
            Cube beside = cubes.cube(CubeKey.pack(x + dx, y, z + dz));
            if (beside != null && !beside.isEmpty() && !sameBiome(cube, beside)) blocksChanged(cubes.client(), x + dx, y, z + dz);
        }
    }

    /** The server took a cube back: its grass goes. */
    public static void cubeGone(ClientCubeWorld cubes, long key) {
        if (HANDLES == null || failed) return;
        blocksChanged(cubes.client(), CubeKey.x(key), CubeKey.y(key), CubeKey.z(key));
    }

    /** A cube was lit again, as when a cube beside it came or a torch was placed: its grass takes the new light. */
    public static void lightChanged(ClientCubeWorld cubes, long key) {
        if (HANDLES == null || failed) return;
        try {
            HANDLES.lightChanged.invokeExact(cubes.client(), CubeKey.x(key), CubeKey.y(key), CubeKey.z(key));
        } catch (Throwable problem) {
            fail(problem);
        }
    }

    private static void blocksChanged(ClientLevel level, int x, int y, int z) {
        try {
            HANDLES.blocksChanged.invokeExact(level, new BlockPos(x << 4, y << 4, z << 4));
        } catch (Throwable problem) {
            fail(problem);
        }
    }

    /** Whether both cubes are of one and the same biome throughout. */
    static boolean sameBiome(Cube one, Cube other) {
        Holder<Biome> biome = one.section.getBiomes().get(0, 0, 0);
        return !one.section.getBiomes().maybeHas(each -> each != biome) && !other.section.getBiomes().maybeHas(each -> each != biome);
    }

    @Nullable private static CubeWorld cubes(ClientLevel level, long section) {
        return CubicLevel.at(level, SectionPos.x(section) << 4, SectionPos.z(section) << 4);
    }

    @SuppressWarnings("unchecked")
    private static Predicate<BlockState> drawnBlocks() throws ReflectiveOperationException {
        Field field = Class.forName(PACKAGE + "GrassGeometry").getDeclaredField("RENDERS_CONTENT");
        field.setAccessible(true);
        return (Predicate<BlockState>) field.get(null);
    }

    /** Minecraft's own; NeoForge adds a longer one. */
    private static Constructor<?> regionConstructor() {
        Constructor<?> shortest = Arrays.stream(RenderChunkRegion.class.getDeclaredConstructors())
                .min(Comparator.comparingInt(Constructor::getParameterCount)).orElseThrow();
        shortest.setAccessible(true);
        return shortest;
    }

    private static void fail(Throwable problem) {
        if (failed) return;
        failed = true;
        LOG.warn("Grassier Grass changed in a way this does not know; it will draw no new grass in cubic dimensions", problem);
    }
}
