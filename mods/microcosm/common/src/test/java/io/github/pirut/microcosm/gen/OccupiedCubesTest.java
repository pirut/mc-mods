package io.github.pirut.microcosm.gen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.microcosm.Slots;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.stream.Stream;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

class OccupiedCubesTest {
    private static final int Z = Slots.EDGE - 128;
    private final OccupiedCubes guard = new OccupiedCubes();
    private final LongSet stale = new LongOpenHashSet();

    private static AABB player(double x, double y, double z) {
        return new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3);
    }

    @Test void footprintAndHeadStraddleEightRegionsAtNegativeCoordinates() {
        guard.update(Stream.of(player(-128.1, -129, -Z - 0.1)), stale);
        for (int x : new int[]{-129, -128}) for (int y : new int[]{-129, -128}) for (int z : new int[]{-Z - 1, -Z}) {
            assertTrue(guard.intersects(new long[]{CubeKey.ofBlock(x, y, z)}));
        }
        assertFalse(guard.intersects(new long[]{CubeKey.ofBlock(-145, -129, -Z), CubeKey.ofBlock(-128, -112, -Z)}));
    }

    @Test void jumpingOverASeamKeepsTheFloorButAllowsTheRestOfTheColumnToChange() {
        guard.update(Stream.of(player(8, 8193.25, Z + 8)), stale);
        long floor = CubeKey.ofBlock(8, 8191, Z + 8);
        long body = CubeKey.ofBlock(8, 8192, Z + 8);
        long below = CubeKey.ofBlock(8, 8175, Z + 8);
        long above = CubeKey.ofBlock(8, 8208, Z + 8);
        assertArrayEquals(new long[]{below}, guard.available(17, new long[]{floor, below}, 2));
        assertArrayEquals(new long[]{above}, guard.available(18, new long[]{body, above}, 2));
        guard.update(Stream.of(player(8, 8192, Z + 8)), stale);
        assertTrue(stale.isEmpty());
        guard.update(Stream.empty(), stale);
        assertEquals(LongSet.of(17, 18), stale);
        assertFalse(guard.waiting());
    }

    @Test void anArrivalDuringGenerationRejectsTheBatchAndOnlyDefersTheNewlyOccupiedCube() {
        long near = CubeKey.ofBlock(8, 8, Z + 8);
        long far = CubeKey.ofBlock(40, 8, Z + 8);
        long[] scratch = {near, far, 1234};
        long[] submitted = guard.available(42, scratch, 2);
        scratch[0] = far; // The server uses this buffer again for the next region.
        guard.update(Stream.of(player(8, 8, Z + 8)), stale);
        assertTrue(guard.intersects(submitted));
        long[] retry = guard.available(42, submitted, 2);
        assertArrayEquals(new long[]{far}, retry);
        assertFalse(guard.intersects(retry));
        guard.update(Stream.of(player(72, 8, Z + 8)), stale);
        assertEquals(LongSet.of(42), stale);
        assertFalse(guard.waiting());
    }

    @Test void sharedFootingWaitsForTheLastOccupantAndRequeuesOnlyOnce() {
        AABB first = player(4, 8, Z + 8), second = player(10, 8, Z + 8);
        long[] floor = {CubeKey.ofBlock(4, 7, Z + 8)};
        guard.update(Stream.of(first, second), stale);
        assertEquals(0, guard.available(0, floor, 1).length);
        guard.update(Stream.of(second), stale);
        assertEquals(0, guard.available(0, floor, 1).length);
        assertTrue(stale.isEmpty());
        guard.update(Stream.empty(), stale);
        assertEquals(LongSet.of(0), stale);
        stale.clear();
        guard.update(Stream.empty(), stale);
        assertTrue(stale.isEmpty());
        assertArrayEquals(floor, guard.available(0, floor, 1));
    }

    @Test void normalWorldAndDifferentHeightsDoNotBlockWork() {
        guard.update(Stream.of(player(8, 8, 8), player(8, 8, Z + 8)), stale);
        assertFalse(guard.intersects(new long[]{CubeKey.ofBlock(8, 8, 8), CubeKey.ofBlock(8, 4104, Z + 8)}));
        assertFalse(guard.waiting());
    }
}
