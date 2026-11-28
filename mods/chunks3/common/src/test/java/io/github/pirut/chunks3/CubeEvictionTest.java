package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** An unloading pass keeps a cube that a callback earlier in the same pass leased (S7). */
class CubeEvictionTest {
    @BeforeAll static void boot() { SkylightPolicyTest.registries(); }

    @Test void aCubeLeasedDuringThePassStays() {
        Cube a = new Cube(0, 4, 0, new LevelChunkSection(SkylightPolicyTest.biomes)), b = new Cube(1, 4, 0, new LevelChunkSection(SkylightPolicyTest.biomes));
        LongOpenHashSet held = new LongOpenHashSet();
        List<Cube> forgotten = new ArrayList<>(), stored = new ArrayList<>();
        // Storing A runs a block entity callback that leases B.
        int count = CubeEviction.evict(List.of(a, b), cube -> held.contains(cube.key), ServerCubeWorld::unstored, cube -> { stored.add(cube); if (cube == a) held.add(b.key); }, forgotten::add);
        assertEquals(List.of(a), forgotten, "B was leased before its turn");
        assertEquals(List.of(a), stored);
        assertEquals(1, count);
    }

    @Test void aCubeLeasedWhileItIsStoredStays() {
        Cube a = new Cube(0, 4, 0, new LevelChunkSection(SkylightPolicyTest.biomes));
        LongOpenHashSet held = new LongOpenHashSet();
        List<Cube> forgotten = new ArrayList<>();
        CubeEviction.evict(List.of(a), cube -> held.contains(cube.key), ServerCubeWorld::unstored, cube -> held.add(cube.key), forgotten::add);
        assertEquals(List.of(), forgotten);
    }

    /** A cube written at once whose store failed stays loaded, so its old save is never all there is (S5). */
    @Test void aCubeWhoseStoreFailedStays() {
        Cube owing = new Cube(0, 4, 0, new LevelChunkSection(SkylightPolicyTest.biomes)), plain = new Cube(1, 4, 0, new LevelChunkSection(SkylightPolicyTest.biomes));
        owing.syncSave = true;
        owing.markUnsaved();
        plain.markUnsaved();
        List<Cube> forgotten = new ArrayList<>();
        // The store fails: nothing is written, and the cubes stay dirty.
        CubeEviction.evict(List.of(owing, plain), cube -> false, ServerCubeWorld::unstored, cube -> {}, forgotten::add);
        assertEquals(List.of(plain), forgotten, "a cube saved as generated may still be made again; one that ran its extras may not");
        // Stored after all: it can go.
        owing.dirty = false;
        CubeEviction.evict(List.of(owing), cube -> false, ServerCubeWorld::unstored, cube -> {}, forgotten::add);
        assertEquals(List.of(plain, owing), forgotten);
    }

    /** A dirty cube written at once is stored in the pass and then goes; it isn't kept back until a separate save (S5). */
    @Test void aDirtyCubeIsStoredThenForgotten() {
        Cube owing = new Cube(0, 4, 0, new LevelChunkSection(SkylightPolicyTest.biomes));
        owing.syncSave = true;
        owing.markUnsaved();
        List<Cube> forgotten = new ArrayList<>(), stored = new ArrayList<>();
        // A healthy store: written, no longer dirty.
        CubeEviction.evict(List.of(owing), cube -> false, ServerCubeWorld::unstored, cube -> { stored.add(cube); cube.dirty = false; }, forgotten::add);
        assertEquals(List.of(owing), stored, "it was stored in the pass");
        assertEquals(List.of(owing), forgotten, "and then unloaded");
    }
}
