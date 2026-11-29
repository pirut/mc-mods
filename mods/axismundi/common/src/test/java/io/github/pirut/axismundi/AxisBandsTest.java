package io.github.pirut.axismundi;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AxisBandsTest {
    @Test
    void bandBoundariesMatchSpec() {
        assertEquals(AxisBands.Band.BELOW_WORLD, AxisBands.ofY(-401));
        assertEquals(AxisBands.Band.NETHER, AxisBands.ofY(-400));
        assertEquals(AxisBands.Band.NETHER, AxisBands.ofY(-273));
        assertEquals(AxisBands.Band.LOWER_TRANSITION, AxisBands.ofY(-272));
        assertEquals(AxisBands.Band.LOWER_TRANSITION, AxisBands.ofY(-65));
        assertEquals(AxisBands.Band.OVERWORLD, AxisBands.ofY(-64));
        assertEquals(AxisBands.Band.OVERWORLD, AxisBands.ofY(319));
        assertEquals(AxisBands.Band.UPPER_TRANSITION, AxisBands.ofY(320));
        assertEquals(AxisBands.Band.UPPER_TRANSITION, AxisBands.ofY(639));
        assertEquals(AxisBands.Band.END, AxisBands.ofY(640));
        assertEquals(AxisBands.Band.END, AxisBands.ofY(895));
        assertEquals(AxisBands.Band.ABOVE_WORLD, AxisBands.ofY(896));
    }

    @Test
    void coordinateOffsetsAndGameplayRules() {
        assertEquals(0, AxisBands.Band.NETHER.toNativeY(-400));
        assertEquals(127, AxisBands.Band.NETHER.toNativeY(-273));
        assertEquals(-64, AxisBands.Band.OVERWORLD.toNativeY(-64));
        assertEquals(319, AxisBands.Band.OVERWORLD.toNativeY(319));
        assertEquals(0, AxisBands.Band.END.toNativeY(640));
        assertEquals(255, AxisBands.Band.END.toNativeY(895));

        assertFalse(AxisBands.bedsWork(-273));
        assertTrue(AxisBands.bedsWork(-272));
        assertTrue(AxisBands.bedsWork(639));
        assertFalse(AxisBands.bedsWork(640));

        assertTrue(AxisBands.respawnAnchorsWork(-273));
        assertFalse(AxisBands.respawnAnchorsWork(-272));

        assertFalse(AxisBands.hasSkylight(-273));
        assertTrue(AxisBands.hasSkylight(-272));
        assertTrue(AxisBands.hasSkylight(639));
        assertFalse(AxisBands.hasSkylight(640));

        assertTrue(AxisBands.isNetherRoofSeamY(-277));
        assertTrue(AxisBands.isNetherRoofSeamY(-273));
        assertFalse(AxisBands.isNetherRoofSeamY(-278));
        assertTrue(AxisBands.isOverworldFloorSeamY(-64));
        assertTrue(AxisBands.isOverworldFloorSeamY(-60));
        assertFalse(AxisBands.isOverworldFloorSeamY(-59));
    }

    @Test
    void verticalBoundaryPrefetchTargetsNextBand() {
        // Middle of Overworld with no vertical velocity: no adjacent band needed.
        assertTrue(AxisWorlds.adjacentSourceBandsForPrefetch(64, 0.0).isEmpty());
        // Within 2 cubes of Overworld floor -> pre-warm Nether.
        assertEquals(java.util.List.of(AxisBands.Band.NETHER),
                AxisWorlds.adjacentSourceBandsForPrefetch(-40, 0.0));
        // Overworld descending near lower seam -> pre-warm Nether.
        assertEquals(java.util.List.of(AxisBands.Band.NETHER),
                AxisWorlds.adjacentSourceBandsForPrefetch(-10, -0.2));
        // Within 2 cubes of Overworld ceiling -> pre-warm End.
        assertEquals(java.util.List.of(AxisBands.Band.END),
                AxisWorlds.adjacentSourceBandsForPrefetch(300, 0.0));
        // Nether near roof -> pre-warm Overworld.
        assertEquals(java.util.List.of(AxisBands.Band.OVERWORLD),
                AxisWorlds.adjacentSourceBandsForPrefetch(-290, 0.0));
        // Lower transition climbing upward -> pre-warm Overworld.
        assertEquals(java.util.List.of(AxisBands.Band.OVERWORLD),
                AxisWorlds.adjacentSourceBandsForPrefetch(-160, 0.2));
        // Lower transition digging downward -> pre-warm Nether.
        assertEquals(java.util.List.of(AxisBands.Band.NETHER),
                AxisWorlds.adjacentSourceBandsForPrefetch(-160, -0.2));
        // Upper transition flying upward -> pre-warm End.
        assertEquals(java.util.List.of(AxisBands.Band.END),
                AxisWorlds.adjacentSourceBandsForPrefetch(480, 0.3));
        // End near floor -> pre-warm Overworld.
        assertEquals(java.util.List.of(AxisBands.Band.OVERWORLD),
                AxisWorlds.adjacentSourceBandsForPrefetch(660, 0.0));
    }

    @Test
    void mergePrefetchPathsInterleavesNearestFirstAcrossPlayers() {
        var p1 = java.util.List.of(
                new net.minecraft.world.level.ChunkPos(0, 0),
                new net.minecraft.world.level.ChunkPos(1, 0),
                new net.minecraft.world.level.ChunkPos(2, 0),
                new net.minecraft.world.level.ChunkPos(3, 0));
        var p2 = java.util.List.of(
                new net.minecraft.world.level.ChunkPos(10, 0),
                new net.minecraft.world.level.ChunkPos(11, 0),
                new net.minecraft.world.level.ChunkPos(1, 0)); // overlaps p1[1]

        var merged = AxisWorlds.mergePrefetchPaths(java.util.List.of(p1, p2));
        // Both players' nearest columns precede farther columns, neither player overwrites the other,
        // and overlapping columns keep their earliest (nearest) slot.
        assertEquals(java.util.List.of(
                new net.minecraft.world.level.ChunkPos(0, 0),
                new net.minecraft.world.level.ChunkPos(10, 0),
                new net.minecraft.world.level.ChunkPos(1, 0),
                new net.minecraft.world.level.ChunkPos(11, 0),
                new net.minecraft.world.level.ChunkPos(2, 0),
                new net.minecraft.world.level.ChunkPos(3, 0)), merged);
    }
}
