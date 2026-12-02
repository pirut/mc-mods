package io.github.pirut.chunks3.playtest;

import com.google.gson.JsonObject;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.client.ClientCubeWorld;
import io.github.pirut.chunks3.client.CubeRenderer;
import io.github.pirut.chunks3.client.CubicClient;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.CommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Helpers the scenario thread uses to drive the game: run code on the client or integrated-server thread, run
 * commands as the player, ready cubes with a Chunks3 lease before moving the player there, wait until the client has
 * them meshed, read the far terrain's state, and take screenshots. Every wait has a timeout, so a stuck step costs
 * time, not the run. Adapted from the Axis Mundi play-test harness.
 */
abstract class Harness {
    static final long CALL_TIMEOUT_MS = 60_000;

    final PlaytestMod mod;
    final Report report;
    final Minecraft mc = Minecraft.getInstance();

    Harness(PlaytestMod mod, String launch) {
        this.mod = mod;
        this.report = new Report(mod.out, launch);
    }

    static void log(String format, Object... args) {
        PlaytestMod.LOG.info("[playtest] " + format, args);
    }

    // ---- threads -----------------------------------------------------------------------------------------------

    <T> T client(Callable<T> call) throws Exception {
        return client(call, CALL_TIMEOUT_MS);
    }

    <T> T client(Callable<T> call, long timeoutMs) throws Exception {
        return await(mc.submit(() -> {
            try {
                return call.call();
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }), timeoutMs);
    }

    void clientRun(Runnable run) throws Exception {
        client(() -> { run.run(); return null; });
    }

    MinecraftServer srv() {
        MinecraftServer s = mc.getSingleplayerServer();
        if (s == null) throw new IllegalStateException("no integrated server");
        return s;
    }

    <T> T server(Callable<T> call) throws Exception {
        MinecraftServer s = srv();
        return await(s.submit(() -> {
            try {
                return call.call();
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }), CALL_TIMEOUT_MS);
    }

    static <T> T await(CompletableFuture<T> future, long timeoutMs) throws Exception {
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            while ((cause instanceof CompletionException || cause instanceof ExecutionException) && cause.getCause() != null) cause = cause.getCause();
            if (cause instanceof Exception ex) throw ex;
            throw new RuntimeException(cause);
        }
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** Polls {@code condition} (which may call client()/server()) every 250 ms; the elapsed ms, or -1 on timeout. */
    long waitFor(String what, long timeoutMs, Callable<Boolean> condition) {
        long start = System.currentTimeMillis();
        Exception last = null;
        while (System.currentTimeMillis() - start < timeoutMs) {
            try {
                if (Boolean.TRUE.equals(condition.call())) return System.currentTimeMillis() - start;
                last = null;
            } catch (Exception e) {
                last = e;
            }
            sleep(250);
        }
        log("timed out after {} ms waiting for {}{}", timeoutMs, what, last == null ? "" : " (" + last + ")");
        return -1;
    }

    void frames(int n) {
        long until = mod.frames.get() + n;
        long start = System.currentTimeMillis();
        while (mod.frames.get() < until && System.currentTimeMillis() - start < 60_000) sleep(20);
    }

    // ---- world access ------------------------------------------------------------------------------------------

    /** The Cubic world type's overworld. */
    ServerLevel level() {
        return srv().overworld();
    }

    ServerCubeWorld cubes() {
        if (CubicLevel.of(level()) instanceof ServerCubeWorld c) return c;
        throw new IllegalStateException("the overworld is not cubic");
    }

    /** Server thread only. */
    ServerPlayer player() {
        List<ServerPlayer> players = srv().getPlayerList().getPlayers();
        if (players.isEmpty()) throw new IllegalStateException("no player on the server");
        return players.get(0);
    }

    /** Runs a command as the player with operator rights on the server thread and returns what it said. */
    List<String> cmd(String command) throws Exception {
        List<String> said = server(() -> {
            List<String> out = new ArrayList<>();
            CommandSource sink = new CommandSource() {
                @Override public void sendSystemMessage(Component component) { out.add(component.getString()); }
                @Override public boolean acceptsSuccess() { return true; }
                @Override public boolean acceptsFailure() { return true; }
                @Override public boolean shouldInformAdmins() { return false; }
            };
            srv().getCommands().performPrefixedCommand(player().createCommandSourceStack().withSource(sink).withPermission(4), command);
            return out;
        });
        log("/{} -> {}", command, said);
        return said;
    }

    static String f(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    // ---- moving --------------------------------------------------------------------------------------------------

    void setFlying(boolean flying) throws Exception {
        clientRun(() -> {
            LocalPlayer p = mc.player;
            if (p == null) return;
            if (p.getAbilities().mayfly) {
                p.getAbilities().flying = flying;
                p.onUpdateAbilities();
            }
            p.setDeltaMovement(Vec3.ZERO);
        });
    }

    /** Points the camera (client-side rotation is the player's own) and waits {@code waitFrames} rendered frames. */
    void look(float yaw, float pitch) throws Exception {
        look(yaw, pitch, 2);
    }

    void lookStep(float yaw, float pitch) throws Exception {
        look(yaw, pitch, 1);
    }

    private void look(float yaw, float pitch, int waitFrames) throws Exception {
        clientRun(() -> {
            LocalPlayer p = mc.player;
            if (p == null) return;
            p.setYRot(yaw);
            p.setXRot(pitch);
            p.yRotO = yaw;
            p.xRotO = pitch;
            p.setYHeadRot(yaw);
            p.yHeadRotO = yaw;
            p.yBodyRot = yaw;
            p.yBodyRotO = yaw;
        });
        frames(waitFrames);
    }

    Vec3 clientPos() throws Exception {
        return client(() -> mc.player == null ? null : mc.player.position());
    }

    Vec3 serverPos() throws Exception {
        return server(() -> player().position());
    }

    /** Leases the cube box around a block and waits for it; the lease (to close once the player is there) or null on timeout. */
    CubeLease ready(double x, double y, double z, int rh, int rv, long timeoutMs, JsonObject into) throws Exception {
        int cx = (int) Math.floor(x) >> 4, cy = (int) Math.floor(y) >> 4, cz = (int) Math.floor(z) >> 4;
        long start = System.currentTimeMillis();
        CubeLease lease = server(() -> cubes().lease(cx - rh, cy - rv, cz - rh, cx + rh, cy + rv, cz + rh));
        try {
            await(lease.ready(), timeoutMs);
            into.addProperty("serverReadyMs", System.currentTimeMillis() - start);
        } catch (TimeoutException e) {
            log("cube box around {} {} {} not ready after {} ms", (int) x, (int) y, (int) z, timeoutMs);
            into.addProperty("serverReadyMs", -1);
        }
        return lease;
    }

    void release(CubeLease lease) throws Exception {
        if (lease != null) server(() -> { lease.close(); return null; });
    }

    /** Teleports with /tp and waits until the client stands there. */
    long tp(double x, double y, double z, float yaw, float pitch) throws Exception {
        long start = System.currentTimeMillis();
        cmd(String.format(Locale.ROOT, "tp @s %.3f %.3f %.3f %.2f %.2f", x, y, z, yaw, pitch));
        Vec3 target = new Vec3(x, y, z);
        long t = waitFor("client at " + target, 30_000, () -> {
            Vec3 p = clientPos();
            return p != null && p.distanceTo(target) < 1.5;
        });
        return t < 0 ? -1 : System.currentTimeMillis() - start;
    }

    /** Readies the cubes, teleports, (optionally) flies, then waits until the client has them meshed. */
    JsonObject go(String label, double x, double y, double z, float yaw, float pitch, boolean fly, int rh, int rv, long timeoutMs) throws Exception {
        JsonObject station = new JsonObject();
        station.addProperty("label", label);
        station.addProperty("target", f(x) + " " + f(y) + " " + f(z));
        CubeLease lease = ready(x, y, z, rh, rv, timeoutMs, station);
        try {
            if (fly) setFlying(true);
            station.addProperty("tpMs", tp(x, y, z, yaw, pitch));
            if (fly) setFlying(true);
            long start = System.currentTimeMillis();
            JsonObject render = waitRendered(rh, rv, timeoutMs);
            station.addProperty("renderedMs", render.get("settled").getAsBoolean() ? System.currentTimeMillis() - start : -1);
            station.add("render", render);
        } finally {
            // The player stands there now, which keeps the cubes; Chunks3 drops a box with no lease and no player near.
            release(lease);
        }
        look(yaw, pitch);
        report.station(station);
        return station;
    }

    // ---- render state ----------------------------------------------------------------------------------------------

    private static Method compiledCubes;
    private static boolean compiledLookedUp;

    /** Chunks3's set of cubes whose current contents have a mesh (package-private), or null if unreachable. */
    static LongSet compiled(CubeRenderer renderer) {
        try {
            if (!compiledLookedUp) {
                compiledLookedUp = true;
                compiledCubes = CubeRenderer.class.getDeclaredMethod("compiledCubes");
                compiledCubes.setAccessible(true);
            }
            return compiledCubes == null ? null : (LongSet) compiledCubes.invoke(renderer);
        } catch (Throwable t) {
            log("cannot read Chunks3's compiled cubes ({}); hole counts use cube presence only", t.toString());
            compiledCubes = null;
            return null;
        }
    }

    /**
     * Cubes in the box round the camera: on the client, which are present and which have a mesh; on the server,
     * which exist, have blocks, and touch an air cube (so a missing one would show as a hole).
     */
    JsonObject renderState(int rh, int rv) throws Exception {
        record Client(int cx, int cy, int cz, long[] present, long[] meshed, int pending, int meshes, boolean known) {}
        Client c = client(() -> {
            ClientCubeWorld w = ClientCubeWorld.current();
            if (w == null || mc.player == null) return null;
            Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
            int cx = (int) Math.floor(cam.x) >> 4, cy = (int) Math.floor(cam.y) >> 4, cz = (int) Math.floor(cam.z) >> 4;
            LongSet compiled = compiled(w.renderer());
            List<Long> present = new ArrayList<>(), meshed = new ArrayList<>();
            for (int x = -rh; x <= rh; x++) for (int y = -rv; y <= rv; y++) for (int z = -rh; z <= rh; z++) {
                long key = CubeKey.pack(cx + x, cy + y, cz + z);
                if (w.cube(key) != null) present.add(key);
                if (compiled != null && compiled.contains(key)) meshed.add(key);
            }
            return new Client(cx, cy, cz, present.stream().mapToLong(Long::longValue).toArray(),
                    meshed.stream().mapToLong(Long::longValue).toArray(), w.renderer().pendingCount(), w.renderer().meshCount(), compiled != null);
        });
        JsonObject o = new JsonObject();
        if (c == null) {
            o.addProperty("settled", false);
            o.addProperty("error", "no client cube world");
            return o;
        }
        Set<Long> present = new HashSet<>(), meshed = new HashSet<>();
        for (long k : c.present) present.add(k);
        for (long k : c.meshed) meshed.add(k);
        int[] counts = server(() -> {
            ServerCubeWorld cubes = cubes();
            int total = 0, serverLoaded = 0, solid = 0, missing = 0, holey = 0;
            for (int x = -rh; x <= rh; x++) for (int y = -rv; y <= rv; y++) for (int z = -rh; z <= rh; z++) {
                total++;
                long key = CubeKey.pack(c.cx + x, c.cy + y, c.cz + z);
                Cube cube = cubes.cube(key);
                boolean here = present.contains(key);
                if (cube == null) continue;
                serverLoaded++;
                if (cube.isEmpty()) continue;
                solid++;
                boolean exposed = false;
                int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
                for (int[] d : sides) {
                    Cube n = cubes.cube(CubeKey.pack(cube.x + d[0], cube.y + d[1], cube.z + d[2]));
                    if (n != null && n.isEmpty()) { exposed = true; break; }
                }
                if (!exposed) continue;
                if (!here) missing++;
                else if (c.known && !meshed.contains(key)) holey++;
            }
            return new int[]{total, serverLoaded, solid, missing, holey};
        });
        o.addProperty("box", (2 * rh + 1) + "x" + (2 * rv + 1) + "x" + (2 * rh + 1) + " cubes at " + c.cx + "," + c.cy + "," + c.cz);
        o.addProperty("cubes", counts[0]);
        o.addProperty("serverLoaded", counts[1]);
        o.addProperty("serverWithBlocks", counts[2]);
        o.addProperty("clientPresent", present.size());
        o.addProperty("missingVisible", counts[3]);
        o.addProperty("holeyVisible", counts[4]);
        o.addProperty("meshQueue", c.pending);
        o.addProperty("meshes", c.meshes);
        o.addProperty("settled", counts[3] == 0 && counts[4] == 0 && c.pending == 0 && counts[1] == counts[0]);
        return o;
    }

    /** Waits until three polls in a row see the box complete on the server and meshed on the client. */
    JsonObject waitRendered(int rh, int rv, long timeoutMs) throws Exception {
        long start = System.currentTimeMillis();
        int streak = 0;
        JsonObject state = null;
        while (System.currentTimeMillis() - start < timeoutMs) {
            state = renderState(rh, rv);
            if (state.get("settled").getAsBoolean()) {
                if (++streak >= 3) break;
            } else {
                streak = 0;
            }
            sleep(250);
        }
        if (state == null) state = renderState(rh, rv);
        state.addProperty("waitedMs", System.currentTimeMillis() - start);
        if (streak < 3) {
            state.addProperty("settled", false);
            log("render wait timed out: {}", state);
        }
        return state;
    }

    /** The far terrain's state now: settled shares, columns, the near cubes' mesh queue, and the frame rate. */
    JsonObject far() throws Exception {
        return client(() -> {
            JsonObject o = new JsonObject();
            ClientCubeWorld w = ClientCubeWorld.current();
            if (w == null) return o;
            o.addProperty("settledPercent", w.far().settledPercent());
            o.addProperty("settledInViewPercent", w.far().settledInViewPercent());
            o.addProperty("columns", w.far().columnCount());
            o.addProperty("drawn", w.far().drawnCount());
            o.addProperty("vertexMB", w.far().vertexBytes() >> 20);
            o.addProperty("cubes", w.loadedCubes());
            o.addProperty("meshes", w.renderer().meshCount());
            o.addProperty("meshQueue", w.renderer().pendingCount());
            o.addProperty("fps", mc.getFps());
            String zoom = w.far().zoomInfo();
            if (!zoom.isEmpty()) o.addProperty("zoom", zoom);
            return o;
        });
    }

    /** The Chunks3 lines of the debug (F3) screen, as it would draw them now. */
    List<String> debugLines() throws Exception {
        return client(() -> {
            List<String> lines = new ArrayList<>();
            CubicClient.debugText(lines);
            // The zoom cubes spike (PR #60) has its own line; read it directly too, in case the debug text lacks it.
            ClientCubeWorld w = ClientCubeWorld.current();
            if (w != null) {
                try {
                    Method patch = w.far().getClass().getMethod("patchInfo");
                    String line = (String) patch.invoke(w.far());
                    if (line != null && !line.isEmpty() && !lines.contains(line)) lines.add(line);
                } catch (NoSuchMethodException ignored) {
                    // Main has no zoom cubes.
                }
            }
            return lines;
        });
    }

    // ---- screenshots -----------------------------------------------------------------------------------------------

    /** Takes and saves screenshots/{name}.png; returns {luma, skyLuma, groundLuma, r, g, b, darkShare, lumaSd}. */
    double[] shot(Report.Check check, String name, boolean flawless) throws Exception {
        double[] stats = await(mod.capture(name, true, flawless), 120_000);
        if (check != null) {
            check.shot("screenshots/" + name + ".png");
            check.put("shot." + name, stats);
        }
        log("screenshot {} {}", name, java.util.Arrays.toString(stats));
        return stats;
    }

    /** Whether a frame's statistics look like terrain rather than a black frame or a flat menu backdrop. */
    static boolean looksLikeWorld(double[] stats) {
        return stats.length >= 8 && stats[6] < 0.6 && stats[7] > 0.02 && stats[0] > 0.05;
    }

    // ---- screens -------------------------------------------------------------------------------------------------

    static boolean press(Screen screen, String... keys) {
        for (var child : screen.children()) {
            if (child instanceof Button button && button.getMessage().getContents() instanceof TranslatableContents t) {
                for (String key : keys) {
                    if (t.getKey().equals(key)) {
                        button.onPress();
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Answers the backup or experimental-settings prompts a world can show on load; the screen handled, or null. */
    String dismissPrompts() throws Exception {
        return client(() -> {
            Screen s = mc.screen;
            if (s instanceof BackupConfirmScreen) {
                press(s, "selectWorld.backupJoinSkipButton");
                return s.getClass().getSimpleName() + ": " + s.getTitle().getString();
            }
            if (s instanceof ConfirmScreen) {
                for (var child : s.children()) {
                    if (child instanceof Button b) {
                        String text = b.getMessage().getString();
                        b.onPress();
                        return s.getClass().getSimpleName() + ": " + s.getTitle().getString() + " -> " + text;
                    }
                }
            }
            return null;
        });
    }

    boolean inWorld() throws Exception {
        return client(() -> mc.player != null && mc.level != null && mc.getOverlay() == null && mc.screen == null
                && mc.getSingleplayerServer() != null);
    }
}
