package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SlotsTest {
    /** Half the equator of a Web Mercator Earth at one metre a block, and Chunks3's first grid line past it. */
    private static final int EARTH_HALF = 20_037_508, EARTH_ZONE = 20_037_632;
    /** JR's Earth at its Yosemite home: metres per block 1 / cos(latitude), so the world is narrower in blocks. */
    private static final int YOSEMITE_HALF = 15_849_014;
    private static final int WORLD_BORDER = 29_999_984;

    @AfterEach void backToTheDefault() { Slots.layout(Slots.DEFAULT_ZONE_START); }

    @Test void theDefaultLayoutIsBandsFromZ16MillionOut() {
        Slots.layout(Slots.DEFAULT_ZONE_START);
        assertEquals(1 << 24, Slots.zoneStart());
        assertEquals(1 << 24, Slots.rowStart());
        assertEquals(50, Slots.rows());
        assertEquals(22_800, Slots.count());
        // The first slots given out are the nearest to X 0, north then south by rows.
        assertEquals(0, Slots.originX(0));
        assertEquals(1 << 24, Slots.originZ(0));
        assertEquals(-Slots.SIZE, Slots.originX(1));
        assertEquals(Slots.SIZE, Slots.originX(2));
        assertEquals(0, Slots.originX(Slots.COUNT_X));
        assertEquals(-(1 << 24) - Slots.SIZE, Slots.originZ(Slots.COUNT_X));
        assertEquals((1 << 24) + Slots.SIZE, Slots.originZ(2 * Slots.COUNT_X));
    }

    @Test void everySlotLiesInTheZoneInsideTheWorldAndOnItsOwnGround() {
        for (int zone : new int[]{Slots.DEFAULT_ZONE_START, EARTH_ZONE, 4096, 1 << 20, 29_000_000}) {
            Slots.layout(zone);
            Set<Long> seen = new HashSet<>();
            assertTrue(Slots.count() > 0, "zone " + zone);
            for (int index = 0; index < Slots.count(); index++) {
                int x = Slots.originX(index), z = Slots.originZ(index);
                String what = "zone " + zone + " slot " + index;
                // On the slot grid (so far terrain of every level lines up), and no two in one place.
                assertEquals(0, x & Slots.SIZE - 1, what);
                assertEquals(0, z & Slots.SIZE - 1, what);
                assertTrue(seen.add((long) x << 32 | z & 0xFFFFFFFFL), what);
                // Wholly in the zone: every corner column, and so all between.
                for (int cx : new int[]{x, x + Slots.SIZE - 1}) for (int cz : new int[]{z, z + Slots.SIZE - 1}) {
                    assertTrue(MicroSpace.inZone(cx, cz), what);
                    assertTrue(Math.abs((long) cx) < WORLD_BORDER && Math.abs((long) cz) < WORLD_BORDER, what);
                    assertEquals(index, Slots.indexAt(cx, cz), what);
                }
            }
        }
    }

    @Test void outsideTheSlotsThereIsNoSlot() {
        Slots.layout(Slots.DEFAULT_ZONE_START);
        int start = Slots.rowStart();
        assertEquals(-1, Slots.indexAt(0, 0));
        assertEquals(-1, Slots.indexAt(0, start - 1));
        assertEquals(-1, Slots.indexAt(0, -start));
        assertEquals(-1, Slots.indexAt(1 << 24, 0));
        assertEquals(-1, Slots.indexAt(Slots.EDGE, start));
        assertEquals(-1, Slots.indexAt(-Slots.EDGE - 1, start));
        assertEquals(-1, Slots.indexAt(0, Slots.EDGE));
        assertEquals(-1, Slots.indexAt(0, -Slots.EDGE - 1));
        assertEquals(-1, Slots.indexAt(0, Integer.MAX_VALUE));
        assertEquals(-1, Slots.indexAt(0, Integer.MIN_VALUE));
        assertEquals(-1, Slots.indexAt(Integer.MAX_VALUE, start));
        assertEquals(-1, Slots.indexAt(Integer.MIN_VALUE, start));
        assertTrue(Slots.indexAt(Slots.EDGE - 1, Slots.EDGE - 1) >= 0);
        assertTrue(Slots.indexAt(-Slots.EDGE, -Slots.EDGE) >= 0);
    }

    @Test void anEarthsGroundIsNeverASlots() {
        // Whatever its home latitude, an Earth's own terrain ends at or before half the equator, north and south, and
        // it wraps east to west at the same distance: the zone it declares (past that) holds none of it.
        Slots.layout(EARTH_ZONE);
        assertTrue(Slots.rowStart() >= EARTH_ZONE);
        assertEquals(37, Slots.rows());
        assertEquals(16_872, Slots.count());
        for (int half : new int[]{EARTH_HALF, YOSEMITE_HALF}) {
            for (int x : new int[]{-half, -1, 0, half}) for (int z : new int[]{-half, -1, 0, half}) {
                assertFalse(MicroSpace.inZone(x, z), x + " " + z);
                assertEquals(-1, Slots.indexAt(x, z), x + " " + z);
            }
        }
        // Under the default layout it would have been: that is what the declared area is for.
        Slots.layout(Slots.DEFAULT_ZONE_START);
        assertTrue(Slots.indexAt(0, EARTH_HALF) >= 0);
    }

    @Test void aSlotsNumberMeansTheSamePlaceHoweverFarTheRowsGo() {
        // Two zones with the same first row (the second starts a little nearer, inside the same slot row).
        Slots.layout(Slots.DEFAULT_ZONE_START);
        int[] xs = new int[500], zs = new int[500];
        for (int i = 0; i < 500; i++) { xs[i] = Slots.originX(i * 7); zs[i] = Slots.originZ(i * 7); }
        Slots.layout(Slots.DEFAULT_ZONE_START - 4096);
        assertEquals(1 << 24, Slots.rowStart());
        for (int i = 0; i < 500; i++) {
            assertEquals(xs[i], Slots.originX(i * 7));
            assertEquals(zs[i], Slots.originZ(i * 7));
        }
    }

    @Test void placesGoToASlotAndBack() {
        Slots.layout(EARTH_ZONE);
        Slots slots = new Slots(null);
        int[][] spots = {{0, 64, 0}, {-1, -64, -1}, {15_849_013, 300, -15_849_014}, {-9_000_000, -2000, 12_345_678}};
        for (int[] spot : spots) {
            Slots.Slot slot = slots.give(spot[0], spot[1], spot[2]);
            assertNotNull(slot);
            assertTrue(slot.holds(spot[0], spot[1], spot[2]));
            assertEquals(slot, slots.of(spot[0], spot[1], spot[2]));
            double rx = slot.toRealX(spot[0] + 0.5), ry = slot.toRealY(spot[1] + 0.25), rz = slot.toRealZ(spot[2] + 0.75);
            assertTrue(MicroSpace.inZone(rx, rz));
            assertEquals(slot, slots.atReal((int) Math.floor(rx), (int) Math.floor(rz)));
            assertEquals(spot[0] + 0.5, slot.toNormalX(rx), 1e-6);
            assertEquals(spot[1] + 0.25, slot.toNormalY(ry), 1e-6);
            assertEquals(spot[2] + 0.75, slot.toNormalZ(rz), 1e-6);
            assertEquals(spot[0], slot.normalX((int) Math.floor(rx)));
            assertEquals(spot[2], slot.normalZ((int) Math.floor(rz)));
            int ix = slot.ix((int) Math.floor(rx)), iz = slot.iz((int) Math.floor(rz));
            assertEquals((int) Math.floor(rx), slot.realX(ix));
            assertEquals((int) Math.floor(rz), slot.realZ(iz));
        }
        assertEquals(4, slots.all().length / 4);
    }

    @Test void everySlotCanBeGivenOutAndThenThereAreNoMore() {
        Slots.layout(29_000_000);
        Slots slots = new Slots(null);
        int count = Slots.count();
        assertEquals(3 * 2 * Slots.COUNT_X, count);
        Set<Integer> given = new HashSet<>();
        for (int i = 0; i < count; i++) {
            Slots.Slot slot = slots.give(i * Slots.CORE, 64, 0);
            assertNotNull(slot);
            assertTrue(given.add(slot.index()));
            assertEquals(slot, slots.atReal(slot.originX() + 5, slot.originZ() + 5));
        }
        assertNull(slots.give(count * Slots.CORE, 64, 0));
        // One already given is still found.
        assertNotNull(slots.give(0, 64, 0));
    }

    @Test void theTableIsKeptWithItsLayoutAndSetAsideUnderAnother(@TempDir Path folder) throws Exception {
        Slots.layout(Slots.DEFAULT_ZONE_START);
        Slots slots = Slots.load(folder);
        Slots.Slot first = slots.give(100, 64, -100), second = slots.give(5000, 64, 5000);
        slots.save();
        Path file = folder.resolve("microcosm-slots.txt");
        assertEquals("zone " + (1 << 24), Files.readAllLines(file).get(0));

        Slots again = Slots.load(folder);
        assertEquals(first, again.of(100, 64, -100));
        assertEquals(second, again.of(5000, 64, 5000));
        assertEquals(second, again.atReal(second.originX(), second.originZ()));

        // The same world opened where the zone is elsewhere: the old numbers would point at other ground.
        Slots.layout(EARTH_ZONE);
        Slots moved = Slots.load(folder);
        assertNull(moved.of(100, 64, -100));
        assertFalse(Files.exists(file));
        assertTrue(Files.exists(folder.resolve("microcosm-slots.txt.old")));
        assertEquals(0, moved.give(100, 64, -100).index());
    }

    @Test void aTableFromBeforeTheZoneWasTheWorldsToPlaceIsSetAside(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("microcosm-slots.txt");
        Files.write(file, List.of("0 0 0 0", "1 2 0 2"));
        Slots.layout(Slots.DEFAULT_ZONE_START);
        Slots slots = Slots.load(folder);
        assertEquals(0, slots.all().length);
        assertTrue(Files.exists(folder.resolve("microcosm-slots.txt.old")));
    }

    @Test void aClientForgetsAnotherWorldsSlotsWhenTheZoneMoves() {
        Slots.layout(Slots.DEFAULT_ZONE_START);
        Slots.CLIENT.told(new int[]{3, 1, 0, 1});
        assertNotNull(Slots.CLIENT.of(Slots.CORE, 0, Slots.CORE));
        Slots.layout(EARTH_ZONE);
        assertNull(Slots.CLIENT.of(Slots.CORE, 0, Slots.CORE));
        assertNull(Slots.CLIENT.atReal(Slots.originX(3), Slots.originZ(3)));
        assertEquals(0, Slots.CLIENT.all().length);
    }

    @Test void aZoneStartsAwayFromZero() {
        assertThrows(IllegalArgumentException.class, () -> Slots.layout(0));
        assertThrows(IllegalArgumentException.class, () -> Slots.layout(-4096));
    }
}
