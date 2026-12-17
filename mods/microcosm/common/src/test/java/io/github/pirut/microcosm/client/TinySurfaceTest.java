package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.MicroTerrain;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TinySurfaceTest {
    @BeforeAll static void registries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void duoMeadowShowsFeetAndAllFivePlanksOnGrass() {
        Cells cells = new Cells((x, y, z) -> (y == 74 ? Blocks.GRASS_BLOCK : Blocks.AIR).defaultBlockState());
        MicroTerrain terrain = new MicroTerrain(cells, MicroTerrain.seedOf("microcosm".hashCode()));
        int scale = MicroSpace.SCALE;
        double feet = 75 + 23.0 / scale;
        assertEquals(75, TinySurface.displayY(terrain, -2.5, feet, -8.5, 0));
        assertEquals(75 + 0.9 / scale, TinySurface.displayY(terrain, -2.5, feet + 0.9 / scale, -8.5, 0));
        TinySurface surface = new TinySurface();
        for (int row = 0; row < 2; row++) for (int x = 63; x <= 65 - row; x++) {
            int place = Builds.local(x, 23 + row, 67);
            double sink = surface.columnSink(terrain, -3, 75, -9, place, 0);
            assertEquals(row, 23 + row - sink);
        }
    }

    @Test void groundEmergesContinuouslyWithPlayersAndStackedBlocksAtEveryDepth() {
        for (int foot = 0; foot <= InPlace.RELIEF; foot++) {
            for (double up = 0; up <= InPlace.RELIEF; up += 0.25) {
                double rise = up / MicroSpace.SCALE;
                double drawn = foot - TinySurface.sink(foot, rise);
                assertEquals(Math.max(0, foot + up - InPlace.RELIEF), drawn);
            }
        }
    }

    @Test void wrappedColumnsAgreeAndForgetReplacedGround() {
        int x = -23_001_001, y = -80, z = -120;
        boolean[] grass = {true};
        Cells cells = new Cells((bx, by, bz) -> (grass[0] && by == y - 1 && Math.abs(bx - x) <= 1 && Math.abs(bz - z) <= 1
                ? Blocks.GRASS_BLOCK : Blocks.AIR).defaultBlockState());
        MicroTerrain terrain = new MicroTerrain(cells, 123);
        TinySurface surface = new TinySurface();
        int base = Builds.local(16, 0, 17), lamp = Builds.local(16, 1, 17);
        double foot = surface.columnSink(terrain, x, y, z, base, 0);
        assertTrue(foot < InPlace.RELIEF);
        TinySurface upper = new TinySurface();
        for (double up = 0; up <= InPlace.RELIEF; up += 0.5) {
            double rise = up / MicroSpace.SCALE;
            double sink = surface.columnSink(terrain, x, y, z, lamp, rise);
            assertEquals(sink, surface.columnSink(terrain, x, y, z, base, rise));
            assertEquals(sink, upper.columnSink(terrain, x, y + 1, z, base, rise));
            double feet = y + 1 + 1.0 / MicroSpace.SCALE;
            assertEquals(feet - sink / MicroSpace.SCALE,
                    TinySurface.displayY(terrain, x + 16.5 / MicroSpace.SCALE, feet, z + 17.5 / MicroSpace.SCALE, rise));
        }
        grass[0] = false;
        cells.changed(x, y - 1, z);
        assertEquals(InPlace.RELIEF, surface.columnSink(terrain, x, y, z, lamp, 0));
    }

    @Test void buildsAndPlayersFollowEachVisibleColumnFromTheOriginView() {
        for (int x : new int[] {-3, 23_001_001}) {
            int y = 75, z = -9;
            Cells cells = new Cells((bx, by, bz) -> (by == y - 1 && Math.abs(bx - x) <= 1 && Math.abs(bz - z) <= 1
                    ? Blocks.GRASS_BLOCK : Blocks.AIR).defaultBlockState());
            MicroTerrain terrain = new MicroTerrain(cells, 123);
            TinySurface surface = new TinySurface();
            // The ground mesh samples by normal block, independently of wrapped micro coordinates.
            assertTrue(terrain.surface(x, y - 1, z, 1, (lx, lz, depth, profile, plant) -> {
                int foot = InPlace.RELIEF - depth;
                int place = Builds.local(lx, foot, lz);
                double px = x + (lx + 0.5) / MicroSpace.SCALE, pz = z + (lz + 0.5) / MicroSpace.SCALE;
                double py = y + (double) foot / MicroSpace.SCALE;
                for (int up = 0; up <= InPlace.RELIEF; up += InPlace.RELIEF / 2) {
                    double rise = (double) up / MicroSpace.SCALE;
                    int visible = Math.max(0, up - depth);
                    assertEquals(y + (double) visible / MicroSpace.SCALE, TinySurface.displayY(terrain, px, py, pz, rise));
                    assertEquals(visible, foot - surface.columnSink(terrain, x, y, z, place, rise));
                }
            }));
        }
    }

    @Test void miniatureLampKeepsItsOwnBlockLightAndTheSkyLight() {
        int sky = 96 << 16;
        assertEquals(sky | 240, TinyBuilds.emittedLight(sky | 32, 15));
        assertEquals(sky | 200, TinyBuilds.emittedLight(sky | 200, 0));
    }
}
