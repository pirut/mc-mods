package io.github.pirut.microcosm.gen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.FarColumn;
import io.github.pirut.microcosm.BellStalkBlock.Part;
import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GardensTest {
    private static Gardens.Heads bells;
    private static BlockState air;

    @BeforeAll static void registries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        air = Blocks.AIR.defaultBlockState();
        bells = GardenFixtures.heads();
    }

    private static Map<Integer, BlockState> parts(Gardens.Layout garden) {
        Map<Integer, BlockState> parts = new HashMap<>();
        garden.each((x, y, z, foot, state) -> assertNull(parts.put(Builds.local(x, y, z), state)));
        return parts;
    }

    @Test void clustersStandOnTheActualSlopeWithoutDisplacingAnything() {
        for (Block soil : new Block[]{Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.SAND, Blocks.RED_SAND}) {
            BlockState head = soil == Blocks.SAND || soil == Blocks.RED_SAND ? bells.sun() : bells.dew();
            Cells cells = new Cells((x, y, z) -> y == -12 ? soil.defaultBlockState() : air);
            for (long seed = 1; seed <= 24; seed++) {
                MicroTerrain terrain = new MicroTerrain(cells, seed, bells);
                Gardens.Layout garden = terrain.garden(-7, -11, -9);
                int mx = MicroSpace.microX(-7), my = MicroSpace.microY(-11) - InPlace.RELIEF, mz = MicroSpace.microZ(-9);
                Set<Integer> heights = new HashSet<>(), columns = new HashSet<>();
                int[] count = {0, 0};
                garden.each((x, y, z, foot, state) -> {
                    assertTrue(x > InPlace.CLIFF && x < 127 - InPlace.CLIFF && z > InPlace.CLIFF && z < 127 - InPlace.CLIFF);
                    assertTrue(y >= foot && y < Gardens.LIMIT);
                    assertTrue(terrain.at(mx + x, my + y, mz + z, true).isAir(), "would replace ground, a plant or a tree");
                    assertSame(state, InPlace.made(terrain, -7 * 128 + x, -11 * 128 + y, -9 * 128 + z));
                    assertTrue(garden.touches(x, y, z));
                    if (state == head) {
                        count[0]++;
                        if (Math.hypot(x - 64, z - 64) < 22) count[1]++;
                        heights.add(y - foot + 1);
                        columns.add((x >> 4) + 8 * (z >> 4));
                        assertNotNull(garden.at(Builds.local(x, y - 1, z)));
                    } else {
                        assertEquals(0, state.getLightEmission());
                        assertFalse(state.hasBlockEntity());
                    }
                });
                assertTrue(count[0] >= 16 && count[0] <= 24);
                assertTrue(count[1] >= 2 && columns.size() >= 5, "a nearby cluster and others to explore");
                assertTrue(heights.contains(3) && heights.contains(6));
                terrain.trees(-7, -12, -9, (x, up, z, state) -> assertNull(garden.at(Builds.local(x, up + InPlace.RELIEF, z))));
            }
        }
    }

    @Test void everyRootHasOneStepAndAContinuousPathToOneHead() {
        for (boolean sun : new boolean[]{false, true}) {
            BlockState soil = (sun ? Blocks.SAND : Blocks.GRASS_BLOCK).defaultBlockState();
            Cells cells = new Cells((x, y, z) -> y == -12 ? soil : air);
            var seen = new HashSet<BlockState>();
            for (int seed = 1; seed <= 4; seed++) {
                var garden = GardenFixtures.planted(cells, seed).garden(-7, -11, -9);
                var remaining = new HashMap<BlockPos, BlockState>();
                garden.each((x, y, z, foot, state) -> remaining.put(new BlockPos(x, y, z), state));
                seen.addAll(remaining.values());
                garden.each((x, y, z, foot, state) -> {
                    if (!state.is(GardenFixtures.stalk(Part.ROOT, Direction.NORTH).getBlock())) return;
                    assertEquals(foot, y);
                    var pos = new BlockPos(x, y, z);
                    var side = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
                    assertSame(state, remaining.remove(pos));
                    assertSame(GardenFixtures.stalk(Part.LEAF, side), remaining.remove(pos.relative(side)));
                    Direction lean = null;
                    for (int up = 1; up <= 5; up++) {
                        pos = pos.above();
                        var next = remaining.remove(pos);
                        assertNotNull(next);
                        if (next == (sun ? bells.sun() : bells.dew())) {
                            assertTrue(up >= 2);
                            return;
                        }
                        if (up == 2 || up == 4) {
                            assertSame(GardenFixtures.stalk(Part.SHAFT, up == 2 ? side.getOpposite() : side), next);
                        } else {
                            var turn = next.getValue(BlockStateProperties.HORIZONTAL_FACING);
                            if (up == 1) assertNotEquals(side.getAxis(), turn.getAxis());
                            else assertEquals(sun ? side.getOpposite() : lean, turn);
                            lean = turn;
                            assertSame(GardenFixtures.stalk(Part.BEND, turn), next);
                            pos = pos.relative(turn);
                            assertSame(GardenFixtures.stalk(Part.NECK, turn), remaining.remove(pos));
                        }
                    }
                    fail("stalk without a head");
                });
                assertTrue(remaining.isEmpty(), "orphaned parts " + remaining);
            }
            for (var part : Part.values()) for (var facing : Direction.Plane.HORIZONTAL) {
                assertTrue(seen.contains(GardenFixtures.stalk(part, facing)), part + " " + facing);
            }
        }
    }

    @Test void onlyOpenAirOnTheFourSourceBlocksGrowsBells() {
        for (Block cover : new Block[]{Blocks.WATER, Blocks.LAVA, Blocks.CAVE_AIR, Blocks.VOID_AIR, Blocks.TORCH,
                Blocks.SHORT_GRASS, Blocks.OAK_FENCE, Blocks.OAK_SLAB, Blocks.STONE, Blocks.RAIL}) {
            Cells cells = new Cells((x, y, z) -> y == 40 ? Blocks.DIRT.defaultBlockState() : y == 41 ? cover.defaultBlockState() : air);
            assertTrue(parts(new MicroTerrain(cells, 5, bells).garden(0, 41, 0)).isEmpty(), cover.toString());
        }
        for (Block soil : new Block[]{Blocks.STONE, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT, Blocks.SANDSTONE, Blocks.OAK_SLAB}) {
            Cells cells = new Cells((x, y, z) -> y == 40 ? soil.defaultBlockState() : air);
            assertTrue(parts(new MicroTerrain(cells, 5, bells).garden(0, 41, 0)).isEmpty(), soil.toString());
        }
        Cells cells = new Cells((x, y, z) -> y == 40 ? Blocks.GRASS_BLOCK.defaultBlockState() : air);
        var noHead = new Gardens.Heads(air, null, bells.dewStalk(), null);
        var noStalk = new Gardens.Heads(bells.dew(), null, null, null);
        assertTrue(parts(new MicroTerrain(cells, 5, noHead).garden(0, 41, 0)).isEmpty());
        assertTrue(parts(new MicroTerrain(cells, 5, noStalk).garden(0, 41, 0)).isEmpty());
    }

    @Test void wrappedViewsAndParallelReadersShareOnlyTheRightPatch() {
        int east = 19_000_000, west = east - (1 << 25), z = -15_000_000;
        Cells cells = new Cells((x, y, at) -> y == -1 ? (x < 0 ? Blocks.SAND : Blocks.GRASS_BLOCK).defaultBlockState() : air);
        MicroTerrain terrain = new MicroTerrain(cells, 42, bells);
        Map<Integer, BlockState> meadow = parts(terrain.garden(east, 0, z)), sand = parts(terrain.garden(west, 0, z));
        assertTrue(meadow.containsValue(bells.dew()) && sand.containsValue(bells.sun()));
        assertEquals(meadow, parts(new MicroTerrain(cells, 42, bells).garden(east, 0, z)));
        assertNotEquals(meadow, parts(new MicroTerrain(cells, 43, bells).garden(east, 0, z)));
        assertTrue(parts(new MicroTerrain(new Cells((x, y, at) -> air), 42, bells).garden(east, 0, z)).isEmpty());
        IntStream.range(0, 32).parallel().forEach(i -> {
            int bx = i % 2 == 0 ? east : west;
            MicroTerrain view = terrain.near(bx, z);
            assertEquals(bx == east ? meadow : sand, parts(view.garden(bx, 0, z)));
            view.garden(bx, 0, z).each((x, y, at, foot, state) ->
                    assertSame(state, InPlace.made(view, bx * 128 + x, y, z * 128 + at)));
        });
    }

    @Test void sourceEditInvalidatesThePatchAndReplantingReproducesIt() {
        BlockState[] soil = {Blocks.DIRT.defaultBlockState()};
        Cells cells = new Cells((x, y, z) -> y == 84 ? soil[0] : air);
        MicroTerrain terrain = new MicroTerrain(cells, 19, bells);
        var original = parts(terrain.garden(0, 85, 0));
        assertTrue(original.containsValue(bells.dew()));
        for (Block source : new Block[]{Blocks.STONE, Blocks.RED_SAND, Blocks.DIRT}) {
            soil[0] = source.defaultBlockState();
            cells.changed(0, 84, 0);
            var next = parts(terrain.garden(0, 85, 0));
            if (source == Blocks.STONE) assertTrue(next.isEmpty());
            else if (source == Blocks.RED_SAND) assertTrue(next.containsValue(bells.sun()) && !next.containsValue(bells.dew()));
            else assertEquals(original, next);
        }
    }

    @Test void fullSizeGardenBlocksHaveOnlyUnlitSubstitutes() {
        for (String id : new String[]{"dewbell", "sunbell", "field_lantern", "dewbell_stalk", "sunbell_stalk"}) {
            for (Block fixture : new Block[]{Blocks.LANTERN, Blocks.SEA_LANTERN}) {
                var cell = Cells.classifyUnsafe(fixture.defaultBlockState(), air, ResourceLocation.fromNamespaceAndPath("microcosm", id));
                assertEquals(0, cell.bulk().getLightEmission());
                assertTrue(cell.bulk().blocksMotion());
                assertFalse(cell.glowTop());
                if (fixture == Blocks.LANTERN) assertTrue(cell.boxes().length > 0);
                else assertSame(cell.bulk(), cell.profile().top());
                var other = Cells.classifyUnsafe(fixture.defaultBlockState(), air, ResourceLocation.fromNamespaceAndPath("other", id));
                assertTrue(other.bulk().getLightEmission() > 0);
            }
        }
    }

    @Test void onlyGardenCubesChangeRevisionAndTheFifteenSandBlocksSurvive(@TempDir Path folder) {
        var biomes = new MappedRegistry<Biome>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> biomes.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        biomes.freeze();
        var empty = new LevelChunkSection(biomes);
        var main = new CubeGenerator() {
            public String id() { return "empty"; }
            public LevelChunkSection generate(int x, int y, int z) { return empty; }
            public int surfaceY(int x, int z) { return 85; }
            public int seaLevel() { return 0; }
            public void farColumn(int level, int x, int z, FarColumn out) {}
        };
        Edits edits = Edits.load(folder);
        for (int x = -8; x <= 0; x++) for (int z = -4; z <= 3; z++) {
            edits.put(x, 84, z, Blocks.STONE.defaultBlockState());
            edits.put(x, 85, z, (z < 0 ? Blocks.GRASS_BLOCK : Blocks.SAND).defaultBlockState());
        }
        long seed = "microcosm".hashCode();
        var generator = new MicroGenerator(seed, biomes, main, edits, bells);
        var plain = new MicroGenerator(seed, biomes, main, edits, new Gardens.Heads(null, null, null, null));
        var slot = generator.slots().give(-4, 86, 0);
        assertEquals(slot, plain.slots().give(-4, 86, 0));
        int x0 = slot.realX(-4 * 128), y0 = slot.realY(86 * 128), z0 = slot.realZ(0);
        Set<Integer> touched = new HashSet<>();
        var garden = generator.terrain().garden(-4, 86, 0);
        garden.each((x, y, z, foot, state) -> {
            touched.add(Builds.local(x >> 4, y >> 4, z >> 4));
            assertSame(state, generator.real(slot, x0 + x, y0 + y, z0 + z, true));
            assertTrue(plain.real(slot, x0 + x, y0 + y, z0 + z, true).isAir());
        });
        assertFalse(touched.isEmpty());
        var blocks = parts(garden);
        int head = blocks.entrySet().stream().filter(e -> e.getValue() == bells.sun()).findFirst().orElseThrow().getKey();
        int hx = x0 + (head & 127), hy = y0 + (head >> 14), hz = z0 + (head >> 7 & 127);
        var far = new FarColumn();
        generator.farColumn(0, hx >> 4, hz >> 4, far);
        assertSame(bells.sun(), far.sections.get((hy >> 4) - far.bottom).getBlockState(hx & 15, hy & 15, hz & 15));
        assertTrue(generator.real(slot, hx, hy, hz, false).isAir());
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) for (int y = 0; y < 8; y++) {
            int cx = (x0 >> 4) + x, cy = (y0 >> 4) + y, cz = (z0 >> 4) + z;
            boolean changed = touched.contains(Builds.local(x, y, z));
            assertEquals(changed, generator.revision(cx, cy, cz) != plain.revision(cx, cy, cz));
            if (!changed) continue;
            var section = generator.generate(cx, cy, cz);
            for (var entry : blocks.entrySet()) {
                int at = entry.getKey(), lx = at & 127, ly = at >> 14, lz = at >> 7 & 127;
                if (x == lx >> 4 && y == ly >> 4 && z == lz >> 4) {
                    assertSame(entry.getValue(), section.getBlockState(lx & 15, ly & 15, lz & 15));
                }
            }
        }
        for (int dz : new int[]{16, 22, 28}) {
            int sand = 0;
            for (int y = 0; y <= InPlace.RELIEF; y++) {
                if (generator.real(slot, x0 + 64, y0 + y, z0 + dz, true).is(Blocks.SAND)) sand++;
            }
            assertEquals(5, sand);
        }
        generator.normalBlockChanged(new BlockPos(-4, 86, 0), Blocks.WATER.defaultBlockState());
        assertTrue(parts(generator.terrain().garden(-4, 86, 0)).isEmpty());
    }
}
