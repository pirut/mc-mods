package io.github.pirut.chunks3.client;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import io.github.pirut.chunks3.SkylightPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;

/**
 * The engine's cube mesher, for a mod that keeps cubes of its own and draws them itself: somewhere else than the
 * world's own grid, or at another size. A cube is lit and meshed exactly as the world's cubes are (the 48-block
 * neighbourhood lit by {@link io.github.pirut.chunks3.CubeLight}, then vanilla's block and fluid models), and the
 * meshes come back with their vertices measured from the cube's own corner, 0 to 16 each way, to be placed by
 * whatever matrix the caller draws them with.
 */
public final class CubeMeshes {
    private CubeMeshes() {}

    /**
     * Leaves blocks of the world out of its meshes: they stay in the world, solid and lit as ever, and are simply not
     * drawn, for a mod that draws something of its own in their place. The set given takes the place of the last one
     * (an empty one shows everything again), and the cubes of whatever blocks came or went are meshed again. Client
     * thread. Only a Cubic world's own cubes are affected, not the cubes a mod meshes with {@link #build}.
     *
     * @param blocks packed block positions ({@link net.minecraft.core.BlockPos#asLong})
     */
    public static void hide(it.unimi.dsi.fastutil.longs.LongSet blocks) {
        it.unimi.dsi.fastutil.longs.LongSet before = CubeMesher.hidden;
        it.unimi.dsi.fastutil.longs.LongSet now = blocks.isEmpty() ? it.unimi.dsi.fastutil.longs.LongSets.EMPTY_SET : new it.unimi.dsi.fastutil.longs.LongOpenHashSet(blocks);
        if (before.equals(now)) return;
        CubeMesher.hidden = now;
        ClientCubeWorld world = ClientCubeWorld.current();
        if (world == null) return;
        for (long at : now) if (!before.contains(at)) world.renderer().remeshBlock(at);
        for (long at : before) if (!now.contains(at)) world.renderer().remeshBlock(at);
    }

    /**
     * A cube of the world is lit and meshed again though none of its blocks changed: the
     * {@linkplain io.github.pirut.chunks3.AmbientLight light let in from elsewhere} did. Client thread; nothing
     * happens where the cube is not loaded or the world is not cubic.
     */
    public static void relight(int cx, int cy, int cz) {
        ClientCubeWorld world = ClientCubeWorld.current();
        if (world != null) world.renderer().relight(cx, cy, cz);
    }

    /** The layers a cube's meshes come in, in the order they are drawn: vanilla's chunk layers. */
    public static List<RenderType> layers() { return CubeMesher.LAYERS; }

    /** One layer of a cube's mesh. The caller uploads {@code mesh} (which closes it) and then closes {@code memory}, or closes this. */
    public record Layer(RenderType type, MeshData mesh, ByteBufferBuilder memory) implements AutoCloseable {
        @Override public void close() {
            mesh.close();
            memory.close();
        }
    }

    /**
     * Meshes one cube. Any thread; nothing given is kept or changed, but nothing given may change while this runs.
     *
     * @param cx     the cube's place in the caller's own grid of cubes, with {@code cy} and {@code cz}: models that
     *               vary by position (grass that leans, flowers set off from the middle) vary by it
     * @param states the cube and its 26 neighbours, ordered y, then z, then x, the cube itself at 13; null for a
     *               neighbour that is all air or not there
     * @param biomes the biome of each of the 27, for grass, leaf and water colours; a null one is left uncoloured
     * @param tops   for each of the 9 columns of cubes, ordered z then x: the height in blocks, in the same grid, of
     *               the highest block that stops sky light in each of its 256 columns ({@code z << 4 | x}); a null
     *               column is open sky all the way down
     * @param camX   where the camera is from the cube's corner, with {@code camY} and {@code camZ}, in blocks: see-
     *               through faces are sorted to be drawn from there
     * @return the cube's layers that have anything in them; none for a cube of air
     */
    public static List<Layer> build(int cx, int cy, int cz, @Nullable PalettedContainer<BlockState>[] states,
                                    @Nullable PalettedContainerRO<Holder<Biome>>[] biomes, @Nullable int[][] tops,
                                    float camX, float camY, float camZ) {
        CubeMesher.Snapshot snapshot = new CubeMesher.Snapshot(0L, 0, cx, cy, cz, states, biomes, tops, camX, camY, camZ, false, null,
                Map.of(), Map.of(), SkylightPolicy.DEFAULT, null);
        CubeMesher.Built built = CubeMesher.buildLocal(snapshot);
        List<Layer> layers = new ArrayList<>(built.layers().size());
        for (CubeMesher.Layer layer : built.layers()) layers.add(new Layer(CubeMesher.LAYERS.get(layer.index()), layer.mesh(), layer.memory()));
        return layers;
    }
}
