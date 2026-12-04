package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;

class ZonedGeneratorTest {
    /** A generator that answers every height with its own number and records the far columns asked of it. */
    private static final class Flat implements CubeGenerator {
        final int height;
        int farAsked;
        Flat(int height) { this.height = height; }
        @Override public String id() { return "flat-" + height; }
        @Override public LevelChunkSection generate(int cubeX, int cubeY, int cubeZ) { return null; }
        @Override public int surfaceY(int x, int z) { return height; }
        @Override public void farColumn(int level, int columnX, int columnZ, FarColumn out) { farAsked++; }
        @Override public int seaLevel() { return height; }
    }

    @Test void placesGoToTheGeneratorThatMakesThem() {
        Flat main = new Flat(1), zone = new Flat(2);
        ZonedGenerator zoned = new ZonedGenerator(main, zone, 8192);
        assertEquals(1, zoned.surfaceY(8191, 0));
        assertEquals(2, zoned.surfaceY(8192, 0));
        assertEquals(1, zoned.surfaceY(-30_000_000, 5));
        assertEquals(1, zoned.lowestGround(511, 0));
        assertEquals(2, zoned.lowestGround(512, 0));
    }

    @Test void theWorldAsAWholeIsTheMainGenerators() {
        ZonedGenerator zoned = new ZonedGenerator(new Flat(1), new Flat(2), 8192);
        assertEquals("flat-1", zoned.id());
        assertEquals(1, zoned.seaLevel());
    }

    @Test void farColumnsOfEveryLevelSplitAtTheBoundary() {
        for (int level = 0; level <= io.github.pirut.chunks3.far.Far.MAX_LEVEL; level++) {
            Flat main = new Flat(1), zone = new Flat(2);
            ZonedGenerator zoned = new ZonedGenerator(main, zone, 8192);
            int first = 8192 >> (level + 4);
            zoned.farColumn(level, first - 1, 0, new FarColumn());
            assertEquals(1, main.farAsked, "level " + level);
            assertEquals(0, zone.farAsked, "level " + level);
            zoned.farColumn(level, first, 0, new FarColumn());
            assertEquals(1, zone.farAsked, "level " + level);
        }
    }

    @Test void theBoundaryMustNotCutAFarColumn() {
        assertThrows(IllegalArgumentException.class, () -> new ZonedGenerator(new Flat(1), new Flat(2), 8000));
    }
}
