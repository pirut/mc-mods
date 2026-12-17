package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.client.TinyStructures.Model;
import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.MicroTerrain;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TinyStructuresTest {
    @BeforeAll static void registries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private final TinyStructures builds = new TinyStructures();
    private final Cells cells = new Cells((x, y, z) -> (y == 68 ? Blocks.GRASS_BLOCK : Blocks.AIR).defaultBlockState());
    private final MicroTerrain terrain = new MicroTerrain(cells, MicroTerrain.seedOf("microcosm".hashCode()));

    private Model space(int x, int y, int z) {
        Model model = new Model(BlockPos.asLong(x, y, z), 16);
        builds.models.put(model.pos, model);
        return model;
    }

    @Test void aFlatRoofAndItsSupportsStayRigidAsTheGroundRises() {
        Model tower = space(6, 69, 7);
        int base = Builds.local(76, 11, 76);
        for (int x = 76; x <= 97; x++) for (int z = 76; z <= 97; z++) {
            builds.change(tower, Builds.local(x, 69, z), Blocks.RED_WOOL.defaultBlockState());
            if (x == 76 && z == 76 || x == 97 && z == 97) {
                for (int y = 11; y < 69; y++) builds.change(tower, Builds.local(x, y, z), Blocks.STONE_BRICKS.defaultBlockState());
            }
        }
        TinySurface ground = new TinySurface();
        double foot = ground.columnSink(terrain, 6, 69, 7, base, 0);
        assertTrue(tower.blocks.keySet().intStream().anyMatch(p -> ground.columnSink(terrain, 6, 69, 7, p, 0) != foot));
        for (int up = 0; up <= InPlace.RELIEF; up++) {
            double rise = (double) up / MicroSpace.SCALE;
            builds.beginFrame();
            double offset = TinySurface.sink((int) foot, rise);
            for (int place : tower.blocks.keySet()) assertEquals(offset, builds.sink(tower, place, terrain, rise));
            assertEquals(offset, builds.support(terrain, 6 + 97.5 / 128, 69 + 70.0 / 128, 7 + 97.5 / 128, rise));
            assertTrue(Double.isNaN(builds.support(terrain, 6.5, 69 + 17.0 / 128, 7.5, rise)));
        }
    }

    @Test void editsCanJoinAndSplitHillsWithoutJoiningThroughAirOrALantern() {
        Model model = space(6, 69, 7);
        TinySurface ground = new TinySurface();
        int left = Builds.local(95, 17, 76), gap = left + 1, right = left + 2;
        double a = ground.columnSink(terrain, 6, 69, 7, left, 0);
        double b = ground.columnSink(terrain, 6, 69, 7, right, 0);
        assertNotEquals(a, b);
        for (int p = left; p <= right; p++) builds.change(model, p, Blocks.OAK_PLANKS.defaultBlockState());
        builds.beginFrame();
        assertEquals(a, builds.sink(model, right, terrain, 0));
        for (var state : new BlockState[] {
                Blocks.AIR.defaultBlockState(), Blocks.LANTERN.defaultBlockState(), null}) {
            builds.change(model, gap, state);
            builds.beginFrame();
            assertEquals(b, builds.sink(model, right, terrain, 0));
            assertEquals(a, builds.sink(model, left, terrain, 0));
            if (state != null && !state.isAir()) {
                assertEquals(ground.columnSink(terrain, 6, 69, 7, gap, 0), builds.sink(model, gap, terrain, 0));
            }
            builds.change(model, gap, Blocks.STONE.defaultBlockState());
            builds.beginFrame();
            assertEquals(a, builds.sink(model, right, terrain, 0));
        }
    }

    @Test void wrappedBuildCrossesThreeFacesAndLosesItsAnchorWhenTheBaseLeaves() {
        int x = -23_001_001, z = -120;
        Model lower = space(x, 69, z), upper = space(x, 70, z);
        Model east = space(x + 1, 70, z), south = space(x + 1, 70, z + 1);
        int first = Builds.local(98, 17, 127), last = Builds.local(0, 0, 0);
        for (int y = 17; y < 128; y++) builds.change(lower, Builds.local(98, y, 127), Blocks.STONE.defaultBlockState());
        for (int i = 98; i < 128; i++) builds.change(upper, Builds.local(i, 0, 127), Blocks.STONE.defaultBlockState());
        builds.change(east, Builds.local(0, 0, 127), Blocks.STONE.defaultBlockState());
        builds.change(south, last, Blocks.STONE.defaultBlockState());
        builds.beginFrame();
        double foot = new TinySurface().columnSink(terrain, x, 69, z, first, 0);
        assertEquals(foot, builds.sink(south, last, terrain, 0));
        assertEquals(foot, builds.sink(lower, first, terrain, 0));
        builds.models.remove(lower.pos).discard();
        builds.beginFrame();
        double other = new TinySurface().columnSink(terrain, x + 1, 70, z + 1, last, 0);
        assertNotEquals(foot, other);
        assertEquals(other, builds.sink(south, last, terrain, 0));
    }

    @Test void aBuildLargerThanOnePayloadResumesNextFrameAndStaysCached() {
        Model west = space(6, 69, 7), east = space(7, 69, 7);
        for (int p = 0; p < Builds.MOST; p++) west.blocks.put(p, Blocks.STONE.defaultBlockState());
        int start = Builds.local(0, 0, 0);
        builds.change(east, start, Blocks.STONE.defaultBlockState());
        builds.beginFrame();
        assertTrue(Double.isNaN(builds.sink(east, start, terrain, 0)));
        builds.beginFrame();
        double first = builds.sink(east, start, terrain, 0);
        assertTrue(Double.isFinite(first));
        assertEquals(first, builds.sink(west, 0, terrain, 0));
        // Neither a terrain refresh nor an unrelated miniature should force a second traversal.
        cells.changed(6, 68, 7);
        builds.change(east, Builds.local(10, 0, 0), Blocks.LANTERN.defaultBlockState());
        builds.beginFrame();
        assertEquals(first, builds.sink(west, 0, terrain, 0));
    }
}
