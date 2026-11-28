package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.axismundi.gen.AxisFarColumn;
import io.github.pirut.axismundi.gen.AxisTransitions;
import io.github.pirut.axismundi.gen.SourceColumnSnapshot;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.junit.jupiter.api.Test;

class AxisTransitionsTest {
    private static final long SEED = 424242L;

    @Test
    void lowerTransitionLithologyProgressesWithNoFlatShelfAndZeroUnbreakableBlocks() {
        AxisTransitions transitions = new AxisTransitions(SEED, (x, z) -> false);

        Map<Block, Integer> bottomCounts = new HashMap<>();
        Map<Block, Integer> midCounts = new HashMap<>();
        Map<Block, Integer> topCounts = new HashMap<>();
        Set<Block> seamBottomBlocks = new HashSet<>();
        Set<Block> seamTopBlocks = new HashSet<>();

        for (int z = -48; z < 48; z += 3) {
            for (int x = -48; x < 48; x += 3) {
                for (int y = AxisBands.LOWER_TRANSITION_MIN_Y; y <= AxisBands.LOWER_TRANSITION_MAX_Y; y++) {
                    BlockState state = transitions.sampleLowerBlock(x, y, z);
                    assertFalse(state.is(Blocks.BEDROCK), "Lower transition must never place bedrock");
                    assertTrue(state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) >= 0.0F,
                            "Lower transition block must be breakable, got " + state + " at " + x + "," + y + "," + z);

                    Block block = state.getBlock();
                    if (y == AxisBands.LOWER_TRANSITION_MIN_Y) seamBottomBlocks.add(block);
                    if (y == AxisBands.LOWER_TRANSITION_MAX_Y) seamTopBlocks.add(block);

                    if (y <= -240) {
                        bottomCounts.merge(block, 1, Integer::sum);
                    } else if (y >= -205 && y <= -140) {
                        midCounts.merge(block, 1, Integer::sum);
                    } else if (y >= -95) {
                        topCounts.merge(block, 1, Integer::sum);
                    }
                }
            }
        }

        // Bottom is dominated by Nether lithology (netherrack & blackstone), top by deepslate & tuff.
        int bottomNether = bottomCounts.getOrDefault(Blocks.NETHERRACK, 0) + bottomCounts.getOrDefault(Blocks.BLACKSTONE, 0);
        int bottomDeepslate = bottomCounts.getOrDefault(Blocks.DEEPSLATE, 0);
        assertTrue(bottomNether > bottomDeepslate * 5,
                "Bottom of lower transition should be dominated by netherrack/blackstone, counts=" + bottomCounts);

        // Mid band contains basalt, blackstone, magma, and localized lava pockets.
        assertTrue(midCounts.getOrDefault(Blocks.BASALT, 0) > 0, "Mid band must include basalt");
        assertTrue(midCounts.getOrDefault(Blocks.BLACKSTONE, 0) > 0, "Mid band must include blackstone");
        assertTrue(midCounts.getOrDefault(Blocks.MAGMA_BLOCK, 0) > 0, "Mid band must include magma");
        assertTrue(midCounts.getOrDefault(Blocks.LAVA, 0) > 0, "Mid band must include localized lava pockets");
        assertTrue(midCounts.getOrDefault(Blocks.CAVE_AIR, 0) > 0, "Mid band must include natural caverns");

        // Top is dominated by deepslate & tuff.
        int topDeep = topCounts.getOrDefault(Blocks.DEEPSLATE, 0) + topCounts.getOrDefault(Blocks.TUFF, 0);
        int topNetherrack = topCounts.getOrDefault(Blocks.NETHERRACK, 0);
        assertTrue(topDeep > topNetherrack * 10,
                "Top of lower transition should be dominated by deepslate/tuff, counts=" + topCounts);
        assertTrue(topCounts.getOrDefault(Blocks.TUFF, 0) > 0, "Upper lower-transition must include tuff");

        // Noise-warped strata prevent flat single-material shelves at both seams.
        assertTrue(seamBottomBlocks.size() >= 2,
                "Bottom seam (-272) must blend multiple rock types with no flat shelf, got " + seamBottomBlocks);
        assertTrue(seamTopBlocks.size() >= 2,
                "Top seam (-65) must blend multiple rock types with no flat shelf, got " + seamTopBlocks);
    }

    @Test
    void naturalVentOpensOnlyWhenBothSourceEndpointsAreOpen() {
        BlockPos anchor = AxisTransitions.ventCandidateForCell(SEED, 0, 0);
        int vx = anchor.getX();
        int vz = anchor.getZ();

        // Truth table: only (netherOpen && overworldOpen) opens a continuous shaft at the anchor.
        for (boolean netherOpen : new boolean[]{false, true}) {
            for (boolean overworldOpen : new boolean[]{false, true}) {
                boolean bothOpen = netherOpen && overworldOpen;
                AxisTransitions transitions = new AxisTransitions(SEED, (x, z) -> bothOpen);

                int airCount = 0;
                int total = AxisBands.LOWER_TRANSITION_MAX_Y - AxisBands.LOWER_TRANSITION_MIN_Y + 1;
                for (int y = AxisBands.LOWER_TRANSITION_MIN_Y; y <= AxisBands.LOWER_TRANSITION_MAX_Y; y++) {
                    if (transitions.sampleLowerBlock(vx, y, vz).isAir()) {
                        airCount++;
                    }
                }

                if (bothOpen) {
                    // Both seams at the anchor must be open air when both source endpoints are open.
                    assertTrue(transitions.sampleLowerBlock(vx, AxisBands.LOWER_TRANSITION_MIN_Y, vz).isAir(),
                            "Open vent must reach bottom seam (-272) at anchor");
                    assertTrue(transitions.sampleLowerBlock(vx, AxisBands.LOWER_TRANSITION_MAX_Y, vz).isAir(),
                            "Open vent must reach top seam (-65) at anchor");
                    assertTrue(airCount > total / 2,
                            "Open vent must carve a substantial vertical shaft, airCount=" + airCount + "/" + total);
                } else {
                    // Closed on either end -> seam boundaries at anchor remain uncarved rock.
                    assertFalse(transitions.sampleLowerBlock(vx, AxisBands.LOWER_TRANSITION_MIN_Y, vz).isAir(),
                            "Closed vent (nether=" + netherOpen + ", ow=" + overworldOpen + ") must not open at -272");
                    assertFalse(transitions.sampleLowerBlock(vx, AxisBands.LOWER_TRANSITION_MAX_Y, vz).isAir(),
                            "Closed vent (nether=" + netherOpen + ", ow=" + overworldOpen + ") must not open at -65");
                }
            }
        }
    }

    @Test
    void sourceEndpointOpennessChecksRespectAirSolidAndLava() {
        // Synthetic Nether snapshots (native sections 0..7 -> native Y 0..127).
        SourceColumnSnapshot solidNether = syntheticSnapshot(AxisBands.Band.NETHER, 0, 8, Blocks.NETHERRACK.defaultBlockState(), null, 0, 0);
        assertFalse(AxisTransitions.isNetherEndpointOpen(solidNether, 4, 4), "Solid Nether roof must be closed");

        SourceColumnSnapshot openNether = syntheticSnapshot(AxisBands.Band.NETHER, 0, 8, Blocks.NETHERRACK.defaultBlockState(),
                Blocks.AIR.defaultBlockState(), 118, 121);
        assertTrue(AxisTransitions.isNetherEndpointOpen(openNether, 4, 4), "Air pocket under Nether roof must be open");

        // Lava sitting between roof (126) and air pocket (118..120) must reject endpoint.
        SourceColumnSnapshot lavaNether = syntheticSnapshotWithLava(AxisBands.Band.NETHER, 0, 8,
                Blocks.NETHERRACK.defaultBlockState(), 116, 119, 123);
        assertFalse(AxisTransitions.isNetherEndpointOpen(lavaNether, 4, 4), "Lava above Nether pocket must close endpoint");

        // Synthetic Overworld snapshots (native sections -4..19 -> native Y -64..319).
        SourceColumnSnapshot solidOw = syntheticSnapshot(AxisBands.Band.OVERWORLD, -4, 24, Blocks.DEEPSLATE.defaultBlockState(), null, 0, 0);
        assertFalse(AxisTransitions.isOverworldEndpointOpen(solidOw, 4, 4), "Solid Overworld floor must be closed");

        SourceColumnSnapshot openOw = syntheticSnapshot(AxisBands.Band.OVERWORLD, -4, 24, Blocks.DEEPSLATE.defaultBlockState(),
                Blocks.AIR.defaultBlockState(), -53, -49);
        assertTrue(AxisTransitions.isOverworldEndpointOpen(openOw, 4, 4), "Dry Overworld cave above floor must be open");

        SourceColumnSnapshot lavaOw = syntheticSnapshotWithLava(AxisBands.Band.OVERWORLD, -4, 24,
                Blocks.DEEPSLATE.defaultBlockState(), -53, -49, -58);
        assertFalse(AxisTransitions.isOverworldEndpointOpen(lavaOw, 4, 4), "Lava below Overworld cave must close endpoint");
    }

    @Test
    void upperTransitionIsletsAreSparseIncreaseTowardEndAndStayClearOfDragonArena() {
        AxisTransitions transitions = new AxisTransitions(SEED, (x, z) -> false);

        // 1. Dragon arena exclusion cylinder (r < 128) must be 100% air.
        for (int z = -128; z <= 128; z += 4) {
            for (int x = -128; x <= 128; x += 4) {
                if (x * x + z * z >= AxisTransitions.ISLET_EXCLUSION_RADIUS * AxisTransitions.ISLET_EXCLUSION_RADIUS) continue;
                for (int y = AxisBands.UPPER_TRANSITION_MIN_Y; y <= AxisBands.UPPER_TRANSITION_MAX_Y; y += 3) {
                    assertTrue(transitions.sampleUpperBlock(x, y, z).isAir(),
                            "Upper transition must remain clear inside r < 128 at " + x + "," + y + "," + z);
                }
            }
        }

        // 2. Scan a broad outer band (12x12 = 144 islet cells of 64x64) to check coverage, vertical ramp, & blocks.
        int totalColumns = 0;
        int coveredColumns = 0;
        int lowerHalfBlocks = 0;
        int upperHalfBlocks = 0;
        int endStoneBlocks = 0;
        int obsidianBlocks = 0;

        for (int cz = 3; cz < 15; cz++) {
            for (int cx = 3; cx < 15; cx++) {
                int baseX = cx * AxisTransitions.ISLET_CELL_SIZE;
                int baseZ = cz * AxisTransitions.ISLET_CELL_SIZE;
                for (int lz = 0; lz < AxisTransitions.ISLET_CELL_SIZE; lz += 2) {
                    for (int lx = 0; lx < AxisTransitions.ISLET_CELL_SIZE; lx += 2) {
                        int wx = baseX + lx;
                        int wz = baseZ + lz;
                        totalColumns++;
                        boolean columnHit = false;
                        for (int y = AxisBands.UPPER_TRANSITION_MIN_Y; y <= AxisBands.UPPER_TRANSITION_MAX_Y; y += 2) {
                            BlockState state = transitions.sampleUpperBlock(wx, y, wz);
                            if (state.isAir()) continue;
                            columnHit = true;
                            assertTrue(y >= AxisTransitions.ISLET_MIN_Y && y <= AxisTransitions.ISLET_MAX_Y,
                                    "Islet block out of bounds [336..607] at y=" + y);
                            assertTrue(state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) >= 0.0F,
                                    "Upper transition block must be breakable: " + state);
                            assertTrue(state.is(Blocks.END_STONE) || state.is(Blocks.OBSIDIAN),
                                    "Unexpected upper transition block: " + state);
                            if (state.is(Blocks.END_STONE)) endStoneBlocks++;
                            if (state.is(Blocks.OBSIDIAN)) obsidianBlocks++;
                            if (y < 480) lowerHalfBlocks++;
                            else upperHalfBlocks++;
                        }
                        if (columnHit) coveredColumns++;
                    }
                }
            }
        }

        double coverage = (double) coveredColumns / totalColumns;
        assertTrue(endStoneBlocks > 0, "Upper transition must generate end-stone islets");
        assertTrue(coverage > 0.0005 && coverage < 0.01,
                String.format("Upper transition horizontal coverage must be < 1%% (got %.4f%%)", coverage * 100.0));
        assertTrue(upperHalfBlocks > lowerHalfBlocks * 1.5,
                "Upper transition islet density must increase toward 640 (lower=" + lowerHalfBlocks + ", upper=" + upperHalfBlocks + ")");
        assertTrue(endStoneBlocks > obsidianBlocks * 5,
                "Islets should be primarily end stone with sparse obsidian flecks (endStone=" + endStoneBlocks + ", obsidian=" + obsidianBlocks + ")");
    }

    @Test
    void farColumnEndRegionBoundsSkipVoidRing() {
        assertTrue(AxisFarColumn.columnIntersectsEndRegions(0, 0, 32), "Origin intersects main End island");
        assertTrue(AxisFarColumn.columnIntersectsEndRegions(-160, 0, 32), "Edge of main End island intersects");
        assertFalse(AxisFarColumn.columnIntersectsEndRegions(320, 0, 64), "Void ring (320..383) must skip End sampling");
        assertFalse(AxisFarColumn.columnIntersectsEndRegions(512, 512, 64), "Diagonal void ring (r ~ 724..815) must skip End sampling");
        assertTrue(AxisFarColumn.columnIntersectsEndRegions(1024, 0, 64), "Outer End (x >= 960) intersects");
    }

    private static SourceColumnSnapshot syntheticSnapshot(
            AxisBands.Band band, int minSecY, int count,
            BlockState fill, BlockState pocket, int pocketMinY, int pocketMaxY) {
        SourceColumnSnapshot.SectionCopy[] secs = new SourceColumnSnapshot.SectionCopy[count];
        for (int i = 0; i < count; i++) {
            PalettedContainer<BlockState> states = new PalettedContainer<>(
                    Block.BLOCK_STATE_REGISTRY, fill, PalettedContainer.Strategy.SECTION_STATES);
            int secBaseY = (minSecY + i) << 4;
            if (pocket != null) {
                for (int ly = 0; ly < 16; ly++) {
                    int wy = secBaseY + ly;
                    if (wy >= pocketMinY && wy <= pocketMaxY) {
                        states.set(4, ly, 4, pocket);
                    }
                }
            }
            secs[i] = new SourceColumnSnapshot.SectionCopy(states, null);
        }
        return new SourceColumnSnapshot(
                band, 0, 0, minSecY, secs,
                List.of(), List.of(), List.of(), List.of(),
                new short[count][0], Map.of(), Map.of(), null, null);
    }

    private static SourceColumnSnapshot syntheticSnapshotWithLava(
            AxisBands.Band band, int minSecY, int count,
            BlockState fill, int airMinY, int airMaxY, int lavaY) {
        SourceColumnSnapshot.SectionCopy[] secs = new SourceColumnSnapshot.SectionCopy[count];
        for (int i = 0; i < count; i++) {
            PalettedContainer<BlockState> states = new PalettedContainer<>(
                    Block.BLOCK_STATE_REGISTRY, fill, PalettedContainer.Strategy.SECTION_STATES);
            int secBaseY = (minSecY + i) << 4;
            for (int ly = 0; ly < 16; ly++) {
                int wy = secBaseY + ly;
                if (wy >= airMinY && wy <= airMaxY) {
                    states.set(4, ly, 4, Blocks.AIR.defaultBlockState());
                } else if (wy == lavaY) {
                    states.set(4, ly, 4, Blocks.LAVA.defaultBlockState());
                }
            }
            secs[i] = new SourceColumnSnapshot.SectionCopy(states, null);
        }
        return new SourceColumnSnapshot(
                band, 0, 0, minSecY, secs,
                List.of(), List.of(), List.of(), List.of(),
                new short[count][0], Map.of(), Map.of(), null, null);
    }
}
