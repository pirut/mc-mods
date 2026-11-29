package io.github.pirut.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.portal.DimensionTransition;

/**
 * Reflection seam to Earth Platform's cubic world API.
 * Keeps zero hard dependency on Earth Platform and makes no changes outside {@code earthplatform:cubic}.
 */
public final class EarthCompat {
    public static final ResourceLocation EARTH_DIMENSION =
        ResourceLocation.fromNamespaceAndPath("earthplatform", "cubic");
    public static final ResourceLocation OTHERSIDE_DIMENSION =
        ResourceLocation.fromNamespaceAndPath("deeperdarker", "otherside");

    private static volatile boolean initialized;
    private static volatile boolean available;
    private static final AtomicBoolean loggedFailure = new AtomicBoolean(false);

    private static int earthMinY = -16384;
    private static int earthMaxYExclusive = 16384;

    private static Method cubicLevelOf;
    private static Method cubicLevelAt;
    private static Method cubeWorldIsLoaded;
    private static Method cubeWorldCubeAtBlock;
    private static Method cubeWorldCubes;
    private static Field cubeXField;
    private static Field cubeYField;
    private static Field cubeZField;
    private static Field cubeSectionField;

    private static Class<?> serverCubeWorldClass;
    private static Method serverCubeWorldGenerator;
    private static Method serverCubeWorldLoadAround;
    @Nullable
    private static Method serverCubeWorldReadyAround;

    private static Method generatorSurfaceY;
    private static Method generatorBiome;

    private static Method portalRememberIfEarth;
    private static Method portalBack;

    private EarthCompat() {}

    private static void init() {
        if (initialized) {
            return;
        }
        synchronized (EarthCompat.class) {
            if (initialized) {
                return;
            }
            try {
                Class<?> cubicLevel = Class.forName("io.earthplatform.minecraft.cubic.CubicLevel");
                Class<?> cubeWorld = Class.forName("io.earthplatform.minecraft.cubic.CubeWorld");
                Class<?> cube = Class.forName("io.earthplatform.minecraft.cubic.Cube");
                Class<?> serverCubeWorld = Class.forName("io.earthplatform.minecraft.cubic.ServerCubeWorld");
                Class<?> cubeGenerator = Class.forName("io.earthplatform.minecraft.cubic.gen.CubeGenerator");

                earthMinY = cubeWorld.getField("MIN_Y").getInt(null);
                earthMaxYExclusive = cubeWorld.getField("MAX_Y").getInt(null) + 1;

                cubicLevelOf = cubicLevel.getMethod("of", Level.class);
                cubicLevelAt = cubicLevel.getMethod("at", Level.class, int.class, int.class);
                cubeWorldIsLoaded = cubeWorld.getMethod("isLoaded", BlockPos.class);
                cubeWorldCubeAtBlock = cubeWorld.getMethod("cubeAtBlock", int.class, int.class, int.class);
                cubeWorldCubes = cubeWorld.getMethod("cubes");
                cubeXField = cube.getField("x");
                cubeYField = cube.getField("y");
                cubeZField = cube.getField("z");
                cubeSectionField = cube.getField("section");

                serverCubeWorldClass = serverCubeWorld;
                serverCubeWorldGenerator = serverCubeWorld.getMethod("generator");
                serverCubeWorldLoadAround = serverCubeWorld.getMethod("loadAround", BlockPos.class);
                try {
                    serverCubeWorldReadyAround = serverCubeWorld.getMethod("readyAround", BlockPos.class);
                } catch (NoSuchMethodException ignored) {
                    // older EP builds: warps are left as upstream has them
                }

                generatorSurfaceY = cubeGenerator.getMethod("surfaceY", int.class, int.class);
                generatorBiome = cubeGenerator.getMethod("biome", int.class, int.class, int.class);

                try {
                    Class<?> portalReturn = Class.forName("io.earthplatform.minecraft.cubic.compat.PortalReturn");
                    portalRememberIfEarth = portalReturn.getMethod(
                        "rememberIfEarth", String.class, ServerLevel.class, Entity.class, BlockPos.class);
                    portalBack = portalReturn.getMethod(
                        "back", String.class, ServerLevel.class, Entity.class);
                } catch (Throwable ignored) {
                    // PortalReturn optional on older EP builds
                }

                available = true;
            } catch (Throwable t) {
                available = false;
                if (loggedFailure.compareAndSet(false, true)) {
                    PirutCompatMod.LOGGER.info("Earth Platform cubic API not detected; Earth fixes inactive");
                }
            } finally {
                initialized = true;
            }
        }
    }

    public static boolean isEarth(@Nullable Level level) {
        if (level == null) {
            return false;
        }
        return EARTH_DIMENSION.equals(level.dimension().location());
    }

    public static boolean isEarth(@Nullable LevelReader reader) {
        return reader instanceof Level l && isEarth(l);
    }

    public static boolean isEarthCubeColumn(@Nullable Level level, int blockX, int blockZ) {
        if (!isEarth(level)) {
            return false;
        }
        init();
        if (!available) {
            return false;
        }
        try {
            return cubicLevelAt.invoke(null, level, blockX, blockZ) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static int minY(Level level) {
        if (!isEarth(level)) {
            return level.getMinBuildHeight();
        }
        init();
        return available ? earthMinY : level.getMinBuildHeight();
    }

    public static int maxY(Level level) {
        if (!isEarth(level)) {
            return level.getMaxBuildHeight();
        }
        init();
        return available ? earthMaxYExclusive : level.getMaxBuildHeight();
    }

    public static int height(Level level) {
        if (!isEarth(level)) {
            return level.getHeight();
        }
        init();
        return available ? (earthMaxYExclusive - earthMinY) : level.getHeight();
    }

    public static boolean isOutsideBuildHeight(Level level, int y) {
        if (!isEarth(level)) {
            return level.isOutsideBuildHeight(y);
        }
        init();
        if (!available) {
            return level.isOutsideBuildHeight(y);
        }
        return y < earthMinY || y >= earthMaxYExclusive;
    }

    public static boolean isOutsideBuildHeight(Level level, BlockPos pos) {
        return isOutsideBuildHeight(level, pos.getY());
    }

    public static boolean isLoaded(Level level, BlockPos pos) {
        if (!isEarth(level)) {
            return level.isLoaded(pos);
        }
        init();
        if (!available) {
            return level.isLoaded(pos);
        }
        try {
            Object cw = cubicLevelAt.invoke(null, level, pos.getX(), pos.getZ());
            if (cw == null) {
                return level.isLoaded(pos);
            }
            return (Boolean) cubeWorldIsLoaded.invoke(cw, pos);
        } catch (Throwable ignored) {
            return level.isLoaded(pos);
        }
    }

    @Nullable
    public static LevelChunkSection cubeSectionAt(Level level, BlockPos pos) {
        if (!isEarth(level)) {
            return null;
        }
        init();
        if (!available) {
            return null;
        }
        try {
            Object cw = cubicLevelAt.invoke(null, level, pos.getX(), pos.getZ());
            if (cw == null) {
                return null;
            }
            Object cube = cubeWorldCubeAtBlock.invoke(cw, pos.getX(), pos.getY(), pos.getZ());
            if (cube == null) {
                return null;
            }
            return (LevelChunkSection) cubeSectionField.get(cube);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static Long2ObjectOpenHashMap<LevelChunkSection> snapshotSectionsInColumns(
        Level level, int minCx, int maxCx, int minCz, int maxCz
    ) {
        Long2ObjectOpenHashMap<LevelChunkSection> out = new Long2ObjectOpenHashMap<>();
        if (!isEarth(level)) {
            return out;
        }
        init();
        if (!available || cubeWorldCubes == null) {
            return out;
        }
        try {
            Object cw = cubicLevelOf.invoke(null, level);
            if (cw == null) {
                return out;
            }
            Iterable<?> cubes = (Iterable<?>) cubeWorldCubes.invoke(cw);
            if (cubes == null) {
                return out;
            }
            for (Object cube : cubes) {
                if (cube == null) {
                    continue;
                }
                int cx = cubeXField.getInt(cube);
                if (cx < minCx || cx > maxCx) {
                    continue;
                }
                int cz = cubeZField.getInt(cube);
                if (cz < minCz || cz > maxCz) {
                    continue;
                }
                int cy = cubeYField.getInt(cube);
                LevelChunkSection section = (LevelChunkSection) cubeSectionField.get(cube);
                if (section != null) {
                    out.put(SectionPos.asLong(cx, cy, cz), section);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static void loadAround(ServerLevel level, BlockPos pos) {
        if (!isEarth(level)) {
            return;
        }
        init();
        if (!available) {
            return;
        }
        try {
            Object cw = cubicLevelOf.invoke(null, level);
            if (cw != null && serverCubeWorldClass.isInstance(cw)) {
                serverCubeWorldLoadAround.invoke(cw, pos);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Longest a warp waits for its Earth landing cubes before it is called off, in wall-clock time so a server
     * catching up on missed ticks does not cut the wait short. A never-visited place's map data alone can take
     * half a minute to arrive. {@code -Dpirutcompat.landingTimeoutSeconds} shortens it for timeout tests.
     */
    public static final int LANDING_TIMEOUT_SECONDS = Integer.getInteger("pirutcompat.landingTimeoutSeconds", 60);

    public enum Landing { READY, WAITING, FAILED, HELD }

    /** What is waiting: a portal step, a warp scroll or a ritual, each with its own deadline. */
    public enum WarpKind {
        /** Called every tick while the entity stands in the portal; leaving for this long ends the attempt. */
        PORTAL(10),
        SCROLL(10),
        /** An Ars Blink cast with a warp scroll: its own wait, never held like a portal. */
        BLINK(10);

        final int forgetTicks;

        WarpKind(int forgetTicks) {
            this.forgetTicks = forgetTicks;
        }
    }

    private record WaitKey(Object who, WarpKind kind) {}

    private static final class Wait {
        final BlockPos dest;
        final long startNanos;
        long lastTick;
        boolean failed;

        Wait(BlockPos dest, long startNanos, long lastTick) {
            this.dest = dest;
            this.startNanos = startNanos;
            this.lastTick = lastTick;
        }
    }

    /** One entry per warp attempt. Server thread only. */
    private static final java.util.Map<WaitKey, Wait> landingWaits = new java.util.HashMap<>();

    /**
     * Server thread. Whether the 3x3x3 cubes around a warp destination in {@code level} are loaded. Until they are,
     * asks Earth Platform's workers for them through ServerCubeWorld.readyAround, again on every call (Earth drops
     * cubes no player is near every two seconds and offers no ticket to keep them), and never loads a cube on this
     * thread. {@code who} (a player or entity UUID, or a ritual's position) and {@code kind} identify one attempt.
     * Past {@link #LANDING_TIMEOUT_SECONDS} it is FAILED once. A SCROLL or RITUAL attempt then ends; a PORTAL
     * attempt stays HELD (no new wait, no message) until the entity has been out of the portal for
     * {@link WarpKind#forgetTicks}, so a fresh entry is needed to try again. Outside Earth always READY.
     */
    public static Landing landingState(ServerLevel level, BlockPos dest, Object who, WarpKind kind) {
        if (!isEarth(level)) {
            return Landing.READY;
        }
        init();
        if (!available || serverCubeWorldReadyAround == null) {
            return Landing.READY;
        }
        long now = level.getServer().getTickCount();
        long nanos = System.nanoTime();
        landingWaits.values().removeIf(w -> now - w.lastTick > LANDING_FORGET_MAX_TICKS);
        WaitKey key = new WaitKey(who, kind);
        Wait wait = landingWaits.get(key);
        if (wait == null || !wait.dest.equals(dest) || now - wait.lastTick > kind.forgetTicks) {
            wait = new Wait(dest.immutable(), nanos, now);
            landingWaits.put(key, wait);
        }
        wait.lastTick = now;
        if (wait.failed) {
            return Landing.HELD;
        }
        boolean ready;
        try {
            Object cw = cubicLevelOf.invoke(null, level);
            if (cw == null || !serverCubeWorldClass.isInstance(cw)) {
                landingWaits.remove(key);
                return Landing.READY;
            }
            failLandingForTest();
            ready = (Boolean) serverCubeWorldReadyAround.invoke(cw, dest);
        } catch (Throwable t) {
            // Fail closed: an Earth warp whose readiness cannot be checked waits (and times out) instead of landing.
            warnLandingFailure(t);
            ready = false;
        }
        if (ready) {
            landingWaits.remove(key);
            return Landing.READY;
        }
        if (nanos - wait.startNanos > LANDING_TIMEOUT_SECONDS * 1_000_000_000L) {
            if (kind == WarpKind.PORTAL) {
                wait.failed = true;
            } else {
                landingWaits.remove(key);
            }
            return Landing.FAILED;
        }
        return Landing.WAITING;
    }

    private static final int LANDING_FORGET_MAX_TICKS = 200;

    /**
     * Server thread. For an Ars warp of {@code entity} into Earth by {@code kind}: true when the move must be skipped
     * this time because the landing cubes are not ready (telling a player it is loading, or once that it failed).
     */
    public static boolean holdWarp(Entity entity, @Nullable Level target, @Nullable BlockPos dest, WarpKind kind, String what) {
        if (!(target instanceof ServerLevel level) || dest == null || !isEarth(level)) {
            return false;
        }
        switch (landingState(level, dest, entity.getUUID(), kind)) {
            case READY:
                return false;
            case WAITING:
                if (entity instanceof net.minecraft.server.level.ServerPlayer player && level.getServer().getTickCount() % 20 == 0) {
                    player.displayClientMessage(landingWaitMessage(), true);
                }
                return true;
            case FAILED:
                if (entity instanceof net.minecraft.server.level.ServerPlayer player) {
                    player.displayClientMessage(landingFailedMessage(what), false);
                }
                return true;
            default:
                return true;
        }
    }

    /**
     * Server thread. Whether the cubes round {@code dest} in {@code level} are loaded; when they are not, asks Earth
     * Platform's workers for them (off the server thread) and returns false at once. True outside Earth.
     */
    public static boolean landingReady(ServerLevel level, BlockPos dest) {
        if (!isEarth(level)) {
            return true;
        }
        init();
        if (!available || serverCubeWorldReadyAround == null) {
            return true;
        }
        try {
            Object cw = cubicLevelOf.invoke(null, level);
            failLandingForTest();
            return cw == null || !serverCubeWorldClass.isInstance(cw) || (Boolean) serverCubeWorldReadyAround.invoke(cw, dest);
        } catch (Throwable t) {
            // Fail closed: a warp whose landing cannot be checked fizzles or holds instead of landing in unloaded terrain.
            warnLandingFailure(t);
            return false;
        }
    }

    /** Test only: {@code -Dpirutcompat.test.failLandingCheck=true} makes the readiness check throw. */
    private static final boolean FAIL_LANDING_FOR_TEST = Boolean.getBoolean("pirutcompat.test.failLandingCheck");

    private static void failLandingForTest() {
        if (FAIL_LANDING_FOR_TEST) {
            throw new IllegalStateException("forced landing-check failure (pirutcompat.test.failLandingCheck)");
        }
    }

    /** Last WARN time per failure cause, so a broken check logs once a minute per cause, not every tick. */
    private static final java.util.Map<String, Long> landingFailureWarned = new java.util.concurrent.ConcurrentHashMap<>();

    private static void warnLandingFailure(Throwable t) {
        Throwable cause = t instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : t;
        String key = cause.getClass().getName() + ": " + cause.getMessage();
        long now = System.nanoTime();
        Long last = landingFailureWarned.get(key);
        if (last == null || now - last > 60_000_000_000L) {
            landingFailureWarned.put(key, now);
            PirutCompatMod.LOGGER.warn("Earth landing check failed ({}); holding the warp instead of landing", key);
        }
    }

    /**
     * The Ars ritual brazier whose tick is running on this thread (set by ArsNouveauRitualBrazierMixin). A ritual
     * fed through a relay sees the relay as its tile, so this is how it finds the brazier that owns and saves it.
     */
    public static final ThreadLocal<Object> TICKING_BRAZIER = new ThreadLocal<>();

    public static net.minecraft.network.chat.Component landingWaitMessage() {
        return net.minecraft.network.chat.Component.literal("Warp destination is still loading on Earth...")
            .withStyle(net.minecraft.ChatFormatting.GRAY);
    }

    public static net.minecraft.network.chat.Component landingFailedMessage(String what) {
        return net.minecraft.network.chat.Component.literal(
                what + " failed: the Earth terrain at the destination did not load within "
                    + LANDING_TIMEOUT_SECONDS + " seconds. Try again.")
            .withStyle(net.minecraft.ChatFormatting.RED);
    }

    /** The destination of an Ars Nouveau warp scroll stack, read reflectively (no compile dependency on Ars). */
    @Nullable
    public static BlockPos warpScrollPos(net.minecraft.world.item.ItemStack stack) {
        Object data = warpScrollData(stack);
        if (data == null) {
            return null;
        }
        try {
            Object pos = data.getClass().getMethod("pos").invoke(data);
            return pos instanceof java.util.Optional<?> opt && opt.orElse(null) instanceof BlockPos p ? p : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nullable
    public static String warpScrollDimension(net.minecraft.world.item.ItemStack stack) {
        Object data = warpScrollData(stack);
        if (data == null) {
            return null;
        }
        try {
            Object dim = data.getClass().getMethod("dimension").invoke(data);
            return dim instanceof String s ? s : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nullable
    private static Object warpScrollData(net.minecraft.world.item.ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        var type = net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_TYPE.get(
            ResourceLocation.fromNamespaceAndPath("ars_nouveau", "warp_scroll"));
        return type == null ? null : stack.get(type);
    }

    @Nullable
    @SuppressWarnings("unchecked")
    public static Holder<Biome> earthSurfaceBiome(ServerLevel level, int blockX, int blockZ) {
        if (!isEarth(level)) {
            return null;
        }
        init();
        if (!available) {
            return null;
        }
        try {
            Object cw = cubicLevelOf.invoke(null, level);
            if (cw == null || !serverCubeWorldClass.isInstance(cw)) {
                return null;
            }
            Object gen = serverCubeWorldGenerator.invoke(cw);
            if (gen == null) {
                return null;
            }
            int sy = (Integer) generatorSurfaceY.invoke(gen, blockX, blockZ);
            return (Holder<Biome>) generatorBiome.invoke(gen, blockX, sy, blockZ);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean rememberPortalReturn(String key, ServerLevel level, Entity entity, BlockPos pos) {
        if (!isEarth(level)) {
            return false;
        }
        init();
        if (!available || portalRememberIfEarth == null) {
            return false;
        }
        try {
            return (Boolean) portalRememberIfEarth.invoke(null, key, level, entity, pos);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Nullable
    public static DimensionTransition backFromPortal(String key, ServerLevel level, Entity entity) {
        init();
        if (!available || portalBack == null) {
            return null;
        }
        try {
            return (DimensionTransition) portalBack.invoke(null, key, level, entity);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
