package io.github.pirut.axismundi.playtest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.pirut.axismundi.AxisAtmosphere;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisReadiness;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.client.ClientCubeWorld;
import io.github.pirut.chunks3.client.CubeRenderer;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Helpers the scenario thread uses to drive the game: run code on the client or integrated-server thread, run
 * commands as the player, move the player once Axis/Chunks3 report the cubes ready, wait until the client has those
 * cubes meshed, and take screenshots. Every wait has a timeout, so a stuck step costs time, not the run.
 */
abstract class Harness {
    static final long CALL_TIMEOUT_MS = 60_000;

    final PlaytestMod mod;
    final Report report;
    final Minecraft mc = Minecraft.getInstance();

    Harness(PlaytestMod mod) {
        this.mod = mod;
        this.report = new Report(mod.out);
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

    /**
     * Frame and tick cost over {@code windowMs} of the client standing still: frame times (mean, median, 95th and
     * 99th percentile, worst), the far renderer's own CPU time per frame (draw, water, mesh and upload, from Chunks3's
     * timings), the integrated server's mean tick time, and the far terrain's state at the end.
     */
    JsonObject perf(long windowMs) throws Exception {
        io.github.pirut.chunks3.Timings[] stages = {io.github.pirut.chunks3.Timings.FAR_DRAW, io.github.pirut.chunks3.Timings.FAR_WATER,
                io.github.pirut.chunks3.Timings.FAR_MESH, io.github.pirut.chunks3.Timings.FAR_UPLOAD, io.github.pirut.chunks3.Timings.FAR_MAKE};
        String[] names = {"farDraw", "farWater", "farMesh", "farUpload", "farMake"};
        int replacedBefore = client(() -> ClientCubeWorld.current() == null ? 0 : ClientCubeWorld.current().far().replacedCount());
        long[] before = new long[stages.length];
        for (int i = 0; i < stages.length; i++) before[i] = stages[i].total().nanos();
        long firstFrame = mod.frames.get();
        sleep(windowMs);
        long lastFrame = mod.frames.get();
        long[] after = new long[stages.length];
        for (int i = 0; i < stages.length; i++) after[i] = stages[i].total().nanos();
        int count = (int) Math.min(PlaytestMod.FRAME_RING - 1, lastFrame - firstFrame - 1);
        JsonObject o = new JsonObject();
        o.addProperty("windowMs", windowMs);
        o.addProperty("frames", lastFrame - firstFrame);
        if (count > 1) {
            double[] ms = new double[count];
            for (int i = 0; i < count; i++) {
                long a = mod.frameEnds[(int) ((lastFrame - count - 1 + i) % PlaytestMod.FRAME_RING)];
                long b = mod.frameEnds[(int) ((lastFrame - count + i) % PlaytestMod.FRAME_RING)];
                ms[i] = (b - a) / 1e6;
            }
            double sum = 0;
            for (double v : ms) sum += v;
            double[] sorted = ms.clone();
            java.util.Arrays.sort(sorted);
            o.addProperty("frameMsMean", round(sum / count));
            o.addProperty("frameMsP50", round(sorted[count / 2]));
            o.addProperty("frameMsP95", round(sorted[Math.min(count - 1, (int) (count * 0.95))]));
            o.addProperty("frameMsP99", round(sorted[Math.min(count - 1, (int) (count * 0.99))]));
            o.addProperty("frameMsMax", round(sorted[count - 1]));
            o.addProperty("fps", round(1000.0 * count / sum));
        }
        long frames = Math.max(1, lastFrame - firstFrame);
        for (int i = 0; i < stages.length; i++) o.addProperty(names[i] + "MsPerFrame", round((after[i] - before[i]) / 1e6 / frames));
        o.addProperty("serverMspt", round(server(() -> srv().getAverageTickTimeNanos() / 1e6)));
        o.add("far", farState());
        o.addProperty("farRemeshedInWindow", client(() -> ClientCubeWorld.current() == null ? 0 : ClientCubeWorld.current().far().replacedCount()) - replacedBefore);
        return o;
    }

    private static double round(double v) { return Math.round(v * 100) / 100.0; }

    /** The far renderer's state: columns held and drawn, how much of the wanted view has settled, and its GPU memory. */
    JsonObject farState() throws Exception {
        return client(() -> {
            JsonObject f = new JsonObject();
            ClientCubeWorld w = ClientCubeWorld.current();
            if (w == null) return f;
            var far = w.far();
            f.addProperty("columns", far.columnCount());
            f.addProperty("drawn", far.drawnCount());
            f.addProperty("settledPercent", far.settledPercent());
            f.addProperty("settledInViewPercent", far.settledInViewPercent());
            f.addProperty("vertexMB", far.vertexBytes() >> 20);
            f.addProperty("draws", far.drawnRanges());
            f.addProperty("replaced", far.replacedCount());
            return f;
        });
    }

    /** Waits until the far terrain in view has settled (three polls in a row at 99% or more); the wait in ms, or -1. */
    long waitFar(long timeoutMs) {
        int[] streak = {0};
        return waitFor("far terrain in view settled", timeoutMs, () -> {
            int inView = client(() -> {
                ClientCubeWorld w = ClientCubeWorld.current();
                return w == null ? 0 : w.far().settledInViewPercent();
            });
            streak[0] = inView >= 99 ? streak[0] + 1 : 0;
            return streak[0] >= 3;
        });
    }

    /** Waits for {@code ticks} server ticks of game time. */
    void ticks(int ticks) throws Exception {
        long start = server(() -> axis().getGameTime());
        waitFor(ticks + " ticks", ticks * 50L * 6 + 10_000, () -> server(() -> axis().getGameTime()) >= start + ticks);
    }

    // ---- world access ------------------------------------------------------------------------------------------

    ServerLevel axis() {
        ServerLevel level = AxisWorlds.world(srv());
        if (level == null) throw new IllegalStateException("no Axis Mundi level");
        return level;
    }

    ServerCubeWorld cubes() {
        if (CubicLevel.of(axis()) instanceof ServerCubeWorld c) return c;
        throw new IllegalStateException("the Axis Mundi level is not cubic");
    }

    /** Server thread only. Verifies PlayerList membership, UUID lookup, and connection.player agree. */
    ServerPlayer player() {
        PlayerList list = srv().getPlayerList();
        List<ServerPlayer> players = list.getPlayers();
        if (players.isEmpty()) throw new IllegalStateException("no player on the server");
        if (players.size() != 1) {
            throw new IllegalStateException("expected exactly 1 player in PlayerList, found " + players.size()
                    + ": " + describePlayers(players, list));
        }
        ServerPlayer p = players.get(0);
        ServerPlayer byUuid = list.getPlayer(p.getUUID());
        if (byUuid != p) {
            throw new IllegalStateException("PlayerList.getPlayers().get(0) != PlayerList.getPlayer(" + p.getUUID()
                    + "): list=" + describePlayer(p) + ", byUuid=" + describePlayer(byUuid));
        }
        if (p.connection != null && p.connection.player != p) {
            throw new IllegalStateException("PlayerList player != connection.player: list=" + describePlayer(p)
                    + ", connection.player=" + describePlayer(p.connection.player));
        }
        return p;
    }

    /** Server thread only. Verifies an exact single live player after respawn (no duplicate or discarded entries). */
    ServerPlayer verifySingleLivePlayer(UUID uuid) {
        PlayerList list = srv().getPlayerList();
        List<ServerPlayer> players = list.getPlayers();
        List<ServerPlayer> matching = new ArrayList<>();
        for (ServerPlayer candidate : players) {
            if (uuid.equals(candidate.getUUID())) {
                matching.add(candidate);
            }
        }
        ServerPlayer byUuid = list.getPlayer(uuid);
        if (players.size() != 1 || matching.size() != 1 || byUuid == null) {
            throw new IllegalStateException("PlayerList membership corrupted after respawn for " + uuid
                    + ": total=" + players.size() + ", matchingUuid=" + matching.size()
                    + ", byUuid=" + describePlayer(byUuid) + ", all=" + describePlayers(players, list));
        }
        ServerPlayer p = matching.get(0);
        if (byUuid != p) {
            throw new IllegalStateException("PlayerList.getPlayer(" + uuid + ") disagrees with PlayerList.getPlayers(): "
                    + "list=" + describePlayer(p) + ", byUuid=" + describePlayer(byUuid));
        }
        if (p.connection == null || p.connection.player != p) {
            throw new IllegalStateException("connection.player disagrees with PlayerList after respawn for " + uuid
                    + ": list=" + describePlayer(p)
                    + ", connection.player=" + describePlayer(p.connection == null ? null : p.connection.player));
        }
        if (!p.isAlive() || p.isRemoved()) {
            throw new IllegalStateException("respawned player is not live: " + describePlayer(p));
        }
        List<ServerPlayer> levelPlayers = new ArrayList<>();
        for (ServerLevel level : srv().getAllLevels()) {
            levelPlayers.addAll(level.players());
            var byEntity = level.getEntity(uuid);
            if (level == p.level()) {
                if (byEntity != p) {
                    throw new IllegalStateException("ServerLevel.getEntity(" + uuid + ") in "
                            + level.dimension().location() + " disagrees with PlayerList: expected="
                            + describePlayer(p) + ", found=" + byEntity);
                }
            } else if (byEntity != null) {
                throw new IllegalStateException("Duplicate entity for " + uuid + " found in other level "
                        + level.dimension().location() + ": " + byEntity + " (live=" + describePlayer(p) + ")");
            }
        }
        if (levelPlayers.size() != 1 || levelPlayers.get(0) != p) {
            throw new IllegalStateException("ServerLevel.players() across all levels corrupted after respawn for "
                    + uuid + ": total=" + levelPlayers.size() + ", all=" + describePlayers(levelPlayers, list)
                    + ", expected=" + describePlayer(p));
        }
        return p;
    }

    private static String describePlayers(List<ServerPlayer> players, PlayerList list) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < players.size(); i++) {
            if (i > 0) sb.append(", ");
            ServerPlayer p = players.get(i);
            sb.append(describePlayer(p)).append("(byUuidMatch=").append(list.getPlayer(p.getUUID()) == p).append(")");
        }
        return sb.append("]").toString();
    }

    private static String describePlayer(ServerPlayer p) {
        if (p == null) return "null";
        boolean connMatch = p.connection != null && p.connection.player == p;
        return "ServerPlayer{id=" + p.getId() + ",uuid=" + p.getUUID() + ",alive=" + p.isAlive()
                + ",removed=" + p.isRemoved() + ",connMatch=" + connMatch + "}";
    }

    BlockState block(BlockPos pos) throws Exception {
        return server(() -> axis().getBlockState(pos));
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

    /** Points the camera (client-side rotation is the player's own). */
    void look(float yaw, float pitch) throws Exception {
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
        frames(2);
    }

    Vec3 clientPos() throws Exception {
        return client(() -> mc.player == null ? null : mc.player.position());
    }

    Vec3 serverPos() throws Exception {
        return server(() -> player().position());
    }

    /**
     * Asks Axis/Chunks3 for the cube box around a block (the same {@link AxisReadiness} lease the portals use) and
     * waits for it; the ms taken, or -1 on timeout.
     */
    long ready(double x, double y, double z, int rh, int rv, long timeoutMs) throws Exception {
        int cx = (int) Math.floor(x) >> 4, cy = (int) Math.floor(y) >> 4, cz = (int) Math.floor(z) >> 4;
        long start = System.currentTimeMillis();
        CompletableFuture<Void> ready = server(() -> AxisReadiness.readyBox(axis(), cx - rh, cx + rh, cy - rv, cy + rv, cz - rh, cz + rh));
        try {
            await(ready, timeoutMs);
            return System.currentTimeMillis() - start;
        } catch (TimeoutException e) {
            log("cube box around {} {} {} not ready after {} ms", (int) x, (int) y, (int) z, timeoutMs);
            return -1;
        }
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
        station.addProperty("serverReadyMs", ready(x, y, z, rh, rv, timeoutMs));
        if (fly) setFlying(true);
        station.addProperty("tpMs", tp(x, y, z, yaw, pitch));
        if (fly) setFlying(true);
        long start = System.currentTimeMillis();
        JsonObject render = waitRendered(rh, rv, timeoutMs);
        station.addProperty("renderedMs", render.get("settled").getAsBoolean() ? System.currentTimeMillis() - start : -1);
        station.add("render", render);
        look(yaw, pitch);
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
     * {@code missing}: the server has a visible cube with blocks that the client lacks. {@code holey}: the client has
     * it but has not meshed its current contents.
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
        java.util.Set<Long> present = new java.util.HashSet<>(), meshed = new java.util.HashSet<>();
        for (long k : c.present) present.add(k);
        for (long k : c.meshed) meshed.add(k);
        int[] counts = server(() -> {
            ServerCubeWorld cubes = cubes();
            int total = 0, serverLoaded = 0, solid = 0, missing = 0, holey = 0, absentAny = 0, exposedSolid = 0;
            for (int x = -rh; x <= rh; x++) for (int y = -rv; y <= rv; y++) for (int z = -rh; z <= rh; z++) {
                total++;
                long key = CubeKey.pack(c.cx + x, c.cy + y, c.cz + z);
                Cube cube = cubes.cube(key);
                boolean here = present.contains(key);
                if (!here) absentAny++;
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
                exposedSolid++;
                if (!here) missing++;
                else if (c.known && !meshed.contains(key)) holey++;
            }
            return new int[]{total, serverLoaded, solid, missing, holey, absentAny, exposedSolid};
        });
        o.addProperty("box", (2 * rh + 1) + "x" + (2 * rv + 1) + "x" + (2 * rh + 1) + " cubes at " + c.cx + "," + c.cy + "," + c.cz);
        o.addProperty("cubes", counts[0]);
        o.addProperty("serverLoaded", counts[1]);
        o.addProperty("serverWithBlocks", counts[2]);
        o.addProperty("exposedSolid", counts[6]);
        o.addProperty("clientPresent", present.size());
        o.addProperty("clientAbsent", counts[5]);
        o.addProperty("missingVisible", counts[3]);
        o.addProperty("holeyVisible", counts[4]);
        o.addProperty("meshQueue", c.pending);
        o.addProperty("meshes", c.meshes);
        o.addProperty("meshStateKnown", c.known);
        o.addProperty("settled", c.known && counts[3] == 0 && counts[4] == 0 && counts[5] == 0 && counts[1] == counts[0]);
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

    // ---- client observations -------------------------------------------------------------------------------------

    private static Field bossEvents;

    @SuppressWarnings("unchecked")
    List<String> bossBars() throws Exception {
        return client(() -> {
            List<String> names = new ArrayList<>();
            try {
                if (bossEvents == null) {
                    // The field name differs in a retail Fabric client. 1.21.1 has one Map on the overlay.
                    var maps = java.util.Arrays.stream(net.minecraft.client.gui.components.BossHealthOverlay.class.getDeclaredFields())
                            .filter(f -> Map.class.isAssignableFrom(f.getType())).toList();
                    if (maps.size() != 1) throw new NoSuchFieldException("expected one boss event map, found " + maps.size());
                    bossEvents = maps.getFirst();
                    bossEvents.setAccessible(true);
                }
                Map<?, LerpingBossEvent> events = (Map<?, LerpingBossEvent>) bossEvents.get(mc.gui.getBossOverlay());
                for (LerpingBossEvent e : events.values()) names.add(e.getName().getString());
            } catch (ReflectiveOperationException e) {
                names.add("<unreadable: " + e + ">");
            }
            return names;
        });
    }

    /** The client's sky, fog, stars, rain and look at the camera, with the Axis model values for the same Y. */
    JsonObject atmosphere() throws Exception {
        frames(3);
        JsonObject o = client(() -> {
            JsonObject a = new JsonObject();
            if (mc.level == null || mc.player == null) return a;
            Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
            float pt = mc.getTimer().getGameTimeDeltaPartialTick(true);
            Vec3 sky = mc.level.getSkyColor(cam, pt);
            a.addProperty("cameraY", Math.round(cam.y * 100) / 100.0);
            a.addProperty("feetY", Math.round(mc.player.getY() * 100) / 100.0);
            a.addProperty("band", AxisBands.ofY((int) Math.floor(cam.y)).name());
            a.addProperty("dayTime", mc.level.getDayTime() % 24000);
            a.add("skyColor", Report.json(new double[]{sky.x, sky.y, sky.z}));
            a.addProperty("starBrightness", mc.level.getStarBrightness(pt));
            a.addProperty("rainLevel", mc.level.getRainLevel(pt));
            a.addProperty("effects", mc.level.effects().getClass().getSimpleName());
            float[] sf = mod.skyFog, tf = mod.terrainFog;
            if (sf != null) a.add("skyFog", Report.json(sf));
            if (tf != null) a.add("terrainFog", Report.json(tf));
            if (mod.terrainFogShape != null) a.addProperty("fogShape", mod.terrainFogShape);
            a.addProperty("modelEndWeight", AxisAtmosphere.endWeight(cam.y));
            a.addProperty("modelNetherWeight", AxisAtmosphere.netherWeight(cam.y));
            a.addProperty("modelEndSkyFade", AxisAtmosphere.endSkyFade(cam.y));
            a.addProperty("modelLook", AxisAtmosphere.look(cam.y).name());
            a.addProperty("nightVision", mc.player.hasEffect(net.minecraft.world.effect.MobEffects.NIGHT_VISION));
            a.addProperty("fps", mc.getFps());
            return a;
        });
        JsonArray bars = new JsonArray();
        for (String b : bossBars()) bars.add(b);
        o.add("bossBars", bars);
        return o;
    }

    // ---- screenshots -----------------------------------------------------------------------------------------------

    /** Takes and saves screenshots/{name}.png; returns {luma, skyLuma, groundLuma, r, g, b}. */
    double[] shot(Report.Check check, String name, boolean hideGui) throws Exception {
        double[] stats = await(mod.capture(name, hideGui, true), 120_000);
        if (check != null) check.shot("screenshots/" + name + ".png");
        log("screenshot {} {}", name, java.util.Arrays.toString(stats));
        return stats;
    }

    /** Captures the frame for its statistics only, without saving it. */
    double[] measure() throws Exception {
        return await(mod.capture("measure", true, false), 120_000);
    }

    /** Screenshots looking each way in {@code yaws} at {@code pitch}. */
    void around(Report.Check check, String prefix, float pitch, float... yaws) throws Exception {
        String[] names = {"S", "W", "N", "E"};
        for (float yaw : yaws) {
            look(yaw, pitch);
            int i = Math.floorMod(Math.round(yaw / 90f), 4);
            shot(check, prefix + "-" + names[i], true);
        }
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
