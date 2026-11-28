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
        int count = CubeEviction.evict(List.of(a, b), held::contains, cube -> { stored.add(cube); if (cube == a) held.add(b.key); }, forgotten::add);
        assertEquals(List.of(a), forgotten, "B was leased before its turn");
        assertEquals(List.of(a), stored);
        assertEquals(1, count);
    }

    @Test void aCubeLeasedWhileItIsStoredStays() {
        Cube a = new Cube(0, 4, 0, new LevelChunkSection(SkylightPolicyTest.biomes));
        LongOpenHashSet held = new LongOpenHashSet();
        List<Cube> forgotten = new ArrayList<>();
        CubeEviction.evict(List.of(a), held::contains, cube -> held.add(cube.key), forgotten::add);
        assertEquals(List.of(), forgotten);
    }
}
