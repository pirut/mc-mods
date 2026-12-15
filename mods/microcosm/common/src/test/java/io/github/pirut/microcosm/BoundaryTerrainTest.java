package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.FarColumn;
import io.github.pirut.microcosm.gen.Edits;
import io.github.pirut.microcosm.gen.MicroGenerator;
import java.nio.file.Path;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BoundaryTerrainTest {
    @Test void firstViewAcrossZeroGeneratesTheSandOnTheRaisedPlatform(@TempDir Path folder) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var biomes = new MappedRegistry<Biome>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> biomes.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        biomes.freeze();
        var air = new LevelChunkSection(biomes);
        var empty = new CubeGenerator() {
            public String id() { return "empty"; }
            public LevelChunkSection generate(int x, int y, int z) { return air; }
            public int surfaceY(int x, int z) { return 0; }
            public int seaLevel() { return 0; }
            public void farColumn(int level, int x, int z, FarColumn out) {}
        };
        var edits = Edits.load(folder);
        for (int x = -8; x <= 0; x++) for (int z = -4; z <= 3; z++) {
            edits.put(x, 84, z, Blocks.STONE.defaultBlockState());
            edits.put(x, 85, z, (z < 0 ? Blocks.GRASS_BLOCK : Blocks.SAND).defaultBlockState());
        }
        var generator = new MicroGenerator("microcosm".hashCode(), biomes, empty, edits);
        var slots = generator.slots();
        var home = slots.give(-4, 86, -1);
        int x = (int) home.toRealX(-3.5), y = (int) home.toRealY(86), z = (int) home.toRealZ(0) + 16;
        assertEquals(0, generator.revision(x >> 4, y >> 4, z >> 4));
        assertNotNull(TravelSite.inSlot(slots, home, -3.5, 86, -0.2, TravelSite.Search.ENTRY));

        // The first view extends beyond the landing search. Keep the first two cubes just as the server does.
        var lower = generator.generate(x >> 4, y >> 4, z >> 4);
        var upper = generator.generate(x >> 4, (y >> 4) + 1, z >> 4);
        var sand = slots.of(-4, 86, 0);
        assertNotNull(sand);
        assertEquals(sand, slots.atReal(x, z));
        assertNotEquals(0, generator.revision(x >> 4, y >> 4, z >> 4));
        for (int dz : new int[]{0, 6, 12}) {
            int expected = 0, actual = 0;
            for (int dy = 0; dy <= InPlace.RELIEF; dy++) {
                if (generator.real(sand, x, y + dy, z + dz, true).is(Blocks.SAND)) expected++;
                if ((dy < 16 ? lower : upper).getBlockState(x & 15, dy & 15, dz).is(Blocks.SAND)) actual++;
            }
            assertEquals(5, expected);
            assertEquals(expected, actual, "first view at z=" + (z + dz));
        }
    }
}
