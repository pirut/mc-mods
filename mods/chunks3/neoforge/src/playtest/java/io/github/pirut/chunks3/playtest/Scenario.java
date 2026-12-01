package io.github.pirut.chunks3.playtest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pirut.chunks3.CubeCodec;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeStorage;
import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.Landing;
import io.github.pirut.chunks3.Timings;
import io.github.pirut.chunks3.gen.CubeGenerator;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/**
 * The Chunks3 play-test: a cold join of a new Cubic world, a 2 km arrival quit and rejoined mid-wait then landed, the
 * zoom profile, and the {@code /forceload} area near the cube limit; and, in a second launch with
 * {@code -Dchunks3.zoom.cubes=true}, the same zoom again with the zoom cubes spike on (see PLAYTEST.md). Each check
 * records pass / fail / inconclusive / needs-eyes / skipped with its evidence; a check that throws is recorded as
 * inconclusive with the error, and the run moves on. The CI supervisor adds the log scan and the perf-log windows.
 */
final class Scenario extends Harness implements Runnable {
    static final String SEED = "20261129";
    static final String WORLD = "Chunks3 Playtest";
    static final ResourceLocation PRESET = ResourceLocation.fromNamespaceAndPath("chunks3", "cubic");
    static final int RH = 2, RV = 2;
    static final long STATION_TIMEOUT = 90_000;
    /** The zoom's field of view: the game's 70 degrees narrowed about 11 times, a spyglass or zoom mod's range. */
    static final double ZOOM_FOV = 7.0, NORMAL_FOV = 70.0;
    /** How far off the zoom looks at the ground, and how far the trip goes. */
    static final int ZOOM_DISTANCE = 2000, TRIP = 2000;
    static final String SKIPPED = "skipped";

    private final String launch;
    private final Set<String> scenarios;
    private final String zoomCubes;
    private final long deadline;
    private final Path state;
    private String folder;
    private BlockPos spawn;
    private int[] arrival;
    private JsonObject zoomSpot;
    private volatile long arrivedAt;
    private volatile String arrivedPos;
    private static boolean arrivalListener;

    Scenario(PlaytestMod mod) {
        this(mod, System.getenv().getOrDefault("C3_PLAYTEST_LAUNCH", "main"));
    }

    private Scenario(PlaytestMod mod, String launch) {
        super(mod, launch);
        this.launch = launch;
        String rawScenarios = System.getenv().getOrDefault("C3_PLAYTEST_SCENARIOS", "join,travel,zoom,forceload,zoomcubes").trim().toLowerCase(Locale.ROOT);
        if (rawScenarios.isEmpty() || rawScenarios.equals("all")) rawScenarios = "join,travel,zoom,forceload,zoomcubes";
        this.scenarios = Set.of(rawScenarios.split("[,\\s]+"));
        this.zoomCubes = System.getenv().getOrDefault("C3_PLAYTEST_ZOOM_CUBES", "auto").trim().toLowerCase(Locale.ROOT);
        long minutes = Long.parseLong(System.getenv().getOrDefault("C3_PLAYTEST_BUDGET_MIN", "22"));
        deadline = System.currentTimeMillis() + minutes * 60_000;
        state = mod.out.resolve("state.json");
        report.meta("launch", launch);
        report.meta("seed", SEED);
        report.meta("scenarios", String.join(",", scenarios));
        report.meta("budgetMinutes", minutes);
    }

    private boolean time(String section) {
        if (System.currentTimeMillis() < deadline) return true;
        log("time budget spent; skipping {}", section);
        return false;
    }

    interface Step { void run() throws Exception; }

    /** Runs a section; an exception marks every check it left unresolved as inconclusive with the error. */
    private void section(String name, Step step, String... checkIds) {
        if (!time(name)) {
            for (String id : checkIds) report.check(id, id).put("skipped", "time budget").status(Report.INCONCLUSIVE, "skipped: time budget");
            return;
        }
        long start = System.currentTimeMillis();
        // The supervisor splits the log at these lines to put each error with its scenario.
        log("== section {}", name);
        try {
            step.run();
        } catch (Throwable t) {
            PlaytestMod.LOG.error("[playtest] section {} failed", name, t);
            for (String id : checkIds) {
                Report.Check c = report.check(id, id);
                if (c.status().equals(Report.INCONCLUSIVE)) c.put("harnessError", t.toString()).status(Report.INCONCLUSIVE, "harness error: " + t);
            }
            try {
                recover();
            } catch (Throwable r) {
                PlaytestMod.LOG.error("[playtest] recovery after {} failed", name, r);
            }
        }
        report.meta("section." + name + ".seconds", (System.currentTimeMillis() - start) / 1000);
        log("== end {}", name);
    }

    private void recover() throws Exception {
        mod.zoomFov = 0;
        clientRun(() -> { if (mc.screen != null && mc.player != null) mc.setScreen(null); });
        if (inWorld()) {
            cmd("gamemode creative");
            setFlying(true);
        }
    }

    @Override
    public void run() {
        try {
            report.meta("settings", settings());
            Files.writeString(mod.out.resolve("started-" + launch), Long.toString(System.currentTimeMillis()));
            if (launch.equals("zoomcubes")) runZoomCubes();
            else runMain();
        } catch (Throwable t) {
            PlaytestMod.LOG.error("[playtest] scenario aborted", t);
            report.meta("aborted", t.toString());
        } finally {
            finish();
        }
    }

    private void runMain() throws Exception {
        section("join", this::coldJoin, "1-cold-join");
        if (!inWorld()) throw new IllegalStateException("never got into the world");
        section("setup", this::setup);
        if (scenarios.contains("travel")) section("travel", this::travel, "2a-quit-while-arriving", "2b-arrival", "2d-landing-request");
        else skip("2a-quit-while-arriving", "2b-arrival", "2d-landing-request");
        if (scenarios.contains("zoom")) {
            section("zoom", this::zoom, "3-zoom");
        } else {
            skip("3-zoom");
            if (wantsZoomSpot()) section("zoom-spot", this::ensureZoomSpot);
        }
        // Last, so the cubes it asks for cannot slow the zoom profile.
        if (scenarios.contains("forceload")) section("forceload", this::forceload, "2c-forceload");
        else skip("2c-forceload");
        report.check("2-chunky", "Chunky pre-generation").status(SKIPPED, "Chunky is not in the dev environment; not run");
        saveState();
    }

    private void skip(String... ids) {
        for (String id : ids) report.check(id, id).status(SKIPPED, "not selected for this run");
    }

    private Map<String, Object> settings() throws Exception {
        return client(() -> {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("renderDistance", mc.options.renderDistance().get());
            s.put("simulationDistance", mc.options.simulationDistance().get());
            s.put("fov", mc.options.fov().get());
            s.put("window", mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight());
            s.put("maxHeapMB", Runtime.getRuntime().maxMemory() >> 20);
            s.put("processors", Runtime.getRuntime().availableProcessors());
            s.put("gpu", com.mojang.blaze3d.platform.GlUtil.getRenderer());
            s.put("flawlessFrames", PlaytestFlawless.available());
            s.put("chunks3.zoom.cubes", System.getProperty("chunks3.zoom.cubes"));
            s.put("zoomPatchClass", zoomPatchPresent());
            return s;
        });
    }

    static boolean zoomPatchPresent() {
        try {
            Class.forName("io.github.pirut.chunks3.client.ZoomPatch", false, Scenario.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---- 1. cold join ------------------------------------------------------------------------------------------

    private void coldJoin() throws Exception {
        Report.Check c = report.check("1-cold-join", "Cold join of a new Cubic world: time to first frame and to a settled far view");
        clientRun(() -> CreateWorldScreen.openFresh(mc, mc.screen));
        if (waitFor("create world screen", 60_000, () -> client(() -> mc.screen instanceof CreateWorldScreen)) < 0) {
            c.status(Report.FAIL, "Create World screen never opened");
            return;
        }
        mod.armFirstFrame();
        long[] pressed = new long[1];
        String chosen = client(() -> {
            CreateWorldScreen screen = (CreateWorldScreen) mc.screen;
            WorldCreationUiState ui = screen.getUiState();
            ResourceKey<WorldPreset> key = ResourceKey.create(Registries.WORLD_PRESET, PRESET);
            List<String> listed = new ArrayList<>();
            WorldCreationUiState.WorldTypeEntry cubic = null;
            for (WorldCreationUiState.WorldTypeEntry entry : ui.getNormalPresetList()) {
                listed.add(entry.describePreset().getString());
                if (entry.preset() != null && entry.preset().is(key)) cubic = entry;
            }
            c.put("listedWorldTypes", listed);
            if (cubic == null) return null;
            ui.setWorldType(cubic);
            ui.setName(WORLD);
            ui.setSeed(SEED);
            ui.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            ui.setAllowCommands(true);
            String picked = cubic.describePreset().getString();
            pressed[0] = System.currentTimeMillis();
            if (!press(screen, "selectWorld.create")) throw new IllegalStateException("no Create New World button");
            return picked;
        });
        if (chosen == null) {
            c.status(Report.FAIL, "the Cubic world type is not in the world type list");
            return;
        }
        long start = pressed[0];
        c.put("pickedWorldType", chosen);
        Phase load = begin("join-load", c);
        List<String> prompts = new ArrayList<>();
        long loaded = waitFor("world to load", 600_000, () -> {
            String p = dismissPrompts();
            if (p != null) prompts.add(p);
            return inWorld();
        });
        c.put("prompts", prompts);
        if (loaded < 0) {
            end(load);
            c.status(Report.FAIL, "world did not load within 10 minutes");
            return;
        }
        long inWorldMs = System.currentTimeMillis() - start;
        waitFor("first world frame", 60_000, () -> mod.firstWorldFrame != 0);
        long firstFrameMs = mod.firstWorldFrame == 0 ? -1 : mod.firstWorldFrame - start;
        end(load);
        c.put("createToInWorldMs", inWorldMs).put("createToFirstFrameMs", firstFrameMs);
        folder = server(() -> srv().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString());
        report.meta("worldFolder", folder);
        boolean cubicLevel = server(() -> cubes() != null);
        c.put("overworldCubic", cubicLevel);

        // Far view: sample once a second until the far terrain is settled all round and in view, or 4 minutes.
        Phase settle = begin("join-settle", c);
        JsonArray timeline = new JsonArray();
        long t0 = System.currentTimeMillis();
        Map<String, Long> reached = new LinkedHashMap<>();
        int streak = 0;
        long landed = -1;
        while (System.currentTimeMillis() - t0 < 240_000) {
            JsonObject far = far();
            long since = System.currentTimeMillis() - start;
            far.addProperty("msSinceCreate", since);
            timeline.add(far);
            int all = far.has("settledPercent") ? far.get("settledPercent").getAsInt() : 0;
            int view = far.has("settledInViewPercent") ? far.get("settledInViewPercent").getAsInt() : 0;
            for (int threshold : new int[]{50, 90, 99}) {
                if (all >= threshold) reached.putIfAbsent("all" + threshold, since);
                if (view >= threshold) reached.putIfAbsent("inView" + threshold, since);
            }
            if (landed < 0 && client(() -> mc.player != null && mc.player.onGround())) landed = since;
            if (all >= 99 && view >= 99 && far.get("meshQueue").getAsInt() == 0) {
                if (++streak >= 3) break;
            } else {
                streak = 0;
            }
            sleep(1000);
        }
        end(settle);
        c.put("farTimeline", timeline).put("farReachedMsSinceCreate", reached).put("landedMsSinceCreate", landed);
        Vec3 pos = serverPos();
        spawn = BlockPos.containing(pos);
        Map<String, Object> ground = groundFacts();
        ground.forEach(c::put);
        report.meta("spawn", spawn.toShortString());
        c.put("render", waitRendered(RH, RV, STATION_TIMEOUT));
        double[] s0 = null;
        for (float yaw : new float[]{0, 90, 180, 270}) {
            look(yaw, 10);
            double[] s = shot(c, "1-join-yaw" + (int) yaw, true);
            if (s0 == null) s0 = s;
        }
        boolean settledFar = reached.containsKey("inView90");
        boolean ok = cubicLevel && firstFrameMs > 0 && Boolean.TRUE.equals(ground.get("onSolidGround")) && looksLikeWorld(s0);
        c.result(ok, String.format(Locale.ROOT, "first frame %.1f s after Create (in world %.1f s); far view %s; %s",
                firstFrameMs / 1000.0, inWorldMs / 1000.0,
                reached.containsKey("all99") ? "settled (99%) at " + reached.get("all99") / 1000 + " s" :
                        settledFar ? "90% in view at " + reached.get("inView90") / 1000 + " s, never 99% all round in 240 s" : "never 90% in view in 240 s",
                "standing on " + ground.get("blockBelow")));
    }

    /** Where the player stands: clear of blocks, on solid ground, and the arrival bookkeeping. Server thread reads. */
    private Map<String, Object> groundFacts() throws Exception {
        boolean clientGround = client(() -> mc.player != null && mc.player.onGround());
        Map<String, Object> m = server(() -> {
            ServerPlayer p = player();
            Map<String, Object> o = new LinkedHashMap<>();
            BlockPos feet = p.blockPosition();
            o.put("pos", f(p.getX()) + " " + f(p.getY()) + " " + f(p.getZ()));
            o.put("noCollision", level().noCollision(p));
            BlockState below = level().getBlockState(BlockPos.containing(p.getX(), p.getY() - 0.2, p.getZ()));
            o.put("blockBelow", below.toString());
            boolean solid = !below.getCollisionShape(level(), feet.below()).isEmpty() && below.getFluidState().isEmpty();
            o.put("belowSolid", solid);
            o.put("serverOnGround", p.onGround());
            o.put("arrivalPending", CubicEvents.arrivalPending(p));
            o.put("residentHolders", cubes().residentHolders());
            return o;
        });
        m.put("clientOnGround", clientGround);
        m.put("queuedArrivals", queuedArrivals());
        m.put("onSolidGround", Boolean.TRUE.equals(m.get("noCollision")) && Boolean.TRUE.equals(m.get("belowSolid")));
        return m;
    }

    private static Field arrivals;

    /** CubicEvents' queue of waiting arrivals (all levels, static), or -1 when it cannot be read. */
    static int queuedArrivals() {
        try {
            if (arrivals == null) {
                arrivals = CubicEvents.class.getDeclaredField("ARRIVALS");
                arrivals.setAccessible(true);
            }
            return ((List<?>) arrivals.get(null)).size();
        } catch (Throwable t) {
            log("cannot read CubicEvents.ARRIVALS: {}", t.toString());
            return -1;
        }
    }

    private void setup() throws Exception {
        for (String c : new String[]{"gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doMobSpawning false",
                "gamerule doInsomnia false", "time set noon", "weather clear"}) cmd(c);
    }

    // ---- 2. travel and arrival -----------------------------------------------------------------------------------

    private void travel() throws Exception {
        Report.Check quit = report.check("2a-quit-while-arriving", "Save and quit while a 2 km arrival still waits; the rejoin stands on ground with no leaked holds");
        Report.Check land = report.check("2b-arrival", "A 2 km arrival lands on the ground and lets go of its hold");
        if (!arrivalListener) {
            arrivalListener = true;
            Cubic.onArrival(p -> {
                arrivedAt = System.currentTimeMillis();
                arrivedPos = f(p.getX()) + " " + f(p.getY()) + " " + f(p.getZ());
            });
        }
        // This check requires solid ground. A fixed eastward trip on the fixture seed ends in open water.
        arrival = server(() -> {
            CubeGenerator generator = cubes().generator();
            for (int sample = 0; sample < 64; sample++) {
                double angle = 2 * Math.PI * sample / 64;
                int x = spawn.getX() + (int) Math.round(TRIP * Math.cos(angle));
                int z = spawn.getZ() + (int) Math.round(TRIP * Math.sin(angle));
                int ground = generator.surfaceY(x, z);
                if (ground > generator.seaLevel() + 1 && ground > generator.waterY(x, z)) return new int[]{x, z};
            }
            throw new IllegalStateException("No dry destination found 2 km from spawn");
        });
        int tx = arrival[0], tz = arrival[1];
        quit.put("target", tx + " " + tz);

        // 2a: ask for the arrival, and save and quit while it still waits.
        List<Landing.Outcome> onQuit = new java.util.concurrent.CopyOnWriteArrayList<>();
        arrivedAt = 0;
        server(() -> {
            ServerPlayer p = player();
            CubicEvents.arriveWhenReady(p.createCommandSourceStack(), p, level(), tx, tz, null, Landing.hearing(r -> onQuit.add(r.outcome())));
            return null;
        });
        sleep(150);
        Map<String, Object> before = server(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("arrivalPending", CubicEvents.arrivalPending(player()));
            m.put("residentHolders", cubes().residentHolders());
            return m;
        });
        before.put("queuedArrivals", queuedArrivals());
        before.put("landedAlready", arrivedAt != 0);
        quit.put("beforeQuit", before);
        boolean waited = Boolean.TRUE.equals(before.get("arrivalPending"));
        int chatMark = mod.chat.size();
        saveAndQuit(quit, "");
        quit.put("queuedArrivalsAfterQuit", queuedArrivals());
        reopen(quit, "");
        long onGround = waitFor("player on the ground after rejoin", 60_000, () -> client(() -> mc.player != null && mc.player.onGround()));
        quit.put("onGroundAfterRejoinMs", onGround);
        sleep(1000);
        Map<String, Object> after = groundFacts();
        quit.put("afterRejoin", after);
        quit.put("chatSinceQuit", chatSince(chatMark));
        quit.put("render", waitRendered(RH, RV, STATION_TIMEOUT));
        look(90, 10);
        double[] s = shot(quit, "2a-rejoin", true);
        boolean noLeak = Integer.valueOf(0).equals(after.get("residentHolders")) && Integer.valueOf(0).equals(after.get("queuedArrivals"))
                && Boolean.FALSE.equals(after.get("arrivalPending"));
        quit.put("terminalResults", onQuit.toString());
        boolean ok = onQuit.equals(List.of(Landing.Outcome.LOGGED_OUT)) && Boolean.TRUE.equals(after.get("onSolidGround")) && onGround >= 0 && noLeak && looksLikeWorld(s);
        quit.status(!waited ? Report.INCONCLUSIVE : ok ? Report.PASS : Report.FAIL,
                (waited ? "quit with the arrival waiting" : "the arrival had already landed before the quit")
                        + "; rejoined at " + after.get("pos") + " on " + after.get("blockBelow")
                        + ", holds " + after.get("residentHolders") + ", queued arrivals " + after.get("queuedArrivals"));

        // 2b: the same trip, left to land.
        arrivedAt = 0;
        chatMark = mod.chat.size();
        Phase trip = begin("arrival", land);
        long asked = System.currentTimeMillis();
        server(() -> {
            ServerPlayer p = player();
            CubicEvents.arriveWhenReady(p.createCommandSourceStack(), p, level(), tx, tz, null);
            return null;
        });
        long t = waitFor("the arrival to land", 300_000, () -> arrivedAt != 0 || !server(() -> CubicEvents.arrivalPending(player())));
        long landedMs = arrivedAt == 0 ? -1 : arrivedAt - asked;
        land.put("landMs", landedMs).put("landedAt", arrivedPos).put("waitEndedMs", t);
        waitFor("client at the arrival", 30_000, () -> {
            Vec3 p = clientPos();
            return p != null && Math.abs(p.x - tx) < 64 && Math.abs(p.z - tz) < 64;
        });
        waitFor("player on the ground at the arrival", 30_000, () -> client(() -> mc.player != null && mc.player.onGround()));
        sleep(500);
        Map<String, Object> facts = groundFacts();
        land.put("afterLanding", facts).put("chat", chatSince(chatMark));
        land.put("render", waitRendered(RH, RV, STATION_TIMEOUT));
        JsonObject farAt = waitFar(90, 120_000);
        end(trip);
        land.put("farAfterLanding", farAt);
        look(270, 10);
        double[] a = shot(land, "2b-arrival-west", true);
        look(90, 10);
        shot(land, "2b-arrival-east", true);
        boolean landed = landedMs >= 0 && Boolean.TRUE.equals(facts.get("onSolidGround"));
        boolean released = Integer.valueOf(0).equals(facts.get("residentHolders")) && Integer.valueOf(0).equals(facts.get("queuedArrivals"));
        land.result(landed && released && looksLikeWorld(a), landedMs < 0 ? "the arrival never landed in 300 s: " + chatSince(chatMark)
                : String.format(Locale.ROOT, "landed after %.1f s at %s on %s; holds %s, queued %s; far in view %s%%",
                landedMs / 1000.0, arrivedPos, facts.get("blockBelow"), facts.get("residentHolders"), facts.get("queuedArrivals"),
                farAt.has("settledInViewPercent") ? farAt.get("settledInViewPercent").getAsString() : "?"));
        landingRequests();
    }

    /**
     * Exercise each terminal path with the server's real queue. The quit/rejoin case in 2a covers disconnect.
     */
    private void landingRequests() throws Exception {
        Report.Check c = report.check("2d-landing-request", "Each landing request receives exactly one terminal result and releases its hold");
        Map<String, List<Landing.Outcome>> heard = new java.util.concurrent.ConcurrentHashMap<>();
        java.util.function.Function<String, Landing> hearing = name ->
                Landing.hearing(r -> heard.computeIfAbsent(name, k -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(r.outcome()));
        int tx = spawn.getX() + TRIP + 40, tz = spawn.getZ();
        int[] arrivedListener = {0};
        Cubic.onArrival(p -> arrivedListener[0]++);
        server(() -> {
            ServerPlayer p = player();
            CubicEvents.arriveWhenReady(p.createCommandSourceStack(), p, level(), tx, tz, null, hearing.apply("replaced"));
            CubicEvents.arriveWhenReady(p.createCommandSourceStack(), p, level(), tx, tz, null, hearing.apply("cancelled"));
            CubicEvents.cancelArrival(p);
            return null;
        });
        Vec3 before = server(() -> player().position());
        int arrivalsBefore = arrivedListener[0];
        server(() -> {
            int damagedX = tx + 40000;
            quarantineDestination(damagedX, tz);
            ServerPlayer p = player();
            CubicEvents.arriveWhenReady(p.createCommandSourceStack(), p, level(), damagedX, tz, null, hearing.apply("quarantine"));
            return null;
        });
        waitFor("quarantined request to end", 60_000, () -> heard.containsKey("quarantine"));
        Landing expired = new Landing() {
            @Override public io.github.pirut.chunks3.ArrivalWait.Wait startWait() {
                return new io.github.pirut.chunks3.ArrivalWait.Wait(io.github.pirut.chunks3.ArrivalWait.TOTAL, -1);
            }
            @Override public void finished(Landing.Result r) { hearing.apply("timeout").finished(r); }
        };
        server(() -> {
            ServerPlayer p = player();
            CubicEvents.arriveWhenReady(p.createCommandSourceStack(), p, level(), tx + 20000, tz, null, expired);
            return null;
        });
        waitFor("expired request to end", 60000, () -> heard.containsKey("timeout"));
        Landing noMove = new Landing() {
            @Override public boolean move(ServerPlayer p, ServerLevel l, Vec3 stand, float yaw) { return true; }
            @Override public void finished(Landing.Result r) { hearing.apply("failed").finished(r); }
        };
        server(() -> {
            ServerPlayer p = player();
            CubicEvents.arriveWhenReady(p.createCommandSourceStack(), p, level(), tx, tz, null, noMove);
            return null;
        });
        waitFor("failed move to end", 300000, () -> heard.containsKey("failed"));
        Landing declines = new Landing() {
            @Override public boolean move(ServerPlayer p, ServerLevel l, Vec3 stand, float yaw) { return false; }
            @Override public void finished(Landing.Result r) { hearing.apply("vetoed").finished(r); }
        };
        server(() -> {
            ServerPlayer p = player();
            CubicEvents.arriveWhenReady(p.createCommandSourceStack(), p, level(), tx, tz, null, declines);
            return null;
        });
        long vetoedMs = waitFor("the declined request to end", 300_000, () -> heard.containsKey("vetoed"));
        Vec3 after = server(() -> player().position());
        int[] moves = {0};
        Landing wraps = new Landing() {
            @Override public boolean move(ServerPlayer p, ServerLevel l, Vec3 stand, float yaw) { moves[0]++; Landing.teleport(p, l, stand, yaw); return true; }
            @Override public void finished(Landing.Result r) { hearing.apply("landed").finished(r); }
        };
        server(() -> {
            ServerPlayer p = player();
            CubicEvents.arriveWhenReady(p.createCommandSourceStack(), p, level(), tx, tz, null, wraps);
            return null;
        });
        long landedMs = waitFor("the wrapped request to land", 300_000, () -> heard.containsKey("landed"));
        sleep(2000);
        Map<String, Object> facts = groundFacts();
        c.put("heard", heard.toString()).put("vetoedMs", vetoedMs).put("landedMs", landedMs).put("moves", moves[0])
                .put("arrivalListenerCalls", arrivedListener[0] - arrivalsBefore).put("afterLanding", facts);
        boolean once = List.of(Landing.Outcome.SAVED_DATA_FAILED).equals(heard.get("quarantine"))
                && List.of(Landing.Outcome.MOVE_FAILED).equals(heard.get("failed"))
                && List.of(Landing.Outcome.TIMED_OUT).equals(heard.get("timeout"))
                && heard.get("replaced") != null && heard.get("replaced").equals(List.of(Landing.Outcome.REPLACED))
                && heard.get("cancelled") != null && heard.get("cancelled").equals(List.of(Landing.Outcome.CANCELLED))
                && heard.get("vetoed") != null && heard.get("vetoed").equals(List.of(Landing.Outcome.VETOED))
                && heard.get("landed") != null && heard.get("landed").equals(List.of(Landing.Outcome.LANDED));
        boolean stayed = before.distanceToSqr(after) < 1.0;
        boolean clean = moves[0] == 1 && arrivedListener[0] - arrivalsBefore == 1
                && Integer.valueOf(0).equals(facts.get("residentHolders")) && Integer.valueOf(0).equals(facts.get("queuedArrivals"));
        c.result(once && stayed && clean, "heard " + heard + "; the player " + (stayed ? "stayed" : "moved") + " when declined; move calls " + moves[0]
                + ", arrival listeners " + (arrivedListener[0] - arrivalsBefore) + ", holds " + facts.get("residentHolders") + ", queued " + facts.get("queuedArrivals"));
    }

    /** Seed a previously empty cube in the disposable playtest world and exercise the storage decoder's quarantine. */
    private void quarantineDestination(int x, int z) throws Exception {
        var world = cubes();
        var generator = world.generator();
        BlockPos ground = new BlockPos(x, Math.max(generator.surfaceY(x, z), generator.waterY(x, z)), z);
        long key = CubeKey.pack(x >> 4, ground.getY() >> 4, z >> 4);
        var access = world.getClass().getDeclaredMethod("storage");
        access.setAccessible(true);
        CubeStorage store = (CubeStorage) access.invoke(world);
        if (store.read(key) != null) throw new AssertionError("The quarantine fixture requires an empty cube");
        store.put(key, new net.minecraft.nbt.CompoundTag());
        var codec = new CubeCodec(level().registryAccess().registryOrThrow(Registries.BIOME));
        try {
            store.read(key, tag -> codec.read(key, tag));
            throw new AssertionError("The storage decoder accepted a cube with no header");
        } catch (java.io.IOException expected) {
            if (world.arrivalSaveFailure(ground) == null) throw expected;
        }
    }

    private List<String> chatSince(int mark) {
        List<String> out = new ArrayList<>();
        for (int i = mark; i < mod.chat.size(); i++) out.add(mod.chat.get(i)[2]);
        return out;
    }

    /** Waits until the far terrain in view is at least {@code percent} settled; the far state then (with the ms taken). */
    private JsonObject waitFar(int percent, long timeoutMs) throws Exception {
        long start = System.currentTimeMillis();
        JsonObject far = far();
        while (System.currentTimeMillis() - start < timeoutMs) {
            far = far();
            if (far.has("settledInViewPercent") && far.get("settledInViewPercent").getAsInt() >= percent && far.get("meshQueue").getAsInt() == 0) break;
            sleep(500);
        }
        long ms = System.currentTimeMillis() - start;
        far.addProperty("waitedMs", ms);
        far.addProperty("reached", far.has("settledInViewPercent") && far.get("settledInViewPercent").getAsInt() >= percent);
        return far;
    }

    // ---- 2c. /forceload near the cube limit --------------------------------------------------------------------------

    private void forceload() throws Exception {
        Report.Check c = report.check("2c-forceload", "/forceload an area near Chunks3's chunk-loader cube limit, past it, and remove it");
        int[] base = arrival != null ? arrival : new int[]{spawn.getX(), spawn.getZ()};
        int x0 = (base[0] >> 4 << 4) - 128, z0 = (base[1] >> 4 << 4) - 128;
        int chatMark = mod.chat.size();
        JsonArray samples = new JsonArray();
        Phase phase = begin("forceload", c);
        // A 40 by 16 forced area (640 chunks) spans ~9,828 unique cubes, crossing the default 8,192-cube cap.
        // Vanilla forces at most 256 chunks per command.
        c.put("add16x16", cmd(String.format(Locale.ROOT, "forceload add %d %d %d %d", x0, z0, x0 + 255, z0 + 255)));
        c.put("add8x16", cmd(String.format(Locale.ROOT, "forceload add %d %d %d %d", x0 + 256, z0, x0 + 256 + 127, z0 + 255)));
        sampleLoad(samples, "384 chunks", 8, 5000);
        c.put("addPastLimit", cmd(String.format(Locale.ROOT, "forceload add %d %d %d %d", x0 + 384, z0, x0 + 384 + 255, z0 + 255)));
        sampleLoad(samples, "640 chunks", 8, 5000);
        c.put("query", cmd(String.format(Locale.ROOT, "forceload query %d %d", x0 + 8, z0 + 8)));
        c.put("removeAll", cmd("forceload remove all"));
        sampleLoad(samples, "removed", 4, 5000);
        end(phase);
        List<String> chat = chatSince(chatMark);
        c.put("samples", samples).put("chat", chat);
        boolean limitTold = chat.stream().anyMatch(l -> l.contains("chunkLoaderCubeLimit"));
        double worstTick = 0;
        for (var e : samples) worstTick = Math.max(worstTick, e.getAsJsonObject().get("avgTickMs").getAsDouble());
        boolean alive = inWorld();
        c.status(alive && limitTold ? Report.PASS : alive ? Report.INCONCLUSIVE : Report.FAIL,
                String.format(Locale.ROOT, "forced 384 then 640 chunks then removed them; %s; worst average tick %.0f ms",
                        limitTold ? "Chunks3 said the area passed chunkLoaderCubeLimit" : "no chunkLoaderCubeLimit message seen", worstTick));
    }

    private void sampleLoad(JsonArray samples, String label, int n, long everyMs) throws Exception {
        for (int i = 0; i < n; i++) {
            sleep(everyMs);
            JsonObject s = server(() -> {
                JsonObject o = new JsonObject();
                o.addProperty("avgTickMs", srv().getAverageTickTimeNanos() / 1e6);
                o.addProperty("serverCubes", cubes().loadedCubes());
                return o;
            });
            s.addProperty("label", label);
            s.addProperty("clientFps", client(mc::getFps));
            samples.add(s);
        }
    }

    // ---- 3. zoom profile -----------------------------------------------------------------------------------------------

    /** A spot high above the arrival with 1-3 km of land in view, looking at the ground {@link #ZOOM_DISTANCE} off. */
    private JsonObject pickZoomSpot(int bx, int bz) throws Exception {
        return server(() -> {
            CubeGenerator g = cubes().generator();
            float bestYaw = 0;
            double bestScore = -1e9;
            int bestGround = 0;
            for (int yaw = 0; yaw < 360; yaw += 45) {
                double dx = -Math.sin(Math.toRadians(yaw)), dz = Math.cos(Math.toRadians(yaw));
                int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE, water = 0;
                for (int d = 1000; d <= 3000; d += 250) {
                    int x = bx + (int) (dx * d), z = bz + (int) (dz * d);
                    int s = g.surfaceY(x, z), w = g.waterY(x, z);
                    if (w > s) water++;
                    min = Math.min(min, s);
                    max = Math.max(max, s);
                }
                double score = (max - min) - 40.0 * water;
                if (score > bestScore) {
                    bestScore = score;
                    bestYaw = yaw;
                    int tx = bx + (int) (dx * ZOOM_DISTANCE), tz = bz + (int) (dz * ZOOM_DISTANCE);
                    bestGround = Math.max(g.surfaceY(tx, tz), g.waterY(tx, tz));
                }
            }
            int here = Math.max(g.surfaceY(bx, bz), g.waterY(bx, bz));
            double eye = Math.max(here, bestGround) + 120;
            double pitch = Math.toDegrees(Math.atan((eye - bestGround) / ZOOM_DISTANCE));
            JsonObject o = new JsonObject();
            o.addProperty("x", bx + 0.5);
            o.addProperty("y", eye - 1.62);
            o.addProperty("z", bz + 0.5);
            o.addProperty("yaw", bestYaw);
            o.addProperty("pitch", Math.round(pitch * 100) / 100.0);
            o.addProperty("groundHere", here);
            o.addProperty("groundAtTarget", bestGround);
            o.addProperty("score", bestScore);
            return o;
        });
    }

    private boolean wantsZoomSpot() {
        return scenarios.contains("zoom")
                || zoomCubes.equals("on")
                || (zoomCubes.equals("auto") && scenarios.contains("zoomcubes"));
    }

    private void ensureZoomSpot() throws Exception {
        if (zoomSpot != null) return;
        int[] base = arrival != null ? arrival : new int[]{spawn.getX(), spawn.getZ()};
        zoomSpot = pickZoomSpot(base[0], base[1]);
        saveState();
    }

    private void zoom() throws Exception {
        Report.Check c = report.check("3-zoom", "Zoom profile: zoom in on far terrain 2 km off, pan, hold, zoom out");
        ensureZoomSpot();
        c.put("spot", zoomSpot);
        zoomProfile(c, "3-zoom", false);
    }

    /** The zoom sequence, the same in both launches; screenshots without flawless frames show what a player sees then. */
    private void zoomProfile(Report.Check c, String prefix, boolean patch) throws Exception {
        double x = zoomSpot.get("x").getAsDouble(), y = zoomSpot.get("y").getAsDouble(), z = zoomSpot.get("z").getAsDouble();
        float yaw = zoomSpot.get("yaw").getAsFloat(), pitch = zoomSpot.get("pitch").getAsFloat();
        cmd("gamemode creative");
        go(prefix + " stand", x, y, z, yaw, pitch, true, 1, 1, 60_000);
        setFlying(true);
        JsonObject before = waitFar(95, 150_000);
        c.put("farBeforeZoom", before).put("debugBefore", debugLines());
        double[] s0 = shot(c, prefix + "-0-before", false);

        JsonArray timeline = new JsonArray();
        Phase in = begin("zoom-in", c);
        long z0 = System.currentTimeMillis();
        for (int i = 1; i <= 8; i++) {
            mod.zoomFov = NORMAL_FOV * Math.pow(ZOOM_FOV / NORMAL_FOV, i / 8.0);
            frames(1);
        }
        mod.zoomFov = ZOOM_FOV;
        double[] last = null;
        for (int at : new int[]{1, 6, 15}) {
            while (System.currentTimeMillis() - z0 < at * 1000L) {
                timeline.add(sample(z0, patch));
                sleep(Math.min(1000, Math.max(50, at * 1000L - (System.currentTimeMillis() - z0))));
            }
            JsonObject at0 = sample(z0, patch);
            at0.addProperty("shot", prefix + "-" + at + "s");
            timeline.add(at0);
            last = shot(c, prefix + "-" + at + "s", false);
        }
        end(in);

        Phase pan = begin("pan", c);
        long p0 = System.currentTimeMillis();
        for (int i = 1; i <= 30; i++) {
            lookStep(yaw + i * 1.0F, pitch);
            if (i % 5 == 0) timeline.add(sample(z0, patch));
            sleep(Math.max(0, p0 + i * 200L - System.currentTimeMillis()));
        }
        shot(c, prefix + "-pan-end", false);
        end(pan);

        Phase hold = begin("pan-hold", c);
        long h0 = System.currentTimeMillis();
        while (System.currentTimeMillis() - h0 < 10_000) {
            timeline.add(sample(z0, patch));
            sleep(1000);
        }
        double[] held = shot(c, prefix + "-pan-hold-10s", false);
        end(hold);

        Phase out = begin("zoom-out", c);
        for (int i = 7; i >= 0; i--) {
            mod.zoomFov = i == 0 ? 0 : NORMAL_FOV * Math.pow(ZOOM_FOV / NORMAL_FOV, i / 8.0);
            frames(1);
        }
        long o0 = System.currentTimeMillis();
        while (System.currentTimeMillis() - o0 < 8000) {
            timeline.add(sample(z0, patch));
            sleep(1000);
        }
        shot(c, prefix + "-zoom-out-8s", false);
        end(out);
        c.put("timeline", timeline);

        boolean engaged = false;
        int maxReadyCubes = 0;
        String patchLine = null;
        for (var e : timeline) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("zoom")) engaged = true;
            if (o.has("patch")) {
                String line = o.get("patch").getAsString();
                int ready = parseReadyCubes(line);
                if (ready > maxReadyCubes || (patchLine == null && !line.startsWith("Zoom patch: off"))) {
                    maxReadyCubes = Math.max(maxReadyCubes, ready);
                    patchLine = line;
                } else if (patchLine == null) {
                    patchLine = line;
                }
            }
        }
        boolean patchDrew = maxReadyCubes > 0;
        c.put("zoomEngaged", engaged);
        boolean frames = looksLikeWorld(s0) && looksLikeWorld(last) && looksLikeWorld(held);
        String summary = (engaged ? "Chunks3's zoom engaged (" + firstZoomLine(timeline) + ")" : "Chunks3 never reported a zoomed view")
                + "; " + phaseSummary(c);
        if (!patch) {
            c.status(!engaged || !frames ? Report.FAIL : Report.NEEDS_EYES, summary + (frames ? "" : "; a screenshot looks black or flat"));
        } else {
            c.put("patchLine", patchLine);
            c.put("zoomReadyCubes", maxReadyCubes);
            c.status(!engaged || !frames || !patchDrew ? Report.FAIL : Report.NEEDS_EYES,
                    "zoom cubes (" + maxReadyCubes + " ready): " + (patchLine == null ? "no Zoom patch line" : patchLine) + "; " + summary);
        }
    }

    /** Parses the leading ready cube count from {@code "Zoom patch: <real>/<known> cubes, real..."}. */
    private static int parseReadyCubes(String line) {
        if (!line.startsWith("Zoom patch: ") || line.startsWith("Zoom patch: off")) return 0;
        int slash = line.indexOf('/', "Zoom patch: ".length());
        if (slash <= "Zoom patch: ".length()) return 0;
        try { return Integer.parseInt(line.substring("Zoom patch: ".length(), slash).trim()); }
        catch (NumberFormatException ignored) { return 0; }
    }

    private static String firstZoomLine(JsonArray timeline) {
        for (var e : timeline) if (e.getAsJsonObject().has("zoom")) return e.getAsJsonObject().get("zoom").getAsString();
        return "";
    }

    private JsonObject sample(long z0, boolean patch) throws Exception {
        JsonObject s = far();
        s.addProperty("ms", System.currentTimeMillis() - z0);
        for (String line : debugLines()) {
            if (line.startsWith("Zoom patch")) s.addProperty("patch", line);
        }
        return s;
    }

    // ---- 4. zoom cubes (second launch) -------------------------------------------------------------------------------

    private void runZoomCubes() throws Exception {
        Report.Check c = report.check("4-zoom-cubes", "Zoom cubes pass (-Dchunks3.zoom.cubes=true): the same zoom, screenshots and the Zoom patch line");
        if (!zoomPatchPresent()) {
            c.status(SKIPPED, "this build has no ZoomPatch class (PR #60's zoom cubes are not in it)");
            return;
        }
        if ("false".equalsIgnoreCase(System.getProperty("chunks3.zoom.cubes"))) {
            c.status(SKIPPED, "-Dchunks3.zoom.cubes=false disabled zoom cubes");
            return;
        }
        if (!Files.isRegularFile(state)) {
            c.status(Report.INCONCLUSIVE, "the main launch left no state.json (no world or zoom spot to reuse)");
            return;
        }
        JsonObject saved = JsonParser.parseString(Files.readString(state, StandardCharsets.UTF_8)).getAsJsonObject();
        folder = saved.get("worldFolder").getAsString();
        if (!saved.has("zoomSpot")) {
            c.status(Report.INCONCLUSIVE, "the main launch picked no zoom spot");
            return;
        }
        zoomSpot = saved.getAsJsonObject("zoomSpot");
        c.put("spot", zoomSpot);
        section("zoomcubes", () -> {
            reopen(c, "");
            setup();
            zoomProfile(c, "4-zoomcubes", true);
        }, "4-zoom-cubes");
    }

    // ---- phases --------------------------------------------------------------------------------------------------------

    static final Timings[] STAGES = {Timings.FAR_PLAN, Timings.FAR_HORIZON, Timings.FAR_DECODE, Timings.FAR_DECODE_TICK,
            Timings.FAR_UPLOAD, Timings.FAR_MESH, Timings.FAR_DRAW, Timings.FAR_WALK, Timings.CUBE_MESH, Timings.FRAME};
    static final String[] STAGE_NAMES = {"far_plan", "far_horizon", "far_decode", "far_decode_tick", "far_upload", "far_mesh",
            "far_draw", "far_walk", "cube_mesh", "frame"};

    /** A timed stretch: its frames and its Chunks3 stage timings, from start to {@link #end}. */
    final class Phase {
        final String name;
        final Report.Check check;
        final long startMs = System.currentTimeMillis();
        final String startUtc = Instant.now().toString();
        final int frameMark = mod.frameMark();
        final Timings.Total[] before = new Timings.Total[STAGES.length];

        Phase(String name, Report.Check check) {
            this.name = name;
            this.check = check;
            for (int i = 0; i < STAGES.length; i++) before[i] = STAGES[i].total();
        }
    }

    Phase begin(String name, Report.Check check) {
        log("phase {} begins", name);
        return new Phase(name, check);
    }

    JsonObject end(Phase p) {
        JsonObject o = new JsonObject();
        o.addProperty("name", p.name);
        o.addProperty("check", p.check.json.get("id").getAsString());
        o.addProperty("startUtc", p.startUtc);
        o.addProperty("endUtc", Instant.now().toString());
        o.addProperty("seconds", (System.currentTimeMillis() - p.startMs) / 1000.0);
        o.add("frames", frameStats(mod.frameTimesSince(p.frameMark)));
        JsonObject stages = new JsonObject();
        for (int i = 0; i < STAGES.length; i++) {
            Timings.Total now = STAGES[i].total();
            long calls = now.calls() - p.before[i].calls(), nanos = now.nanos() - p.before[i].nanos();
            JsonObject s = new JsonObject();
            s.addProperty("calls", calls);
            s.addProperty("cpuMsTotal", Math.round(nanos / 1e4) / 100.0);
            s.addProperty("cpuMsMean", calls == 0 ? 0 : Math.round(nanos / 1e4 / calls) / 100.0);
            stages.add(STAGE_NAMES[i], s);
        }
        o.add("stages", stages);
        report.phase(o);
        p.check.put("phase." + p.name, o);
        log("phase {} ends: {}", p.name, o);
        return o;
    }

    static JsonObject frameStats(double[] ms) {
        JsonObject o = new JsonObject();
        o.addProperty("count", ms.length);
        if (ms.length == 0) return o;
        double[] sorted = ms.clone();
        Arrays.sort(sorted);
        double sum = 0;
        int over50 = 0, over100 = 0;
        for (double v : ms) {
            sum += v;
            if (v > 50) over50++;
            if (v > 100) over100++;
        }
        o.addProperty("meanMs", Math.round(sum / ms.length * 10) / 10.0);
        for (double q : new double[]{0.5, 0.9, 0.95, 0.99}) {
            o.addProperty("p" + (int) Math.round(q * 100) + "Ms", Math.round(sorted[Math.min(sorted.length - 1, (int) Math.ceil(q * sorted.length) - 1)] * 10) / 10.0);
        }
        o.addProperty("maxMs", Math.round(sorted[sorted.length - 1] * 10) / 10.0);
        o.addProperty("over50ms", over50);
        o.addProperty("over100ms", over100);
        return o;
    }

    private String phaseSummary(Report.Check c) {
        StringBuilder b = new StringBuilder();
        synchronized (report) {
            JsonObject ev = c.json.getAsJsonObject("evidence");
            for (String name : new String[]{"zoom-in", "pan", "pan-hold", "zoom-out"}) {
                if (!ev.has("phase." + name)) continue;
                JsonObject p = ev.getAsJsonObject("phase." + name), fr = p.getAsJsonObject("frames"), st = p.getAsJsonObject("stages");
                if (b.length() > 0) b.append("; ");
                b.append(name).append(": p95 ").append(fr.has("p95Ms") ? fr.get("p95Ms").getAsString() : "?").append(" ms, ")
                        .append(fr.has("over50ms") ? fr.get("over50ms").getAsString() : "?").append(" frames > 50 ms, plan ")
                        .append(st.getAsJsonObject("far_plan").get("cpuMsTotal").getAsString()).append(" ms");
            }
        }
        return b.toString();
    }

    // ---- world in and out -----------------------------------------------------------------------------------------------

    private void saveState() {
        try {
            JsonObject o = new JsonObject();
            if (folder != null) o.addProperty("worldFolder", folder);
            if (spawn != null) o.addProperty("spawn", spawn.toShortString());
            if (zoomSpot != null) o.add("zoomSpot", zoomSpot);
            Files.writeString(state, o.toString(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log("could not write state.json: {}", e.toString());
        }
    }

    private void saveAndQuit(Report.Check c, String prefix) throws Exception {
        mod.zoomFov = 0;
        long start = System.currentTimeMillis();
        client(() -> {
            mc.level.disconnect();
            mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
            mc.setScreen(new TitleScreen());
            return null;
        }, 300_000);
        c.put(prefix + "saveQuitMs", System.currentTimeMillis() - start);
    }

    private void reopen(Report.Check c, String prefix) throws Exception {
        long start = System.currentTimeMillis();
        mod.armFirstFrame();
        clientRun(() -> mc.createWorldOpenFlows().openWorld(folder, () -> mc.setScreen(new TitleScreen())));
        List<String> prompts = new ArrayList<>();
        long t = waitFor("world to reopen", 300_000, () -> {
            String p = dismissPrompts();
            if (p != null) prompts.add(p);
            return inWorld();
        });
        c.put(prefix + "reopenMs", t < 0 ? -1 : System.currentTimeMillis() - start).put(prefix + "reopenPrompts", prompts);
        if (t < 0) throw new IllegalStateException("the world did not reopen");
        waitFor("first world frame after reopening", 60_000, () -> mod.firstWorldFrame != 0);
        c.put(prefix + "reopenFirstFrameMs", mod.firstWorldFrame == 0 ? -1 : mod.firstWorldFrame - start);
    }

    private void finish() {
        try {
            Report.Check quit = report.check("quit-" + launch, "Final save and quit (" + launch + " launch)");
            if (inWorld()) {
                long start = System.currentTimeMillis();
                saveAndQuit(quit, "final");
                long ms = System.currentTimeMillis() - start;
                quit.result(ms < 60_000, "save and quit took " + ms + " ms (limit 60 s); process exit is timed by the CI supervisor");
            } else {
                quit.status(Report.INCONCLUSIVE, "not in a world at the end");
            }
        } catch (Throwable t) {
            PlaytestMod.LOG.error("[playtest] final save and quit failed", t);
            report.check("quit-" + launch, "Final save and quit").put("error", t.toString()).status(Report.FAIL, "final save and quit threw " + t);
        }
        report.meta("finished", Instant.now().toString());
        report.save();
        try {
            Files.writeString(mod.out.resolve("quit-requested"), Long.toString(System.currentTimeMillis()));
        } catch (Exception ignored) {
        }
        log("play-test finished; stopping the client");
        mc.execute(mc::stop);
    }
}
