package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;

class ZonedGeneratorTest {
    /** A generator that answers every height with its own number and records the far columns asked of it. */
    private static class Flat implements CubeGenerator {
        final int height;
        int farAsked;
        Flat(int height) { this.height = height; }
        @Override public String id() { return "flat-" + height; }
        @Override public LevelChunkSection generate(int cubeX, int cubeY, int cubeZ) { return null; }
        @Override public int surfaceY(int x, int z) { return height; }
        @Override public void farColumn(int level, int columnX, int columnZ, FarColumn out) { farAsked++; }
        @Override public int seaLevel() { return height; }
    }

    private static final ZoneArea NEAR = ZoneArea.bands(8192);

    @Test void placesGoToTheGeneratorThatMakesThem() {
        Flat main = new Flat(1), zone = new Flat(2);
        ZonedGenerator zoned = new ZonedGenerator(main, zone, NEAR);
        assertEquals(1, zoned.surfaceY(0, 8191));
        assertEquals(2, zoned.surfaceY(0, 8192));
        assertEquals(1, zoned.surfaceY(0, -8192));
        assertEquals(2, zoned.surfaceY(0, -8193));
        assertEquals(1, zoned.lowestGround(0, 511));
        assertEquals(2, zoned.lowestGround(0, 512));
        assertEquals(1, zoned.lowestGround(0, -512));
        assertEquals(2, zoned.lowestGround(0, -513));
    }

    @Test void theZoneIsAtEveryXAndTheMainWorldIsToo() {
        ZonedGenerator zoned = new ZonedGenerator(new Flat(1), new Flat(2), NEAR);
        for (int x : new int[]{-29_999_984, -20_037_508, -1, 0, 1 << 24, 20_037_508, 29_999_983}) {
            assertEquals(1, zoned.surfaceY(x, 5), "x " + x);
            assertEquals(2, zoned.surfaceY(x, 9000), "x " + x);
            assertEquals(2, zoned.surfaceY(x, -9000), "x " + x);
            assertFalse(zoned.inZone(x, 0));
            assertTrue(zoned.inZone(x, -8193));
        }
    }

    @Test void theWorldAsAWholeIsTheMainGenerators() {
        ZonedGenerator zoned = new ZonedGenerator(new Flat(1), new Flat(2), NEAR);
        assertEquals("flat-1", zoned.id());
        assertEquals(1, zoned.seaLevel());
    }

    @Test void farColumnsOfEveryLevelSplitAtBothEdges() {
        for (int level = 0; level <= io.github.pirut.chunks3.far.Far.MAX_LEVEL; level++) {
            Flat main = new Flat(1), zone = new Flat(2);
            ZonedGenerator zoned = new ZonedGenerator(main, zone, NEAR);
            int first = 8192 >> (level + 4);
            zoned.farColumn(level, 0, first - 1, new FarColumn());
            zoned.farColumn(level, 0, -first, new FarColumn());
            assertEquals(2, main.farAsked, "level " + level);
            assertEquals(0, zone.farAsked, "level " + level);
            zoned.farColumn(level, 0, first, new FarColumn());
            zoned.farColumn(level, 0, -first - 1, new FarColumn());
            assertEquals(2, zone.farAsked, "level " + level);
            assertEquals(2, main.farAsked, "level " + level);
        }
    }

    @Test void theZoneIsWhereTheMainGeneratorLeavesRoom() {
        // The default: a world of the usual size keeps its zone from Z 16,777,216 out.
        ZonedGenerator plain = new ZonedGenerator(new Flat(1), new Flat(2));
        assertSame(ZoneArea.DEFAULT, plain.area());
        assertEquals(1, plain.surfaceY(0, (1 << 24) - 1));
        assertEquals(2, plain.surfaceY(0, 1 << 24));

        // A Web Mercator Earth at one metre a block comes to 20,037,508 blocks north and south: its zone is past that.
        int half = (int) Math.floor(Math.PI * 6_378_137.0);
        Flat earth = new Flat(1) {
            @Override public ZoneArea zoneArea() { return ZoneArea.beyond(half); }
        };
        ZonedGenerator zoned = new ZonedGenerator(earth, new Flat(2));
        assertEquals(1, zoned.surfaceY(0, half));
        assertEquals(1, zoned.surfaceY(0, -half));
        assertEquals(1, zoned.surfaceY(half, half));
        assertEquals(1, zoned.surfaceY(0, 1 << 24));
        assertEquals(2, zoned.surfaceY(0, zoned.area().minAbsZ()));
        assertEquals(2, zoned.surfaceY(0, -zoned.area().minAbsZ() - 1));
        assertTrue(zoned.area().minAbsZ() - half < ZoneArea.GRID);
        // And it answers for the whole world: nothing wraps it in a second zone.
        assertSame(zoned.area(), zoned.zoneArea());
    }

    @Test void anEdgeMustNotCutAFarColumn() {
        assertThrows(IllegalArgumentException.class, () -> ZoneArea.bands(8000));
        assertThrows(IllegalArgumentException.class, () -> ZoneArea.bands(0));
        assertThrows(IllegalArgumentException.class, () -> ZoneArea.bands(-8192));
        assertThrows(IllegalArgumentException.class, () -> ZoneArea.beyond(ZoneArea.WORLD_EDGE));
    }

    @Test void beyondIsTheFirstGridLineAtOrPastAReach() {
        assertEquals(8192, ZoneArea.beyond(8192).minAbsZ());
        assertEquals(12288, ZoneArea.beyond(8193).minAbsZ());
        assertEquals(4096, ZoneArea.beyond(0).minAbsZ());
        assertEquals(20_037_632, ZoneArea.beyond(20_037_508).minAbsZ());
        assertEquals(0, ZoneArea.beyond(20_037_508).minAbsZ() % ZoneArea.GRID);
    }

    @Test void theBandsAreEvenAboutZero() {
        ZoneArea area = ZoneArea.bands(8192);
        // Block z and block -z - 1 are mirror images: both in or both out.
        for (int z : new int[]{0, 1, 8191, 8192, 8193, 1 << 24, 29_999_983}) assertEquals(area.contains(0, z), area.contains(0, -z - 1), "z " + z);
        assertTrue(area.containsCube(0, 512));
        assertFalse(area.containsCube(0, 511));
        assertTrue(area.containsCube(0, -513));
        assertFalse(area.containsCube(0, -512));
        assertTrue(area.contains(0.5, 8192.0));
        assertFalse(area.contains(0.5, -8192.0));
        assertTrue(area.contains(0.5, -8192.01));
    }
}
