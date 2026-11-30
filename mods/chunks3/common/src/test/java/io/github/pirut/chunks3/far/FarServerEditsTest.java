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
 * Seed-guessed far trees never come back over ground players changed: an edit that leaves nothing built (trees cut
 * down) still keeps canopy off the coarse levels, across reopening, and the coarse columns over it are made again.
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
    }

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
            FarFeatures.canopy(out, level, columnX, columnZ, 1729L, (x, z) -> GROUND, (x, z) -> forest,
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

    @Test void clearedGroundGetsNoCanopyBackAtTheCoarseLevels(@TempDir Path world) throws Exception {
        long level5 = Far.key(5, 0, 0), level6 = Far.key(6, 0, 0);
        FarServer server = open(world);
        try {
            server.settle();
            // The forest's canopy stands everywhere at first: at level 5, voxel column 0, 0 covers cube columns 0..1.
            assertTrue(leafy(top(server.column(level5), 0, 0)), "precondition: the guessed forest is there");
            assertTrue(leafy(top(server.column(level5), 5, 5)));
            assertTrue(leafy(top(server.column(level6), 0, 0)));
            int before = server.rebuiltWaiting();
            // Trees cut down in cube column 0, 0 (the cube over its ground saved with nothing left above ground).
            server.summarize(CubeKey.pack(0, 4, 0), new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES));
            server.settle();
            assertTrue(server.rebuiltWaiting() > before, "the coarse columns over the newly edited cube column are made again");
            assertFalse(leafy(top(server.column(level5), 0, 0)), "no canopy painted back at level 5 over the cleared ground");
            assertTrue(leafy(top(server.column(level5), 5, 5)), "untouched forest keeps its canopy");
            assertFalse(leafy(top(server.column(level6), 0, 0)), "nor at level 6, whose wider voxel covers it");
            assertTrue(leafy(top(server.column(level6), 3, 3)));
            server.flush();
            server.settle();
        } finally { server.close(); }

        FarServer again = open(world);
        try {
            again.settle();
            assertFalse(leafy(top(again.column(level5), 0, 0)), "still clear after reopening");
        } finally { again.close(); }
    }

    @Test void editPresenceIsKeptOnceAndSurvivesReopening(@TempDir Path folder) {
        FarBuilds builds = new FarBuilds(folder.resolve("builds"));
        assertTrue(builds.markEdited(300, -5));
        assertFalse(builds.markEdited(300, -5), "already known: nothing to remake");
        builds.flush();
        FarBuilds reopened = new FarBuilds(folder.resolve("builds"));
        assertTrue(reopened.edited(300, -5));
        assertFalse(reopened.edited(301, -5));
    }

    @Test void keptColumnsCarryTheFarMode() {
        assertNotEquals(FarServer.storeStamp("1", "abc", new Forest("far-features-1"), "b"), FarServer.storeStamp("1", "abc", new Forest(""), "b"),
                "columns kept with trees never come back with them off");
        assertEquals("1|abc|forest-test|b", FarServer.storeStamp("1", "abc", new Forest(""), "b"), "with no far mode the stamp is as it always was");
    }
}
