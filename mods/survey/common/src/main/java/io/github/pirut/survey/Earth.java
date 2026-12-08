package io.github.pirut.survey;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.function.IntBinaryOperator;

/**
 * Earth Platform's public place API ({@code io.earthplatform.api.EarthPlaces}), looked up at run time so this mod
 * builds and runs without Earth Platform. With no Earth Platform, or one too old to have the API, nothing is placed.
 */
public final class Earth {
    private static final String API = "io.earthplatform.api.EarthPlaces";
    private static final MethodHandle TO_BLOCK, SEA_LEVEL, GROUND_Y, DECORATE_CUBES;
    private static final Class<?> DECORATOR;
    private static final boolean PRESENT;
    private static volatile boolean decorating;

    static {
        MethodHandle toBlock = null, seaLevel = null, groundY = null, decorateCubes = null;
        Class<?> decorator = null;
        try {
            Class<?> api = Class.forName(API);
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            toBlock = lookup.findStatic(api, "toBlock", MethodType.methodType(double[].class, Level.class, double.class, double.class));
            seaLevel = lookup.findStatic(api, "seaLevel", MethodType.methodType(int.class, Level.class));
            try {
                groundY = lookup.findStatic(api, "groundY", MethodType.methodType(int.class, Level.class, int.class, int.class));
                decorator = Class.forName(API + "$CubeDecorator");
                decorateCubes = lookup.findStatic(api, "decorateCubes", MethodType.methodType(void.class, decorator));
            } catch (ReflectiveOperationException | LinkageError e) {
                groundY = decorateCubes = null;
                decorator = null;
                Survey.LOG.info("This Earth Platform cannot build into its terrain as it generates; sites will be built after their ground loads");
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            Survey.LOG.info("Earth Platform's place API ({}) is not available, so nothing will be placed", API);
        }
        TO_BLOCK = toBlock;
        SEA_LEVEL = seaLevel;
        GROUND_Y = groundY;
        DECORATE_CUBES = decorateCubes;
        DECORATOR = decorator;
        PRESENT = toBlock != null && seaLevel != null;
    }

    /** What Survey adds to each Earth cube as it is generated. */
    public interface Decorator {
        void decorate(ServerLevel level, int cubeX, int cubeY, int cubeZ, LevelChunkSection section, List<CompoundTag> blockEntities,
                      IntBinaryOperator groundY);
    }

    /**
     * Hands Earth Platform a decorator to run on every cube it generates. Returns whether it took it; an older Earth
     * Platform can't, and then sites are built after their ground loads.
     */
    public static boolean decorateCubes(Decorator decorator) {
        if (DECORATE_CUBES == null || DECORATOR == null) return false;
        Object proxy = Proxy.newProxyInstance(DECORATOR.getClassLoader(), new Class<?>[]{DECORATOR}, (self, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(self);
                    case "equals" -> self == args[0];
                    default -> "Survey cube decorator";
                };
            }
            @SuppressWarnings("unchecked") List<CompoundTag> blockEntities = (List<CompoundTag>) args[5];
            decorator.decorate((ServerLevel) args[0], (int) args[1], (int) args[2], (int) args[3], (LevelChunkSection) args[4],
                    blockEntities, (IntBinaryOperator) args[6]);
            return null;
        });
        try {
            DECORATE_CUBES.invoke(proxy);
            decorating = true;
            return true;
        } catch (Throwable t) {
            Survey.LOG.warn("Earth Platform would not take Survey's cube decorator: {}", t.toString());
            return false;
        }
    }

    /** Whether Survey's sites are being built into Earth cubes as they generate. */
    public static boolean decorating() {
        return decorating;
    }

    /**
     * A column's generated ground height (its top solid block), or {@link Integer#MIN_VALUE} when this Earth Platform
     * can't say or, on the server thread, doesn't know yet.
     */
    public static int groundY(Level level, int x, int z) {
        if (GROUND_Y == null) return Integer.MIN_VALUE;
        try {
            return (int) GROUND_Y.invokeExact(level, x, z);
        } catch (Throwable t) {
            return Integer.MIN_VALUE;
        }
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
