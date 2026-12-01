package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.Test;

/**
 * What a request with a {@link Landing} must not move: the entry points stacked-world mods (Axis Mundi) hook and read by
 * name, the old overloads, and that both loaders drive the arrival queue through the same engine methods.
 */
class ArrivalRequestApiTest {
    private static Method declared(Class<?> type, String name, Class<?>... parameters) throws NoSuchMethodException {
        return type.getDeclaredMethod(name, parameters);
    }

    @Test void theOldOverloadsAndTheNewOneAreAllThere() throws Exception {
        Class<?>[] six = {CommandSourceStack.class, ServerPlayer.class, ServerLevel.class, int.class, int.class, int[].class};
        Method old = declared(CubicEvents.class, "arriveWhenReady", six);
        assertTrue(Modifier.isPublic(old.getModifiers()) && Modifier.isStatic(old.getModifiers()), "Axis Mundi hooks this exact signature");
        declared(CubicEvents.class, "arriveWhenReady", CommandSourceStack.class, ServerPlayer.class, int.class, int.class, int[].class);
        Class<?>[] seven = {CommandSourceStack.class, ServerPlayer.class, ServerLevel.class, int.class, int.class, int[].class, Landing.class};
        Method added = declared(CubicEvents.class, "arriveWhenReady", seven);
        assertTrue(Modifier.isPublic(added.getModifiers()) && Modifier.isStatic(added.getModifiers()));
        assertTrue(Modifier.isPublic(declared(CubicEvents.class, "cancelArrival", ServerPlayer.class).getModifiers()));
        assertTrue(Modifier.isPublic(declared(CubicEvents.class, "arrivalPending", ServerPlayer.class).getModifiers()));
    }

    @Test void theQueueAndTheWalkAxisMundiWrapsAreStillWhereItLooks() throws Exception {
        var arrivals = CubicEvents.class.getDeclaredField("ARRIVALS");
        assertTrue(Modifier.isStatic(arrivals.getModifiers()) && Modifier.isFinal(arrivals.getModifiers()));
        assertEquals(List.class, arrivals.getType(), "read and edited as a java.util.List");
        Method arrive = declared(CubicEvents.class, "arrive", ServerLevel.class, ServerCubeWorld.class);
        assertTrue(Modifier.isPrivate(arrive.getModifiers()) && arrive.getReturnType() == void.class);
        declared(CubicEvents.class, "standOn", ServerCubeWorld.class, int.class, int.class, int.class, boolean.class);
        declared(ServerCubeWorld.class, "landHeld", Object.class, Runnable.class);
        declared(CubicEvents.class, "tick", net.minecraft.world.level.LevelAccessor.class);
        // It reads an arrival's player and source through these accessors, by name.
        Class<?> arrival = Class.forName("io.github.pirut.chunks3.CubicEvents$Arrival");
        assertEquals(ServerPlayer.class, declared(arrival, "player").getReturnType());
        assertEquals(CommandSourceStack.class, declared(arrival, "source").getReturnType());
    }

    @Test void theWalkKeepsItsHookedCallsInOneMethod() throws IOException {
        // The hooks sit on calls inside arrive(ServerLevel, ServerCubeWorld): the walk, the stand and the landing stay in it.
        String source = Files.readString(root().resolve("common/src/main/java/io/github/pirut/chunks3/CubicEvents.java"));
        int start = source.indexOf("private static void arrive(ServerLevel level, ServerCubeWorld cubes) {");
        assertTrue(start > 0);
        int end = source.indexOf("    /** The move itself, and how the request ended", start);
        assertTrue(end > start);
        String walk = source.substring(start, end);
        for (String call : List.of("ARRIVALS.get(i)", "standOn(cubes, arrival.x, arrival.z, STAND_REACH, false)", "cubes.landHeld(arrival.holder(),")) {
            assertEquals(1, walk.split(java.util.regex.Pattern.quote(call), -1).length - 1, call + " once in the walk");
        }
        assertNotNull(Landing.Outcome.valueOf("CANCELLED"));
    }

    @Test void bothLoadersEndAndDriveArrivalsThroughTheEngine() throws IOException {
        // The same CubicEvents methods end a request at unload and pass over the queue each tick, whichever loader runs it.
        String neoForge = Files.readString(root().resolve("neoforge/src/main/java/io/github/pirut/chunks3/neoforge/NeoForgeEvents.java"));
        String fabric = Files.readString(root().resolve("fabric/src/main/java/io/github/pirut/chunks3/fabric/Chunks3Fabric.java"));
        for (String call : List.of("CubicEvents.unload(event.getLevel())", "CubicEvents.tick(event.getLevel())", "CubicEvents.stopping(event.getServer())")) {
            assertTrue(neoForge.contains(call), "NeoForge: " + call);
        }
        for (String call : List.of("CubicEvents.unload(level)", "CubicEvents::tick", "CubicEvents::stopping")) {
            assertTrue(fabric.contains(call), "Fabric: " + call);
        }
    }

    private static Path root() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isDirectory(dir.resolve("common")) && Files.isRegularFile(dir.resolve("FLAGS.md"))) return dir;
        }
        throw new IllegalStateException("mods/chunks3 not found from " + Path.of("").toAbsolutePath());
    }
}
