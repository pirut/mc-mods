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
import java.nio.file.Path;
import java.util.List;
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
 * The far server's handling of generated cubes' features and of players' builds: what an approximate generator's far
 * columns show, that switching it off brings back bare columns and the builds as they always were, that builds stand
 * at the coarse levels unfiltered, and that reading older saves never brings back what was removed.
 */
class FarServerFeaturesTest {
    private static Registry<Biome> biomes;
    private static Holder<Biome> plains;

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> registry.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        biomes = registry.freeze();
        plains = biomes.getHolderOrThrow(Biomes.PLAINS);
    }

    private static final BlockState LEAVES = Blocks.OAK_LEAVES.defaultBlockState(), STONE = Blocks.STONE.defaultBlockState(), DIRT = Blocks.DIRT.defaultBlockState();
    /** The flat world's ground: its top block is at this height everywhere. */
    private static final int GROUND = 63;

    /** A flat world whose far columns are dirt up to {@link #GROUND}, approximate or not. */
    private record Flat(boolean approximate) implements CubeGenerator {
        @Override public String id() { return "flat-test"; }
        @Override public LevelChunkSection generate(int cubeX, int cubeY, int cubeZ) { return section(); }
        @Override public int surfaceY(int x, int z) { return GROUND; }
        @Override public int seaLevel() { return 0; }
        @Override public boolean farColumnsApproximate() { return approximate; }
        @Override public String farFingerprint() { return approximate ? "features" : ""; }
        @Override public void farColumn(int level, int columnX, int columnZ, FarColumn out) {
            int voxel = 1 << level, groundTop = Math.floorDiv(GROUND + 1, voxel) - 1;
            out.bottom = 0;
            LevelChunkSection section = section();
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (int y = 0; y <= Math.min(15, groundTop); y++) section.setBlockState(x, y, z, DIRT, false);
            section.recalcBlockCounts();
            out.sections.add(section);
        }
    }

    private static LevelChunkSection section() {
        return new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES),
                new PalettedContainer<>(biomes.asHolderIdMap(), plains, PalettedContainer.Strategy.SECTION_BIOMES));
    }

    private static PalettedContainer<BlockState> states() {
        return new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
    }

    /** Cube 0, 4, 0 (blocks 64..79): a tree crown of leaves over block columns 4..8, heights 64..70. */
    private static PalettedContainer<BlockState> tree() {
        PalettedContainer<BlockState> states = states();
        for (int z = 4; z <= 8; z++) for (int x = 4; x <= 8; x++) for (int y = 0; y <= 6; y++) states.set(x, y, z, LEAVES);
        return states;
    }

    private static FarServer open(Path world, boolean approximate) {
        return new FarServer(new Flat(approximate), new CubeStorage(world.resolve("cubes")), new CubeCodec(biomes), biomes);
    }

    private static boolean holds(FarColumn column, BlockState state) {
        for (LevelChunkSection section : column.sections) {
            if (section == null) continue;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) if (section.getBlockState(x, y, z) == state) return true;
        }
        return false;
    }

    private static FarColumn made(FarServer server, int level, int x, int z) throws Exception {
        long key = Far.key(level, x, z);
        FarColumn column = server.build(key);
        server.fold(level, x, z, column);
        return column;
    }

    @Test void generatedTreesShowAndTheSwitchTakesThemAway(@TempDir Path world) throws Exception {
        FarServer on = open(world, true);
        try {
            long cube = CubeKey.pack(0, 4, 0);
            assertTrue(on.featuresAt(cube));
            on.generated(cube, tree());
            on.settle();
            assertTrue(holds(made(on, 1, 0, 0), LEAVES), "a generated cube's crown shows in the far column over it");
            on.flush();
            on.settle();
        } finally { on.close(); }

        FarServer off = open(world, false);
        try {
            off.settle();
            long cube = CubeKey.pack(0, 4, 0);
            assertFalse(off.featuresAt(cube), "switched off, no cube is summarized");
            off.generated(cube, tree());
            assertFalse(holds(made(off, 1, 0, 0), LEAVES), "switched off, the far column is bare ground again");
            assertFalse(holds(made(off, 5, 0, 0), LEAVES));
        } finally { off.close(); }
    }

    /** A 32 by 32 stone platform, 4 thick, high above the ground (blocks 150..153), in the four cubes under it. */
    private static void platform(FarServer server, boolean present) {
        for (int cz = 0; cz < 2; cz++) for (int cx = 0; cx < 2; cx++) {
            PalettedContainer<BlockState> states = states();
            if (present) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (int y = 6; y <= 9; y++) states.set(x, y, z, STONE);
            server.summarize(CubeKey.pack(cx, 9, cz), states);
        }
    }

    private static boolean stoneAt(FarColumn column, int vx, int k, int vz) {
        int index = (k >> 4) - column.bottom;
        LevelChunkSection section = index < column.sections.size() ? column.sections.get(index) : null;
        return section != null && section.getBlockState(vx, k & 15, vz) == STONE;
    }

    @Test void buildsStandAtCoarseLevelsWithFeaturesOnOrOff(@TempDir Path world) throws Exception {
        for (boolean approximate : new boolean[]{true, false}) {
            FarServer server = open(world.resolve(approximate ? "on" : "off"), approximate);
            try {
                server.settle();
                platform(server, true);
                server.settle();
                // Level 5: 32-block voxels; blocks 150..153 lie in voxel 4 (128..159), and stone is not a natural feature filter here.
                assertTrue(stoneAt(made(server, 5, 0, 0), 0, 4, 0), "a large stone platform stays visible at level 5 (features " + approximate + ")");
                platform(server, false);
                server.settle();
                assertFalse(stoneAt(made(server, 5, 0, 0), 0, 4, 0), "removing its blocks clears it (features " + approximate + ")");
            } finally { server.close(); }
        }
    }

    @Test void readingOlderSavesNeverBringsBackARemovedTree(@TempDir Path world) throws Exception {
        // A tree saved before features were kept, so the next opening reads it from the save.
        CubeStorage storage = new CubeStorage(world.resolve("cubes"));
        CubeCodec codec = new CubeCodec(biomes);
        LevelChunkSection saved = section();
        PalettedContainer<BlockState> crown = tree();
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) saved.setBlockState(x, y, z, crown.get(x, y, z), false);
        saved.recalcBlockCounts();
        storage.put(CubeKey.pack(0, 4, 0), codec.writeGenerated(0, 4, 0, saved, List.of()));
        storage.flush();
        storage.close();
        FarServer server = open(world, true);
        try {
            // Cut down while the older saves are read: whichever comes first, the tree must stay gone.
            server.generated(CubeKey.pack(0, 4, 0), states());
            server.settle();
            assertFalse(holds(made(server, 1, 0, 0), LEAVES), "the migration did not resurrect the removed tree");
        } finally { server.close(); }
    }

    @Test void keptColumnsCarryTheFarMode() {
        String on = FarServer.storeStamp("1", "abc", new Flat(true), "blocks=1"), off = FarServer.storeStamp("1", "abc", new Flat(false), "blocks=1");
        assertNotEquals(on, off, "columns kept with features never come back with them off");
        assertEquals("1|abc|flat-test|blocks=1", off, "with no far mode the stamp is as it always was");
    }
}
