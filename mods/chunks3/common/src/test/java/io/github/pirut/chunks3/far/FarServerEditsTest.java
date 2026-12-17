package io.github.pirut.chunks3.far;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.CubeCodec;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeStorage;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.FarColumn;
import io.github.pirut.chunks3.gen.FarFeatures;
import io.github.pirut.chunks3.gen.SurfacePacketFixtures;
import io.github.pirut.chunks3.net.LocalPipe;
import java.nio.file.Path;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Seed-guessed far trees stay off what players built: above level 4 by the builds kept for the coarse levels (a
 * cleared forest with nothing built in it can still show canopy there, a known limitation), and the kept-column stamp
 * carries the far mode.
 */
class FarServerEditsTest {
    private static Registry<Biome> biomes;
    private static Holder<Biome> forest;

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> registry.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        biomes = registry.freeze();
        forest = biomes.getHolderOrThrow(Biomes.FOREST);
        PROFILES = FarFeatures.Profiles.of(java.util.List.of(forest));
    }

    /** The forest's trees, worked out once up front, as a world does on its server thread. */
    private static FarFeatures.Profiles PROFILES;

    private static final int GROUND = 63;

    /** A flat forest: grass up to {@link #GROUND}, with the seed's canopy over it wherever no cube column is edited. */
    private record Forest(String mode) implements CubeGenerator {
        @Override public String id() { return "forest-test"; }
        @Override public LevelChunkSection generate(int cubeX, int cubeY, int cubeZ) { return section(); }
        @Override public int surfaceY(int x, int z) { return GROUND; }
        @Override public int seaLevel() { return 0; }
        @Override public String farFingerprint() { return mode; }
        @Override public void farColumn(int level, int columnX, int columnZ, FarColumn out) {
            int voxel = 1 << level, groundTop = Math.floorDiv(GROUND + 1, voxel) - 1;
            out.bottom = 0;
            LevelChunkSection section = section();
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (int y = 0; y <= groundTop; y++)
                section.setBlockState(x, y, z, y == groundTop ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.DIRT.defaultBlockState(), false);
            section.recalcBlockCounts();
            out.sections.add(section);
            FarFeatures.canopy(out, level, columnX, columnZ, PROFILES, 1729L, (x, z) -> GROUND, (x, z) -> forest,
                    FarOverlay.sections(biomes.asHolderIdMap(), forest), Integer.MAX_VALUE);
        }
    }

    private static LevelChunkSection section() {
        return new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES),
                new PalettedContainer<>(biomes.asHolderIdMap(), forest, PalettedContainer.Strategy.SECTION_BIOMES));
    }

    private static FarServer open(Path world) {
        return new FarServer(new Forest(""), new CubeStorage(world.resolve("cubes")), new CubeCodec(biomes), biomes);
    }

    /** The highest block of a voxel column of a far column. */
    private static BlockState top(FarColumn column, int vx, int vz) {
        for (int i = column.sections.size() - 1; i >= 0; i--) {
            LevelChunkSection section = column.sections.get(i);
            if (section == null) continue;
            for (int y = 15; y >= 0; y--) {
                BlockState state = section.getBlockState(vx, y, vz);
                if (!state.isAir()) return state;
            }
        }
        return Blocks.AIR.defaultBlockState();
    }

    private static boolean leafy(BlockState state) { return state.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock; }

    /** A 32 by 32 stone platform at blocks 150..153 over cube columns 0..1, 0..1: a build the coarse levels keep. */
    private static void platform(FarServer server) {
        for (int cz = 0; cz < 2; cz++) for (int cx = 0; cx < 2; cx++) {
            PalettedContainer<BlockState> states = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (int y = 6; y <= 9; y++) states.set(x, y, z, Blocks.STONE.defaultBlockState());
            server.summarize(CubeKey.pack(cx, 9, cz), states);
        }
    }

    private static LocalPipe.FarColumn generate(FarServer server, long key) throws Exception {
        var make = FarServer.class.getDeclaredMethod("make", long.class, boolean.class);
        make.setAccessible(true);
        var entry = make.invoke(server, key, false);
        var local = entry.getClass().getDeclaredMethod("toLocal");
        local.setAccessible(true);
        return (LocalPipe.FarColumn) local.invoke(entry);
    }

    @Test void undergroundEditsStayOutOfSurfaceWorkButHighBuildsSurvive(@TempDir Path world) throws Exception {
        var registry = SurfacePacketFixtures.biomes();
        var storage = new CubeStorage(world.resolve("cubes"));
        var codec = new CubeCodec(registry);
        var server = new FarServer(new SurfacePacketFixtures.Country(5), storage, codec, registry);
        long key = Far.key(0, 0, 0);
        try {
            server.settle();
            var cube = new LevelChunkSection(registry);
            cube.setBlockState(2, 7, 4, Blocks.GOLD_BLOCK.defaultBlockState(), false);
            var deep = codec.writeGenerated(0, -12000, 0, cube, java.util.List.of());
            deep.remove(CubeCodec.UNTOUCHED);
            storage.put(CubeKey.pack(0, -12000, 0), deep);
            var ground = generate(server, key);
            assertTrue(ground.packet() != null);
            int y = ground.bottom() + Far.MAX_SECTIONS - 1;
            var tower = codec.writeGenerated(0, y, 0, cube, java.util.List.of());
            tower.remove(CubeCodec.UNTOUCHED);
            storage.put(CubeKey.pack(0, y, 0), tower);
            var built = generate(server, key);
            assertEquals(Far.MAX_SECTIONS, built.sections().length);
            assertTrue(built.sections()[Far.MAX_SECTIONS - 1].getBlockState(2, 7, 4).is(Blocks.GOLD_BLOCK));
            assertTrue(built.sections()[0] != null && !built.sections()[0].hasOnlyAir());
        } finally {
            server.close();
            storage.close();
        }
    }

    @Test void noCanopyIsGuessedOverBuildsAtTheCoarseLevels(@TempDir Path world) throws Exception {
        long level5 = Far.key(5, 0, 0), level6 = Far.key(6, 0, 0);
        FarServer server = open(world);
        try {
            server.settle();
            // The forest's canopy stands everywhere at first: at level 5, voxel column 0, 0 covers cube columns 0..1.
            assertTrue(leafy(top(server.column(level5), 0, 0)), "precondition: the guessed forest is there");
            assertTrue(leafy(top(server.column(level6), 0, 0)));
            platform(server);
            server.settle();
            // Above level 4 the far server's edit signal is the builds kept for the coarse levels.
            assertFalse(leafy(top(server.column(level5), 0, 0)), "no canopy guessed at level 5 over the build");
            assertFalse(leafy(top(server.column(level6), 0, 0)), "nor at level 6, whose wider voxel covers it");
            assertTrue(leafy(top(server.column(level5), 5, 5)), "untouched forest keeps its canopy");
            assertTrue(leafy(top(server.column(level6), 3, 3)));
        } finally { server.close(); }
    }

    @Test void theSameColumnComesOutTheSameEveryTime(@TempDir Path world) throws Exception {
        FarServer server = open(world);
        try {
            server.settle();
            FarColumn first = server.column(Far.key(5, 2, -1)), again = server.column(Far.key(5, 2, -1));
            assertEquals(first.sections.size(), again.sections.size());
            for (int i = 0; i < first.sections.size(); i++) {
                assertTrue(java.util.Arrays.equals(io.github.pirut.chunks3.CubeCodec.sectionBytes(first.sections.get(i)), io.github.pirut.chunks3.CubeCodec.sectionBytes(again.sections.get(i))), "section " + i);
            }
            assertTrue(java.util.Arrays.equals(first.drops, again.drops));
        } finally { server.close(); }
    }

    @Test void keptColumnsCarryTheFarMode() {
        assertNotEquals(FarServer.storeStamp("1", "abc", new Forest("far-features-1"), "b"), FarServer.storeStamp("1", "abc", new Forest(""), "b"),
                "columns kept with trees never come back with them off");
        assertEquals("1|abc|forest-test|b", FarServer.storeStamp("1", "abc", new Forest(""), "b"), "with no far mode the stamp is as it always was");
    }
}
