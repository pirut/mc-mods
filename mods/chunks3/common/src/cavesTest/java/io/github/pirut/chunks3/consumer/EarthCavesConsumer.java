package io.github.pirut.chunks3.consumer;

import io.github.pirut.chunks3.gen.SurfaceGenerator;
import net.minecraft.core.Registry;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

/** An external consumer: no package-private engine access or Earth dependency. */
public final class EarthCavesConsumer extends SurfaceGenerator {
    private final Registry<Biome> biomes;

    public EarthCavesConsumer(long seed, Registry<Biome> biomes, boolean legacyPin) {
        super(seed, biomes, RandomSource.create(seed));
        this.biomes = biomes;
        // CubicSettings.open must do this for a missing/legacy caves key, before generation.
        if (legacyPin) legacyCaves();
    }

    // Constant: super calls this before this.biomes (or any other subclass field) is initialized.
    @Override protected boolean vanillaCaves() { return true; }
    @Override protected boolean mineshaftShortcut() { return false; }
    @Override public String id() { return "earth-v1"; }
    @Override public int seaLevel() { return 63; }
    @Override protected int shoreLevel() { return 63; }
    @Override protected boolean emeralds(int maxGround) { return false; }
    @Override protected int datum() { return 64; }
    @Override protected void ground(int x, int z, int[] out) {
        out[0] = 96 + Math.floorMod(x, 17) - Math.floorMod(z, 13);
        out[1] = DRY;
    }
    @Override protected Surface surface(int x, int z, int ground, int water, int slope) {
        return new Surface(holder(biomes, Biomes.PLAINS), GRASS, DIRT, 0, 0, 0, 0, 0, false);
    }
}
