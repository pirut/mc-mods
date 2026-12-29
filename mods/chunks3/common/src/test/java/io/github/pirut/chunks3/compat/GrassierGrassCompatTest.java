package io.github.pirut.chunks3.compat;

import static org.junit.jupiter.api.Assertions.*;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.gen.SurfacePacketFixtures;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class GrassierGrassCompatTest {
    @BeforeAll static void bootstrap() { SurfacePacketFixtures.biomes(); }

    @Test void nothingHappensWithoutTheMod() {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("com.leonardoinc22.shortgrass.client.render.GrassRenderPass"));
        // No world to look at: any of these that did something would fail on it.
        assertDoesNotThrow(() -> GrassierGrassCompat.cubeArrived(null, 0));
        assertDoesNotThrow(() -> GrassierGrassCompat.cubeGone(null, 0));
        assertDoesNotThrow(() -> GrassierGrassCompat.lightChanged(null, 0));
        OptionalMixins plugin = new OptionalMixins();
        String mod = "com.leonardoinc22.shortgrass.client.render.", ours = "io.github.pirut.chunks3.mixin.compat.";
        assertFalse(plugin.shouldApplyMixin(mod + "GrassSectionBuilder", ours + "GrassierGrassSectionMixin"));
        assertFalse(plugin.shouldApplyMixin(mod + "GrassSectionCache", ours + "GrassierGrassRegionMixin"));
    }

    /** The mod's worker gets the cube's blocks once for each region made for it, worked out there and not before. */
    @Test void aRegionStandsForItsBlocksUntilTheWorkerAsks() {
        AtomicInteger made = new AtomicInteger();
        BlockAndTintGetter[] blocks = new BlockAndTintGetter[1];
        RenderChunkRegion region = GrassierGrassCompat.region(null, () -> { made.incrementAndGet(); return blocks[0]; });
        RenderChunkRegion other = GrassierGrassCompat.region(null, () -> fail("not this one"));
        assertNotNull(region);
        assertNotSame(region, other);
        blocks[0] = other;
        assertEquals(0, made.get());
        assertSame(other, GrassierGrassCompat.view(region));
        assertEquals(1, made.get());
        assertSame(region, GrassierGrassCompat.view(region), "a region of the mod's own is read as it is");
        assertEquals(1, made.get());
    }

    private static Cube cube(ResourceKey<Biome> west, ResourceKey<Biome> east) {
        LevelChunkSection section = new LevelChunkSection(SurfacePacketFixtures.biomes());
        Holder<Biome> one = SurfacePacketFixtures.biomes().getHolderOrThrow(west), two = SurfacePacketFixtures.biomes().getHolderOrThrow(east);
        section.fillBiomesFromNoise((x, y, z, sampler) -> x < 2 ? one : two, null, 0, 0, 0);
        return new Cube(0, 0, 0, section);
    }

    /** Grass beside a cube that comes later is made again only where its colour may change. */
    @Test void onlyDifferentBiomesBlendAcrossABorder() {
        Cube plains = cube(Biomes.PLAINS, Biomes.PLAINS), desert = cube(Biomes.DESERT, Biomes.DESERT), mixed = cube(Biomes.PLAINS, Biomes.DESERT);
        assertTrue(GrassierGrassCompat.sameBiome(plains, cube(Biomes.PLAINS, Biomes.PLAINS)));
        assertFalse(GrassierGrassCompat.sameBiome(plains, desert));
        assertFalse(GrassierGrassCompat.sameBiome(plains, mixed));
        assertFalse(GrassierGrassCompat.sameBiome(mixed, plains));
        assertFalse(GrassierGrassCompat.sameBiome(mixed, mixed));
    }
}
