package io.github.pirut.chunks3;

import javax.annotation.Nullable;
import net.minecraft.world.level.Level;

/**
 * Light that reaches part of a cubic world from somewhere other than the sky over it and the lamps in it, set with
 * {@link Cubic#ambientLight(AmbientLight)}: a mod whose terrain stands for somewhere else (a cave of another world,
 * a room a hundred times the size) says how bright the air of each place is, and the engine lets that light in as
 * its own. The light is seeded into the cube light. From a seeded block it falls straight down through whatever is
 * quite clear without fading, as the sky's light does, so a mod need only seed the open air over its ground; every
 * other way it spreads as any light does, a level a block and stopped by what is solid: in under a roof it fades, and
 * behind a wall it is dark.
 *
 * <p>The server's gameplay light and the client's meshes both ask, each on its own side, so a mod must answer the
 * same on both. When what it would answer for a cube changes, it says so with {@link ServerCubeWorld#relight} on the
 * server and {@code client.CubeMeshes.relight} on the client.
 */
@FunctionalInterface
public interface AmbientLight {
    /**
     * The light seeded round one cube, or null for none (the usual answer, and the only one outside the mod's own
     * part of the world). Asked on the level's own thread, the server's or the client's, each time the cube is lit.
     *
     * @param level the level the cube is in
     * @param cx    the cube, with {@code cy} and {@code cz}
     */
    @Nullable Seeds seeds(Level level, int cx, int cy, int cz);

    /** The light seeded in the 48 blocks each way round a cube. Read on worker threads: it must never change. */
    @FunctionalInterface
    interface Seeds {
        /**
         * The least light a block has: {@code sky << 4 | block}, each 0 to 15, or 0 for none. Sky light is a share of
         * daylight as everywhere, so 15 is as bright as under the open sky at any hour. A block light does not pass
         * through is never seeded, whatever is answered for it.
         *
         * @param x the block, counted from the low corner of the cube below, north and west of this one (with
         *          {@code y} and {@code z}): 0 to 47, the cube itself 16 to 31
         */
        int at(int x, int y, int z);
    }
}
