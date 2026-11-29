package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.axismundi.gen.AxisFarColumn;
import io.github.pirut.axismundi.gen.AxisTransitions;
import io.github.pirut.axismundi.gen.SourceColumnSnapshot;
import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import java.lang.reflect.Proxy;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.Direction;
import java.lang.reflect.Proxy;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GrowingPlantHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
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

                int levelsWithAir = 0;
                int total = AxisBands.LOWER_TRANSITION_MAX_Y - AxisBands.LOWER_TRANSITION_MIN_Y + 1;
                for (int y = AxisBands.LOWER_TRANSITION_MIN_Y; y <= AxisBands.LOWER_TRANSITION_MAX_Y; y++) {
                    boolean anyAir = false;
                    for (int dz = -AxisTransitions.MAX_VENT_EXTENT; dz <= AxisTransitions.MAX_VENT_EXTENT && !anyAir; dz++) {
                        for (int dx = -AxisTransitions.MAX_VENT_EXTENT; dx <= AxisTransitions.MAX_VENT_EXTENT; dx++) {
                            if (transitions.sampleLowerBlock(vx + dx, y, vz + dz).isAir()) {
                                anyAir = true;
                                break;
                            }
                        }
                    }
                    if (anyAir) levelsWithAir++;
                }

                if (bothOpen) {
                    // Both seams at the anchor must be open air when both source endpoints are open.
                    assertTrue(transitions.sampleLowerBlock(vx, AxisBands.LOWER_TRANSITION_MIN_Y, vz).isAir(),
                            "Open vent must reach bottom seam (-272) at anchor");
                    assertTrue(transitions.sampleLowerBlock(vx, AxisBands.LOWER_TRANSITION_MAX_Y, vz).isAir(),
                            "Open vent must reach top seam (-65) at anchor");
                    assertEquals(total, levelsWithAir,
                            "Open stepped vent must have open air at every Y level across lower transition");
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
                Blocks.AIR.defaultBlockState(), 124, 127);
        assertTrue(AxisTransitions.isNetherEndpointOpen(openNether, 4, 4), "Continuous dry opening at Nether roof (127 downward) must be open");

        // Lava immediately below a continuous Nether opening must reject endpoint.
        SourceColumnSnapshot lavaNether = syntheticSnapshotWithLava(AxisBands.Band.NETHER, 0, 8,
                Blocks.NETHERRACK.defaultBlockState(), 125, 127, 124);
        assertFalse(AxisTransitions.isNetherEndpointOpen(lavaNether, 4, 4), "Lava adjacent to Nether opening must close endpoint");

        // Synthetic Overworld snapshots (native sections -4..19 -> native Y -64..319).
        SourceColumnSnapshot solidOw = syntheticSnapshot(AxisBands.Band.OVERWORLD, -4, 24, Blocks.DEEPSLATE.defaultBlockState(), null, 0, 0);
        assertFalse(AxisTransitions.isOverworldEndpointOpen(solidOw, 4, 4), "Solid Overworld floor must be closed");

        SourceColumnSnapshot openOw = syntheticSnapshot(AxisBands.Band.OVERWORLD, -4, 24, Blocks.DEEPSLATE.defaultBlockState(),
                Blocks.AIR.defaultBlockState(), -64, -60);
        assertTrue(AxisTransitions.isOverworldEndpointOpen(openOw, 4, 4), "Continuous dry opening at Overworld floor (-64 upward) must be open");

        SourceColumnSnapshot lavaOw = syntheticSnapshotWithLava(AxisBands.Band.OVERWORLD, -4, 24,
                Blocks.DEEPSLATE.defaultBlockState(), -64, -62, -61);
        assertFalse(AxisTransitions.isOverworldEndpointOpen(lavaOw, 4, 4), "Lava adjacent to Overworld opening must close endpoint");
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
        assertTrue(coverage > 0.02 && coverage < 0.25,
                String.format("Upper transition combined horizontal coverage should reflect ramping islets (got %.4f%%)", coverage * 100.0));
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


    @Test
    void s1_ventProbeRejectsAirBehindSolidRockAndUnopenedSeamBedrock() {
        // S1: Air pocket behind solid rock at Overworld floor (-64..-60 solid, -53..-49 air) MUST be closed.
        SourceColumnSnapshot pluggedOw = syntheticSnapshot(AxisBands.Band.OVERWORLD, -4, 24,
                Blocks.DEEPSLATE.defaultBlockState(), Blocks.AIR.defaultBlockState(), -53, -49);
        assertFalse(AxisTransitions.isOverworldEndpointOpen(pluggedOw, 4, 4),
                "S1: Air pocket behind solid Overworld rock must NOT open a vent");

        // S1: Air pocket behind solid rock at Nether roof (127..123 solid, 116..119 air) MUST be closed.
        SourceColumnSnapshot pluggedNether = syntheticSnapshot(AxisBands.Band.NETHER, 0, 8,
                Blocks.NETHERRACK.defaultBlockState(), Blocks.AIR.defaultBlockState(), 116, 119);
        assertFalse(AxisTransitions.isNetherEndpointOpen(pluggedNether, 4, 4),
                "S1: Air pocket behind solid Nether roof must NOT open a vent");

        // S1: Bedrock at seam (-64 or 127) becomes solid deepslate/netherrack after approved substitution -> closed.
        SourceColumnSnapshot bedrockCapOw = syntheticSnapshotWithLayer(AxisBands.Band.OVERWORLD, -4, 24,
                Blocks.AIR.defaultBlockState(), Blocks.BEDROCK.defaultBlockState(), -64);
        assertFalse(AxisTransitions.isOverworldEndpointOpen(bedrockCapOw, 4, 4),
                "S1: Bedrock at -64 becomes solid deepslate after substitution and must close endpoint");

        SourceColumnSnapshot bedrockCapNether = syntheticSnapshotWithLayer(AxisBands.Band.NETHER, 0, 8,
                Blocks.AIR.defaultBlockState(), Blocks.BEDROCK.defaultBlockState(), 127);
        assertFalse(AxisTransitions.isNetherEndpointOpen(bedrockCapNether, 4, 4),
                "S1: Bedrock at 127 becomes solid netherrack/basalt after substitution and must close endpoint");

        // S1: Multi-block mouth check — all 5 offsets of the mouth must be open; plugging a single side block closes it.
        SourceColumnSnapshot fullAirOw = syntheticSnapshot(AxisBands.Band.OVERWORLD, -4, 24,
                Blocks.AIR.defaultBlockState(), null, 0, 0);
        assertTrue(AxisTransitions.isOverworldMouthOpen((cx, cz) -> fullAirOw, 4, 4),
                "S1: Fully open 5-block Overworld mouth must pass");
        SourceColumnSnapshot partialPlugOw = syntheticSnapshot(AxisBands.Band.OVERWORLD, -4, 24,
                Blocks.AIR.defaultBlockState(), Blocks.DEEPSLATE.defaultBlockState(), -64, -63);
        // syntheticSnapshot puts plug at (4, y, 4); testing mouth centered at (3, 4) puts (4, 4) at mouth offset (+1, 0)!
        assertFalse(AxisTransitions.isOverworldMouthOpen((cx, cz) -> partialPlugOw, 3, 4),
                "S1: Plugging a single offset of the multi-block Overworld mouth must reject the vent");

        SourceColumnSnapshot openFloorNether = syntheticSnapshotWithFloor(AxisBands.Band.NETHER, 0, 8,
                Blocks.NETHERRACK.defaultBlockState(), 124);
        assertTrue(AxisTransitions.isNetherMouthOpen((cx, cz) -> openFloorNether, 4, 4),
                "S1+N2: Open 5-block Nether mouth above a real solid floor (nativeY=124) must pass");
        SourceColumnSnapshot floorlessNether = syntheticSnapshot(AxisBands.Band.NETHER, 0, 8,
                Blocks.AIR.defaultBlockState(), null, 0, 0);
        assertFalse(AxisTransitions.isNetherMouthOpen((cx, cz) -> floorlessNether, 4, 4),
                "N2: Floorless Nether drop with no solid vine anchor within cubeY=-18 must be rejected");
        SourceColumnSnapshot partialPlugNether = syntheticSnapshot(AxisBands.Band.NETHER, 0, 8,
                Blocks.AIR.defaultBlockState(), Blocks.NETHERRACK.defaultBlockState(), 126, 127);
        assertFalse(AxisTransitions.isNetherMouthOpen((cx, cz) -> partialPlugNether, 3, 4),
                "S1: Plugging a single offset of the multi-block Nether mouth must reject the vent");
    }

    @Test
    void s4_openVentHasOffsetLandingsAndMaxUninterruptedDropAtMost23Blocks() {
        AxisTransitions transitions = new AxisTransitions(SEED, (x, z) -> true);
        BlockPos anchor = AxisTransitions.ventCandidateForCell(SEED, 0, 0);
        int vx = anchor.getX();
        int vz = anchor.getZ();

        int maxDrop = 0;
        int minY = AxisBands.LOWER_TRANSITION_MIN_Y;
        int maxY = AxisBands.LOWER_TRANSITION_MAX_Y;
        int radius = AxisTransitions.MAX_VENT_EXTENT;
        for (int z = vz - radius; z <= vz + radius; z++) {
            for (int x = vx - radius; x <= vx + radius; x++) {
                int run = 0;
                for (int y = maxY; y >= minY; y--) {
                    if (transitions.sampleLowerBlock(x, y, z).isAir()) {
                        run++;
                        if (run > maxDrop) maxDrop = run;
                    } else {
                        run = 0;
                    }
                }
            }
        }
        assertTrue(maxDrop <= 23,
                "S4: Open vent max uninterrupted vertical fall must be <= 23 blocks (got " + maxDrop + ")");

        // Also verify continuous 6-connected air path from bottom mouth (vx, -272, vz) to top mouth (vx, -65, vz).
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        java.util.HashSet<BlockPos> visited = new java.util.HashSet<>();
        BlockPos start = new BlockPos(vx, minY, vz);
        BlockPos goal = new BlockPos(vx, maxY, vz);
        assertTrue(transitions.sampleLowerBlock(start.getX(), start.getY(), start.getZ()).isAir());
        queue.add(start);
        visited.add(start);
        int[][] dirs = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
        boolean reached = false;
        while (!queue.isEmpty()) {
            BlockPos cur = queue.poll();
            if (cur.equals(goal)) {
                reached = true;
                break;
            }
            for (int[] d : dirs) {
                int nx = cur.getX() + d[0];
                int ny = cur.getY() + d[1];
                int nz = cur.getZ() + d[2];
                if (ny < minY || ny > maxY) continue;
                if (Math.abs(nx - vx) > radius || Math.abs(nz - vz) > radius) continue;
                BlockPos np = new BlockPos(nx, ny, nz);
                if (visited.contains(np)) continue;
                if (transitions.sampleLowerBlock(nx, ny, nz).isAir()) {
                    visited.add(np);
                    queue.add(np);
                }
            }
        }
        assertTrue(reached, "S4: Stepped vent must remain continuously connected from -272 to -65");
    }

    @Test
    void s5_lavaPocketsHaveSolidShellAcrossCubeBorders() {
        AxisTransitions transitions = new AxisTransitions(SEED, (x, z) -> false);
        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        // Specifically check Sol's reproducer (22, -159, 20) and a broad multi-cube volume crossing cube borders.
        int lavaChecked = 0;
        for (int y = AxisBands.LOWER_TRANSITION_MIN_Y; y <= AxisBands.LOWER_TRANSITION_MAX_Y; y++) {
            for (int z = -16; z < 48; z++) {
                for (int x = -16; x < 48; x++) {
                    BlockState state = transitions.sampleLowerBlock(x, y, z);
                    if (!state.is(Blocks.LAVA)) continue;
                    lavaChecked++;
                    for (int[] d : dirs) {
                        int nx = x + d[0];
                        int ny = y + d[1];
                        int nz = z + d[2];
                        assertTrue(ny >= AxisBands.LOWER_TRANSITION_MIN_Y && ny <= AxisBands.LOWER_TRANSITION_MAX_Y,
                                "S5: Lava must stay strictly inside lower transition at (" + x + "," + y + "," + z + ")");
                        BlockState neighbor = transitions.sampleLowerBlock(nx, ny, nz);
                        assertFalse(neighbor.isAir(),
                                "S5: Lava at (" + x + "," + y + "," + z + ") must not touch air at (" + nx + "," + ny + "," + nz + ")");
                    }
                }
            }
        }
        assertTrue(lavaChecked > 0, "Sample volume must contain enclosed lava pockets");
    }

    @Test
    void s6_upperTransitionIsletCoverageRampsTo3To5PercentNearTopAndHitsY606To607() {
        AxisTransitions transitions = new AxisTransitions(SEED, (x, z) -> false);
        int totalCols = 0;
        int covBand336 = 0;
        int covBand432 = 0;
        int covBand528 = 0;
        int covBand600 = 0;
        int covBand606 = 0;

        // 16x16 islet cells (1024x1024 blocks) well outside r < 128, step 4 horizontally -> 65,536 columns.
        for (int cz = 3; cz < 19; cz++) {
            for (int cx = 3; cx < 19; cx++) {
                int bx = cx * AxisTransitions.ISLET_CELL_SIZE;
                int bz = cz * AxisTransitions.ISLET_CELL_SIZE;
                for (int lz = 0; lz < AxisTransitions.ISLET_CELL_SIZE; lz += 4) {
                    for (int lx = 0; lx < AxisTransitions.ISLET_CELL_SIZE; lx += 4) {
                        int wx = bx + lx;
                        int wz = bz + lz;
                        totalCols++;
                        boolean h336 = false, h432 = false, h528 = false, h600 = false, h606 = false;
                        for (int y = AxisTransitions.ISLET_MIN_Y; y <= AxisTransitions.ISLET_MAX_Y; y++) {
                            if (transitions.sampleUpperBlock(wx, y, wz).isAir()) continue;
                            if (y <= 383) h336 = true;
                            else if (y >= 432 && y <= 479) h432 = true;
                            else if (y >= 528 && y <= 575) h528 = true;
                            if (y >= 600 && y <= 607) h600 = true;
                            if (y >= 606 && y <= 607) h606 = true;
                        }
                        if (h336) covBand336++;
                        if (h432) covBand432++;
                        if (h528) covBand528++;
                        if (h600) covBand600++;
                        if (h606) covBand606++;
                    }
                }
            }
        }
        double p336 = 100.0 * covBand336 / totalCols;
        double p432 = 100.0 * covBand432 / totalCols;
        double p528 = 100.0 * covBand528 / totalCols;
        double p600 = 100.0 * covBand600 / totalCols;
        double p606 = 100.0 * covBand606 / totalCols;
        System.out.printf("S6_ISLET_COVERAGE: Y336-383=%.3f%% Y432-479=%.3f%% Y528-575=%.3f%% Y600-607=%.3f%% Y606-607=%.3f%%%n",
                p336, p432, p528, p600, p606);
        assertTrue(p336 > 0.0 && p336 < 1.0,
                String.format("S6: Near-Y336 coverage should be sparse (<1%%), got %.3f%%", p336));
        assertTrue(p432 > p336 && p528 > p432,
                String.format("S6: Coverage must ramp up with altitude: 336=%.3f%%, 432=%.3f%%, 528=%.3f%%", p336, p432, p528));
        assertTrue(p600 >= 2.5 && p600 <= 6.5,
                String.format("S6: Y600..607 projected coverage should be ~3-5%% (2.5-6.5%%), got %.3f%%", p600));
        assertTrue(p606 > 0.2,
                String.format("S6: Y606..607 coverage must be non-zero (>0.2%%), got %.3f%%", p606));
    }


    @FunctionalInterface
    private interface BlockLookup {
        BlockState get(int x, int y, int z);
    }

    @Test
    void n2_openVentHasSupportedTwistingVinesAndSafeBidirectionalRoute() {
        // Test both a shallow Nether cavern (floor at world Y=-276, nativeY=124) and a deeper one
        // (floor at world Y=-284, nativeY=116) using ACTUAL generated Nether seam blocks (cubeY=-18),
        // ACTUAL Lower Transition blocks (-272..-65), and ACTUAL Overworld mouth blocks (-64..-63)
        // with ZERO assumed footing.
        for (int floorWorldY : new int[]{-276, -284}) {
            verifyRealSeamVentTraversal(floorWorldY);
        }
    }

    private void verifyRealSeamVentTraversal(int floorWorldY) {
        int floorNativeY = floorWorldY - AxisBands.NETHER_OFFSET; // -276 -> 124, -284 -> 116
        SourceColumnSnapshot openNetherSnap = syntheticSnapshotWithFloor(
                AxisBands.Band.NETHER, 0, 8, Blocks.NETHERRACK.defaultBlockState(), floorNativeY);
        SourceColumnSnapshot openOwSnap = syntheticSnapshot(
                AxisBands.Band.OVERWORLD, -4, 24, Blocks.AIR.defaultBlockState(), null, 0, 0);

        AxisTransitions openTransitions = new AxisTransitions(
                SEED,
                (wx, wz) -> AxisTransitions.isOverworldMouthOpen((cx, cz) -> openOwSnap, wx, wz)
                        && AxisTransitions.isNetherMouthOpen((cx, cz) -> openNetherSnap, wx, wz));
        AxisTransitions closedTransitions = new AxisTransitions(SEED, (x, z) -> false);

        BlockPos anchor = AxisTransitions.ventCandidateForCell(SEED, 0, 0);
        int vx = anchor.getX();
        int vz = anchor.getZ();
        int minNetherCubeY = AxisBands.NETHER_MAX_CUBE_Y << 4; // -288
        int minY = AxisBands.LOWER_TRANSITION_MIN_Y;           // -272
        int maxY = AxisBands.LOWER_TRANSITION_MAX_Y;           // -65
        int radius = AxisTransitions.MAX_VENT_EXTENT;

        // Generate the actual top Nether seam sections (cubeY = -18) around the vent and run the exact
        // same decorateOpenVentNetherMouth hook that AxisGenerator.generateFromSource invokes.
        java.util.Map<Long, LevelChunkSection> netherSeamSections = new java.util.HashMap<>();
        int minCx = Math.floorDiv(vx - radius, 16);
        int maxCx = Math.floorDiv(vx + radius, 16);
        int minCz = Math.floorDiv(vz - radius, 16);
        int maxCz = Math.floorDiv(vz + radius, 16);
        int topNetherNativeSec = AxisBands.Band.NETHER.toNativeSectionY(AxisBands.NETHER_MAX_CUBE_Y);

        for (int cz = minCz; cz <= maxCz; cz++) {
            for (int cx = minCx; cx <= maxCx; cx++) {
                LevelChunkSection openSec = copyStatesOnlySection(openNetherSnap.sectionForNativeY(topNetherNativeSec));
                openTransitions.decorateOpenVentNetherMouth(openSec, cx, AxisBands.NETHER_MAX_CUBE_Y, cz);
                netherSeamSections.put((((long) cx) << 32) ^ (cz & 0xFFFF_FFFFL), openSec);

                // Closed vent must never mutate a Nether seam section.
                LevelChunkSection closedSec = copyStatesOnlySection(openNetherSnap.sectionForNativeY(topNetherNativeSec));
                closedTransitions.decorateOpenVentNetherMouth(closedSec, cx, AxisBands.NETHER_MAX_CUBE_Y, cz);
                for (int ly = 0; ly < 16; ly++) {
                    for (int lz = 0; lz < 16; lz++) {
                        for (int lx = 0; lx < 16; lx++) {
                            assertFalse(isTwistingVine(closedSec.getBlockState(lx, ly, lz)),
                                    "N2: Closed vent must not place twisting vines in Nether seam section");
                        }
                    }
                }
            }
        }

        // Combined world lookup over actual generated blocks across Nether (-288..-273),
        // Lower Transition (-272..-65), and Overworld mouth (-64..-60).
        BlockLookup world = (x, y, z) -> {
            if (y >= minNetherCubeY && y <= AxisBands.NETHER_MAX_Y) {
                int cx = Math.floorDiv(x, 16);
                int cz = Math.floorDiv(z, 16);
                LevelChunkSection sec = netherSeamSections.get((((long) cx) << 32) ^ (cz & 0xFFFF_FFFFL));
                if (sec == null) return Blocks.NETHERRACK.defaultBlockState();
                return sec.getBlockState(x & 15, y - minNetherCubeY, z & 15);
            }
            if (y >= minY && y <= maxY) {
                return openTransitions.sampleLowerBlock(x, y, z);
            }
            if (y >= AxisBands.OVERWORLD_MIN_Y && y <= AxisBands.OVERWORLD_MIN_Y + 3) {
                return Blocks.AIR.defaultBlockState();
            }
            return Blocks.NETHERRACK.defaultBlockState();
        };

        LevelReader ventReader = (LevelReader) Proxy.newProxyInstance(
                LevelReader.class.getClassLoader(),
                new Class<?>[]{LevelReader.class},
                (proxy, method, args) -> {
                    if ("getBlockState".equals(method.getName()) && args != null && args.length == 1 && args[0] instanceof BlockPos bp) {
                        return world.get(bp.getX(), bp.getY(), bp.getZ());
                    }
                    throw new UnsupportedOperationException("Unexpected LevelReader call: " + method.getName());
                });

        int vineCount = 0;
        int closedVineCount = 0;
        int spanHeight = maxY - (floorWorldY + 1) + 1;
        boolean[] yCoveredByVine = new boolean[spanHeight];

        for (int y = floorWorldY + 1; y <= maxY; y++) {
            for (int z = vz - radius; z <= vz + radius; z++) {
                for (int x = vx - radius; x <= vx + radius; x++) {
                    if (y >= minY && isTwistingVine(closedTransitions.sampleLowerBlock(x, y, z))) {
                        closedVineCount++;
                    }
                    BlockState state = world.get(x, y, z);
                    if (!isTwistingVine(state)) continue;
                    vineCount++;
                    yCoveredByVine[y - (floorWorldY + 1)] = true;

                    // 1. Every twisting vine block across BOTH bands must pass real vanilla BlockState.canSurvive.
                    BlockPos pos = new BlockPos(x, y, z);
                    assertTrue(state.canSurvive(ventReader, pos),
                            "N2: Vanilla BlockState.canSurvive failed at " + pos + " above " + world.get(x, y - 1, z));

                    // 2. Plant body must have vine directly above; tip must be MAX_AGE with air above.
                    if (state.is(Blocks.TWISTING_VINES_PLANT)) {
                        assertTrue(y < maxY, "N2: TWISTING_VINES_PLANT at top seam must be a head tip");
                        BlockState above = world.get(x, y + 1, z);
                        assertTrue(isTwistingVine(above),
                                "N2: TWISTING_VINES_PLANT at " + pos + " must have vine above, got " + above);
                    } else {
                        assertEquals(GrowingPlantHeadBlock.MAX_AGE, state.getValue(GrowingPlantHeadBlock.AGE),
                                "N2: Twisting vine tip must be at MAX_AGE so it does not overgrow");
                        BlockState above = world.get(x, y + 1, z);
                        assertTrue(above.isAir(),
                                "N2: Twisting vine tip at " + pos + " should have air above, got " + above);
                    }
                }
            }
        }

        assertEquals(0, closedVineCount, "N2: Closed vent candidate must not spawn twisting vines");
        assertTrue(vineCount >= spanHeight,
                "N2: Open vent must have twisting vines from real Nether floor+1 to -65 (found " + vineCount + ")");
        for (int y = floorWorldY + 1; y <= maxY; y++) {
            assertTrue(yCoveredByVine[y - (floorWorldY + 1)],
                    "N2: Continuous twisting vine coverage missing at Y=" + y + " (floorWorldY=" + floorWorldY + ")");
        }

        // Verify the bottom mouth anchor (vx, -272, vz) really has AIR below it (no assumed footing!)
        assertTrue(world.get(vx, AxisBands.NETHER_MAX_Y, vz).isAir(),
                "N2: Test must use a real open Nether mouth with air below -272");
        assertTrue(world.get(vx, floorWorldY, vz).isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP),
                "N2: Player start must stand on real solid Nether floor at Y=" + floorWorldY);

        // 3. Player-scale (2-block headroom, ZERO assumed footing) ascent from real Nether floor
        //    (vx, floorWorldY + 1, vz) to Overworld mouth exit (vx + 1, -64, vz) without mining/building,
        //    and descent back to real Nether floor with max fall <= 3 blocks (in fact 0 blocks).
        BlockPos realNetherStart = new BlockPos(vx, floorWorldY + 1, vz);
        BlockPos overworldExit = new BlockPos(vx + 1, AxisBands.OVERWORLD_MIN_Y, vz);
        assertTrue(canTraverseVentPlayerScale(world, vx, vz, floorWorldY + 1, AxisBands.OVERWORLD_MIN_Y, realNetherStart, overworldExit, 3),
                "N2: Player standing on real Nether floor (Y=" + floorWorldY + ") must ascend to Overworld (-64) via twisting vines without mining/building");
        assertTrue(canTraverseVentPlayerScale(world, vx, vz, floorWorldY + 1, AxisBands.OVERWORLD_MIN_Y, overworldExit, realNetherStart, 3),
                "N2: Player must descend from Overworld (-64) to real Nether floor (Y=" + floorWorldY + ") with max fall <= 3 blocks");
        assertTrue(canTraverseVentPlayerScale(world, vx, vz, floorWorldY + 1, AxisBands.OVERWORLD_MIN_Y, overworldExit, realNetherStart, 0),
                "N2: Vine descent from Overworld (-64) to real Nether floor (Y=" + floorWorldY + ") must require 0 fall blocks");
    }

    private static boolean isTwistingVine(BlockState state) {
        return state.is(Blocks.TWISTING_VINES) || state.is(Blocks.TWISTING_VINES_PLANT);
    }

    private static boolean isPassable(BlockLookup world, int x, int y, int z) {
        BlockState s = world.get(x, y, z);
        return s.isAir() || isTwistingVine(s);
    }

    private static boolean hasHeadroom(BlockLookup world, int x, int y, int z) {
        return isPassable(world, x, y, z) && isPassable(world, x, y + 1, z);
    }

    /** True ONLY when (x, y, z) has real climbable vine support or a real sturdy solid block directly below. */
    private static boolean isSupportedFooting(BlockLookup world, int x, int y, int z) {
        BlockState feet = world.get(x, y, z);
        if (isTwistingVine(feet)) return true;
        BlockState below = world.get(x, y - 1, z);
        return isTwistingVine(below)
                || (below.getFluidState().isEmpty()
                && below.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP));
    }

    private static boolean canTraverseVentPlayerScale(
            BlockLookup world, int vx, int vz, int minY, int maxY, BlockPos start, BlockPos goal, int maxAllowedFall) {
        int radius = AxisTransitions.MAX_VENT_EXTENT;
        int[][] horiz = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        java.util.HashSet<BlockPos> visited = new java.util.HashSet<>();
        if (!hasHeadroom(world, start.getX(), start.getY(), start.getZ())
                || !isSupportedFooting(world, start.getX(), start.getY(), start.getZ())) {
            return false;
        }
        queue.add(start);
        visited.add(start);

        while (!queue.isEmpty()) {
            BlockPos cur = queue.poll();
            if (cur.equals(goal)) return true;
            int cx = cur.getX();
            int cy = cur.getY();
            int cz = cur.getZ();
            BlockState feet = world.get(cx, cy, cz);
            boolean onVine = isTwistingVine(feet);
            boolean standingOnVineTip = isTwistingVine(world.get(cx, cy - 1, cz));

            // Vertical climbing on twisting vines (up from vine, down into or along vine).
            if (onVine) {
                for (int dy : new int[]{1, -1}) {
                    int ny = cy + dy;
                    if (ny >= minY && ny <= maxY && hasHeadroom(world, cx, ny, cz)
                            && isSupportedFooting(world, cx, ny, cz)) {
                        BlockPos np = new BlockPos(cx, ny, cz);
                        if (visited.add(np)) queue.add(np);
                    }
                }
            } else if (standingOnVineTip) {
                // Stepping down from directly atop the vine tip (e.g. Overworld Y=-64) back onto the vine (Y=-65).
                int ny = cy - 1;
                if (ny >= minY && hasHeadroom(world, cx, ny, cz) && isSupportedFooting(world, cx, ny, cz)) {
                    BlockPos np = new BlockPos(cx, ny, cz);
                    if (visited.add(np)) queue.add(np);
                }
            }

            // Horizontal movement: flat walk, 1-block step-up, or controlled drop <= maxAllowedFall.
            for (int[] d : horiz) {
                int nx = cx + d[0];
                int nz = cz + d[1];
                if (Math.abs(nx - vx) > radius || Math.abs(nz - vz) > radius) continue;

                // Flat walk or 1-block step-up (requires real footing or vine).
                if (isSupportedFooting(world, cx, cy, cz)) {
                    for (int dy : new int[]{0, 1}) {
                        int ny = cy + dy;
                        if (ny < minY || ny > maxY) continue;
                        if (dy == 1 && !isPassable(world, cx, cy + 2, cz)) continue;
                        if (hasHeadroom(world, nx, ny, nz) && isSupportedFooting(world, nx, ny, nz)) {
                            BlockPos np = new BlockPos(nx, ny, nz);
                            if (visited.add(np)) queue.add(np);
                        }
                    }
                }

                // Controlled drop of 1..maxAllowedFall blocks onto real solid floor or vine.
                if (maxAllowedFall > 0 && hasHeadroom(world, nx, cy, nz)) {
                    for (int drop = 1; drop <= maxAllowedFall; drop++) {
                        int ny = cy - drop;
                        if (ny < minY) break;
                        if (!isPassable(world, nx, ny, nz)) break;
                        if (hasHeadroom(world, nx, ny, nz) && isSupportedFooting(world, nx, ny, nz)) {
                            BlockPos np = new BlockPos(nx, ny, nz);
                            if (visited.add(np)) queue.add(np);
                            break;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static LevelChunkSection copyStatesOnlySection(SourceColumnSnapshot.SectionCopy copy) {
        PalettedContainer<BlockState> states = new PalettedContainer<>(
                Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    states.set(x, y, z, copy.states().get(x, y, z));
                }
            }
        }
        LevelChunkSection sec = new LevelChunkSection(states, null);
        sec.recalcBlockCounts();
        return sec;
    }

    /** Creates a snapshot with solid {@code floorBlock} for {@code nativeY <= floorNativeY} and air above. */
    private static SourceColumnSnapshot syntheticSnapshotWithFloor(
            AxisBands.Band band, int minSecY, int count, BlockState floorBlock, int floorNativeY) {
        SourceColumnSnapshot.SectionCopy[] secs = new SourceColumnSnapshot.SectionCopy[count];
        for (int i = 0; i < count; i++) {
            PalettedContainer<BlockState> states = new PalettedContainer<>(
                    Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
            int secBaseY = (minSecY + i) << 4;
            for (int ly = 0; ly < 16; ly++) {
                int wy = secBaseY + ly;
                if (wy <= floorNativeY) {
                    for (int lz = 0; lz < 16; lz++) {
                        for (int lx = 0; lx < 16; lx++) {
                            states.set(lx, ly, lz, floorBlock);
                        }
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

    private static SourceColumnSnapshot syntheticSnapshotWithLayer(
            AxisBands.Band band, int minSecY, int count, BlockState fill, BlockState layerBlock, int targetY) {
        SourceColumnSnapshot.SectionCopy[] secs = new SourceColumnSnapshot.SectionCopy[count];
        for (int i = 0; i < count; i++) {
            PalettedContainer<BlockState> states = new PalettedContainer<>(
                    Block.BLOCK_STATE_REGISTRY, fill, PalettedContainer.Strategy.SECTION_STATES);
            int secBaseY = (minSecY + i) << 4;
            if (targetY >= secBaseY && targetY < secBaseY + 16) {
                int ly = targetY - secBaseY;
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        states.set(lx, ly, lz, layerBlock);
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
