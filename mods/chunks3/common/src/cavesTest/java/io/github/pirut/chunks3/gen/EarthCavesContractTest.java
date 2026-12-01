package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.consumer.EarthCavesConsumer;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftPieces;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftStructure;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Same isolated suite on Fabric and NeoForge; no loader-only access transformers. */
class EarthCavesContractTest {
    private static Registry<Biome> biomes;
    private static RegistryAccess registries;
    private static RandomState randomState;

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var lookup = VanillaRegistries.createLookup();
        var copy = new MappedRegistry<Biome>(Registries.BIOME, Lifecycle.stable());
        lookup.lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> copy.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        biomes = copy.freeze();
        var structures = new MappedRegistry<Structure>(Registries.STRUCTURE, Lifecycle.stable()).freeze();
        var sets = new MappedRegistry<StructureSet>(Registries.STRUCTURE_SET, Lifecycle.stable()).freeze();
        registries = new RegistryAccess.ImmutableRegistryAccess(List.of(biomes, structures, sets));
        var settings = lookup.lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        randomState = RandomState.create(settings, lookup.lookupOrThrow(Registries.NOISE), 42L);
    }

    @Test void externalConstantHookAndLegacyDowngradePreserveDefaults() {
        SurfaceGenerator earth = new EarthCavesConsumer(42, biomes, false);
        SurfaceGenerator missingPin = new EarthCavesConsumer(42, biomes, true);
        assertTrue(earth.underground().vanillaCaves());
        assertFalse(missingPin.underground().vanillaCaves());
        assertFalse(new HighlandsGenerator(42, biomes).underground().vanillaCaves());
        assertFalse(new NativeSurface().underground().vanillaCaves());
        assertTrue(new NativeSurface().mineshaftShortcut());
        assertTrue(new HighlandsGenerator(42, biomes).mineshaftShortcut());
        assertFalse(earth.mineshaftShortcut());
    }

    @Test void optOutBypassesPaddedEdgeSkipAndItsTerrainProbes() {
        var lookup = VanillaRegistries.createLookup();
        var shaft = lookup.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(net.minecraft.resources.ResourceKey.create(Registries.STRUCTURE,
                        net.minecraft.resources.ResourceLocation.parse("minecraft:mineshaft"))).value();
        var corridor = new MineshaftPieces.MineShaftCorridor(0, RandomSource.create(1),
                new BoundingBox(-1101, 40, 1670, -1042, 42, 1672), Direction.EAST, MineshaftStructure.Type.NORMAL);
        var start = new StructureStart(shaft, new ChunkPos(-66, 104), 0, new PiecesContainer(List.of(corridor)));
        SurfaceGenerator earth = new EarthCavesConsumer(42, biomes, false);
        var full = earth.attachStructures(registries, randomState);
        var nativeStructures = new NativeSurface().attachStructures(registries, randomState);
        try {
            // Padded edge is rejected by the native shortcut, retained by Earth's full overlay path.
            assertTrue(nativeStructures.skipMineshaft(start, 0, -65, 4, 104, (x, y, z) -> Blocks.AIR.defaultBlockState()));
            assertFalse(full.skipMineshaft(start, 0, -65, 4, 104,
                    (x, y, z) -> { throw new AssertionError("Earth must not probe shortcut terrain"); }));
            // Also bypass chain-anchor terrain probes, not just the no-piece fast return.
            assertFalse(full.skipMineshaft(start, 0, -66, 4, 104,
                    (x, y, z) -> { throw new AssertionError("Earth must not probe chain anchors"); }));
        } finally {
            earth.detach();
            nativeStructures.close();
        }
    }

    @Test void structuresDisabledRetainsTerrainAndEntityPayloads() {
        var off = new net.minecraft.world.level.StructureManager(null,
                new net.minecraft.world.level.levelgen.WorldOptions(42, false, false), null);
        assertFalse(VanillaStructures.shouldGenerate(off));
        VanillaStructures.Host noReads = new VanillaStructures.Host() {
            @Override public boolean mineshaftShortcut() { return false; }
            @Override public int ground(int x, int z) { throw new AssertionError("disabled ground"); }
            @Override public int water(int x, int z) { throw new AssertionError("disabled water"); }
            @Override public net.minecraft.core.Holder<Biome> biome(int x, int y, int z) { throw new AssertionError("disabled biome"); }
            @Override public int floor(int x, int z) { throw new AssertionError("disabled floor"); }
            @Override public LevelChunkSection cube(int x, int y, int z) { throw new AssertionError("disabled cube"); }
            @Override public net.minecraft.world.level.block.state.BlockState fill(int x, int y, int z, int depth) { throw new AssertionError("disabled fill"); }
            @Override public int seaLevel() { return 64; }
            @Override public java.util.stream.Stream<net.minecraft.core.Holder<Biome>> possibleBiomes() { return biomes.holders().map(h -> h); }
        };
        var disabled = new VanillaStructures(null, registries, randomState,
                VanillaStructures.shouldGenerate(off), noReads, 42);
        try {
            SurfaceGenerator earth = new EarthCavesConsumer(42, biomes, false);
            List<CompoundTag> blockEntities = new ArrayList<>(), entities = new ArrayList<>();
            CubeExtras extras = new CubeExtras();
            var section = earth.generate(-1, -4, 0, blockEntities, entities, extras);
            var before = IntStream.range(0, 4096).mapToObj(i -> section.getBlockState(i & 15, i >> 8, i >> 4 & 15)).toList();
            var sentinel = new CompoundTag();
            sentinel.putString("sentinel", "preserve");
            blockEntities.add(sentinel);
            entities.add(sentinel.copy());
            var blockTicks = new ArrayList<io.github.pirut.chunks3.CubeCodec.PendingTick<net.minecraft.world.level.block.Block>>();
            var fluidTicks = new ArrayList<io.github.pirut.chunks3.CubeCodec.PendingTick<net.minecraft.world.level.material.Fluid>>();
            disabled.place(section, -1, -4, 0, blockEntities, entities, blockTicks, fluidTicks);
            assertEquals(before, IntStream.range(0, 4096).mapToObj(i -> section.getBlockState(i & 15, i >> 8, i >> 4 & 15)).toList());
            assertEquals(List.of(sentinel), blockEntities);
            assertEquals(List.of(sentinel), entities);
            assertTrue(blockTicks.isEmpty());
            assertTrue(fluidTicks.isEmpty());
            assertTrue(disabled.startsAt(-1, 0).isEmpty());
        } finally {
            disabled.close();
        }
    }

    @Test void signedCubesMatchAcrossGenerationOrderForBothPins() {
        int[][] cubes = {{-1, -5, 0}, {0, -4, -1}, {-65, 0, 104}, {64, 4, -105}};
        for (boolean legacy : new boolean[]{false, true}) {
            SurfaceGenerator first = new EarthCavesConsumer(42, biomes, legacy);
            SurfaceGenerator reverse = new EarthCavesConsumer(42, biomes, legacy);
            List<Snapshot> expected = new ArrayList<>();
            for (int[] c : cubes) expected.add(snapshot(first, c));
            for (int i = cubes.length - 1; i >= 0; i--) {
                int[] c = cubes[i];
                snapshot(reverse, new int[]{c[0] - 1, c[1], c[2] + 1});
                assertEquals(expected.get(i), snapshot(reverse, c), "legacy=" + legacy + " cube=" + java.util.Arrays.toString(c));
            }
        }
    }

    @Test void vanillaAndLegacyPinsActuallyProduceDifferentTerrain() {
        SurfaceGenerator vanilla = new EarthCavesConsumer(42, biomes, false);
        SurfaceGenerator legacy = new EarthCavesConsumer(42, biomes, true);
        boolean different = false;
        for (int cy = -5; cy <= 4; cy++) {
            int[] cube = {-1, cy, 0};
            different |= !snapshot(vanilla, cube).blocks().equals(snapshot(legacy, cube).blocks());
        }
        assertTrue(different, "A constant hook that is ignored would silently change vanilla-pinned Earth");
    }

    @Test void caveCacheRolloverPreservesSignedFieldsAndDowngradeClearsThem() {
        for (boolean legacy : new boolean[]{false, true}) {
            SurfaceGenerator source = new EarthCavesConsumer(42, biomes, legacy);
            Underground under = source.underground();
            double[] expected = under.caveField(-16, -64, 16).clone();
            assertEquals(legacy ? 125 : VanillaCaves.NODES * VanillaCaves.VALUES, expected.length);
            // Cross both cache generations; signed X and Y used to be easy to alias.
            for (int i = 0; i < 2050; i++) under.caveField(-16, (i - 1025) * 16, 16);
            assertArrayEquals(expected, under.caveField(-16, -64, 16), 0.0);
            assertArrayEquals(expected, ((SurfaceGenerator) new EarthCavesConsumer(42, biomes, legacy)).underground().caveField(-16, -64, 16), 0.0);
        }
        SurfaceGenerator downgrade = new EarthCavesConsumer(42, biomes, false);
        downgrade.underground().caveField(-16, -64, 16);
        downgrade.legacyCaves();
        assertArrayEquals(((SurfaceGenerator) new EarthCavesConsumer(42, biomes, true)).underground().caveField(-16, -64, 16),
                downgrade.underground().caveField(-16, -64, 16), 0.0);
    }

    private record Snapshot(List<String> blocks, List<String> biomes, List<CompoundTag> blockEntities,
                            List<CompoundTag> entities, CompoundTag extras) {}

    private static Snapshot snapshot(SurfaceGenerator generator, int[] c) {
        List<CompoundTag> blockEntities = new ArrayList<>(), entities = new ArrayList<>();
        CubeExtras extras = new CubeExtras();
        LevelChunkSection section = generator.generate(c[0], c[1], c[2], blockEntities, entities, extras);
        List<String> blocks = IntStream.range(0, 4096)
                .mapToObj(i -> section.getBlockState(i & 15, i >> 8, i >> 4 & 15).toString()).toList();
        List<String> cells = IntStream.range(0, 64).mapToObj(i -> section.getNoiseBiome(i & 3, i >> 4, i >> 2 & 3)
                .unwrapKey().orElseThrow().location().toString()).toList();
        return new Snapshot(blocks, cells, blockEntities, entities, extras.save());
    }

    /** Native/Axis contract: no override of either new consumer choice. */
    private static final class NativeSurface extends SurfaceGenerator {
        NativeSurface() { super(42, biomes, RandomSource.create(42)); }
        @Override public String id() { return "native-control"; }
        @Override public int seaLevel() { return 63; }
        @Override protected int shoreLevel() { return 63; }
        @Override protected boolean emeralds(int maxGround) { return false; }
        @Override protected void ground(int x, int z, int[] out) { out[0] = 96; out[1] = DRY; }
        @Override protected Surface surface(int x, int z, int g, int w, int slope) {
            return new Surface(holder(biomes, net.minecraft.world.level.biome.Biomes.PLAINS), GRASS, DIRT, 0, 0, 0, 0, 0, false);
        }
    }
}
