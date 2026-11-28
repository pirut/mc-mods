package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

/** Band-aware spawn sampling: every player gets attempts in its own band, and only there. */
class SpawnBandsTest {
    private static final int[] AXIS = {-400, -272, -64, 320, 640, 896};
    private static final SkylightPolicy SKY = new SkylightPolicy(-272, 639, 639);

    @Test void bandsSplitAtTheBoundaries() {
        assertEquals(0, SpawnBands.band(AXIS, -401));
        assertEquals(1, SpawnBands.band(AXIS, -400));
        assertEquals(1, SpawnBands.band(AXIS, -273));
        assertEquals(2, SpawnBands.band(AXIS, -272));
        assertEquals(3, SpawnBands.band(AXIS, 64));
        assertEquals(5, SpawnBands.band(AXIS, 700));
        assertEquals(6, SpawnBands.band(AXIS, 896));
        assertEquals(640, SpawnBands.min(AXIS, 5));
        assertEquals(895, SpawnBands.max(AXIS, 5));
    }

    @Test void windowsStayInTheirBand() {
        // An End player: no skylight there, so the Overworld's sky top neither caps the window nor is asked for.
        assertArrayEquals(new int[]{640, 764}, SpawnBands.window(AXIS, 700, 64, SKY, () -> { throw new AssertionError("sky top asked for in the End"); }));
        assertArrayEquals(new int[]{-394, -273}, SpawnBands.window(AXIS, -330, 64, SKY, () -> { throw new AssertionError("sky top asked for in the Nether"); }));
        // An Overworld player: capped just above the sky top, as before.
        assertArrayEquals(new int[]{0, 71}, SpawnBands.window(AXIS, 64, 64, SKY, () -> 70));
        // Flying high over the ground: nowhere to spawn.
        assertNull(SpawnBands.window(AXIS, 500, 64, SKY, () -> 70));
        // Near a boundary the window stops at it.
        assertArrayEquals(new int[]{-64, 4}, SpawnBands.window(AXIS, -60, 64, SKY, () -> 200));
    }

    @Test void stackedPlayersEachGetTheirShare() {
        // An Overworld player and an End player at the same X and Z, and a Nether player a little off.
        double[] x = {10, 10, 30}, y = {64, 700, -330}, z = {10, 10, -5};
        int[] picks = new int[3];
        RandomSource random = RandomSource.create(1);
        for (int i = 0; i < 3000; i++) picks[SpawnBands.pick(AXIS, x, y, z, 12, 12, 128, 64, random)]++;
        for (int i = 0; i < 3; i++) assertTrue(picks[i] > 800, "player " + i + " picked " + picks[i] + " of 3000");
    }

    @Test void theNearestInThreeDimensionsWinsInABand() {
        // Two Overworld players straight above one another, one deep in a mine: both get attempts, round themselves.
        double[] x = {0, 0}, y = {-50, 300}, z = {0, 0};
        int[] picks = new int[2];
        RandomSource random = RandomSource.create(2);
        for (int i = 0; i < 2000; i++) picks[SpawnBands.pick(new int[]{-64, 320}, x, y, z, 0, 0, 128, 64, random)]++;
        assertTrue(picks[0] > 600 && picks[1] > 600, "picks " + picks[0] + ", " + picks[1]);
        // Far away across, a player still counts when no one is in reach.
        assertEquals(0, SpawnBands.pick(AXIS, new double[]{5000}, new double[]{64}, new double[]{0}, 0, 0, 128, 64, random));
        assertEquals(-1, SpawnBands.pick(AXIS, new double[0], new double[0], new double[0], 0, 0, 128, 64, random));
    }
}
