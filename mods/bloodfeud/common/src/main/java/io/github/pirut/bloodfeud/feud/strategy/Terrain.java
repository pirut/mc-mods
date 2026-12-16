package io.github.pirut.bloodfeud.feud.strategy;

/**
 * What the ground round a pack's home gives each night, per {@link Resource}, as a factor of an average patch of land
 * (1 = average; 0 = none; up to about 2). The engine asks once per home and keeps the answer (see
 * {@code Feud.yields}); the game reads the world for it away from the server thread and answers {@code null} until it
 * knows, and the engine then uses {@link #AVERAGE} without keeping it.
 */
@FunctionalInterface
public interface Terrain {
    /** Every patch of land alike: the economy the strategic layer was first calibrated on. */
    double[] AVERAGE = {1.0, 1.0, 1.0, 1.0, 0.25, 1.0, 0, 0}; // leather and wool: from pens only

    Terrain UNIFORM = (dimension, x, z) -> AVERAGE.clone();

    /** The yields round (x, z), or null when not known yet. */
    double[] yields(String dimension, int x, int z);
}
