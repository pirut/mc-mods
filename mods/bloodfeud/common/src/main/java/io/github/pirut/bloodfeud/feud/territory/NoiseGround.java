package io.github.pirut.bloodfeud.feud.territory;

import io.github.pirut.bloodfeud.feud.strategy.NoiseTerrain;
import io.github.pirut.bloodfeud.feud.strategy.Resource;

/**
 * Made-up land for the lab and the tests (TERRITORY.md): what a cell gives comes from a {@link NoiseTerrain}, and what
 * it costs to cross from a second noise, as height: low ground is open, high ground climbs from hills to mountains,
 * and the lowest wet ground is lakes nobody crosses. {@code even} makes every cell open ground (the ablation).
 */
public final class NoiseGround implements Territory.Ground {
    private final NoiseTerrain gives;
    private final NoiseTerrain height;
    private final boolean even;

    public NoiseGround(long seed, boolean even) {
        this.gives = new NoiseTerrain(seed, 256);
        this.height = new NoiseTerrain(seed * 31 + 7, 160);
        this.even = even;
    }

    @Override
    public Territory.CellInfo cell(String dimension, int cx, int cz) {
        int x = cx * 16 + 8, z = cz * 16 + 8;
        double[] g = gives.yields(dimension, x, z);
        if (even) return new Territory.CellInfo(1, g);
        double h = height.yields(dimension, x, z)[Resource.STONE.ordinal()]; // 0.3 to 2.7, about 1 on average
        double cost;
        if (h < 0.36 && g[Resource.WATER.ordinal()] > 1.6) cost = Territory.CellInfo.CLOSED; // a lake
        else if (h > 2.2) cost = 12; // mountains
        else if (h > 1.6) cost = 3; // hills
        else cost = 1;
        return new Territory.CellInfo(cost, g);
    }
}
