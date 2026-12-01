package io.github.pirut.chunks3.abi;

import static io.github.pirut.chunks3.abi.ClassFacts.ABSTRACT;
import static io.github.pirut.chunks3.abi.ClassFacts.FINAL;
import static io.github.pirut.chunks3.abi.ClassFacts.INTERFACE;
import static io.github.pirut.chunks3.abi.ClassFacts.PRIVATE;
import static io.github.pirut.chunks3.abi.ClassFacts.PROTECTED;
import static io.github.pirut.chunks3.abi.ClassFacts.PUBLIC;
import static io.github.pirut.chunks3.abi.ClassFacts.STATIC;

import java.util.ArrayList;
import java.util.List;

/**
 * What other mods are built against, written down once. Three groups, each with the consumer that pins it:
 * <ul>
 *   <li>{@link #CONSUMER}: the public API Earth Platform's companions reach by reflection once the engine is Chunks3
 *       (Pirut Compat's {@code EarthCompat}, Blood Feud's {@code Earth}), under the owners' relocated names.</li>
 *   <li>{@link #AXIS}: the private and package-private members Axis Mundi's mixins, accessors and tests bind to.
 *       Not API, but released: a refactor of arrivals or saving that moves one breaks Axis at load.</li>
 *   <li>{@link #EARTH_WORLDS}: the shape Blood Feud reads from Earth's own {@code play.EarthWorlds}. It stays in
 *       Earth's package, so Chunks3 owns no such class; this is the fixture that Earth must satisfy.</li>
 * </ul>
 * Descriptors name Minecraft's classes by their Mojang names, as the sources do; against the remapped Fabric jar they
 * are compared with every Minecraft type blanked out (see {@link AbiChecks}). See {@code mods/chunks3/ABI.md}.
 */
public final class Abi {
    private Abi() {}

    /** A field or method that must exist with this exact descriptor and these modifiers. */
    public record Member(String owner, String name, String desc, int required, int forbidden, boolean unique, String pinnedBy) {
        public boolean isMethod() { return desc.startsWith("("); }
        public String show() { return owner + "#" + name + (isMethod() ? desc : " " + desc); }
    }

    /** A class that must exist with at least these modifiers (read where the class is nested, when it is). */
    public record Type(String owner, int required, String pinnedBy) {}

    /** A call that a method's body must contain, for a mixin that injects at it. */
    public record Call(String owner, String method, String methodDesc, String targetOwner, String targetName, String targetDesc, String pinnedBy) {
        public String show() { return owner + "#" + method + methodDesc + " calls " + targetOwner + "#" + targetName + targetDesc; }
    }

    public static final String C = "io/github/pirut/chunks3/";
    public static final String EARTH_WORLDS_CLASS = "io/earthplatform/minecraft/cubic/play/EarthWorlds";

    private static final String LEVEL = "Lnet/minecraft/world/level/Level;";
    private static final String BLOCK_POS = "Lnet/minecraft/core/BlockPos;";
    private static final String SERVER_LEVEL = "Lnet/minecraft/server/level/ServerLevel;";
    private static final String SERVER_PLAYER = "Lnet/minecraft/server/level/ServerPlayer;";
    private static final String SOURCE = "Lnet/minecraft/commands/CommandSourceStack;";
    private static final String VEC3 = "Lnet/minecraft/world/phys/Vec3;";
    private static final String OBJECT = "Ljava/lang/Object;";
    private static final String CUBE_WORLD = "L" + C + "CubeWorld;";
    private static final String SERVER_CUBES = "L" + C + "ServerCubeWorld;";
    private static final String GENERATOR = "L" + C + "gen/CubeGenerator;";
    private static final String LONG_MAP = "Lit/unimi/dsi/fastutil/longs/Long2ObjectOpenHashMap;";

    private static final String PIRUT_COMPAT = "Pirut Compat EarthCompat.init";
    private static final String BLOOD_FEUD = "Blood Feud Earth.Api.find";
    private static final String BOTH = "Pirut Compat EarthCompat.init and Blood Feud Earth.Api.find";

    /** Public API read by reflection. Public, with these exact signatures, and the instance/static shape they are called with. */
    public static final List<Type> CONSUMER_TYPES = List.of(
            new Type(C + "CubicLevel", PUBLIC | INTERFACE, BOTH),
            new Type(C + "CubeWorld", PUBLIC | ABSTRACT, BOTH),
            new Type(C + "Cube", PUBLIC | FINAL, BOTH),
            new Type(C + "ServerCubeWorld", PUBLIC | FINAL, BOTH),
            new Type(C + "gen/CubeGenerator", PUBLIC | INTERFACE, BOTH),
            new Type(C + "Cubic", PUBLIC | FINAL, BLOOD_FEUD),
            new Type(C + "compat/PortalReturn", PUBLIC | FINAL, PIRUT_COMPAT));

    public static final List<Member> CONSUMER = List.of(
            method(C + "CubicLevel", "of", "(" + LEVEL + ")" + CUBE_WORLD, PUBLIC | STATIC, 0, false, BOTH),
            method(C + "CubicLevel", "at", "(" + LEVEL + "II)" + CUBE_WORLD, PUBLIC | STATIC, 0, false, BOTH),
            field(C + "CubeWorld", "MIN_Y", "I", PUBLIC | STATIC | FINAL, BOTH),
            field(C + "CubeWorld", "MAX_Y", "I", PUBLIC | STATIC | FINAL, BOTH),
            method(C + "CubeWorld", "isLoaded", "(" + BLOCK_POS + ")Z", PUBLIC, STATIC, false, BOTH),
            method(C + "CubeWorld", "cubeAtBlock", "(III)L" + C + "Cube;", PUBLIC, STATIC, false, BOTH),
            method(C + "CubeWorld", "cubes", "()Ljava/lang/Iterable;", PUBLIC, STATIC, false, PIRUT_COMPAT),
            method(C + "CubeWorld", "columnTops", "(II)[I", PUBLIC, STATIC, false, BLOOD_FEUD),
            field(C + "Cube", "x", "I", PUBLIC | FINAL, PIRUT_COMPAT),
            field(C + "Cube", "y", "I", PUBLIC | FINAL, PIRUT_COMPAT),
            field(C + "Cube", "z", "I", PUBLIC | FINAL, PIRUT_COMPAT),
            field(C + "Cube", "section", "Lnet/minecraft/world/level/chunk/LevelChunkSection;", PUBLIC | FINAL, PIRUT_COMPAT),
            method(C + "Cube", "blockEntities", "()Ljava/util/Map;", PUBLIC, STATIC, false, BLOOD_FEUD),
            method(C + "ServerCubeWorld", "generator", "()" + GENERATOR, PUBLIC, STATIC, false, BOTH),
            method(C + "ServerCubeWorld", "loadAround", "(" + BLOCK_POS + ")V", PUBLIC, STATIC, false, PIRUT_COMPAT),
            method(C + "ServerCubeWorld", "readyAround", "(" + BLOCK_POS + ")Z", PUBLIC, STATIC, false, BOTH),
            method(C + "ServerCubeWorld", "keepAround", "(" + OBJECT + BLOCK_POS + ")V", PUBLIC, STATIC, false, BLOOD_FEUD + " (optional)"),
            method(C + "ServerCubeWorld", "release", "(" + OBJECT + ")V", PUBLIC, STATIC, false, BLOOD_FEUD + " (optional)"),
            method(C + "gen/CubeGenerator", "surfaceY", "(II)I", PUBLIC | ABSTRACT, STATIC, false, BOTH),
            method(C + "gen/CubeGenerator", "waterY", "(II)I", PUBLIC, STATIC, false, BLOOD_FEUD),
            method(C + "gen/CubeGenerator", "skyTopY", "(II)I", PUBLIC, STATIC, false, BLOOD_FEUD),
            method(C + "gen/CubeGenerator", "biome", "(III)Lnet/minecraft/core/Holder;", PUBLIC, STATIC, false, PIRUT_COMPAT),
            method(C + "gen/CubeGenerator", "arrival", "()[I", PUBLIC, STATIC, false, BLOOD_FEUD),
            field(C + "Cubic", "MAX_HORIZONTAL_RADIUS", "I", PUBLIC | STATIC | FINAL, BLOOD_FEUD),
            field(C + "Cubic", "VERTICAL_RADIUS", "I", PUBLIC | STATIC | FINAL, BLOOD_FEUD),
            method(C + "compat/PortalReturn", "rememberIfEarth",
                    "(Ljava/lang/String;" + SERVER_LEVEL + "Lnet/minecraft/world/entity/Entity;" + BLOCK_POS + ")Z", PUBLIC | STATIC, 0, false, PIRUT_COMPAT),
            method(C + "compat/PortalReturn", "back",
                    "(Ljava/lang/String;" + SERVER_LEVEL + "Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/level/portal/DimensionTransition;",
                    PUBLIC | STATIC, 0, false, PIRUT_COMPAT));

    /** Values Blood Feud and Pirut Compat read from the ABI, besides its shape: the build range they size their loops by. */
    public static final int MIN_Y = -16384, MAX_Y = 16383;

    private static final String ENTRY = C + "ServerCubeWorld$UntouchedStoreQueue$Entry";
    private static final String QUEUE = C + "ServerCubeWorld$UntouchedStoreQueue";
    private static final String ARRIVAL = C + "CubicEvents$Arrival";

    private static final String AXIS_ARRIVALS = "Axis Mundi CubicEventsAccessor and AxisCubicEventsMixin";
    private static final String AXIS_ARRIVE = "Axis Mundi AxisCubicEventsMixin";
    private static final String AXIS_TEST = "Axis Mundi tests and playtest harness (reflection)";
    private static final String AXIS_STORE = "Axis Mundi AxisUntouchedStoreQueueMixin";
    private static final String AXIS_WORLD = "Axis Mundi AxisServerCubeWorldMixin";

    /** Private and package-private members Axis Mundi binds to. Not API: pinned so a refactor cannot move them unseen. */
    public static final List<Member> AXIS = List.of(
            // Arrivals (CubicEvents) and the record behind each one.
            method(C + "CubicEvents", "arriveWhenReady", "(" + SOURCE + SERVER_PLAYER + "II[I)V", PUBLIC | STATIC, 0, false, AXIS_ARRIVE),
            method(C + "CubicEvents", "arriveWhenReady", "(" + SOURCE + SERVER_PLAYER + SERVER_LEVEL + "II[I)V", PUBLIC | STATIC, 0, false, AXIS_ARRIVE),
            method(C + "CubicEvents", "cancelArrival", "(" + SERVER_PLAYER + ")V", PUBLIC | STATIC, 0, true, AXIS_ARRIVE),
            method(C + "CubicEvents", "arrivalPending", "(" + SERVER_PLAYER + ")Z", PUBLIC | STATIC, 0, false, AXIS_TEST),
            method(C + "CubicEvents", "tick", "(Lnet/minecraft/world/level/LevelAccessor;)V", PUBLIC | STATIC, 0, true, AXIS_ARRIVE),
            method(C + "CubicEvents", "arrive", "(" + SERVER_LEVEL + SERVER_CUBES + ")V", PRIVATE | STATIC, 0, true, AXIS_ARRIVE),
            method(C + "CubicEvents", "standOn", "(" + SERVER_CUBES + "IIIZ)" + VEC3, PRIVATE | STATIC, 0, false, AXIS_ARRIVE),
            field(C + "CubicEvents", "ARRIVALS", "Ljava/util/List;", PRIVATE | STATIC | FINAL, AXIS_ARRIVALS),
            method(ARRIVAL, "player", "()" + SERVER_PLAYER, 0, STATIC, false, "Axis Mundi AxisRespawn (reflection by name)"),
            method(ARRIVAL, "source", "()" + SOURCE, 0, STATIC, false, "Axis Mundi AxisRespawn (reflection by name)"),
            method(ARRIVAL, "waiting", "(L" + C + "ArrivalWait$Wait;)L" + ARRIVAL + ";", 0, STATIC, false, AXIS_TEST),
            // Synchronous loads and landing (ServerCubeWorld).
            method(C + "ServerCubeWorld", "untouchedSettled", "(JL" + QUEUE + ";Ljava/util/function/Consumer;)Z", STATIC, PUBLIC | PRIVATE | PROTECTED, true, AXIS_WORLD),
            method(C + "ServerCubeWorld", "loadAllNow", "([J)Z", PUBLIC, STATIC, true, AXIS_WORLD),
            method(C + "ServerCubeWorld", "awaitServerTasks", "(Ljava/util/function/BooleanSupplier;)V", PRIVATE, STATIC, false, AXIS_WORLD),
            method(C + "ServerCubeWorld", "landHeld", "(" + OBJECT + "Ljava/lang/Runnable;)V", PUBLIC, STATIC, false, AXIS_ARRIVE),
            method(C + "ServerCubeWorld", "sendLandingTerrain", "(" + SERVER_PLAYER + "Lnet/minecraft/world/phys/AABB;)Z", PUBLIC, STATIC, false, "Axis Mundi AxisJoinConnectionMixin"),
            method(C + "ServerTasks", "await", "(Lnet/minecraft/util/thread/BlockableEventLoop;Ljava/util/function/BooleanSupplier;"
                    + "Ljava/util/function/BooleanSupplier;Ljava/util/function/BooleanSupplier;)V", STATIC, PUBLIC | PRIVATE | PROTECTED, false, AXIS_WORLD),
            field(C + "ServerCubeWorld", "syncLoads", LONG_MAP, PRIVATE | FINAL, AXIS_TEST),
            field(C + "ServerCubeWorld", "untouchedStores", "L" + QUEUE + ";", PRIVATE | FINAL, AXIS_TEST),
            field(C + "ServerCubeWorld", "parked", "L" + C + "ParkedCubes;", PRIVATE | FINAL, AXIS_TEST),
            field(C + "ServerCubeWorld", "pending", "L" + C + "PendingCubes;", PRIVATE | FINAL, AXIS_TEST),
            field(C + "ServerCubeWorld", "failureRetries", "L" + C + "FailureRetries;", PRIVATE | FINAL, AXIS_TEST),
            method(C + "ParkedCubes", "contains", "(J)Z", 0, STATIC, false, AXIS_TEST),
            method(C + "PendingCubes", "contains", "(J)Z", 0, STATIC, false, AXIS_TEST),
            method(C + "FailureRetries", "state", "(J)L" + C + "FailureRetries$RetryState;", 0, STATIC, false, AXIS_TEST),
            // The queue of saves still being written, and its entries (Axis builds one by reflection).
            method(QUEUE, "drainEntryOnce", "(L" + ENTRY + ";Z)Z", PRIVATE, STATIC, true, AXIS_STORE),
            method(QUEUE, "drainKey", "(J)Z", 0, STATIC, false, AXIS_TEST),
            field(QUEUE, "pending", LONG_MAP, PRIVATE | FINAL, AXIS_TEST),
            method(ENTRY, "<init>", "(L" + C + "Cube;ZLjava/util/List;Ljava/util/function/Supplier;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;)V",
                    0, PRIVATE | PUBLIC, true, AXIS_TEST + ": getDeclaredConstructors()[0]"),
            field(ENTRY, "attempt", "L" + QUEUE + "$Attempt;", PRIVATE, AXIS_TEST),
            field(QUEUE + "$Attempt", "claimed", "Ljava/util/concurrent/atomic/AtomicBoolean;", FINAL, AXIS_TEST),
            // Hooks Axis Mundi's fog and weather mixins inject into by name.
            method(C + "client/CubicClient", "fog", "(Lnet/minecraft/client/renderer/FogRenderer$FogMode;Lnet/minecraft/world/level/material/FogType;"
                    + "Lnet/minecraft/client/Camera;F)[F", PUBLIC | STATIC, 0, true, "Axis Mundi AxisTerrainFogMixin"),
            method(C + "CubicWeather", "precipitation", "(" + LEVEL + "Lnet/minecraft/world/level/biome/Biome;Lnet/minecraft/world/level/biome/Biome$Precipitation;)"
                    + "Lnet/minecraft/world/level/biome/Biome$Precipitation;", PUBLIC | STATIC, 0, true, "Axis Mundi AxisSnowMixin"),
            method(C + "CubicWeather", "warmEnoughToRain", "(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/world/level/biome/Biome;Z)Z",
                    PUBLIC | STATIC, 0, true, "Axis Mundi AxisSnowMixin"),
            // The client's compiled-cube set.
            method(C + "client/CubeRenderer", "compiledCubes", "()Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;", 0, STATIC, false, "Axis Mundi playtest Harness"));

    public static final List<Type> AXIS_TYPES = List.of(
            new Type(QUEUE, 0, AXIS_STORE),
            new Type(ENTRY, 0, AXIS_TEST),
            new Type(QUEUE + "$Attempt", 0, AXIS_TEST),
            new Type(C + "ServerTasks", 0, AXIS_WORLD),
            new Type(C + "ParkedCubes", 0, AXIS_TEST),
            new Type(C + "PendingCubes", 0, AXIS_TEST),
            new Type(C + "FailureRetries", 0, AXIS_TEST),
            new Type(ARRIVAL, 0, AXIS_TEST),
            new Type(C + "client/CubeRenderer", 0, "Axis Mundi playtest Harness"));

    /** Calls Axis's mixins inject at: each must still be made, from the method that makes it. */
    public static final List<Call> AXIS_CALLS = List.of(
            new Call(C + "ServerCubeWorld", "loadAllNow", "([J)Z", C + "ServerTasks", "await",
                    "(Lnet/minecraft/util/thread/BlockableEventLoop;Ljava/util/function/BooleanSupplier;Ljava/util/function/BooleanSupplier;Ljava/util/function/BooleanSupplier;)V", AXIS_WORLD),
            new Call(C + "CubicEvents", "tick", "(Lnet/minecraft/world/level/LevelAccessor;)V", C + "CubicEvents", "arrive", "(" + SERVER_LEVEL + SERVER_CUBES + ")V", AXIS_ARRIVE),
            new Call(C + "CubicEvents", "arrive", "(" + SERVER_LEVEL + SERVER_CUBES + ")V", "java/util/List", "get", "(I)" + OBJECT, AXIS_ARRIVE),
            new Call(C + "CubicEvents", "arrive", "(" + SERVER_LEVEL + SERVER_CUBES + ")V", C + "CubicEvents", "standOn", "(" + SERVER_CUBES + "IIIZ)" + VEC3, AXIS_ARRIVE),
            new Call(C + "CubicEvents", "arrive", "(" + SERVER_LEVEL + SERVER_CUBES + ")V", C + "ServerCubeWorld", "landHeld", "(" + OBJECT + "Ljava/lang/Runnable;)V", AXIS_ARRIVE),
            // Both arriveWhenReady overloads go through the six-argument one Axis injects into.
            new Call(C + "CubicEvents", "arriveWhenReady", "(" + SOURCE + SERVER_PLAYER + "II[I)V", C + "CubicEvents", "arriveWhenReady",
                    "(" + SOURCE + SERVER_PLAYER + SERVER_LEVEL + "II[I)V", AXIS_ARRIVE),
            new Call(QUEUE, "drainEntryOnce", "(L" + ENTRY + ";Z)Z", "java/util/concurrent/CompletableFuture", "get",
                    "(JLjava/util/concurrent/TimeUnit;)" + OBJECT, AXIS_STORE));

    /** Blood Feud's reading of Earth's own session holder, which stays in Earth's package. */
    public static final List<Member> EARTH_WORLDS = List.of(
            field(EARTH_WORLDS_CLASS, "session", "L" + EARTH_WORLDS_CLASS + "$Session;", STATIC, "Blood Feud Earth.Api.find: getDeclaredField(\"session\")"),
            field(EARTH_WORLDS_CLASS + "$Session", "server", "Lnet/minecraft/server/MinecraftServer;", 0, "Blood Feud Earth.Api.find: session.getType().getDeclaredField(\"server\")"),
            field(EARTH_WORLDS_CLASS + "$Session", "landing", "[I", 0, "Blood Feud Earth.Api.find: session.getType().getDeclaredField(\"landing\")"));

    public static List<Member> everything() {
        List<Member> all = new ArrayList<>(CONSUMER);
        all.addAll(AXIS);
        return all;
    }

    private static Member method(String owner, String name, String desc, int required, int forbidden, boolean unique, String pinnedBy) {
        return new Member(owner, name, desc, required, forbidden, unique, pinnedBy);
    }

    private static Member field(String owner, String name, String desc, int required, String pinnedBy) {
        return new Member(owner, name, desc, required, 0, false, pinnedBy);
    }
}
