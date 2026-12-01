package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

/** Runs in each loader's test runtime; no Earth classes or optional mods are needed. */
class TransitTest {
    @BeforeAll static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private enum Travel { NORMAL, CURRENT_BOAT, HIGH_FLIGHT }

    /** Earth-shaped method references intentionally accept LivingEntity, not Entity. */
    private static final class JetStreamFixture {
        final Map<LivingEntity, Travel> travel = new IdentityHashMap<>();
        final AtomicInteger streamingCalls = new AtomicInteger(), flightCalls = new AtomicInteger();
        boolean outrunsTerrain(LivingEntity entity) {
            streamingCalls.incrementAndGet();
            return travel.getOrDefault(entity, Travel.NORMAL) != Travel.NORMAL;
        }
        boolean aboveTerrain(LivingEntity entity) {
            flightCalls.incrementAndGet();
            return travel.getOrDefault(entity, Travel.NORMAL) == Travel.HIGH_FLIGHT;
        }
    }

    private static ResourceKey<Level> key(String name) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("transittest", name));
    }

    // Only level identity and the callback fixture's state are read. Avoid constructing a game/server
    // (as CubeWorldCarrierTest does for its carrier); no uninitialized entity method is invoked.
    private static <T> T allocate(Class<T> type) throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(((sun.misc.Unsafe) field.get(null)).allocateInstance(type));
    }

    private static void set(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Level level(ResourceKey<Level> key, boolean client) throws Exception {
        Level level = allocate(ServerLevel.class);
        set(Level.class, level, "dimension", key);
        set(Level.class, level, "isClientSide", client);
        return level;
    }

    private static <T extends Entity> T entity(Class<T> type, Level level) throws Exception {
        T entity = allocate(type);
        set(Entity.class, entity, "level", level);
        return entity;
    }

    @Test void boatAndHighFlightAreDistinctOnBothSidesAndInBothRegistrationOrders() throws Exception {
        for (boolean earthFirst : new boolean[]{true, false}) {
            ResourceKey<Level> earth = key("earth_" + earthFirst), axis = key("axis_" + earthFirst);
            CubicDimension.Generators unused = (level, folder) -> { throw new AssertionError("no generation"); };
            Cubic.register(earthFirst ? earth : axis, unused);
            Cubic.register(earthFirst ? axis : earth, unused);
            JetStreamFixture jet = new JetStreamFixture();
            Cubic.addTransit(earth, jet::outrunsTerrain, jet::aboveTerrain);
            for (boolean client : new boolean[]{true, false}) {
                Level earthLevel = level(earth, client);
                LivingEntity rider = entity(Pig.class, earthLevel);
                assertEquals(client, rider.level().isClientSide);
                assertFalse(Cubic.inTransit(rider), "normal movement streams terrain");
                assertFalse(Cubic.aboveTerrain(rider), "normal movement waits for missing cubes");

                jet.travel.put(rider, Travel.CURRENT_BOAT);
                assertTrue(Cubic.inTransit(rider), "current boat skips near terrain and HUD");
                assertFalse(Cubic.aboveTerrain(rider), "current boat gains no high-flight hold/retention exception");
                jet.travel.put(rider, Travel.HIGH_FLIGHT);
                assertTrue(Cubic.inTransit(rider));
                assertTrue(Cubic.aboveTerrain(rider), "high glider skips holds and keeps nearby sky builds");
                jet.travel.put(rider, Travel.NORMAL);
                assertFalse(Cubic.inTransit(rider), "leaving transit resumes streaming");
                assertFalse(Cubic.aboveTerrain(rider), "leaving high flight resumes holds and normal retention");

                jet.travel.put(rider, Travel.HIGH_FLIGHT);
                set(Entity.class, rider, "level", level(axis, client));
                int streamingCalls = jet.streamingCalls.get(), flightCalls = jet.flightCalls.get();
                assertFalse(Cubic.inTransit(rider), "Earth policy never leaks into Axis");
                assertFalse(Cubic.aboveTerrain(rider));
                assertEquals(streamingCalls, jet.streamingCalls.get(), "wrong-dimension callbacks are not invoked");
                assertEquals(flightCalls, jet.flightCalls.get());
                set(Entity.class, rider, "level", earthLevel);
                assertTrue(Cubic.inTransit(rider), "return to Earth uses its policy again");
                assertTrue(Cubic.aboveTerrain(rider));

                Entity boat = entity(Boat.class, earthLevel);
                streamingCalls = jet.streamingCalls.get();
                flightCalls = jet.flightCalls.get();
                assertFalse(Cubic.inTransit(boat));
                assertFalse(Cubic.aboveTerrain(boat));
                assertEquals(streamingCalls, jet.streamingCalls.get(), "nonliving entities never reach LivingEntity callbacks");
                assertEquals(flightCalls, jet.flightCalls.get());
            }
        }
    }

    @Test void oldGlobalRegistrationRetainsBothDecisionsIncludingNonlivingEntities() throws Exception {
        Level level = level(key("legacy"), false);
        Entity accepted = entity(Boat.class, level), normal = entity(Boat.class, level);
        Cubic.addTransit(entity -> entity == accepted);
        assertTrue(Cubic.inTransit(accepted));
        assertTrue(Cubic.aboveTerrain(accepted), "existing callers keep their hold/retention exception");
        assertFalse(Cubic.inTransit(normal));
        assertFalse(Cubic.aboveTerrain(normal));
        set(Entity.class, accepted, "level", level(key("legacy_other"), true));
        assertTrue(Cubic.inTransit(accepted), "old API remains global");
        assertTrue(Cubic.aboveTerrain(accepted));
    }

    @Test void scopedRegistrationsAreAdditiveAndInvalidCallbacksFailAtRegistration() throws Exception {
        ResourceKey<Level> dimension = key("additive");
        LivingEntity living = entity(Pig.class, level(dimension, false));
        Cubic.addTransit(dimension, entity -> false, entity -> false);
        Cubic.addTransit(dimension, entity -> entity == living, entity -> entity == living);
        assertTrue(Cubic.inTransit(living));
        assertTrue(Cubic.aboveTerrain(living));
        assertThrows(NullPointerException.class, () -> Cubic.addTransit(null, entity -> true, entity -> true));
        assertThrows(NullPointerException.class, () -> Cubic.addTransit(dimension, null, entity -> true));
        assertThrows(NullPointerException.class, () -> Cubic.addTransit(dimension, entity -> true, null));
    }

    @Test void serverRetainsSkyBuildsOnlyForHighFlightAndPreservesPortalViews() throws Exception {
        ResourceKey<Level> earth = key("retention");
        ServerPlayer player = entity(ServerPlayer.class, level(earth, false));
        set(Entity.class, player, "blockPosition", new BlockPos(0, Cubic.CLEAR_SKY + 64, 0));
        JetStreamFixture jet = new JetStreamFixture();
        Cubic.addTransit(earth, jet::outrunsTerrain, jet::aboveTerrain);
        Class<?> watcherType = Class.forName(ServerCubeWorld.class.getName() + "$Watcher");
        var constructor = watcherType.getDeclaredConstructor(ServerPlayer.class);
        constructor.setAccessible(true);
        Object watcher = constructor.newInstance(player);
        ServerCubeWorld world = allocate(ServerCubeWorld.class);
        set(ServerCubeWorld.class, world, "watchers", Map.of(java.util.UUID.randomUUID(), watcher));
        var watched = ServerCubeWorld.class.getDeclaredMethod("watched", long.class, int.class, int.class, boolean.class);
        watched.setAccessible(true);
        // Within the sky-build retention radius, but outside the ordinary view radius.
        long skyBuild = CubeKey.pack(10, player.getBlockY() >> 4, 0);
        jet.travel.put(player, Travel.CURRENT_BOAT);
        assertFalse((boolean) watched.invoke(world, skyBuild, 1, 1, true));
        jet.travel.put(player, Travel.HIGH_FLIGHT);
        assertTrue((boolean) watched.invoke(world, skyBuild, 1, 1, true));
        jet.travel.put(player, Travel.NORMAL);
        assertFalse((boolean) watched.invoke(world, skyBuild, 1, 1, true), "exit releases extra sky retention");
        jet.travel.put(player, Travel.HIGH_FLIGHT);
        set(Entity.class, player, "level", level(key("retention_axis"), false));
        assertFalse((boolean) watched.invoke(world, skyBuild, 1, 1, true), "Earth flight does not retain Axis cubes");
        set(watcherType, watcher, "portalView", it.unimi.dsi.fastutil.longs.LongSets.singleton(skyBuild));
        assertTrue((boolean) watched.invoke(world, skyBuild, 1, 1, true), "Axis portal view still retains cubes");
    }

    @Test void holdRetentionStreamingAndHudConsumersBindToTheCorrectPolicy() throws Exception {
        // API tests alone would pass if a hold/retention consumer accidentally still used inTransit.
        assertCalls("mixin/CubicTravelMixin", "chunks3$waitForCubes", "aboveTerrain", 1);
        assertCalls("client/CubicClient", "hold", "aboveTerrain", 1);
        assertCalls("ServerCubeWorld", "watched", "aboveTerrain", 1);
        assertCalls("ServerCubeWorld", "tickCubes", "inTransit", 2);
        assertCalls("client/CubicClient", "waiting", "inTransit", 1);
        assertCalls("ServerCubeWorld", "publishWanted", "inTransit", 1);
    }

    private static void assertCalls(String owner, String method, String policy, int expected) throws Exception {
        String root = "io/github/pirut/chunks3/";
        ClassNode node = new ClassNode();
        try (var input = TransitTest.class.getClassLoader().getResourceAsStream(root + owner + ".class")) {
            assertNotNull(input, owner);
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        int calls = 0;
        for (var candidate : node.methods) if (candidate.name.equals(method)) {
            for (var instruction : candidate.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals(root + "Cubic")
                        && (call.name.equals("inTransit") || call.name.equals("aboveTerrain"))) {
                    assertEquals(policy, call.name, owner + "." + method);
                    calls++;
                }
            }
        }
        assertEquals(expected, calls, owner + "." + method);
    }
}
