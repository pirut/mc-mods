package io.github.pirut.chunks3.gen;

import com.mojang.serialization.Lifecycle;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** Engine inputs after the Earth settings reader selects its generator. */
public enum ZoomWorldFixture {
    EARTH_V1, EXPLICIT_HIGHLANDS, SAVED_CUBES_WITHOUT_PIN, STANDALONE;

    public boolean standalone() { return this == STANDALONE; }

    public static Registry<Biome> biomes() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var registry = new MappedRegistry<Biome>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(b -> registry.register(b.key(), b.value(), RegistrationInfo.BUILT_IN));
        return registry.freeze();
    }

    public CubeGenerator generator(Registry<Biome> biomes) {
        return switch (this) {
            case STANDALONE -> new OverworldGenerator(42, biomes, VanillaRegistries.createLookup());
            case EXPLICIT_HIGHLANDS, SAVED_CUBES_WITHOUT_PIN -> new HighlandsGenerator(42, biomes);
            case EARTH_V1 -> new CubeGenerator() {
                public String id() { return "earth-v1"; }
                public int seaLevel() { return 63; }
                public int surfaceY(int x, int z) { return 64; }
                public boolean farBlocks() { return true; }
                public boolean zoomSnapshotsOffThread() { return false; }
                public LevelChunkSection generate(int x, int y, int z) { throw new AssertionError("unexpected near generation"); }
                public void farColumn(int level, int x, int z, FarColumn out) { throw new AssertionError("unexpected far generation"); }
            };
        };
    }
}
