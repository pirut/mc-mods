package io.github.pirut.chunks3.gen;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Lets other mods add to cubes as they are generated, so what they add is part of the terrain from the first time
 * anyone sees it, instead of being placed after the cube loads.
 *
 * <p>A decorator runs on the generator's worker threads, once for every cube generated (never for a cube read from
 * the save), right after the generator made it and before anyone can see it. It must be fast, thread-safe and
 * deterministic: an unedited cube is not saved but made again the same way, decorators included, the next time it
 * is needed. It writes blocks into {@code section} (positions inside the cube, {@code section.setBlockState(x & 15,
 * y & 15, z & 15, state, false)}) and may add block entity tags, at absolute positions inside the cube, to
 * {@code blockEntities}. It must not touch the level: the cube is not in it yet.
 *
 * <p>{@code ground} answers the generated ground height (the top solid block) of any column, as
 * {@link CubeGenerator#surfaceY} does. It may need map data that is not in yet: the cube is then tried again later,
 * so a decorator calls it before writing anything.
 */
public final class CubeDecorators {
    /** Adds to one freshly generated cube. */
    @FunctionalInterface
    public interface Decorator {
        void decorate(ServerLevel level, int cubeX, int cubeY, int cubeZ, LevelChunkSection section, List<CompoundTag> blockEntities, Ground ground);
    }

    /** Generated ground heights. */
    @FunctionalInterface
    public interface Ground {
        /** The top solid block of a column's generated ground. */
        int surfaceY(int x, int z);
    }

    private static final List<Decorator> DECORATORS = new CopyOnWriteArrayList<>();

    private CubeDecorators() {}

    /** Adds a decorator for every cubic world from now on. Call it once, during mod setup. */
    public static void register(Decorator decorator) {
        DECORATORS.add(java.util.Objects.requireNonNull(decorator, "decorator"));
    }

    /** Whether any decorator is registered. */
    public static boolean any() {
        return !DECORATORS.isEmpty();
    }

    /** Engine: runs every decorator on a freshly generated cube. A decorator's failure is logged and skipped, except map data still on its way. */
    public static void apply(ServerLevel level, int cubeX, int cubeY, int cubeZ, LevelChunkSection section, List<CompoundTag> blockEntities, Ground ground) {
        for (Decorator decorator : DECORATORS) {
            try {
                decorator.decorate(level, cubeX, cubeY, cubeZ, section, blockEntities, ground);
            } catch (CubePending pending) {
                throw pending;
            } catch (RuntimeException failure) {
                io.github.pirut.chunks3.Cubic.LOGGER.error("Cube decorator {} failed on cube {} {} {}; skipping it", decorator.getClass().getName(),
                        cubeX, cubeY, cubeZ, failure);
            }
        }
    }
}
