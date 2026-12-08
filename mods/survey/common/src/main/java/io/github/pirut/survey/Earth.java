package io.github.pirut.survey;

import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Earth Platform's public place API ({@code io.earthplatform.api.EarthPlaces}), looked up at run time so this mod
 * builds and runs without Earth Platform. With no Earth Platform, or one too old to have the API, nothing is placed.
 */
public final class Earth {
    private static final String API = "io.earthplatform.api.EarthPlaces";
    private static final MethodHandle TO_BLOCK, SEA_LEVEL;
    private static final boolean PRESENT;

    static {
        MethodHandle toBlock = null, seaLevel = null;
        try {
            Class<?> api = Class.forName(API);
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            toBlock = lookup.findStatic(api, "toBlock", MethodType.methodType(double[].class, Level.class, double.class, double.class));
            seaLevel = lookup.findStatic(api, "seaLevel", MethodType.methodType(int.class, Level.class));
        } catch (ReflectiveOperationException | LinkageError e) {
            Survey.LOG.info("Earth Platform's place API ({}) is not available, so nothing will be placed", API);
        }
        TO_BLOCK = toBlock;
        SEA_LEVEL = seaLevel;
        PRESENT = toBlock != null && seaLevel != null;
    }

    private Earth() {
    }

    public static boolean present() {
        return PRESENT;
    }

    /** The block x and z of a latitude and longitude in this level, or null if it is not an Earth world. */
    public static double @Nullable [] toBlock(Level level, double latitude, double longitude) {
        if (!PRESENT) return null;
        try {
            return (double[]) TO_BLOCK.invokeExact(level, latitude, longitude);
        } catch (Throwable t) {
            Survey.LOG.warn("Earth Platform could not place {}, {}: {}", latitude, longitude, t.toString());
            return null;
        }
    }

    /** The block height of sea level in this Earth level (a block of height is a real metre). */
    public static int seaLevel(Level level) {
        if (!PRESENT) return level.getSeaLevel();
        try {
            return (int) SEA_LEVEL.invokeExact(level);
        } catch (Throwable t) {
            return level.getSeaLevel();
        }
    }
}
