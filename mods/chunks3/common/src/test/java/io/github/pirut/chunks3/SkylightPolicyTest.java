package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mojang.serialization.Lifecycle;
import java.util.Random;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Sky ceilings: with a {@link SkylightPolicy}, skylight exists only inside its band, in the fast and the plain light
 * alike (the server's and the client mesher's), and blocks above the ceiling never move a column's sky top.
 */
class SkylightPolicyTest {
    /** Axis Mundi's: skylight from the lower transition to the top of the upper one; the End above has none. */
    private static final SkylightPolicy AXIS = new SkylightPolicy(-272, 639, 639);
    private static final BlockState AIR = Blocks.AIR.defaultBlockState(), STONE = Blocks.STONE.defaultBlockState(), END_STONE = Blocks.END_STONE.defaultBlockState();
    static Registry<Biome> biomes;

    @BeforeAll static void registries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> registry.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        biomes = registry.freeze();
    }

    /** A cube store without a level: cubes put straight in, blocks set straight into storage with the sky tops kept. */
    static class TestWorld extends CubeWorld {
        TestWorld(SkylightPolicy policy) { super(null, policy); }
        @Override protected int baselineTop(int x, int z) { return MIN_Y - 1; }
        @Override public void blockChanged(BlockPos pos) {}

        Cube put(int x, int y, int z) {
            Cube cube = new Cube(x, y, z, new LevelChunkSection(biomes));
            cubes.put(cube.key, cube);
            refreshTops(cube);
            return cube;
        }

        void set(int x, int y, int z, BlockState state) {
            cubeAtBlock(x, y, z).section.setBlockState(x & 15, y & 15, z & 15, state);
            updateTop(new BlockPos(x, y, z), state);
        }

        /** The neighbourhood of cube {@code cy} in cube column 0, 0, lit by {@link CubeLight}. */
        @SuppressWarnings("unchecked")
        CubeLight.Field light(int cy, boolean fast) {
            PalettedContainer<BlockState>[] states = new PalettedContainer[27];
            for (int c = 0; c < 27; c++) {
                Cube cube = cube(CubeKey.pack(c % 3 - 1, cy + c / 9 - 1, c / 3 % 3 - 1));
                states[c] = cube == null ? null : cube.section.getStates().copy();
            }
            int[][] tops = new int[9][];
            for (int c = 0; c < 9; c++) tops[c] = topsFor(c % 3 - 1, c / 3 - 1).clone();
            return CubeLight.light(states, tops, cy, fast, skylight);
        }
    }

    private static int sky(CubeLight.Field field, int cy, int x, int y, int z) {
        return field.sky[CubeLight.index(x + 16, y - ((cy - 1) << 4), z + 16)];
    }

    private static void assertBothWays(TestWorld world, int cy, int x, int y, int z, int expected, String why) {
        // Copied, since both share the thread's scratch field.
        int slow = sky(world.light(cy, false), cy, x, y, z), fast = sky(world.light(cy, true), cy, x, y, z);
        assertEquals(expected, slow, why + " (block by block)");
        assertEquals(expected, fast, why + " (fast)");
    }

    @Test void blocksAboveTheCeilingNeverShadeTheBand() {
        TestWorld world = new TestWorld(AXIS);
        // Cube columns -1..1 from the ground (cube 4, Y 64) through the End's first cubes (40, 41); air between.
        for (int cy = 3; cy <= 42; cy++) for (int cz = -1; cz <= 1; cz++) for (int cx = -1; cx <= 1; cx++) world.put(cx, cy, cz);
        for (int z = -16; z < 32; z++) for (int x = -16; x < 32; x++) world.set(x, 64, z, STONE);
        assertEquals(64, world.skyTop(5, 5));

        // An End island over the column: above the ceiling, so it is no sky top.
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) world.set(x, 650, z, END_STONE);
        assertEquals(64, world.skyTop(5, 5), "End terrain above the ceiling moved the Overworld's sky top");
        assertEquals(15, world.getBrightness(LightLayer.SKY, new BlockPos(5, 300, 5)));
        assertEquals(0, world.getBrightness(LightLayer.SKY, new BlockPos(5, 700, 5)), "no skylight above the ceiling");
        assertEquals(0, world.getBrightness(LightLayer.SKY, new BlockPos(5, 645, 5)));
        assertBothWays(world, 39, 5, 630, 5, 15, "under an End island the band stays sunlit");
        assertBothWays(world, 40, 5, 645, 5, 0, "the End below its island has no skylight");
        assertBothWays(world, 40, 5, 652, 5, 0, "the End above its island has no skylight");
        assertBothWays(world, 40, 5, 638, 5, 15, "just under the ceiling");

        // Removing the island changes nothing below.
        world.set(5, 650, 5, AIR);
        assertEquals(64, world.skyTop(5, 5));
        assertBothWays(world, 40, 5, 650, 5, 0, "an open hole in the island lets no skylight into the End");

        // A block just under the ceiling is a sky top; one just above is not.
        world.set(5, 640, 5, STONE);
        assertEquals(64, world.skyTop(5, 5));
        world.set(5, 639, 5, STONE);
        assertEquals(639, world.skyTop(5, 5));
        assertBothWays(world, 39, 5, 630, 5, 14, "under a block at the ceiling, lit from the side");
        assertEquals(0, world.getBrightness(LightLayer.SKY, new BlockPos(5, 630, 5)));
        world.set(5, 639, 5, AIR);
        // 575 blocks of open air under the roof: the top falls all the way back to the ground, not to a phantom
        // top part way down, nor onto the End block above.
        assertEquals(64, world.skyTop(5, 5), "the top falls back past the End block to the ground");
        assertEquals(15, world.getBrightness(LightLayer.SKY, new BlockPos(5, 126, 5)));
        assertEquals(15, world.getBrightness(LightLayer.SKY, new BlockPos(5, 65, 5)));
        assertBothWays(world, 39, 5, 630, 5, 15, "sunlit again");

        // Building in the band still shades it.
        world.set(5, 300, 5, STONE);
        assertEquals(300, world.skyTop(5, 5));
        world.set(5, 300, 5, AIR);
        assertEquals(64, world.skyTop(5, 5));
    }

    @Test void aRoofOverTheWholeBandFallsBackToTheFloor() {
        TestWorld world = new TestWorld(AXIS);
        // The whole band of one cube column loaded, empty: a roof at the ceiling, then opened again.
        for (int cy = -18; cy <= 40; cy++) world.put(0, cy, 0);
        world.set(3, 639, 3, STONE);
        assertEquals(639, world.skyTop(3, 3));
        world.set(3, 639, 3, AIR);
        assertEquals(-273, world.skyTop(3, 3), "nothing under the roof down to the band's floor");
        assertEquals(15, world.getBrightness(LightLayer.SKY, new BlockPos(3, -272, 3)));
    }

    /** A world whose generator says the ground is at {@code 64} everywhere. */
    static final class GroundWorld extends TestWorld {
        private final int ground;
        GroundWorld(SkylightPolicy policy, int ground) { super(policy); this.ground = ground; }
        @Override protected int baselineTop(int x, int z) { return ground; }
    }

    /**
     * Players near the ground and near a roof, with the air between them unloaded: opening the roof brings the top back
     * to the ground, not to the edge of the unloaded gap (S9).
     */
    @Test void aRoofOpensOverAnUnloadedGap() {
        TestWorld world = new GroundWorld(AXIS, 64);
        for (int cy = 3; cy <= 6; cy++) world.put(0, cy, 0);
        for (int cy = 37; cy <= 40; cy++) world.put(0, cy, 0);
        world.set(3, 64, 3, STONE);
        assertEquals(64, world.skyTop(3, 3));
        world.set(3, 639, 3, STONE);
        assertEquals(639, world.skyTop(3, 3));
        world.set(3, 639, 3, AIR);
        assertEquals(64, world.skyTop(3, 3), "the unloaded air between is no roof");
        assertEquals(15, world.getBrightness(LightLayer.SKY, new BlockPos(3, 70, 3)));

        // Generated ground inside the gap stops the top there.
        TestWorld hills = new GroundWorld(AXIS, 300);
        for (int cy = 37; cy <= 40; cy++) hills.put(0, cy, 0);
        hills.set(3, 639, 3, STONE);
        hills.set(3, 639, 3, AIR);
        assertEquals(300, hills.skyTop(3, 3), "the generated hill in the unloaded cube");
    }

    /**
     * The generated top dug away above an unloaded air gap: the gap's edge is no roof, as the generated top isn't in it;
     * the top falls to the ground below (S9).
     */
    @Test void aDugAwayGeneratedTopOverAGapMakesNoRoof() {
        TestWorld world = new GroundWorld(AXIS, 600);
        for (int cy = 3; cy <= 6; cy++) world.put(0, cy, 0);
        for (int cy = 37; cy <= 40; cy++) world.put(0, cy, 0);
        world.set(3, 64, 3, STONE);
        world.set(3, 600, 3, STONE);
        assertEquals(600, world.skyTop(3, 3));
        world.set(3, 600, 3, AIR);
        assertEquals(64, world.skyTop(3, 3), "not 591, the top of the unloaded gap");
    }

    /** A world with a ceiling whose generator wrongly answers sky tops above it. */
    static final class TallBaselineWorld extends TestWorld {
        TallBaselineWorld(SkylightPolicy policy) { super(policy); }
        @Override protected int baselineTop(int x, int z) { return 700; }
    }

    @Test void aGeneratedTopAboveTheCeilingMakesNoRoof() {
        TestWorld world = new TallBaselineWorld(AXIS);
        for (int cy = 38; cy <= 40; cy++) for (int cz = -1; cz <= 1; cz++) for (int cx = -1; cx <= 1; cx++) world.put(cx, cy, cz);
        assertEquals(CubeWorld.MIN_Y - 1, world.skyTop(5, 5), "a top above the ceiling is no top in the band, not a roof at the ceiling");
        assertEquals(15, world.getBrightness(LightLayer.SKY, new BlockPos(5, 630, 5)));
        assertBothWays(world, 39, 5, 639, 5, 15, "just under the ceiling");
        assertBothWays(world, 39, 5, 630, 5, 15, "under it");
    }

    @Test void noSkylightBelowTheFloorEvenDownAnOpenShaft() {
        TestWorld world = new TestWorld(AXIS);
        for (int cy = -20; cy <= -15; cy++) for (int cz = -1; cz <= 1; cz++) for (int cx = -1; cx <= 1; cx++) world.put(cx, cy, cz);
        // Nothing above: the column is open sky all the way down.
        assertEquals(CubeWorld.MIN_Y - 1, world.skyTop(5, 5));
        assertEquals(15, world.getBrightness(LightLayer.SKY, new BlockPos(5, -272, 5)));
        assertEquals(0, world.getBrightness(LightLayer.SKY, new BlockPos(5, -273, 5)));
        assertBothWays(world, -17, 5, -272, 5, 15, "the band's floor is sunlit");
        assertBothWays(world, -18, 5, -273, 5, 0, "just below the floor");
        assertBothWays(world, -18, 5, -280, 5, 0, "the Nether's roof gets no skylight");

        // A ledge inside the band: under it, light comes from the side; under the floor, still none.
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) world.set(x, -260, z, STONE);
        assertEquals(-260, world.skyTop(5, 5));
        assertBothWays(world, -17, 0, -265, 0, 14, "beside an open column");
        assertBothWays(world, -18, 0, -275, 0, 0, "light from the side stops at the floor too");
        world.set(0, -260, 0, AIR);
        assertBothWays(world, -18, 0, -273, 0, 0, "an opened shaft still stops at the floor");
    }

    /** Fast and plain light agree with a ceiling and a floor anywhere, and block light ignores the policy. */
    @SuppressWarnings("unchecked")
    @Test void bandedLightIsTheSameBothWays() {
        BlockState[] palette = {AIR, STONE, Blocks.WATER.defaultBlockState(), Blocks.OAK_LEAVES.defaultBlockState(), Blocks.GLASS.defaultBlockState(),
                Blocks.GLOWSTONE.defaultBlockState(), Blocks.TORCH.defaultBlockState(), Blocks.LAVA.defaultBlockState()};
        Random random = new Random(9);
        for (int round = 0; round < 120; round++) {
            PalettedContainer<BlockState>[] states = new PalettedContainer[27];
            for (int c = 0; c < 27; c++) {
                if (random.nextInt(5) == 0) continue;
                PalettedContainer<BlockState> container = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, AIR, PalettedContainer.Strategy.SECTION_STATES);
                states[c] = container;
                int sprinkle = random.nextInt(800);
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    if (random.nextInt(4096) < sprinkle) container.getAndSetUnchecked(x, y, z, palette[random.nextInt(palette.length)]);
                }
            }
            int cy = random.nextInt(20) - 10, baseY = (cy - 1) << 4;
            int[][] tops = new int[9][];
            for (int c = 0; c < 9; c++) {
                if (random.nextInt(6) == 0) continue;
                int[] column = tops[c] = new int[256];
                for (int i = 0; i < 256; i++) column[i] = baseY + random.nextInt(70) - 12;
            }
            int floor = baseY + random.nextInt(60) - 6, ceiling = floor + random.nextInt(50);
            SkylightPolicy policy = new SkylightPolicy(floor, ceiling, ceiling);
            String where = "round " + round + ", band " + floor + ".." + ceiling;

            CubeLight.Field slow = CubeLight.light(states, tops, cy, false, policy);
            byte[] sky = slow.sky.clone(), block = slow.block.clone();
            CubeLight.Field fast = CubeLight.light(states, tops, cy, true, policy);
            assertArrayEquals(sky, fast.sky, where);
            assertArrayEquals(block, fast.block, where);
            for (int i = 0; i < CubeLight.VOLUME; i++) {
                int y = baseY + i / CubeLight.AREA;
                if (!policy.hasSkylight(y) && sky[i] != 0) throw new AssertionError(where + ": skylight " + sky[i] + " at Y " + y);
            }
            byte[] plain = CubeLight.light(states, tops, cy, true, SkylightPolicy.DEFAULT).block;
            assertArrayEquals(block, plain, where + ": block light depends on the sky policy");
        }
    }

    /** The default policy lights exactly as the engine did before policies existed. */
    @SuppressWarnings("unchecked")
    @Test void defaultPolicyChangesNothing() {
        PalettedContainer<BlockState>[] states = new PalettedContainer[27];
        Random random = new Random(3);
        for (int c = 0; c < 27; c++) {
            PalettedContainer<BlockState> container = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, AIR, PalettedContainer.Strategy.SECTION_STATES);
            states[c] = container;
            for (int i = 0; i < 300; i++) container.getAndSetUnchecked(random.nextInt(16), random.nextInt(16), random.nextInt(16), STONE);
        }
        int[][] tops = new int[9][];
        for (int c = 0; c < 9; c++) { tops[c] = new int[256]; for (int i = 0; i < 256; i++) tops[c][i] = random.nextInt(48) - 16; }
        for (boolean fast : new boolean[]{false, true}) {
            byte[] before = CubeLight.light(states, tops, 1, fast).sky.clone();
            assertArrayEquals(before, CubeLight.light(states, tops, 1, fast, SkylightPolicy.DEFAULT).sky);
        }
        assertArrayEquals(CubeLight.light(states, tops, 1).sky.clone(), CubeLight.light(states, tops, 1, SkylightPolicy.DEFAULT).sky);
    }
}
