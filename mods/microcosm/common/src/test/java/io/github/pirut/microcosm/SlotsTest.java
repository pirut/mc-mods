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
        // Numbered west to east, row by row going out, north and south by turns.
        assertEquals(-Slots.EDGE, Slots.originX(0));
        assertEquals(1 << 24, Slots.originZ(0));
        assertEquals(-Slots.EDGE + Slots.SIZE, Slots.originX(1));
        assertEquals(0, Slots.originX(Slots.COUNT_X / 2));
        assertEquals(Slots.EDGE - Slots.SIZE, Slots.originX(Slots.COUNT_X - 1));
        assertEquals(-Slots.EDGE, Slots.originX(Slots.COUNT_X));
        assertEquals(-(1 << 24) - Slots.SIZE, Slots.originZ(Slots.COUNT_X));
        assertEquals((1 << 24) + Slots.SIZE, Slots.originZ(2 * Slots.COUNT_X));
        assertEquals(0, Slots.gridZ(0));
        assertEquals(-2, Slots.gridZ(Slots.COUNT_X));
        assertEquals(1, Slots.gridZ(2 * Slots.COUNT_X));
    }

    @Test void besideInTheGridIsBesideInTheWorldAndTheBandsDoNotTouch() {
        for (int zone : new int[]{Slots.DEFAULT_ZONE_START, EARTH_ZONE, 29_000_000}) {
            Slots.layout(zone);
            for (int index = 0; index < Slots.count(); index++) {
                int gx = Slots.gridX(index), gz = Slots.gridZ(index);
                assertEquals(index, Slots.cell(gx, gz));
                int east = Slots.cell(gx + 1, gz), north = Slots.cell(gx, gz + 1);
                if (east >= 0) {
                    assertEquals(Slots.originX(index) + Slots.SIZE, Slots.originX(east));
                    assertEquals(Slots.originZ(index), Slots.originZ(east));
                } else assertEquals(Slots.EDGE - Slots.SIZE, Slots.originX(index));
                if (north >= 0) {
                    assertEquals(Slots.originX(index), Slots.originX(north));
                    assertEquals(Slots.originZ(index) + Slots.SIZE, Slots.originZ(north));
                } else assertTrue(gz == -2 || gz == Slots.rows() - 1, "zone " + zone + " slot " + index);
            }
            // The row nearest Z 0 of each band has nothing on its inner side: the world itself lies between.
            assertEquals(-1, Slots.cell(5, -1));
            assertEquals(-1, Slots.cell(-1, 0));
            assertEquals(-1, Slots.cell(Slots.COUNT_X, 0));
            assertEquals(-1, Slots.cell(0, Slots.rows()));
            assertEquals(-1, Slots.cell(0, -2 - Slots.rows()));
        }
    }

    @Test void movingTowardAnEdgeMapsOnlyTheApproachingSector() {
        Slots slots = new Slots(null);
        var home = slots.give(1024, 86, 1024);
        assertTrue(slots.prepareView(home, 1024, 512));
        assertEquals(1, slots.version());
        assertTrue(slots.prepareView(home, 1024, 511));
        assertTrue(slots.joined(home, 0, -1));
        assertTrue(slots.prepareView(home, 1024, 0));
        assertEquals(2, slots.version());
        assertEquals(home, slots.of(1024, 86, 0));
        var last = slots.give(1024, 86, Slots.zoneStart() - 1);
        assertTrue(slots.prepareView(last, 1024, Slots.zoneStart() - 1));
        assertEquals(3, slots.version());
    }

    @Test void preparingAViewKeepsPreviouslySeparatedSectorsInTheirSavedSlots() {
        Slots slots = new Slots(null);
        var home = slots.give(1024, 86, 0);
        // An earlier visit assigned the sector across the seam elsewhere. Builds stay at those real coordinates.
        var other = new Slots.Slot(home.index() + 3, 0, 0, -1);
        slots.told(new int[]{other.index(), other.sx(), other.sy(), other.sz()});
        assertTrue(slots.prepareView(home, 1024, 0));
        assertEquals(2, slots.version());
        assertFalse(slots.joined(home, 0, -1));
        assertEquals(other, slots.of(1024, 86, -1));
        assertEquals(other, slots.atReal(other.originX(), other.originZ()));
    }

    @Test void neighbouringSectorsGetNeighbouringSlotsInBothBands() {
        Slots.layout(EARTH_ZONE);
        Slots slots = new Slots(null);
        // The first piece lies by X 0 and near the zone's start.
        Slots.Slot first = slots.giveSector(10, 0, 10);
        assertTrue(Math.abs(first.originX()) <= Slots.SIZE);
        assertTrue(Math.abs(first.originZ()) < EARTH_ZONE + 8 * Slots.SIZE);
        Slots.Slot east = slots.giveSector(11, 0, 10), north = slots.giveSector(10, 0, 11), west = slots.giveSector(9, 0, 10), south = slots.giveSector(10, 0, 9);
        assertEquals(first.originX() + Slots.SIZE, east.originX());
        assertEquals(first.originX() - Slots.SIZE, west.originX());
        assertEquals(first.originZ() + Slots.SIZE, north.originZ());
        assertEquals(first.originZ() - Slots.SIZE, south.originZ());
        assertTrue(slots.joined(first, 1, 0) && slots.joined(first, -1, 0) && slots.joined(first, 0, 1) && slots.joined(first, 0, -1));
        assertTrue(slots.joined(east, -1, 0));
        assertFalse(slots.joined(east, 1, 0));
        // A piece that starts far off in the world is put apart from the first, and is no neighbour of it.
        Slots.Slot far = slots.giveSector(5000, 0, -5000);
        assertTrue(Math.abs(far.gridX() - first.gridX()) > 3 || Math.abs(far.gridZ() - first.gridZ()) > 3);
        for (Slots.Slot slot : List.of(first, east, north, west, south, far)) {
            assertTrue(MicroSpace.inZone(slot.originX(), slot.originZ()));
            assertTrue(MicroSpace.inZone(slot.originX() + Slots.SIZE - 1, slot.originZ() + Slots.SIZE - 1));
        }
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
        int[][] spots = {{0, 64, 0}, {-1, -64, -1}, {15_849_013, 300, -15_849_014}, {-9_000_000, -2000, 12_345_678},
                // Past 2^24 blocks, where a slot's small-block ints have wrapped: an Earth with its home on the equator.
                {19_000_000, 64, -20_037_508}, {-20_037_508, 0, 20_037_507}, {1 << 24, 64, (1 << 24) - 1}, {16_646_144, 70, -(1 << 24)}};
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
            // The ints say which normal block only to one who knows about where the slot's sector is.
            assertEquals(spot[0], MicroSpace.near(ix >> MicroSpace.SHIFT, slot.baseX() + Slots.SPAN / 2));
            assertEquals(spot[2], MicroSpace.near(iz >> MicroSpace.SHIFT, slot.baseZ() + Slots.SPAN / 2));
            assertEquals(MicroSpace.small(spot[0] + 0.5), ix);
            assertEquals(MicroSpace.small(spot[2] + 0.75), iz);
        }
        assertEquals(8, slots.all().length / 4);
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

    @Test void everyAllocationSurvivesReopeningBeforeAWorldSave(@TempDir Path folder) {
        Slots.layout(EARTH_ZONE);
        Slots slots = Slots.load(folder);
        int[][] points = {
                {-1, -65, -1}, {0, -64, 0}, {Slots.CORE - 1, 191, Slots.CORE - 1},
                {Slots.CORE, 191, 0}, {-1, 191, 0}, {0, 191, -1}, {0, 191, Slots.CORE}, {0, 192, 0},
                {-WORLD_BORDER, MicroSpace.PLACE_MIN_Y, -EARTH_ZONE},
                {WORLD_BORDER - 1, MicroSpace.PLACE_MAX_Y, EARTH_ZONE - 1}
        };
        for (int[] point : points) {
            Slots.Slot assigned = slots.give(point[0], point[1], point[2]);
            assertNotNull(assigned);
            // No save or shutdown callback between allocation and reopen.
            slots = Slots.load(folder);
            assertEquals(assigned, slots.of(point[0], point[1], point[2]));
            assertEquals(assigned, slots.atReal(assigned.originX(), assigned.originZ()));
            assertEquals(assigned, slots.atReal(assigned.originX() + Slots.SIZE - 1, assigned.originZ() + Slots.SIZE - 1));
        }
        Slots.Slot center = slots.of(0, 0, 0);
        assertTrue(slots.joined(center, 1, 0) && slots.joined(center, -1, 0));
        assertTrue(slots.joined(center, 0, 1) && slots.joined(center, 0, -1));
        assertEquals(points.length - 1, slots.version());
    }

    @Test void aFailedWriteNeverPublishesTheSlotAndRetriesOnlyOnSave(@TempDir Path folder) throws Exception {
        Slots slots = Slots.load(folder);
        Slots.Slot first = slots.giveSector(0, 0, 0);
        Path file = folder.resolve("microcosm-slots.txt");
        String before = Files.readString(file);
        Path blocker = Files.createDirectory(folder.resolve("microcosm-slots.txt.tmp"));
        assertNull(slots.giveSector(1, 0, 0));
        assertEquals(before, Files.readString(file));
        assertEquals(first, slots.giveSector(0, 0, 0));
        assertEquals(1, slots.version());
        assertEquals(4, slots.all().length);
        assertNull(slots.ofSector(1, 0, 0));
        assertNull(slots.atReal(first.originX() + Slots.SIZE, first.originZ()));
        assertFalse(slots.joined(first, 1, 0));
        Files.delete(blocker);
        Files.writeString(blocker, "unfinished temporary file");
        assertNull(slots.giveSector(1, 0, 0));
        assertEquals(before, Files.readString(file));
        slots.save();
        assertTrue(slots.joined(first, 1, 0));
        assertEquals(2, slots.version());
        assertEquals(slots.ofSector(1, 0, 0), Slots.load(folder).ofSector(1, 0, 0));
        assertFalse(Files.exists(blocker));
    }

    @Test void readsOldZoneTablesAndRejectsDamageBeforeArchivingOrAllocating(@TempDir Path folder) throws Exception {
        String header = "zone " + Slots.zoneStart() + "\n";
        String one = "0 0 0 0\n";
        Path file = folder.resolve("microcosm-slots.txt");
        Files.writeString(file, (header + one + "1 -1 0 1\n").replace("\n", "\r\n"));
        Slots legacy = Slots.load(folder);
        assertEquals(new Slots.Slot(1, -1, 0, 1), legacy.ofSector(-1, 0, 1));
        assertNotNull(legacy.giveSector(2, 0, 1));
        assertEquals(3, Slots.load(folder).version());
        String saved = Files.readString(file);
        for (String bad : List.of("", header, "zone ???\n" + one, "truncated\n", one + "1 2 3\n",
                "zone " + EARTH_ZONE + "\n" + one + "bad\n", header + one + "1 2 3\n",
                header + one + "1 2 3 4", header + one + "1 2 3 4 5\n", header + one + "1 2 x 4\n",
                header + one + "0 1 0 1\n", header + one + "1 0 0 0\n", header + one + "-1 1 2 3\n",
                header + one + Slots.count() + " 1 2 3\n", header + one + "1 2147483647 0 0\n",
                saved.substring(0, saved.lastIndexOf('\n', saved.length() - 2) + 1),
                saved.replace("1 -1 0 1", "1 -2 0 1"), saved.replace(header, "zone " + EARTH_ZONE + "\n"))) {
            Files.writeString(file, bad);
            for (int launch = 0; launch < 2; launch++) {
                Slots damaged = Slots.load(folder);
                assertEquals(0, damaged.all().length, bad);
                assertNull(damaged.ofSector(0, 0, 0), bad);
                assertNull(damaged.atReal(Slots.originX(0), Slots.originZ(0)), bad);
                assertNull(damaged.giveSector(2, 0, 3), bad);
                damaged.save();
                assertEquals(bad, Files.readString(file));
                assertFalse(Files.exists(folder.resolve("microcosm-slots.txt.old")));
            }
        }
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
        Slots.Slot anew = moved.give(100, 64, -100);
        assertTrue(MicroSpace.inZone(anew.originX(), anew.originZ()));
        assertTrue(Math.abs(anew.originZ()) >= EARTH_ZONE);
    }

    @Test void aTableFromBeforeTheZoneWasTheWorldsToPlaceIsSetAside(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("microcosm-slots.txt");
        Files.write(file, List.of("0 0 0 0", "1 2 0 2"));
        Slots.layout(Slots.DEFAULT_ZONE_START);
        Slots slots = Slots.load(folder);
        assertEquals(0, slots.all().length);
        assertTrue(Files.exists(folder.resolve("microcosm-slots.txt.old")));
    }

    @Test void switchingLayoutsAgainKeepsBothPreviousTables(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("microcosm-slots.txt");
        assertNotNull(Slots.load(folder).giveSector(0, 0, 0));
        String first = Files.readString(file);
        Slots.layout(EARTH_ZONE);
        assertNotNull(Slots.load(folder).giveSector(-1, 1, -2));
        String second = Files.readString(file);
        Slots.layout(Slots.DEFAULT_ZONE_START);
        assertNotNull(Slots.load(folder).giveSector(1, 1, 1));
        assertEquals(first, Files.readString(folder.resolve("microcosm-slots.txt.old")));
        assertEquals(second, Files.readString(folder.resolve("microcosm-slots.txt.old.1")));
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
