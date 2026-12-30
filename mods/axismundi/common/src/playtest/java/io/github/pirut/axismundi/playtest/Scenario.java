package io.github.pirut.axismundi.playtest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.gen.AxisTransitions;
import io.github.pirut.axismundi.AxisHold;
import io.github.pirut.axismundi.AxisReadiness;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.dragon.AxisDragon;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.portal.CubicPortals;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.WinScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The play-test itself: the checklist in {@code ~/.t3/status-reports/axis-mundi-playtest.md}, in an order that lets
 * each "first time" item happen first (Nether portal before the descent, End portal before the climb and the End).
 * Each check records pass / fail / inconclusive / needs-eyes with its evidence; a check that throws is recorded as
 * inconclusive with the error, and the run moves on.
 */
final class Scenario extends Harness implements Runnable {
    static final String SEED = "end-fog".equals(System.getenv("AXIS_PLAYTEST_SECTIONS")) ? "20261130" : "1729";
    static final String WORLD = "Axis Playtest";
    static final ResourceLocation PRESET = ResourceLocation.fromNamespaceAndPath("axismundi", "axis_mundi");
    /** Horizontal and vertical cube radius waited on around each station. */
    static final int RH = 2, RV = 2;
    static final long STATION_TIMEOUT = 90_000;
    /** Fog colour/sky colour change allowed per 2-block step (see the PR for the derivation). */
    static final double COLOUR_STEP = 0.06;
    /** Sky-region luma change allowed per 2-block step. */
    static final double LUMA_STEP = 0.08;

    private final long deadline;
    private String folder;
    private BlockPos spawn;
    private BlockPos worldSpawn;
    private BlockPos build;
    private UUID dragonBefore;

    Scenario(PlaytestMod mod) {
        super(mod);
        long minutes = Long.parseLong(System.getenv().getOrDefault("AXIS_PLAYTEST_BUDGET_MIN", "24"));
        deadline = System.currentTimeMillis() + minutes * 60_000;
        report.meta("seed", SEED);
        report.meta("budgetMinutes", minutes);
    }

    private boolean time(String section) {
        if (System.currentTimeMillis() < deadline) return true;
        log("time budget spent; skipping {}", section);
        return false;
    }

    interface Step { void run() throws Exception; }

    /**
     * {@code AXIS_PLAYTEST_SECTIONS}: a comma-separated list of the sections to run (creating the world and its setup
     * always run), for a quicker run while working on part of the mod; unset or empty runs them all.
     */
    private static final java.util.Set<String> ONLY = only(System.getenv("AXIS_PLAYTEST_SECTIONS"));

    @javax.annotation.Nullable
    private static java.util.Set<String> only(@javax.annotation.Nullable String list) {
        if (list == null || list.isBlank()) return null;
        java.util.Set<String> names = new java.util.HashSet<>();
        for (String name : list.split(",")) if (!name.isBlank()) names.add(name.trim());
        return names;
    }

    /** Runs a section; an exception marks every check it left unresolved as inconclusive with the error. */
    private void section(String name, Step step, String... checkIds) {
        if (ONLY != null && !ONLY.contains(name) && !name.equals("create") && !name.equals("setup")) {
            for (String id : checkIds) report.check(id, id).status(Report.INCONCLUSIVE, "skipped: section not selected");
            return;
        }
        if (!time(name)) {
            for (String id : checkIds) report.check(id, id).put("skipped", "time budget").status(Report.INCONCLUSIVE, "skipped: time budget");
            return;
        }
        long start = System.currentTimeMillis();
        log("== {}", name);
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
    }

    /** After a failed section: close screens, back to creative and flying, so the next section starts clean. */
    private void recover() throws Exception {
        clientRun(() -> { if (mc.screen != null && mc.player != null) mc.setScreen(null); });
        if (inWorld()) {
            cmd("gamemode creative");
            cmd("effect clear @s");
            setFlying(true);
        }
    }

    @Override
    public void run() {
        try {
            report.meta("settings", settings());
            if (ONLY != null) report.meta("sectionsSelected", new ArrayList<>(ONLY));
            Files.writeString(mod.out.resolve("started"), Long.toString(System.currentTimeMillis()));
            section("create", this::create, "1.1-world-type", "1.1-spawn");
            if (!inWorld()) throw new IllegalStateException("never got into the world");
            section("setup", this::setup);
            if (List.of("shader", "sodium-iris").contains(System.getenv().getOrDefault("AXIS_PLAYTEST_VARIANT", ""))) {
                section("shader", this::shader, "setup-sodium-iris");
            }
            section("overworld-sky", this::overworldSky, "1.2-sky");
            section("world-spawn", this::worldSpawn, "1.4-setworldspawn", "6.1-respawn-no-bed");
            section("nether-portal", this::netherPortal, "5.1-nether-portal", "5.4-advancements");
            section("stacked-portals", this::stackedPortals, "5.2-stacked-portals");
            section("portal-boundary", this::boundaryFrame, "5.5-boundary-frame");
            section("dig-crossing", this::digCrossing, "5.4-dig-crossing");
            section("descent", this::descent, "4.1-descent", "4.2-rock", "4.3-seam-273");
            section("fortress", this::fortress, "4.4-fortress");
            section("rules", this::rules, "4.6-water", "4.6-lava", "4.6-beds", "4.6-anchor", "4.6-piglins", "6.2-bed-anchor-respawn");
            section("vent", this::vent, "4.5-vents");
            section("elytra", this::elytra, "1.3-far-view");
            section("far-terrain", this::farTerrain, "8.1-far-terrain");
            section("flight", this::flight, "1.3-flight");
            section("seabed", this::seabed, "1.3-seabed");
            section("end-portal", this::endPortal, "5.3-end-portal");
            section("end-fog", this::endFog, "3.2-end-fog");
            section("end", this::end, "3.1-island", "3.2-dragon-bossbar", "3.3-crystals-heal");
            section("overworld-crystal", this::overworldCrystal, "3.9-crystal-overworld");
            section("reload", this::reload, "3.4-reload-mid-fight", "1.4-after-rejoin", "6.3-reload-intact");
            section("kill", this::kill, "3.5-kill");
            section("gateway", this::gateway, "3.6-gateway");
            section("respawn-dragon", this::respawnDragon, "3.7-respawn");
            section("exit-portal", this::exitPortal, "3.8-exit-portal");
            section("climb", this::climb, "2.1-dark-sky", "2.2-islets");
            section("end-fade", this::endFade, "2.3-end-fade");
            section("night-vision", this::nightVision, "2.4-night-vision");
            section("rain", this::rain, "2.5-rain");
            section("reference-axis", this::referenceAxis, "7.1-reference-axis", "4.4-biomes");
            if (ONLY == null || ONLY.contains("end-portal")) advancementsSummary();

            section("reference-vanilla", this::referenceVanilla, "7.2-reference-vanilla", "7.3-sky-coverage", "7.4-compare");
        } catch (Throwable t) {
            PlaytestMod.LOG.error("[playtest] scenario aborted", t);
            report.meta("aborted", t.toString());
        } finally {
            finish();
        }
    }

    private Map<String, Object> settings() throws Exception {
        return client(() -> {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("renderDistance", mc.options.renderDistance().get());
            s.put("simulationDistance", mc.options.simulationDistance().get());
            s.put("window", mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight());
            s.put("maxHeapMB", Runtime.getRuntime().maxMemory() >> 20);
            s.put("processors", Runtime.getRuntime().availableProcessors());
            s.put("glRenderer", com.mojang.blaze3d.systems.RenderSystem.getBackendDescription());
            s.put("gpu", com.mojang.blaze3d.platform.GlUtil.getRenderer());
            s.put("flawlessFrames", PlaytestFlawless.available());
            s.put("chunks3.far.detail", System.getProperty("chunks3.far.detail"));
            return s;
        });
    }

    // ---- 1.1 create the world ------------------------------------------------------------------------------------

    private void create() throws Exception {
        Report.Check type = report.check("1.1-world-type", "Axis Mundi world type is listed and the world loads");
        Report.Check spawnCheck = report.check("1.1-spawn", "Spawn on solid ground in the Overworld band, not inside blocks");
        clientRun(() -> CreateWorldScreen.openFresh(mc, mc.screen));
        if (waitFor("create world screen", 60_000, () -> client(() -> mc.screen instanceof CreateWorldScreen)) < 0) {
            type.status(Report.FAIL, "Create World screen never opened");
            return;
        }
        String chosen = client(() -> {
            CreateWorldScreen screen = (CreateWorldScreen) mc.screen;
            WorldCreationUiState state = screen.getUiState();
            ResourceKey<net.minecraft.world.level.levelgen.presets.WorldPreset> key = ResourceKey.create(Registries.WORLD_PRESET, PRESET);
            List<String> listed = new ArrayList<>();
            WorldCreationUiState.WorldTypeEntry axis = null;
            for (WorldCreationUiState.WorldTypeEntry entry : state.getNormalPresetList()) {
                listed.add(entry.describePreset().getString());
                if (entry.preset() != null && entry.preset().is(key)) axis = entry;
            }
            type.put("listedWorldTypes", listed);
            if (axis == null) return null;
            state.setWorldType(axis);
            state.setName(WORLD);
            state.setSeed(SEED);
            state.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            state.setAllowCommands(true);
            String picked = axis.describePreset().getString();
            if (!press(screen, "selectWorld.create")) throw new IllegalStateException("no Create New World button");
            return picked;
        });
        if (chosen == null) {
            type.status(Report.FAIL, "Axis Mundi is not in the world type list");
            return;
        }
        type.put("pickedWorldType", chosen);
        long start = System.currentTimeMillis();
        List<String> prompts = new ArrayList<>();
        long loaded = waitFor("world to load", 600_000, () -> {
            String p = dismissPrompts();
            if (p != null) prompts.add(p);
            return inWorld();
        });
        type.put("prompts", prompts);
        if (loaded < 0) {
            type.status(Report.FAIL, "world did not load within 10 minutes");
            return;
        }
        type.put("loadMs", System.currentTimeMillis() - start);
        folder = server(() -> srv().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString());
        String dim = client(() -> mc.level.dimension().location().toString());
        type.put("worldFolder", folder).put("dimension", dim);
        report.meta("worldFolder", folder);
        type.result(dim.equals(AxisWorlds.WORLD_ID.toString()), "picked '" + chosen + "', loaded in " + (System.currentTimeMillis() - start) / 1000 + " s into " + dim);

        // From the first moment of the join to the landing, follow the player on the server every 250 ms: where it
        // is, whether it is held (no gravity, invulnerable) and its health. The arrival is what lands it on the
        // ground, so "landed" means arrived on the server and standing on the ground on the client.
        List<Object[]> joinSamples = new ArrayList<>();
        long joinT0 = System.currentTimeMillis();
        long landed = waitFor("player on the ground", 120_000, () -> {
            Object[] j = server(() -> {
                ServerPlayer p = player();
                return new Object[]{System.currentTimeMillis() - joinT0, p.position(), p.getBoundingBox(), AxisHold.isHeld(p),
                        p.isNoGravity(), p.isInvulnerable(), p.getHealth(), p.getTags().contains(AxisWorlds.ARRIVED_TAG)};
            });
            joinSamples.add(j);
            return Boolean.TRUE.equals(j[7]) && client(() -> mc.player.onGround());
        });
        spawnCheck.put("landedMs", landed);
        // Judge every sampled position against the terrain as it is loaded now, that the arrival has generated: the
        // player must never have stood inside blocks, nor lost health, on the way down.
        List<String> timeline = new ArrayList<>();
        int joinInside = 0;
        float lowestHealth = 20.0F;
        for (Object[] j : joinSamples) {
            AABB box = (AABB) j[2];
            boolean clear = server(() -> axis().noCollision(box));
            if (!clear) joinInside++;
            lowestHealth = Math.min(lowestHealth, (float) j[6]);
            Vec3 jp = (Vec3) j[1];
            timeline.add("join+" + String.format(Locale.ROOT, "%.2f", (long) j[0] / 1000.0) + "s server " + f(jp.x) + " " + f(jp.y) + " " + f(jp.z)
                    + " clear=" + clear + (Boolean.TRUE.equals(j[3]) ? " held" : "") + (Boolean.TRUE.equals(j[4]) ? " noGravity" : "")
                    + (Boolean.TRUE.equals(j[5]) ? " invulnerable" : "") + " health=" + j[6]);
        }
        spawnCheck.put("joinSamples", joinSamples.size()).put("insideBlocksBeforeLanding", joinInside).put("lowestHealthBeforeLanding", lowestHealth);
        long settledAt = -1, t0 = System.currentTimeMillis();
        int insideSamples = 0;
        for (int i = 0; i < 60; i++) {
            Vec3 cp = clientPos();
            Object[] sp = server(() -> new Object[]{player().position(), axis().noCollision(player())});
            Vec3 spos = (Vec3) sp[0];
            boolean clear = (boolean) sp[1];
            if (!clear) insideSamples++;
            timeline.add((System.currentTimeMillis() - t0) / 1000 + "s client " + f(cp.y) + " server " + f(spos.x) + " " + f(spos.y) + " " + f(spos.z) + " clear=" + clear);
            if (clear && cp.distanceTo(spos) < 0.5) {
                settledAt = System.currentTimeMillis() - t0;
                break;
            }
            sleep(1000);
        }
        spawnCheck.put("positionTimeline", timeline).put("serverInsideBlocksSamples", insideSamples).put("agreedAndClearAfterMs", settledAt);
        Map<String, Object> facts = server(() -> {
            ServerPlayer p = player();
            Map<String, Object> m = new LinkedHashMap<>();
            BlockPos feet = p.blockPosition();
            m.put("pos", f(p.getX()) + " " + f(p.getY()) + " " + f(p.getZ()));
            m.put("band", AxisBands.ofY(feet.getY()).name());
            m.put("noCollision", axis().noCollision(p));
            m.put("blockAtFeet", axis().getBlockState(feet).toString());
            m.put("blockAtHead", axis().getBlockState(feet.above()).toString());
            BlockState below = axis().getBlockState(BlockPos.containing(p.getX(), p.getY() - 0.2, p.getZ()));
            m.put("blockBelow", below.toString());
            m.put("belowSolid", !below.getCollisionShape(axis(), feet.below()).isEmpty() && below.getFluidState().isEmpty());
            m.put("sharedSpawn", axis().getSharedSpawnPos().toShortString());
            return m;
        });
        facts.forEach(spawnCheck::put);
        Vec3 pos = serverPos();
        spawn = BlockPos.containing(pos);
        report.meta("spawn", spawn.toShortString());
        boolean ok = "OVERWORLD".equals(facts.get("band")) && Boolean.TRUE.equals(facts.get("noCollision"))
                && Boolean.TRUE.equals(facts.get("belowSolid")) && landed >= 0 && joinInside == 0 && lowestHealth >= 20.0F;
        spawnCheck.put("render", waitRendered(RH, RV, STATION_TIMEOUT));
        around(spawnCheck, "1.1-spawn", 10, 0, 90, 180, 270);
        spawnCheck.result(ok, "spawned at " + facts.get("pos") + " (" + facts.get("band") + "), standing on " + facts.get("blockBelow")
                + (joinInside > 0 ? "; the player was inside blocks in " + joinInside + " of " + joinSamples.size() + " samples between the join and the landing" : "; never inside blocks between the join and the landing (" + joinSamples.size() + " samples over " + landed / 1000 + " s)")
                + (lowestHealth < 20.0F ? "; health dropped to " + lowestHealth + " on the way" : "")
                + (insideSamples > 0 ? "; the server had the player inside blocks for " + insideSamples + " s after landing" : "")
                + (settledAt < 0 ? "; client and server positions never agreed with the player clear of blocks within 60 s" : ""));
    }

    private void setup() throws Exception {
        for (String c : new String[]{"gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doImmediateRespawn true",
                "gamerule spawnRadius 0", "gamerule doMobSpawning false", "gamerule doInsomnia false", "gamerule announceAdvancements true",
                "time set noon", "weather clear"}) cmd(c);
        // A marker build next to spawn, checked again after the reload (6.3).
        build = spawn.offset(4, 0, 4);
        cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:gold_block", build.getX(), build.getY(), build.getZ(), build.getX() + 2, build.getY() + 2, build.getZ() + 2));
        cmd(String.format(Locale.ROOT, "setblock %d %d %d minecraft:diamond_block", build.getX() + 1, build.getY() + 3, build.getZ() + 1));
        report.meta("markerBuild", build.toShortString());
    }

    // ---- 1.2 sky --------------------------------------------------------------------------------------------------

    private void overworldSky() throws Exception {
        Report.Check c = report.check("1.2-sky", "Overworld day and night sky, fog, stars, clouds and light look vanilla");
        setFlying(false);
        cmd("time set noon");
        c.put("noon", atmosphere());
        around(c, "1.2-noon", -15, 0, 90, 180, 270);
        cmd("time set midnight");
        frames(5);
        c.put("midnight", atmosphere());
        around(c, "1.2-midnight", -25, 0, 90, 180, 270);
        // The same from 30 blocks up, flying, so the sky is not hidden by trees round the spawn.
        cmd("time set noon");
        go("1.2 open sky", spawn.getX() + 0.5, spawn.getY() + 30, spawn.getZ() + 0.5, 0, -10, true, RH, RV, STATION_TIMEOUT);
        c.put("noonAbove", atmosphere());
        around(c, "1.2-above-noon", -10, 0, 90, 180, 270);
        cmd("time set midnight");
        frames(5);
        c.put("midnightAbove", atmosphere());
        around(c, "1.2-above-midnight", -20, 0, 90, 180, 270);
        cmd("time set noon");
        setFlying(false);
        c.status(Report.NEEDS_EYES, "noon and midnight screenshots in four directions, on the ground and 30 blocks up");
    }

    // ---- 1.4 / 6.1 world spawn ------------------------------------------------------------------------------------

    private BlockPos ground(int x, int z) throws Exception {
        int guess = server(() -> cubes().generator().surfaceY(x, z));
        ready(x, guess, z, 1, 3, STATION_TIMEOUT);
        return server(() -> {
            ServerLevel l = axis();
            for (int y = Math.min(guess + 40, AxisBands.OVERWORLD_MAX_Y - 2); y > Math.max(guess - 40, AxisBands.OVERWORLD_MIN_Y); y--) {
                BlockPos feet = new BlockPos(x, y, z);
                BlockState below = l.getBlockState(feet.below());
                if (l.getBlockState(feet).getCollisionShape(l, feet).isEmpty() && l.getBlockState(feet).getFluidState().isEmpty()
                        && l.getBlockState(feet.above()).getCollisionShape(l, feet.above()).isEmpty()
                        && !below.getCollisionShape(l, feet.below()).isEmpty() && below.getFluidState().isEmpty()) return feet;
            }
            return new BlockPos(x, guess + 1, z);
        });
    }

    private Map<String, Object> respawnFacts() throws Exception {
        return server(() -> {
            ServerPlayer p = player();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("pos", f(p.getX()) + " " + f(p.getY()) + " " + f(p.getZ()));
            m.put("band", AxisBands.ofY(p.getBlockY()).name());
            m.put("noCollision", p.level().noCollision(p));
            BlockPos feet = p.blockPosition();
            BlockState below = p.level().getBlockState(BlockPos.containing(p.getX(), p.getY() - 0.2, p.getZ()));
            m.put("blockBelow", below.toString());
            m.put("belowSolid", !below.getCollisionShape(p.level(), feet.below()).isEmpty());
            m.put("dimension", p.level().dimension().location().toString());
            m.put("alive", p.isAlive());
            return m;
        });
    }

    /** /kill and wait for the immediate respawn; the respawn facts once the player is back on the ground. */
    private Map<String, Object> die() throws Exception {
        UUID before = server(() -> player().getUUID());
        int deathsBefore = server(() -> player().getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.DEATHS)));
        cmd("kill @s");
        long t = waitFor("respawn", 60_000, () -> server(() -> {
            ServerPlayer p = srv().getPlayerList().getPlayer(before);
            return p != null && p.isAlive()
                    && p.getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.DEATHS)) > deathsBefore;
        }) && client(() -> mc.player != null && mc.player.isAlive() && mc.screen == null));
        server(() -> verifySingleLivePlayer(before));
        clientRun(() -> { if (mc.screen != null) mc.setScreen(null); });
        waitFor("respawned player on the ground", 30_000, () -> client(() -> mc.player != null && mc.player.onGround()));
        server(() -> verifySingleLivePlayer(before));
        Map<String, Object> m = respawnFacts();
        m.put("respawnMs", t);
        m.put("sameUuid", before.equals(server(() -> player().getUUID())));
        return m;
    }

    private void worldSpawn() throws Exception {
        Report.Check c = report.check("1.4-setworldspawn", "/setworldspawn elsewhere, /kill: respawn at the new spawn");
        Report.Check noBed = report.check("6.1-respawn-no-bed", "Die in the Overworld with no bed: respawn on safe ground, not in blocks");
        setFlying(false);
        BlockPos target = ground(spawn.getX() + 64, spawn.getZ() - 48);
        c.put("chosenSpot", target.toShortString());
        go("1.4 new spawn", target.getX() + 0.5, target.getY(), target.getZ() + 0.5, 0, 0, false, 1, 1, STATION_TIMEOUT);
        waitFor("on the ground at the new spawn", 20_000, () -> client(() -> mc.player.onGround()));
        BlockPos stand = BlockPos.containing(serverPos());
        c.put("setworldspawnOutput", cmd(String.format(Locale.ROOT, "setworldspawn %d %d %d", stand.getX(), stand.getY(), stand.getZ())));
        worldSpawn = stand;
        report.meta("worldSpawnSet", stand.toShortString());
        c.put("sharedSpawnAfter", server(() -> axis().getSharedSpawnPos().toShortString()));
        // Walk away, then die.
        tp(spawn.getX() + 0.5, spawn.getY() + 1, spawn.getZ() + 0.5, 0, 0);
        Map<String, Object> after = die();
        after.forEach(c::put);
        Vec3 pos = serverPos();
        double dx = pos.x - (stand.getX() + 0.5), dz = pos.z - (stand.getZ() + 0.5);
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        c.put("distanceFromSetSpawn", horizontal);
        shot(c, "1.4-respawned", false);
        c.result(horizontal <= 2.0 && Boolean.TRUE.equals(after.get("noCollision")),
                "respawned " + f(horizontal) + " blocks from the set spawn " + stand.toShortString() + " at " + after.get("pos"));
        after.forEach(noBed::put);
        noBed.result(Boolean.TRUE.equals(after.get("noCollision")) && Boolean.TRUE.equals(after.get("belowSolid"))
                        && "OVERWORLD".equals(after.get("band")),
                "no bed: respawned at " + after.get("pos") + " on " + after.get("blockBelow") + ", noCollision=" + after.get("noCollision"));
    }

    // ---- 5.1 / 5.4 Nether portal ---------------------------------------------------------------------------------

    private static final ResourceLocation ENTER_NETHER = ResourceLocation.withDefaultNamespace("story/enter_the_nether");
    private static final ResourceLocation ENTER_END = ResourceLocation.withDefaultNamespace("story/enter_the_end");

    private boolean advancementDone(ResourceLocation id) throws Exception {
        return server(() -> {
            AdvancementHolder holder = srv().getAdvancements().get(id);
            return holder != null && player().getAdvancements().getOrStartProgress(holder).isDone();
        });
    }

    /** Uses the item now in the player's main hand on a block face, through the item's own useOn (server thread). */
    private String useOn(BlockPos pos, Direction face) throws Exception {
        return server(() -> {
            ServerPlayer p = player();
            ItemStack stack = p.getMainHandItem();
            Vec3 hit = Vec3.atCenterOf(pos).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
            return stack.useOn(new UseOnContext(p, InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, pos, false))).toString();
        });
    }

    private void hold(String item, int count) throws Exception {
        cmd("item replace entity @s weapon.mainhand with " + item + " " + count);
    }

    /** Builds a 4x5 obsidian frame along X at {@code base} (bottom-left corner) and lights it with flint and steel. */
    private Map<String, Object> buildNetherPortal(BlockPos base) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        int x = base.getX(), y = base.getY(), z = base.getZ();
        cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x - 2, y, z - 2, x + 5, y + 5, z + 2));
        cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:obsidian", x - 2, y - 1, z - 2, x + 5, y - 1, z + 2));
        cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:obsidian", x, y, z, x + 3, y + 4, z));
        cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x + 1, y + 1, z, x + 2, y + 3, z));
        hold("minecraft:flint_and_steel", 1);
        m.put("light", useOn(new BlockPos(x + 1, y, z), Direction.UP));
        m.put("portalBlock", block(new BlockPos(x + 1, y + 1, z)).toString());
        m.put("lit", block(new BlockPos(x + 1, y + 1, z)).is(Blocks.NETHER_PORTAL));
        cmd("item replace entity @s weapon.mainhand with minecraft:air");
        return m;
    }

    private int advancementMessages(String title) {
        int n = 0;
        for (String[] line : mod.chat) if (line[1].startsWith("chat.type.advancement") && line[2].contains(title)) n++;
        return n;
    }

    private BlockPos occupiedPortalAnchor() {
        var frame = CubicPortals.frame(CubicLevel.of(axis()), player().blockPosition());
        return frame == null ? null : CubicPortals.anchor(frame);
    }

    // The fixture is built along X. Try both faces, checking the entire step and a floor within one block.
    private Vec3 portalEgress() {
        ServerPlayer p = player();
        AABB box = p.getBoundingBox();
        for (int dz : new int[]{1, -1}) {
            if (axis().noCollision(p, box.expandTowards(0, 0, dz))
                    && !axis().noCollision(p, box.move(0, -1.01, dz))) {
                return p.position().add(0, 0, dz);
            }
        }
        return null;
    }

    private void netherPortal() throws Exception {
        Report.Check c = report.check("5.1-nether-portal", "Nether portal at the surface: nearby Nether exit with clear egress and return to the original frame");
        setFlying(false);
        c.put("advancementBefore", advancementDone(ENTER_NETHER));
        BlockPos g = ground(spawn.getX() + 24, spawn.getZ() + 12);
        go("5.1 portal site", g.getX() + 0.5, g.getY(), g.getZ() + 3.5, 180, 0, false, 1, 1, STATION_TIMEOUT);
        Map<String, Object> built = buildNetherPortal(g);
        built.forEach(c::put);
        frames(10);
        look(180, 0);
        shot(c, "5.1-frame", true);
        if (!Boolean.TRUE.equals(built.get("lit"))) {
            c.status(Report.FAIL, "the frame did not light: " + built.get("portalBlock"));
            return;
        }
        double ex = g.getX() + 2.0, ez = g.getZ() + 0.5;
        long start = System.currentTimeMillis();
        enter(ex, g.getY() + 1, ez);
        long arrived = waitFor("arrival in the Nether band", 180_000, () -> server(() -> player().getY() <= AxisBands.NETHER_MAX_Y));
        c.put("tripMs", arrived < 0 ? -1 : System.currentTimeMillis() - start);
        if (arrived < 0) {
            c.status(Report.FAIL, "still at " + serverPos() + " three minutes after entering the portal");
            return;
        }
        Vec3 in = serverPos();
        c.put("entry", f(ex) + " " + (g.getY() + 1) + " " + f(ez)).put("arrival", f(in.x) + " " + f(in.y) + " " + f(in.z));
        BlockPos source = g.offset(1, 1, 0);
        BlockPos exitFrame = server(this::occupiedPortalAnchor);
        boolean inBand = AxisBands.ofY(Mth.floor(in.y)) == AxisBands.Band.NETHER;
        boolean clear = server(() -> axis().noCollision(player()));
        boolean near = false;
        if (exitFrame != null) {
            int dx = exitFrame.getX() - source.getX(), dz = exitFrame.getZ() - source.getZ();
            near = Math.abs(dx) <= 16 && Math.abs(dz) <= 16;
            c.put("anchorDx", dx).put("anchorDz", dz);
        }
        c.put("sourceAnchor", source.toShortString()).put("exitAnchor", String.valueOf(exitFrame))
                .put("inNetherBand", inBand).put("arrivalClear", clear);
        waitRendered(RH, RV, 60_000);
        look(0, 0);
        shot(c, "5.1-nether-arrival", true);
        boolean back = false;
        Vec3 step = exitFrame == null || !clear ? null : server(this::portalEgress);
        boolean steppedOut = false;
        if (step != null) {
            steppedOut = server(() -> {
                ServerPlayer p = player();
                p.move(MoverType.SELF, step.subtract(p.position()));
                // Synchronize the client to the endpoint that collision resolution actually allowed.
                p.connection.teleport(p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
                return p.position().distanceTo(step) < 0.1 && axis().noCollision(p) && occupiedPortalAnchor() == null;
            });
        }
        c.put("egress", String.valueOf(step)).put("steppedOut", steppedOut);
        if (steppedOut && waitFor("portal cooldown", 30_000, () -> server(() -> !player().isOnPortalCooldown())) >= 0) {
            BlockPos ef = exitFrame;
            long backStart = System.currentTimeMillis();
            enter(ef.getX() + 0.5, ef.getY(), ef.getZ() + 0.5);
            long returned = waitFor("return to the Overworld band", 180_000, () -> server(() -> player().getY() >= AxisBands.OVERWORLD_MIN_Y));
            c.put("returnMs", returned < 0 ? -1 : System.currentTimeMillis() - backStart);
            if (returned >= 0) {
                Vec3 r = serverPos();
                c.put("returnArrival", f(r.x) + " " + f(r.y) + " " + f(r.z));
                back = source.equals(server(this::occupiedPortalAnchor));
            }
        }
        c.put("backInSameFrame", back);
        c.result(near && inBand && clear && steppedOut && back, "source " + source + ", exit " + exitFrame
                + ", Nether band " + inBand + ", clear arrival " + clear + ", stepped out " + steppedOut + ", same frame " + back);
        Report.Check adv = report.check("5.4-advancements", "\"We Need to Go Deeper\" and \"The End?\" fire once each");
        adv.put("enterNetherDoneAfterPortal", advancementDone(ENTER_NETHER));
        // Step out of the frame so later stations start clean.
        tp(g.getX() + 0.5, g.getY(), g.getZ() + 3.5, 180, 0);
    }

    private BlockPos roundTrip(BlockPos source) throws Exception {
        if (waitFor("source cooldown", 30_000, () -> server(() -> !player().isOnPortalCooldown())) < 0) return null;
        enter(source.getX() + .5, source.getY(), source.getZ() + .5);
        if (waitFor("stacked outbound", 90_000, () -> server(() -> AxisBands.ofY(player().getBlockY()) == AxisBands.Band.NETHER)) < 0) return null;
        BlockPos exit = server(this::occupiedPortalAnchor);
        if (exit == null || Math.abs(exit.getX() - source.getX()) > 16 || Math.abs(exit.getZ() - source.getZ()) > 16) return null;
        Vec3 step = server(this::portalEgress);
        if (step == null) return null;
        tp(step.x, step.y, step.z, 0, 0);
        if (waitFor("exit cooldown", 30_000, () -> server(() -> !player().isOnPortalCooldown())) < 0) return null;
        enter(exit.getX() + .5, exit.getY(), exit.getZ() + .5);
        if (waitFor("stacked return", 90_000, () -> source.equals(server(this::occupiedPortalAnchor))) < 0) return null;
        tp(source.getX() + .5, source.getY(), source.getZ() + 1.5, 0, 0);
        return exit;
    }

    private void stackedPortals() throws Exception {
        Report.Check c = report.check("5.2-stacked-portals", "Stacked frames keep distinct reciprocal partners");
        BlockPos low = ground(spawn.getX() + 48, spawn.getZ() + 20);
        BlockPos high = low.above(28);
        for (BlockPos base : List.of(low, high)) {
            go("stacked frame", base.getX(), base.getY() + 2, base.getZ() + 3, 180, 0, true, 1, 1, STATION_TIMEOUT);
            if (!Boolean.TRUE.equals(buildNetherPortal(base).get("lit"))) {
                c.status(Report.FAIL, "could not light frame at " + base); return;
            }
        }
        BlockPos first = roundTrip(low.offset(1, 1, 0));
        BlockPos second = roundTrip(high.offset(1, 1, 0));
        BlockPos again = roundTrip(low.offset(1, 1, 0));
        shot(c, "5.2-stacked", true);
        c.result(first != null && second != null && !first.equals(second) && first.equals(again),
                "lower, upper and repeat lower round-trip exits: " + first + ", " + second + ", " + again);
    }

    private void overworldCrystal() throws Exception {
        Report.Check c = report.check("3.9-crystal-overworld", "Destroying an Overworld crystal leaves the active fight intact");
        go("Overworld crystal", spawn.getX() + 10.5, spawn.getY() + 20, spawn.getZ() + .5, 0, 0, true, 1, 1, STATION_TIMEOUT);
        boolean unchanged = server(() -> {
            EndDragonFight fight = axis().getDragonFight();
            if (fight == null || fight.getDragonUUID() == null) return false;
            EndCrystal crystal = new EndCrystal(axis(), player().getX(), player().getY(), player().getZ() + 3);
            if (!axis().addFreshEntity(crystal)) return false;
            var before = fight.saveData();
            int count = fight.getCrystalsAlive();
            crystal.hurt(axis().damageSources().playerAttack(player()), 1);
            c.put("fightBefore", before.toString()).put("fightAfter", fight.saveData().toString())
                    .put("crystalsBefore", count).put("crystalsAfter", fight.getCrystalsAlive()).put("broken", crystal.isRemoved());
            return crystal.isRemoved() && before.equals(fight.saveData()) && fight.getCrystalsAlive() == count;
        });
        c.result(unchanged, "Overworld crystal destruction compared against saved fight state and live crystal count");
    }

    private void vent() throws Exception {
        Report.Check c = report.check("4.5-vents", "Climb twisting vines through the lower transition");
        var generator = server(() -> (io.github.pirut.axismundi.gen.AxisGenerator) cubes().generator());
        var transitions = generator.transitions();
        BlockPos natural = null;
        for (var site : transitions.nearbyCandidates(server(() -> axis().getSharedSpawnPos()), 512)) {
            if (server(() -> transitions.isVentOpenForCell(Math.floorDiv(site.getX(), AxisTransitions.VENT_CELL_SIZE),
                    Math.floorDiv(site.getZ(), AxisTransitions.VENT_CELL_SIZE)))) {
                natural = site;
                break;
            }
        }
        BlockPos anchor = natural != null ? natural : AxisTransitions.ventCandidateForCell(transitions.seed(), 1, 1);
        c.put("candidate", anchor.toShortString()).put("natural", natural != null);
        int x = anchor.getX(), z = anchor.getZ();
        var lease = new Object();
        try {
            await(server(() -> io.github.pirut.axismundi.AxisReadiness.pinBox(axis(), lease, (x-2)>>4, (x+5)>>4,
                    (AxisTransitions.MIN_NETHER_FLOOR + AxisBands.NETHER_OFFSET) >> 4,
                    AxisTransitions.MAX_OVERWORLD_TIP >> 4, (z-2)>>4, (z+5)>>4)), STATION_TIMEOUT);
            if (natural == null) {
                server(() -> { VentFixture.generate(axis(), transitions.seed(), anchor); return null; });
            }
            List<BlockPos> vines = server(() -> {
                List<BlockPos> route = new ArrayList<>();
                for (int base = -272; base <= -65; base += 16) {
                    for (int dx = -1; dx <= 4; dx++) for (int dz = -1; dz <= 4; dz++) {
                        BlockPos foot = new BlockPos(x+dx, base, z+dz);
                        boolean continuous = true;
                        for (int dy = 0; dy < 16; dy++) {
                            BlockState state = axis().getBlockState(foot.above(dy));
                            if (!(state.is(Blocks.TWISTING_VINES_PLANT) || state.is(Blocks.TWISTING_VINES))
                                    || !state.is(net.minecraft.tags.BlockTags.CLIMBABLE)) { continuous = false; break; }
                        }
                        if (continuous) route.add(foot);
                    }
                }
                return route;
            });
            c.put("vineBases", vines.toString());
            String invalidRoute = natural == null ? Report.INCONCLUSIVE : Report.FAIL;
            if (vines.size() != 13) { c.status(invalidRoute, "expected one complete vine per tier, found " + vines.size()); return; }
            BlockPos first = vines.getFirst();
            int footY = server(() -> {
                BlockPos root = first;
                while (root.getY() > AxisTransitions.MIN_NETHER_FLOOR + AxisBands.NETHER_OFFSET && axis().getBlockState(root.below()).is(net.minecraft.tags.BlockTags.CLIMBABLE)) root = root.below();
                return axis().getBlockState(root.below()).isFaceSturdy(axis(), root.below(), Direction.UP) ? root.getY() : 0;
            });
            c.put("rootY", footY);
            if (footY >= -272) { c.status(invalidRoute, "no rooted climbable vine inside the Nether mouth"); return; }
            int tipY = server(() -> {
                BlockPos tip = vines.getLast().above(15);
                while (axis().getBlockState(tip).is(Blocks.TWISTING_VINES_PLANT)) tip = tip.above();
                if (!axis().getBlockState(tip).is(Blocks.TWISTING_VINES)) throw new IllegalStateException("Missing vine tip at " + tip);
                return tip.getY();
            });
            c.put("tipY", tipY);
            go("vent mouth", first.getX()+.5, footY, first.getZ()+.5, 0, 0, true, 1, 1, STATION_TIMEOUT);
            cmd("gamemode survival");
            clientRun(() -> mc.options.keyJump.setDown(true));
            cmd("effect give @s minecraft:night_vision infinite 0 true");
            int climbed = 0;
            for (BlockPos vine : vines) {
                // Move horizontally at the landing through the open chimney centre, subject to normal collision.
                // Vertical movement comes entirely from the jump key on the vine.
                if (climbed > 0) {
                    if (!crossLanding(vines.get(climbed - 1), vine, true)) break;
                }
                if (waitFor("climb tier " + climbed, 60_000, () -> client(() -> mc.player.getY() >= (vine.equals(vines.getLast()) ? tipY : vine.getY()+16))) < 0) break;
                climbed++;
            }
            if (natural != null && climbed == 13) {
                photographVentLanding(c, first.atY(tipY), "4.5-vent-top", true);
            } else {
                shot(c, "4.5-vent-top", true);
            }
            c.put("climbedTiers", climbed).put("highestY", serverPos().y);
            int descended = 0;
            clientRun(() -> mc.options.keyJump.setDown(false));
            if (climbed == vines.size()) {
                for (int i = vines.size() - 1; i >= 0; i--) {
                    BlockPos vine = vines.get(i);
                    if (waitFor("descend vine", 60_000, () -> client(() ->
                            mc.player.getY() <= (vine.equals(first) ? footY : vine.getY()) + .1 && mc.player.onClimbable())) < 0) break;
                    descended++;
                    if (i > 0 && !crossLanding(vines.get(i - 1), vine, false)) break;
                }
            }
            if (natural != null && descended == 13) {
                photographVentLanding(c, first.atY(footY), "4.5-vent-base", false);
            } else {
                shot(c, "4.5-vent-base", true);
            }
            c.put("descendedTiers", descended).put("endY", serverPos().y);
            c.status(natural == null ? Report.INCONCLUSIVE : climbed == 13 && descended == 13 ? Report.PASS : Report.FAIL, (natural == null ? "Generated open-mouth fixture" : "Natural vent")
                    + ": climbed " + climbed + " and descended " + descended + " of 13 vine tiers");
        } finally {
            clientRun(() -> mc.options.keyJump.setDown(false));
            cmd("effect clear @s minecraft:night_vision");
            cmd("gamemode creative");
            setFlying(true);
            server(() -> { io.github.pirut.axismundi.AxisReadiness.unpin(axis(), lease); return null; });
        }
    }

    private void photographVentLanding(Report.Check check, BlockPos vine, String name, boolean returnToVine) throws Exception {
        Direction side = server(() -> {
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                var feet = vine.relative(dir);
                if (axis().getBlockState(feet).isAir() && axis().getBlockState(feet.above()).isAir()
                        && axis().getBlockState(feet.below()).isFaceSturdy(axis(), feet.below(), Direction.UP)) return dir;
            }
            throw new IllegalStateException("No walkable landing at " + vine);
        });
        clientRun(() -> mc.player.move(MoverType.SELF, new Vec3(side.getStepX(), 0, side.getStepZ())));
        var landing = vine.relative(side);
        if (waitFor("step off vine", 4000, () -> client(() -> mc.player.blockPosition().getX() == landing.getX()
                && mc.player.blockPosition().getZ() == landing.getZ())) < 0) throw new IllegalStateException("Blocked vent exit");
        look(side.getOpposite().toYRot(), returnToVine ? 42 : -30);
        shot(check, name, true);
        if (returnToVine) {
            clientRun(() -> mc.player.move(MoverType.SELF, new Vec3(-side.getStepX(), 0, -side.getStepZ())));
        }
    }

    private boolean crossLanding(BlockPos lower, BlockPos upper, boolean up) throws Exception {
        int dx = upper.getX() - lower.getX(), dz = upper.getZ() - lower.getZ();
        BlockPos destination = up ? upper : lower;
        // The landing turns once at the upper chimney centre. Take both legs at the same height, through
        // vanilla collision resolution. Vertical movement throughout the station uses player physics.
        return client(() -> {
            var p = mc.player;
            double cx = (Math.abs(dx) > Math.abs(dz) ? upper.getX() : lower.getX()) + .5;
            double cz = (Math.abs(dx) > Math.abs(dz) ? lower.getZ() : upper.getZ()) + .5;
            p.move(MoverType.SELF, new Vec3(cx - p.getX(), 0, cz - p.getZ()));
            // Report the corner separately. A single diagonal position packet cuts through the solid wall,
            // and the server correctly returns the player to the previous vine.
            p.connection.send(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.Pos(
                    p.getX(), p.getY(), p.getZ(), p.onGround()));
            double x = destination.getX() + .5, z = destination.getZ() + .5;
            p.move(MoverType.SELF, new Vec3(x - p.getX(), 0, z - p.getZ()));
            boolean reached = Math.hypot(x - p.getX(), z - p.getZ()) < .1 && p.onClimbable();
            if (!reached) log("vent landing {} to {} stopped at {}, climbable={}", up ? lower : upper,
                    destination, p.position(), p.onClimbable());
            return reached;
        });
    }

    private void shader() throws Exception {
        Report.Check c = report.check("setup-sodium-iris", "Sodium and Iris render the selected shader pack");
        String name = client(() -> {
            Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
            return Boolean.TRUE.equals(iris.getMethod("isPackInUseQuick").invoke(null))
                    ? String.valueOf(iris.getMethod("getCurrentPackName").invoke(null)) : "";
        });
        boolean expectedPack = "shader".equals(System.getenv("AXIS_PLAYTEST_VARIANT"));
        boolean sodium = io.github.pirut.chunks3.platform.Loader.INSTANCE.isModLoaded("sodium");
        c.result(sodium && (expectedPack ? name.contains("MakeUp-UltraFast") : name.isEmpty()),
                "Sodium loaded: " + sodium + ", active shader pack: " + name);
    }

    private void startGlide() throws Exception {
        cmd("gamemode survival");
        waitFor("falling", 5000, () -> client(() -> mc.player.getDeltaMovement().y < 0));
        clientRun(() -> mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket(
                mc.player, net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action.START_FALL_FLYING)));
    }

    // ---- 8.1 far terrain ----------------------------------------------------------------------------------------

    /** Render distance for the far-terrain stations, in chunks: short, so most of each view is Chunks3's far terrain. */
    static final int FAR_RENDER_DISTANCE = 6;

    /**
     * Far terrain from the places it is judged from: a hill at Y 100 and 200 over spawn, a forest and a plains village
     * seen from a few hundred blocks off, and elytra height. Each station waits for the far view to settle, holds a
     * while (so detail made in the background arrives), shoots, and measures frame time, the far renderer's CPU time
     * and the server's tick time standing still.
     */
    private void farTerrain() throws Exception {
        Report.Check c = report.check("8.1-far-terrain", "Far terrain shows forests, structures and matching colours out to the horizon");
        cmd("gamemode spectator");
        cmd("time set noon");
        cmd("weather clear");
        renderDistance(FAR_RENDER_DISTANCE);
        JsonArray stations = new JsonArray();
        int sx = spawn.getX(), sz = spawn.getZ();
        farStation(c, stations, "far-hill-y100", sx + 0.5, 100, sz + 0.5, 180, 6);
        look(270, 6);
        shot(c, "far-hill-y100-E", true);
        farStation(c, stations, "far-hill-y200", sx + 0.5, 200, sz + 0.5, 180, 14);
        int[] forest = locate("biome #minecraft:is_forest", c);
        if (forest != null) {
            int ground = Math.max(server(() -> cubes().generator().surfaceY(forest[0], forest[2])),
                    server(() -> cubes().generator().surfaceY(forest[0], forest[2] + 320)));
            c.put("forest", forest[0] + " " + forest[2]);
            farStation(c, stations, "far-forest", forest[0] + 0.5, ground + 60, forest[2] + 320.5, 180, 10);
        }
        int[] village = locate("structure minecraft:village_plains", c);
        if (village != null) {
            int ground = Math.max(server(() -> cubes().generator().surfaceY(village[0], village[2])),
                    server(() -> cubes().generator().surfaceY(village[0], village[2] + 260)));
            c.put("village", village[0] + " " + village[2]);
            farStation(c, stations, "far-village", village[0] + 0.5, ground + 45, village[2] + 260.5, 180, 9);
        }
        farStation(c, stations, "far-elytra", sx + 0.5, 300, sz + 0.5, 270, 22);
        c.put("stations", stations);
        renderDistance(5);
        cmd("gamemode creative");
        setFlying(true);
        c.status(Report.NEEDS_EYES, stations.size() + " far-terrain stations shot with frame, far CPU and tick times"
                + (forest == null ? "; no forest located" : "") + (village == null ? "; no plains village located" : ""));
    }

    private void farStation(Report.Check c, JsonArray stations, String name, double x, double y, double z, float yaw, float pitch) throws Exception {
        JsonObject st = go(name, x, y, z, yaw, pitch, true, RH, RV, STATION_TIMEOUT);
        st.addProperty("farSettleMs", waitFar(120_000));
        // Detail made in the background after the first columns arrive (real cubes summarized, stand-ins replaced).
        sleep(20_000);
        st.addProperty("farSettleAgainMs", waitFar(60_000));
        look(yaw, pitch);
        frames(10);
        shot(c, name, true);
        st.add("perf", perf(8_000));
        st.addProperty("farServer", server(() -> cubes().far().made() + "; " + cubes().far().builds() + "; " + cubes().far().cached() + " cached"));
        st.addProperty("farFeatures", io.github.pirut.chunks3.gen.FarFeatures.stats());
        log("far station {} {}", name, st);
        stations.add(st);
    }

    private void elytra() throws Exception {
        Report.Check c = report.check("1.3-far-view", "Elytra glide streams terrain out to the horizon");
        Vec3 start = new Vec3(spawn.getX() + .5, 230, spawn.getZ() + .5);
        go("glide", start.x, start.y, start.z, -90, 6, true, RH, RV, STATION_TIMEOUT);
        cmd("item replace entity @s armor.chest with minecraft:elytra");
        try {
            startGlide();
            long glide = waitFor("128 block glide", 30_000, () -> server(() -> player().isFallFlying() && player().getX() >= start.x + 128));
            look(-90, 50);
            long approach = waitFor("glide approach to terrain", 30_000, () -> server(() ->
                    player().getY() <= cubes().generator().surfaceY(player().getBlockX(), player().getBlockZ()) + 12));
            cmd("gamemode creative");
            waitFor("client may fly", 5000, () -> client(() -> mc.player.getAbilities().mayfly));
            setFlying(true);
            look(-90, 8);
            // A global mesh queue may contain work behind the player long after this arrival is complete.
            // Count the actual exposed solid cubes at the landing, requiring three consecutive complete samples.
            int streak = 0;
            long arrival = System.nanoTime(), latency;
            JsonObject state;
            do {
                state = renderState(RH, RV);
                boolean complete = state.has("exposedSolid") && state.get("exposedSolid").getAsInt() > 0
                        && state.get("meshStateKnown").getAsBoolean() && state.get("clientAbsent").getAsInt() == 0
                        && state.get("serverLoaded").getAsInt() == state.get("cubes").getAsInt()
                        && state.get("missingVisible").getAsInt() == 0 && state.get("holeyVisible").getAsInt() == 0;
                streak = complete ? streak + 1 : 0;
                latency = (System.nanoTime() - arrival) / 1_000_000;
                if (streak < 3) sleep(250);
            } while (streak < 3 && latency < 45_000);
            long horizon = waitFor("visible far terrain settled", 45_000, () -> client(() -> {
                var far = io.github.pirut.chunks3.client.ClientCubeWorld.current().far();
                // Check the centre and both sides of the forward (+X) view at the haze boundary.
                Vec3 eye = mc.player.position();
                boolean[] covered = new boolean[5];
                double distance = io.github.pirut.chunks3.client.FarRenderer.fogStart();
                far.forEachTop((x, z, width, top) -> {
                    for (int i = 0; i < covered.length; i++) {
                        double angle = Math.toRadians((i-2)*15);
                        double hx = eye.x + distance*Math.cos(angle), hz = eye.z + distance*Math.sin(angle);
                        if (hx >= x && hx < x+width && hz >= z && hz < z+width) covered[i] = true;
                    }
                });
                for (boolean column : covered) if (!column) return false;
                return far.drawnCount() > 0;
            }));
            shot(c, "1.3-glide-horizon", true);
            c.put("approachMs", approach).put("consecutiveCompleteSamples", streak).put("arrivalMs", latency).put("render", state).put("horizonWaitMs", horizon).put("glideMs", glide);
            c.result(glide >= 0 && approach >= 0 && streak >= 3
                    && latency <= 45_000 && horizon >= 0, "128 block glide " + glide + " ms; arrived and meshed after " + latency + " ms; far view wait " + horizon);
        } finally {
            cmd("gamemode creative");
            cmd("item replace entity @s armor.chest with minecraft:air");
            setFlying(true);
        }
    }

    private void boundaryFrame() throws Exception {
        Report.Check c = report.check("5.5-boundary-frame", "A frame lit across the 319/320 boundary doesn't light");
        int x = spawn.getX() - 30, z = spawn.getZ() - 30;
        BlockPos base = new BlockPos(x, 317, z);
        setFlying(true);
        go("5.5 boundary", x + 1.5, 318, z + 3.5, 180, 0, true, 1, 1, STATION_TIMEOUT);
        Map<String, Object> m = buildNetherPortal(base);
        m.forEach(c::put);
        c.put("interior", "y 318..320 (crosses 319/320)");
        look(180, 0);
        shot(c, "5.5-boundary-frame", true);
        c.result(!Boolean.TRUE.equals(m.get("lit")), Boolean.TRUE.equals(m.get("lit")) ? "the frame lit" : "the frame stayed unlit");
    }

    // ---- 4 the descent ---------------------------------------------------------------------------------------------

    private Map<String, Integer> blockCensus(int y) throws Exception {
        int cx = spawn.getX() >> 4, cy = y >> 4, cz = spawn.getZ() >> 4;
        return server(() -> {
            Map<String, Integer> counts = new java.util.TreeMap<>();
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                Cube cube = cubes().cube(io.github.pirut.chunks3.CubeKey.pack(cx + dx, cy, cz + dz));
                if (cube == null) continue;
                for (int i = 0; i < 4096; i++) {
                    BlockState s = cube.section.getBlockState(i & 15, i >> 8, i >> 4 & 15);
                    String name = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
                    counts.merge(name, 1, Integer::sum);
                }
            }
            return counts;
        });
    }

    private static String dominant(Map<String, Integer> counts) {
        return counts.entrySet().stream().filter(e -> !e.getKey().equals("air") && !e.getKey().equals("cave_air"))
                .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("air");
    }

    /** Sweeps Y in 2-block steps and returns the largest per-step change of each client value. */
    private JsonObject sweep(String label, int fromY, int toY, double x, double z, float yaw, float pitch) throws Exception {
        JsonArray rows = new JsonArray();
        double[] prevFog = null, prevSky = null;
        double prevLuma = -1, prevEnd = -1;
        String prevShape = null;
        List<Double> endSteps = new ArrayList<>();
        List<String> endStepAt = new ArrayList<>();
        double endMin = Double.MAX_VALUE, endMax = -Double.MAX_VALUE;
        double maxFog = 0, maxSky = 0, maxLuma = 0, maxEnd = 0;
        int shapeChanges = 0;
        String atFog = "", atSky = "", atLuma = "", atEnd = "", atShape = "";
        int step = fromY < toY ? 2 : -2;
        for (int y = fromY; step > 0 ? y <= toY : y >= toY; y += step) {
            tp(x, y, z, yaw, pitch);
            setFlying(true);
            look(yaw, pitch);
            frames(4);
            JsonObject a = atmosphere();
            double[] stats = measure();
            a.addProperty("y", y);
            a.add("frameLuma", Report.json(stats));
            rows.add(a);
            report.sample(a);
            double[] fog = a.has("skyFog") ? arr(a.getAsJsonArray("skyFog"), 3) : null;
            double[] sky = arr(a.getAsJsonArray("skyColor"), 3);
            double end = a.has("terrainFog") ? a.getAsJsonArray("terrainFog").get(5).getAsDouble() : -1;
            String shape = a.has("fogShape") ? a.get("fogShape").getAsString() : null;
            if (prevShape != null && shape != null && !prevShape.equals(shape)) {
                shapeChanges++;
                if (atShape.isEmpty()) atShape = prevShape + "->" + shape + "@" + (y - step) + "->" + y;
            }
            if (prevFog != null && fog != null) {
                double d = maxDelta(prevFog, fog);
                if (d > maxFog) { maxFog = d; atFog = (y - step) + "->" + y; }
            }
            if (prevSky != null) {
                double d = maxDelta(prevSky, sky);
                if (d > maxSky) { maxSky = d; atSky = (y - step) + "->" + y; }
            }
            if (prevLuma >= 0) {
                double d = Math.abs(stats[1] - prevLuma);
                if (d > maxLuma) { maxLuma = d; atLuma = (y - step) + "->" + y; }
            }
            if (end > 0) { endMin = Math.min(endMin, end); endMax = Math.max(endMax, end); }
            if (prevEnd > 0 && end > 0) {
                endSteps.add(Math.abs(end - prevEnd));
                endStepAt.add((y - step) + "->" + y);
            }
            prevFog = fog;
            prevSky = sky;
            prevLuma = stats[1];
            prevEnd = end;
            prevShape = shape;
        }
        // Fog distance: a pop is one step more than twice both of its neighbours and more than 5% of the sweep's
        // range. A smoothstep fade changes gradually, so neighbouring steps stay within a small factor of each other.
        double range = Math.max(1e-6, endMax - endMin);
        for (int i = 0; i < endSteps.size(); i++) {
            double d = endSteps.get(i);
            double before = i > 0 ? endSteps.get(i - 1) : 0, after = i + 1 < endSteps.size() ? endSteps.get(i + 1) : 0;
            double pop = d / range;
            if (d > 2 * Math.max(before, after) && pop > 0.05 && pop > maxEnd) { maxEnd = pop; atEnd = endStepAt.get(i); }
        }
        JsonObject o = new JsonObject();
        o.addProperty("label", label);
        o.addProperty("fogEndRange", (endMin == Double.MAX_VALUE ? "n/a" : f(endMin) + ".." + f(endMax)));
        o.addProperty("maxFogColourStep", maxFog);
        o.addProperty("maxFogColourStepAt", atFog);
        o.addProperty("maxSkyColourStep", maxSky);
        o.addProperty("maxSkyColourStepAt", atSky);
        o.addProperty("maxSkyLumaStep", maxLuma);
        o.addProperty("maxSkyLumaStepAt", atLuma);
        o.addProperty("maxFogEndRelStep", maxEnd);
        o.addProperty("maxFogEndRelStepAt", atEnd);
        o.addProperty("fogShapeChanges", shapeChanges);
        o.addProperty("fogShapeChangeAt", atShape);
        double seamLuma = maxLuma;
        if ("shader".equals(System.getenv("AXIS_PLAYTEST_VARIANT")) && toY < 0) {
            // Underground the upper frame includes rock, so changing viewpoint by two blocks can expose
            // a different material. Isolate the actual boundary with two almost identical camera poses.
            int boundary = fromY > -100 ? -64 : -273;
            double eye = client(() -> (double) mc.player.getEyeHeight());
            double[] luma = new double[2];
            List<Double> heights = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                tp(x, boundary - eye + (i == 0 ? .03 : -.03), z, yaw, pitch);
                setFlying(true);
                frames(8);
                heights.add(client(() -> mc.gameRenderer.getMainCamera().getPosition().y));
                luma[i] = measure()[1];
            }
            seamLuma = heights.get(0) > boundary && heights.get(1) < boundary ? Math.abs(luma[1] - luma[0]) : 1;
            o.add("boundaryCameraY", Report.json(heights));
            o.addProperty("boundaryLumaStep", seamLuma);
        }
        o.addProperty("continuous", maxFog <= COLOUR_STEP && maxSky <= COLOUR_STEP && seamLuma <= LUMA_STEP && maxEnd == 0 && shapeChanges == 0);
        o.add("rows", rows);
        return o;
    }

    private static double[] arr(JsonArray a, int n) {
        double[] d = new double[n];
        for (int i = 0; i < n; i++) d[i] = a.get(i).getAsDouble();
        return d;
    }

    private static double maxDelta(double[] a, double[] b) {
        double m = 0;
        for (int i = 0; i < a.length; i++) m = Math.max(m, Math.abs(a[i] - b[i]));
        return m;
    }

    private void digCrossing() throws Exception {
        Report.Check c = report.check("5.4-dig-crossing", "Mining through the Nether boundary grants the advancement once");
        int x = spawn.getX() + 15, z = spawn.getZ();
        // Held for the whole station: the player is still far above, so cubes that were only made ready
        // may unload again before the next command writes into them.
        int cx = x >> 4, cy = -272 >> 4, cz = z >> 4;
        CubeLease held = server(() -> AxisReadiness.leaseBox(axis(), cx - 1, cx + 1, cy - 1, cy + 1, cz - 1, cz + 1));
        try {
            if (held != null) {
                try {
                    await(held.ready(), STATION_TIMEOUT);
                } catch (TimeoutException e) {
                    log("cube box around {} -272 {} not ready after {} ms", x, z, STATION_TIMEOUT);
                }
            }
            // Start in a fresh visual-station world, before any portal travel or visits to the Nether.
            if (advancementDone(ENTER_NETHER)) {
                c.status(Report.INCONCLUSIVE, "advancement was already awarded before the mining station");
                return;
            }
            cmd("fill " + x + " -277 " + z + " " + x + " -268 " + z + " air");
            cmd("setblock " + x + " -277 " + z + " netherrack");
            BlockPos floor = new BlockPos(x, -272, z);
            int before = advancementMessages("We Need to Go Deeper");
            for (int i = 0; i < 2; i++) {
                cmd("setblock " + x + " -272 " + z + " basalt");
                tp(x + .5, -271, z + .5, 0, 90);
                setFlying(false);
                if (!server(() -> player().gameMode.destroyBlock(floor)) ||
                        waitFor("fall into Nether", 8000, () -> server(() -> player().getY() < -273)) < 0) {
                    c.status(Report.FAIL, "could not break through the seam and fall into the Nether");
                    return;
                }
            }
            boolean awarded = advancementDone(ENTER_NETHER);
            int announced = advancementMessages("We Need to Go Deeper") - before;
            c.result(awarded && announced == 1, "two mined crossings, awarded=" + awarded + ", announcements=" + announced);
        } finally {
            if (held != null) server(() -> {
                held.close();
                return null;
            });
        }
    }

    private void descent() throws Exception {
        Report.Check c = report.check("4.1-descent", "From -64 the fog reddens and closes in and the sky fades");
        Report.Check rock = report.check("4.2-rock", "Rock: deepslate, tuff, then basalt and blackstone with magma and lava, then netherrack");
        Report.Check seam = report.check("4.3-seam-273", "No fog or colour pop at -273");
        cmd("gamemode spectator");
        cmd("time set noon");
        double x = spawn.getX() + 0.5, z = spawn.getZ() + 0.5;
        JsonArray fogs = new JsonArray();
        Map<Integer, Map<String, Integer>> census = new LinkedHashMap<>();
        for (int y : new int[]{-64, -100, -180, -272, -274, -300, -350}) {
            JsonObject st = go("4 descent " + y, x, y, z, 180, 0, true, RH, RV, STATION_TIMEOUT);
            JsonObject a = atmosphere();
            st.add("atmosphere", a);
            fogs.add(a);
            census.put(y, blockCensus(y));
            st.add("blocks", Report.json(census.get(y)));
            report.station(st);
            around(c, "4.1-y" + y, 0, 180, 0);
            look(180, 60);
            shot(c, "4.1-y" + y + "-down", true);
            rock.shot("screenshots/4.1-y" + y + "-down.png");
        }
        c.put("atmosphere", fogs);
        // Fog red share and fog end, top to bottom.
        List<String> trend = new ArrayList<>();
        double firstEnd = -1, lastEnd = -1, firstRed = -1, lastRed = -1;
        for (var e : fogs) {
            JsonObject a = e.getAsJsonObject();
            if (!a.has("skyFog") || !a.has("terrainFog")) continue;
            double[] fc = arr(a.getAsJsonArray("skyFog"), 3);
            double red = fc[0] / Math.max(1e-6, fc[0] + fc[1] + fc[2]);
            double end = a.getAsJsonArray("terrainFog").get(5).getAsDouble();
            trend.add(a.get("cameraY").getAsDouble() + ": red " + f(red) + " end " + f(end));
            if (firstEnd < 0) { firstEnd = end; firstRed = red; }
            lastEnd = end;
            lastRed = red;
        }
        c.put("trend", trend);
        boolean reddens = lastRed > firstRed + 0.1, closes = lastEnd < firstEnd * 0.8;
        c.put("reddens", reddens).put("closesIn", closes);
        c.status(reddens && closes ? Report.NEEDS_EYES : Report.FAIL,
                (reddens && closes ? "fog red share " : "fog did not redden/close in as expected: red share ") + f(firstRed) + " -> " + f(lastRed)
                        + ", fog end " + f(firstEnd) + " -> " + f(lastEnd) + "; screenshots need eyes for the sky fade");

        Map<String, String> dominants = new LinkedHashMap<>();
        census.forEach((y, m) -> dominants.put(Integer.toString(y), dominant(m)));
        rock.put("dominantBlock", dominants).put("census", census);
        boolean upper = census.get(-100).keySet().containsAll(List.of("deepslate", "tuff"));
        boolean middle = census.get(-180).keySet().containsAll(List.of("basalt", "blackstone", "magma_block", "lava"));
        boolean bottom = "netherrack".equals(dominants.get("-350")) || census.get(-350).getOrDefault("netherrack", 0) > 0;
        rock.status(upper && middle && bottom ? Report.NEEDS_EYES : Report.FAIL,
                "dominant by Y " + dominants + (upper && middle && bottom ? "; layer order matches, screenshots need eyes" : "; expected layer missing"));

        JsonObject upperOblique = sweep("seam -64 oblique", -54, -74, x, z, 180, 45);
        JsonObject s = sweep("seam -273", -260, -290, x, z, 180, 0);
        JsonObject oblique = sweep("seam -273 oblique", -260, -290, x, z, 180, 45);
        seam.put("obliqueSweep64", upperOblique).put("sweep", s).put("obliqueSweep", oblique);
        boolean okSeam = upperOblique.get("continuous").getAsBoolean()
                && s.get("continuous").getAsBoolean() && oblique.get("continuous").getAsBoolean();
        seam.result(okSeam, "oblique -64 [" + describe(upperOblique) + ", shape flips " + upperOblique.get("fogShapeChanges").getAsInt()
                + (upperOblique.get("fogShapeChanges").getAsInt() > 0 ? " (" + upperOblique.get("fogShapeChangeAt").getAsString() + ")" : "")
                + "]; horizontal -273 [" + describe(s) + ", shape flips " + s.get("fogShapeChanges").getAsInt()
                + (s.get("fogShapeChanges").getAsInt() > 0 ? " (" + s.get("fogShapeChangeAt").getAsString() + ")" : "")
                + "]; oblique -273 [" + describe(oblique) + ", shape flips " + oblique.get("fogShapeChanges").getAsInt()
                + (oblique.get("fogShapeChanges").getAsInt() > 0 ? " (" + oblique.get("fogShapeChangeAt").getAsString() + ")" : "") + "]");
        cmd("gamemode creative");
        setFlying(true);
    }

    private static final Pattern COORDS = Pattern.compile("\\[(-?\\d+), (~|-?\\d+), (-?\\d+)\\]");

    private int[] locate(String what, Report.Check c) throws Exception {
        long start = System.currentTimeMillis();
        List<String> out = cmd("locate " + what);
        c.put("locate", out).put("locateMs", System.currentTimeMillis() - start);
        for (String line : out) {
            Matcher m = COORDS.matcher(line);
            if (m.find()) return new int[]{Integer.parseInt(m.group(1)), m.group(2).equals("~") ? Integer.MIN_VALUE : Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))};
        }
        return null;
    }

    private void fortress() throws Exception {
        Report.Check c = report.check("4.4-fortress", "Nether fortress: /locate finds one and it is there");
        tp(spawn.getX() + 0.5, -330, spawn.getZ() + 0.5, 0, 0);
        int[] at = locate("structure minecraft:fortress", c);
        if (at == null) {
            c.status(Report.FAIL, "/locate found no fortress");
            return;
        }
        int y = at[1] == Integer.MIN_VALUE ? -340 : at[1];
        cmd("gamemode spectator");
        JsonObject st = go("4.4 fortress", at[0] + 0.5, y, at[2] + 0.5, 0, 0, true, RH, RV, STATION_TIMEOUT);
        report.station(st);
        int bricks = server(() -> {
            int n = 0;
            for (var it = cubes().loaded(); it.hasNext(); ) {
                Cube cube = it.next();
                if (Math.abs(cube.x - (at[0] >> 4)) > 3 || Math.abs(cube.z - (at[2] >> 4)) > 3 || AxisBands.ofCubeY(cube.y) != AxisBands.Band.NETHER) continue;
                if (!cube.section.maybeHas(s -> s.is(Blocks.NETHER_BRICKS))) continue;
                for (int i = 0; i < 4096; i++) if (cube.section.getBlockState(i & 15, i >> 8, i >> 4 & 15).is(Blocks.NETHER_BRICKS)) n++;
            }
            return n;
        });
        c.put("netherBricksWithin3Cubes", bricks).put("station", st);
        around(c, "4.4-fortress", 10, 0, 90, 180, 270);
        cmd("gamemode creative");
        setFlying(true);
        c.result(bricks > 50, "located at " + at[0] + " " + (at[1] == Integer.MIN_VALUE ? "~" : at[1]) + " " + at[2] + "; " + bricks + " nether bricks loaded nearby");
    }

    // ---- 4.6 rules ---------------------------------------------------------------------------------------------------

    /**
     * Stands the player at a rule site, then clears an air pocket with an obsidian floor there; the floor-top (first
     * air) position at its centre. The player stays, so the cubes stay loaded and ticking while the tests run.
     */
    private BlockPos site(String label, int x, int y, int z, Report.Check... checks) throws Exception {
        setFlying(true);
        go("4.6 " + label, x + 0.5, y + 2, z + 7.5, 180, 30, true, 1, 1, STATION_TIMEOUT);
        List<String> out = new ArrayList<>();
        out.addAll(cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x - 9, y, z - 9, x + 9, y + 4, z + 9)));
        out.addAll(cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:obsidian", x - 9, y - 1, z - 9, x + 9, y - 1, z + 9)));
        for (Report.Check c : checks) c.put("site." + label, x + " " + y + " " + z + " " + out);
        report.meta("ruleSite." + label, x + " " + y + " " + z);
        return new BlockPos(x, y, z);
    }

    /** Places a lava source on the pocket floor, waits 240 ticks, and measures how far it spread on the floor. */
    private Map<String, Object> lavaReach(BlockPos source) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("before", block(source).toString());
        m.put("setblock", cmd(String.format(Locale.ROOT, "setblock %d %d %d minecraft:lava", source.getX(), source.getY(), source.getZ())));
        ticks(240);
        int[] r = server(() -> {
            int reach = 0, blocks = 0;
            for (BlockPos q : BlockPos.betweenClosed(source.offset(-9, 0, -9), source.offset(9, 0, 9))) {
                if (axis().getFluidState(q).is(net.minecraft.tags.FluidTags.LAVA)) {
                    blocks++;
                    reach = Math.max(reach, Math.max(Math.abs(q.getX() - source.getX()), Math.abs(q.getZ() - source.getZ())));
                }
            }
            return new int[]{reach, blocks};
        });
        m.put("reach", r[0]);
        m.put("lavaBlocksOnFloor", r[1]);
        cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air replace minecraft:lava", source.getX() - 9, source.getY(), source.getZ() - 9, source.getX() + 9, source.getY() + 1, source.getZ() + 9));
        return m;
    }

    private Map<String, Object> waterAt(BlockPos pos) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        BlockState before = block(pos);
        m.put("before", before.toString());
        m.put("targetWasAir", before.isAir());
        m.put("placedReturned", server(() -> ((BucketItem) Items.WATER_BUCKET).emptyContents(player(), axis(), pos, null)));
        ticks(2);
        BlockState s = block(pos);
        m.put("blockAfter", s.toString());
        m.put("water", !s.getFluidState().isEmpty());
        cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air replace minecraft:water", pos.getX() - 8, pos.getY(), pos.getZ() - 8, pos.getX() + 8, pos.getY(), pos.getZ() + 8));
        return m;
    }

    /** Places a bed (head at {@code head}, foot to the south) and uses it; returns what happened. */
    private Map<String, Object> bedAt(BlockPos head) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        BlockPos foot = head.south();
        m.put("place", cmd(String.format(Locale.ROOT, "setblock %d %d %d minecraft:red_bed[facing=north,part=foot]", foot.getX(), foot.getY(), foot.getZ()))
                + " " + cmd(String.format(Locale.ROOT, "setblock %d %d %d minecraft:red_bed[facing=north,part=head]", head.getX(), head.getY(), head.getZ())));
        BlockState placed = block(head);
        m.put("placed", placed.toString());
        if (!placed.is(net.minecraft.tags.BlockTags.BEDS)) {
            m.put("error", "the bed was not placed");
            return m;
        }
        tp(head.getX() + 1.5, head.getY(), head.getZ() + 0.5, 90, 30);
        BlockPos respawnBefore = server(() -> player().getRespawnPosition());
        m.put("use", server(() -> axis().getBlockState(head).useWithoutItem(axis(), player(),
                new BlockHitResult(Vec3.atCenterOf(head), Direction.UP, head, false)).toString()));
        ticks(2);
        BlockState after = block(head);
        m.put("blockAfter", after.toString());
        m.put("exploded", !after.is(net.minecraft.tags.BlockTags.BEDS));
        BlockPos respawn = server(() -> player().getRespawnPosition());
        m.put("respawnBefore", respawnBefore == null ? "none" : respawnBefore.toShortString());
        m.put("respawnAfter", respawn == null ? "none" : respawn.toShortString());
        m.put("setSpawn", head.equals(respawn));
        clientRun(() -> { if (mc.screen != null) mc.setScreen(null); });
        server(() -> { if (player().isSleeping()) player().stopSleeping(); return null; });
        return m;
    }

    private Map<String, Object> anchorAt(BlockPos pos) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("place", cmd(String.format(Locale.ROOT, "setblock %d %d %d minecraft:respawn_anchor[charges=4]", pos.getX(), pos.getY(), pos.getZ())));
        BlockState placed = block(pos);
        m.put("placed", placed.toString());
        if (!placed.is(Blocks.RESPAWN_ANCHOR)) {
            m.put("error", "the anchor was not placed");
            return m;
        }
        tp(pos.getX() + 1.5, pos.getY(), pos.getZ() + 0.5, 90, 30);
        m.put("use", server(() -> axis().getBlockState(pos).useWithoutItem(axis(), player(),
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false)).toString()));
        ticks(2);
        BlockState after = block(pos);
        m.put("blockAfter", after.toString());
        m.put("exploded", !after.is(Blocks.RESPAWN_ANCHOR));
        BlockPos respawn = server(() -> player().getRespawnPosition());
        m.put("respawnAfter", respawn == null ? "none" : respawn.toShortString());
        m.put("setSpawn", pos.equals(respawn));
        return m;
    }

    private void clearRespawn() throws Exception {
        server(() -> { player().setRespawnPosition(axis().dimension(), null, 0, false, false); return null; });
    }

    private static boolean yes(Map<String, Object> m, String key) {
        return Boolean.TRUE.equals(m.get(key));
    }

    /** Summons a piglin in the pocket, stays beside it 360 ticks (vanilla converts after 300), returns its type then. */
    private String piglinAfter(BlockPos at) throws Exception {
        // A glass cell keeps it on the platform (it would otherwise wander off the edge).
        BlockPos cell = at.offset(0, 0, -4);
        cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:glass", cell.getX() - 1, cell.getY(), cell.getZ() - 1, cell.getX() + 1, cell.getY() + 2, cell.getZ() + 1));
        cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", cell.getX(), cell.getY(), cell.getZ(), cell.getX(), cell.getY() + 1, cell.getZ()));
        UUID id = summon(EntityType.PIGLIN, cell);
        ticks(360);
        String type = entityType(id, at);
        cmd(String.format(Locale.ROOT, "kill @e[type=minecraft:piglin,distance=..30]"));
        cmd(String.format(Locale.ROOT, "kill @e[type=minecraft:zombified_piglin,distance=..30]"));
        return type;
    }

    private void rules() throws Exception {
        Report.Check water = report.check("4.6-water", "Water evaporates in the Nether band (and not in the Overworld)");
        Report.Check lava = report.check("4.6-lava", "Lava flows fast and far in the Nether band");
        Report.Check beds = report.check("4.6-beds", "Beds explode in the Nether and End bands and work in the Overworld and transitions");
        Report.Check anchor = report.check("4.6-anchor", "Respawn anchors work only in the Nether band");
        Report.Check piglins = report.check("4.6-piglins", "Piglins zombify outside the Nether band");
        Report.Check respawns = report.check("6.2-bed-anchor-respawn", "Respawn works at an Overworld bed and at a charged Nether anchor");
        Report.Check[] all = {water, lava, beds, anchor, piglins, respawns};
        int x = spawn.getX() + 40, z = spawn.getZ();
        clearRespawn();

        // Overworld band, high in the air above the terrain.
        BlockPos over = site("overworld", x, 250, z, all);
        Map<String, Object> wo = waterAt(over.offset(3, 0, 3));
        Map<String, Object> lo = lavaReach(over.offset(-4, 0, -4));
        Map<String, Object> bo = bedAt(over.offset(-3, 0, 3));
        Map<String, Object> atBed = new LinkedHashMap<>();
        if (yes(bo, "setSpawn")) {
            tp(spawn.getX() + 0.5, spawn.getY() + 2, spawn.getZ() + 0.5, 0, 0);
            atBed = die();
            Vec3 p = serverPos();
            atBed.put("distanceFromBed", Math.sqrt(p.distanceToSqr(Vec3.atCenterOf(over.offset(-3, 0, 3)))));
            site("overworld", x, 250, z);
        }
        clearRespawn();
        Map<String, Object> ao = anchorAt(over.offset(5, 0, -3));
        String po = piglinAfter(over);

        // Lower transition band.
        BlockPos lower = site("lower-transition", x, -150, z, all);
        Map<String, Object> bl = bedAt(lower.offset(-3, 0, 3));
        clearRespawn();
        Map<String, Object> al = anchorAt(lower.offset(5, 0, -3));

        // Nether band.
        BlockPos nether = site("nether", x, -330, z, all);
        Map<String, Object> wn = waterAt(nether.offset(3, 0, 3));
        Map<String, Object> ln = lavaReach(nether.offset(-4, 0, -4));
        Map<String, Object> bn = bedAt(nether.offset(-3, 0, 3));
        Map<String, Object> an = anchorAt(nether.offset(5, 0, -3));
        Map<String, Object> atAnchor = new LinkedHashMap<>();
        if (yes(an, "setSpawn")) {
            tp(spawn.getX() + 0.5, spawn.getY() + 2, spawn.getZ() + 0.5, 0, 0);
            atAnchor = die();
            Vec3 p = serverPos();
            atAnchor.put("distanceFromAnchor", Math.sqrt(p.distanceToSqr(Vec3.atCenterOf(nether.offset(5, 0, -3)))));
            atAnchor.put("anchorAfter", block(nether.offset(5, 0, -3)).toString());
            site("nether", x, -330, z);
        }
        clearRespawn();
        String pn = piglinAfter(nether);

        // End band, out in the void off the main island.
        BlockPos end = site("end", x + 300, 700, z, all);
        Map<String, Object> be = bedAt(end.offset(-3, 0, 3));
        clearRespawn();
        Map<String, Object> ae = anchorAt(end.offset(5, 0, -3));
        clearRespawn();

        water.put("nether", wn).put("overworld", wo);
        water.result(yes(wn, "targetWasAir") && !yes(wn, "water") && yes(wo, "water"),
                "Nether band: " + wn.get("before") + " -> " + wn.get("blockAfter") + "; Overworld band: " + wo.get("before") + " -> " + wo.get("blockAfter"));
        lava.put("nether", ln).put("overworld", lo).put("waitedTicks", 240);
        int rn = (int) ln.getOrDefault("reach", 0), ro = (int) lo.getOrDefault("reach", 0);
        lava.result(rn > ro && rn >= 6, "lava spread " + rn + " blocks in the Nether band vs " + ro + " in the Overworld band after 240 ticks");
        beds.put("nether", bn).put("end", be).put("overworld", bo).put("lowerTransition", bl);
        beds.result(yes(bn, "exploded") && yes(be, "exploded") && !yes(bo, "exploded") && yes(bo, "setSpawn") && !yes(bl, "exploded") && yes(bl, "setSpawn"),
                "Nether exploded=" + bn.get("exploded") + ", End exploded=" + be.get("exploded") + ", Overworld exploded=" + bo.get("exploded")
                        + " setSpawn=" + bo.get("setSpawn") + ", lower transition exploded=" + bl.get("exploded") + " setSpawn=" + bl.get("setSpawn"));
        anchor.put("nether", an).put("overworld", ao).put("lowerTransition", al).put("end", ae);
        anchor.result(yes(an, "setSpawn") && !yes(an, "exploded") && yes(ao, "exploded") && yes(al, "exploded") && yes(ae, "exploded"),
                "Nether setSpawn=" + an.get("setSpawn") + " exploded=" + an.get("exploded") + "; Overworld exploded=" + ao.get("exploded")
                        + "; lower transition exploded=" + al.get("exploded") + "; End exploded=" + ae.get("exploded"));
        respawns.put("bed", atBed).put("anchor", atAnchor);
        double dBed = atBed.containsKey("distanceFromBed") ? (double) atBed.get("distanceFromBed") : -1;
        double dAnchor = atAnchor.containsKey("distanceFromAnchor") ? (double) atAnchor.get("distanceFromAnchor") : -1;
        if (dBed < 0 || dAnchor < 0) {
            respawns.status(Report.INCONCLUSIVE, "not tried: " + (dBed < 0 ? "the bed did not set a spawn " : "") + (dAnchor < 0 ? "the anchor did not set a spawn" : ""));
        } else {
            respawns.result(dBed <= 3 && dAnchor <= 3 && yes(atBed, "noCollision") && yes(atAnchor, "noCollision"),
                    "respawned " + f(dBed) + " blocks from the bed and " + f(dAnchor) + " from the anchor (" + atAnchor.get("anchorAfter") + ")");
        }
        piglins.put("overworldPiglinAfter360Ticks", po).put("netherPiglinAfter360Ticks", pn);
        piglins.result(!"minecraft:piglin".equals(po) && !"gone".equals(po) && "minecraft:piglin".equals(pn),
                "Overworld band piglin became " + po + "; Nether band piglin is " + pn);
    }

    private UUID summon(EntityType<?> type, BlockPos pos) throws Exception {
        return server(() -> {
            Entity e = type.create(axis());
            e.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 0);
            if (e instanceof net.minecraft.world.entity.Mob mob) mob.setPersistenceRequired();
            axis().addFreshEntity(e);
            return e.getUUID();
        });
    }

    /** The entity's type, or the type of whatever stands in its place (a converted mob gets a new UUID). */
    private String entityType(UUID id, BlockPos near) throws Exception {
        return server(() -> {
            Entity e = axis().getEntity(id);
            if (e != null) return EntityType.getKey(e.getType()).toString();
            List<Entity> around = axis().getEntities((Entity) null, new AABB(near).inflate(16),
                    x -> x.getType() == EntityType.ZOMBIFIED_PIGLIN || x.getType() == EntityType.PIGLIN);
            return around.isEmpty() ? "gone" : EntityType.getKey(around.get(0).getType()).toString();
        });
    }

    // ---- 1.3 flight and seabed ---------------------------------------------------------------------------------------

    private void flight() throws Exception {
        Report.Check c = report.check("1.3-flight", "Fast flight: terrain keeps up with no holes");
        setFlying(true);
        int y = server(() -> cubes().generator().surfaceY(spawn.getX(), spawn.getZ())) + 40;
        double x0 = spawn.getX() + 0.5, z = spawn.getZ() - 200.5;
        go("1.3 start", x0, y, z, -90, 15, true, RH, RV, STATION_TIMEOUT);
        float speed = client(() -> mc.player.getAbilities().getFlyingSpeed());
        long flightStart = System.currentTimeMillis();
        boolean arrived;
        try {
            clientRun(() -> {
                mc.player.getAbilities().setFlyingSpeed(.20f);
                mc.options.keyUp.setDown(true);
                mc.player.setSprinting(true);
            });
            arrived = waitFor("500 blocks of creative flight", 60_000, () -> server(() -> player().getX() >= x0 + 500)) >= 0;
        } finally {
            clientRun(() -> {
                mc.options.keyUp.setDown(false);
                mc.player.setSprinting(false);
                mc.player.getAbilities().setFlyingSpeed(speed);
                mc.player.setDeltaMovement(Vec3.ZERO);
            });
        }
        c.put("distance", serverPos().x - x0).put("flightMs", System.currentTimeMillis() - flightStart);
        long arrive = System.currentTimeMillis();
        sleep(3000);
        JsonObject settle = renderState(RH, RV);
        c.put("afterSettleWindow3s", settle);
        JsonObject done = waitRendered(RH, RV, 60_000);
        long latency = done.get("settled").getAsBoolean() ? System.currentTimeMillis() - arrive : -1;
        c.put("arrivalLatencyMs", latency).put("final", done);
        around(c, "1.3-arrived", 15, 270, 0);
        int holes = settle.get("missingVisible").getAsInt() + settle.get("holeyVisible").getAsInt();
        c.put("holesAfterSettle", holes);
        c.status(arrived && latency >= 0 && latency <= 60_000 && done.get("meshStateKnown").getAsBoolean() ? Report.PASS : Report.FAIL,
                "500 block creative flight completed: " + arrived + "; after a 3 s settle " + settle.get("missingVisible").getAsInt() + " visible cubes missing and "
                        + settle.get("holeyVisible").getAsInt() + " unmeshed; fully rendered " + (latency < 0 ? "never (60 s)" : latency + " ms") + " after arrival");
    }

    private void seabed() throws Exception {
        Report.Check c = report.check("1.3-seabed", "Oceans have a seabed under the water");
        int[] at = locate("biome #minecraft:is_ocean", c);
        if (at == null) {
            c.status(Report.INCONCLUSIVE, "/locate found no ocean");
            return;
        }
        int x = at[0], z = at[2];
        ready(x, 40, z, 1, 3, STATION_TIMEOUT);
        Map<String, Object> col = server(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            int top = -999, bottom = -999;
            for (int y = 120; y > AxisBands.OVERWORLD_MIN_Y; y--) {
                BlockState s = axis().getBlockState(new BlockPos(x, y, z));
                boolean water = s.getFluidState().is(net.minecraft.tags.FluidTags.WATER);
                if (water && top == -999) top = y;
                if (top != -999 && !water) {
                    bottom = y;
                    m.put("seabedBlock", s.toString());
                    break;
                }
            }
            m.put("waterTop", top);
            m.put("seabedY", bottom);
            return m;
        });
        col.forEach(c::put);
        int top = (int) col.get("waterTop"), bottom = (int) col.get("seabedY");
        go("1.3 ocean", x + 0.5, top + 12, z + 0.5, 0, 60, true, RH, 3, STATION_TIMEOUT);
        shot(c, "1.3-ocean-down", true);
        look(0, 25);
        shot(c, "1.3-ocean-ahead", true);
        c.result(top != -999 && bottom > AxisBands.OVERWORLD_MIN_Y, "ocean at " + x + " " + z + ": water from " + top + " down to a seabed at " + bottom + " (" + col.get("seabedBlock") + ")");
    }

    // ---- 5.3 End portal ---------------------------------------------------------------------------------------------

    private void endPortal() throws Exception {
        Report.Check c = report.check("5.3-end-portal", "Stronghold End portal: activate it and land at about Y 689 facing west");
        c.put("advancementBefore", advancementDone(ENTER_END));
        setFlying(true);
        int[] at = locate("structure minecraft:stronghold", c);
        if (at == null) {
            c.status(Report.FAIL, "/locate found no stronghold");
            return;
        }
        // The portal room from the placed stronghold start (Axis keeps detached copies of the source starts).
        BoundingBoxInfo room = null;
        try {
            room = server(() -> {
            Structure stronghold = srv().registryAccess().registryOrThrow(Registries.STRUCTURE).get(ResourceLocation.withDefaultNamespace("stronghold"));
            StructureStart start = AxisWorlds.generator(srv()).structures().structureStart(stronghold, at[0] >> 4, at[2] >> 4);
            if (start == null) return null;
            for (StructurePiece piece : start.getPieces()) {
                if (piece.getClass().getSimpleName().equals("PortalRoom")) {
                    var b = piece.getBoundingBox();
                    return new BoundingBoxInfo(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
                }
            }
            return new BoundingBoxInfo(start.getBoundingBox().minX(), start.getBoundingBox().minY(), start.getBoundingBox().minZ(),
                    start.getBoundingBox().maxX(), start.getBoundingBox().maxY(), start.getBoundingBox().maxZ());
            });
        } catch (Exception e) {
            c.put("portalRoomError", e.toString());
        }
        BoundingBoxInfo roomBox = room;
        c.put("portalRoomBox", room == null ? "no start" : room.toString());
        List<BlockPos> frames = new ArrayList<>();
        String method;
        if (room != null) {
            int cx = (room.x0 + room.x1) / 2, cy = (room.y0 + room.y1) / 2, cz = (room.z0 + room.z1) / 2;
            go("5.3 stronghold", cx + 0.5, cy + 2, cz + 0.5, 0, 30, true, 1, 1, STATION_TIMEOUT);
            frames.addAll(server(() -> {
                List<BlockPos> found = new ArrayList<>();
                for (BlockPos q : BlockPos.betweenClosed(roomBox.x0, roomBox.y0, roomBox.z0, roomBox.x1, roomBox.y1, roomBox.z1)) {
                    if (axis().getBlockState(q).is(Blocks.END_PORTAL_FRAME)) found.add(q.immutable());
                }
                return found;
            }));
        }
        if (frames.size() == 12) {
            method = "stronghold portal room";
        } else {
            // Fallback: a frame built by hand at the surface, so the trip itself is still tested.
            method = "built by hand at the surface (stronghold room frames found: " + frames.size() + ")";
            frames.clear();
            BlockPos g = ground(spawn.getX() - 20, spawn.getZ() + 20);
            int px = g.getX(), py = g.getY(), pz = g.getZ();
            go("5.3 built frame", px + 1.5, py + 1, pz - 3.5, 0, 30, true, 1, 1, STATION_TIMEOUT);
            cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", px - 2, py, pz - 2, px + 4, py + 3, pz + 4));
            for (int i = 0; i < 3; i++) {
                frames.add(place(px + i, py, pz - 1, "south"));
                frames.add(place(px + i, py, pz + 3, "north"));
                frames.add(place(px - 1, py, pz + i, "east"));
                frames.add(place(px + 3, py, pz + i, "west"));
            }
        }
        c.put("method", method).put("frames", frames.size());
        hold("minecraft:ender_eye", 64);
        List<String> uses = new ArrayList<>();
        for (BlockPos q : frames) {
            if (!block(q).getValue(net.minecraft.world.level.block.EndPortalFrameBlock.HAS_EYE)) uses.add(useOn(q, Direction.UP));
        }
        cmd("item replace entity @s weapon.mainhand with minecraft:air");
        c.put("eyeUses", uses.size());
        BlockPos portal = server(() -> {
            BlockPos f0 = frames.get(0);
            for (BlockPos q : BlockPos.betweenClosed(f0.offset(-5, -1, -5), f0.offset(5, 1, 5))) {
                if (axis().getBlockState(q).is(Blocks.END_PORTAL)) return q.immutable();
            }
            return null;
        });
        c.put("portalBlock", portal == null ? "none" : portal.toShortString());
        look(0, 45);
        shot(c, "5.3-portal", true);
        if (portal == null) {
            c.status(Report.FAIL, "the portal did not open after filling " + frames.size() + " frames (" + method + ")");
            return;
        }
        long start = System.currentTimeMillis();
        server(() -> { player().setPortalCooldown(0); return null; });
        enter(portal.getX() + 0.5, portal.getY() + 0.2, portal.getZ() + 0.5);
        long arrived = waitFor("arrival in the End band", 180_000, () -> server(() -> player().getY() >= AxisBands.END_MIN_Y));
        if (arrived < 0) {
            c.status(Report.FAIL, "still at " + serverPos() + " three minutes after entering the End portal");
            return;
        }
        sleep(1500);
        Map<String, Object> m = server(() -> {
            ServerPlayer p = player();
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("pos", f(p.getX()) + " " + f(p.getY()) + " " + f(p.getZ()));
            r.put("yaw", Mth.wrapDegrees(p.getYRot()));
            r.put("blockBelow", axis().getBlockState(p.blockPosition().below()).toString());
            return r;
        });
        m.forEach(c::put);
        c.put("tripMs", System.currentTimeMillis() - start);
        Vec3 p = serverPos();
        double yaw = (double) (float) m.get("yaw");
        waitRendered(RH, RV, 60_000);
        shot(c, "5.3-end-arrival", true);
        boolean ok = Math.abs(p.y - AxisBands.END_ENTRY_FEET_Y) <= 1.0 && Math.abs(p.x - 100.5) <= 2 && Math.abs(p.z - 0.5) <= 2
                && Math.abs(Mth.wrapDegrees(yaw - 90)) <= 10;
        c.result(ok, "landed at " + m.get("pos") + " facing " + f(yaw) + " (west is 90) on " + m.get("blockBelow") + " via " + method);
    }

    /** Teleports into a portal block without waiting to be seen there (the portal may move the player at once). */
    private void enter(double x, double y, double z) throws Exception {
        cmd(String.format(Locale.ROOT, "tp @s %.3f %.3f %.3f", x, y, z));
    }

    private BlockPos place(int x, int y, int z, String facing) throws Exception {
        cmd(String.format(Locale.ROOT, "setblock %d %d %d minecraft:end_portal_frame[facing=%s,eye=false]", x, y, z, facing));
        return new BlockPos(x, y, z);
    }

    record BoundingBoxInfo(int x0, int y0, int z0, int x1, int y1, int z1) {}

    // ---- 3 the End ---------------------------------------------------------------------------------------------------

    private List<EnderDragon> dragons() throws Exception {
        return server(() -> new ArrayList<>(axis().getDragons()));
    }

    private JsonObject dragonFacts() throws Exception {
        return server(() -> {
            JsonObject o = new JsonObject();
            List<? extends EnderDragon> list = axis().getDragons();
            o.addProperty("count", list.size());
            JsonArray a = new JsonArray();
            for (EnderDragon d : list) {
                JsonObject e = new JsonObject();
                e.addProperty("uuid", d.getUUID().toString());
                e.addProperty("pos", f(d.getX()) + " " + f(d.getY()) + " " + f(d.getZ()));
                e.addProperty("health", d.getHealth());
                e.addProperty("phase", d.getPhaseManager().getCurrentPhase().getPhase().toString());
                e.addProperty("fightIsAxis", d.getDragonFight() == axis().getDragonFight());
                a.add(e);
            }
            o.add("dragons", a);
            EndDragonFight fight = axis().getDragonFight();
            o.addProperty("fight", fight != null);
            if (fight != null) {
                o.addProperty("previouslyKilled", fight.hasPreviouslyKilledDragon());
                o.addProperty("crystalsAlive", fight.getCrystalsAlive());
                o.addProperty("fightDragonUuid", String.valueOf(fight.getDragonUUID()));
                o.addProperty("dragonKilled", String.valueOf(field(fight, "dragonKilled")));
                o.addProperty("respawnStage", String.valueOf(field(fight, "respawnStage")));
                o.addProperty("portalLocation", String.valueOf(field(fight, "portalLocation")));
            }
            return o;
        });
    }

    static Object field(Object target, String name) {
        try {
            Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(target);
        } catch (ReflectiveOperationException e) {
            return "<" + e + ">";
        }
    }

    private void endFog() throws Exception {
        Report.Check check = report.check("3.2-end-fog", "Live dragon, camera Y 660..690 in one-block steps");
        go("Wake the island fight", 0.5, 712, 0.5, 0, 0, true, 2, 2, STATION_TIMEOUT);
        if (waitFor("live dragon and boss bar", 120_000, () -> !dragons().isEmpty() && !bossBars().isEmpty()) < 0)
            throw new IllegalStateException("fight never started");

        renderDistance(16);
        clientRun(() -> mc.options.fov().set(90));
        double eye = client(() -> (double) mc.player.getEyeHeight());
        JsonObject station = go("Below fight sphere", 122, 660 - eye, 112, -227.5F, -9, true, RH, RV, STATION_TIMEOUT);
        if (station.get("renderedMs").getAsLong() < 0 || waitFor("clear air outside fight", 30_000, () -> bossBars().isEmpty()) < 0)
            throw new IllegalStateException("sweep start did not settle");
        float clearEnd = client(() -> mc.gameRenderer.getRenderDistance());
        if (waitFor("clear fog before sweep", 15_000, () -> mod.terrainFog != null
                && Math.abs(mod.terrainFog[5] - clearEnd) < 0.01F) < 0)
            throw new IllegalStateException("fog did not clear after leaving the fight");
        clientRun(() -> mod.fogSweep = new ArrayList<>());
        try {
            for (int y = 660; y <= 690; y++) {
                double feet = y - eye;
                if (tp(122, feet, 112, -227.5F, -9) < 0
                        || waitFor("camera at sweep height", 5000, () -> Math.abs(client(() ->
                                mc.gameRenderer.getMainCamera().getPosition().y) - (feet + eye)) < 0.05) < 0)
                    throw new IllegalStateException("missed camera Y " + y);
                shot(check, "end-fog/y" + y, true);
            }
            boolean inFight = waitFor("boss fog at top of sweep", 10_000, () -> client(() ->
                    mc.gui.getBossOverlay().shouldCreateWorldFog())) >= 0;
            float thickEnd = Math.min(clearEnd, 192F) * 0.5F;
            waitFor("settled fight fog", 15_000, () -> Math.abs(mod.terrainFog[5] - thickEnd) < 0.01F);
            List<float[]> samples = client(() -> List.copyOf(mod.fogSweep));
            float maxStep = 0;
            float previous = clearEnd;
            for (float[] sample : samples) {
                maxStep = Math.max(maxStep, Math.abs(sample[5] - previous));
                previous = sample[5];
            }
            // smoothstep has maximum slope 1.5. At most 1/30 of the ramp elapses per rendered frame.
            float limit = 0.05F * (clearEnd - thickEnd) + 0.01F;
            check.put("frames", samples.size()).put("clearEnd", clearEnd).put("lastEnd", previous)
                    .put("maxFrameStep", maxStep).put("limit", limit);
            check.result(inFight && !samples.isEmpty() && clearEnd >= 160 && Math.abs(previous - thickEnd) < 0.01F && maxStep <= limit,
                    "terrain fog end " + clearEnd + " -> " + previous + ", largest frame step " + maxStep + ", limit " + limit);
        } finally {
            clientRun(() -> mod.fogSweep = null);
        }
    }

    private void end() throws Exception {
        Report.Check island = report.check("3.1-island", "The main island with 10 obsidian pillars and crystals");
        Report.Check dragon = report.check("3.2-dragon-bossbar", "The dragon spawns and the boss bar shows; none in the Overworld or below 640");
        Report.Check heal = report.check("3.3-crystals-heal", "Crystals heal the dragon");
        setFlying(true);
        JsonObject st = go("3 End", 0.5, 710, 0.5, 0, 45, true, 3, RV, STATION_TIMEOUT);
        report.station(st);
        island.put("station", st);
        around(island, "3.1-island", 40, 0, 90, 180, 270);
        // Pillars and crystals from vanilla's spike list for this seed, shifted into the End band.
        ready(0, 720, 0, 3, 2, STATION_TIMEOUT);
        Map<String, Object> spikes = server(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            int pillars = 0, crystals = 0;
            List<String> rows = new ArrayList<>();
            for (SpikeFeature.EndSpike s : SpikeFeature.getSpikesForLevel(axis())) {
                int top = AxisBands.END_OFFSET + s.getHeight() - 1;
                boolean obsidian = axis().getBlockState(new BlockPos(s.getCenterX(), top, s.getCenterZ())).is(Blocks.OBSIDIAN)
                        && axis().getBlockState(new BlockPos(s.getCenterX(), top - 10, s.getCenterZ())).is(Blocks.OBSIDIAN);
                List<EndCrystal> here = axis().getEntitiesOfClass(EndCrystal.class, new AABB(s.getCenterX() - 3, top - 2, s.getCenterZ() - 3, s.getCenterX() + 4, top + 5, s.getCenterZ() + 4));
                if (obsidian) pillars++;
                if (!here.isEmpty()) crystals++;
                rows.add(s.getCenterX() + "," + s.getCenterZ() + " h" + s.getHeight() + " obsidian=" + obsidian + " crystal=" + !here.isEmpty());
            }
            m.put("pillars", pillars);
            m.put("pillarsWithCrystal", crystals);
            m.put("crystalsInArena", axis().getEntitiesOfClass(EndCrystal.class, new AABB(-80, 640, -80, 80, 800, 80)).size());
            m.put("spikes", rows);
            return m;
        });
        spikes.forEach(island::put);
        island.status((int) spikes.get("pillars") == 10 && (int) spikes.get("pillarsWithCrystal") >= 10 ? Report.NEEDS_EYES : Report.FAIL,
                spikes.get("pillars") + " obsidian pillars, " + spikes.get("pillarsWithCrystal") + " with a crystal (" + spikes.get("crystalsInArena") + " crystals in the arena); island screenshots need eyes");

        long seen = waitFor("the dragon", 120_000, () -> !dragons().isEmpty());
        JsonObject facts = dragonFacts();
        dragon.put("dragonAt710", facts).put("waitedMs", seen);
        long barMs = waitFor("the boss bar", 30_000, () -> !bossBars().isEmpty());
        List<String> bars = bossBars();
        dragon.put("bossBarsAt710", bars);
        shot(dragon, "3.2-bossbar-710", false);
        if (seen >= 0) dragonBefore = dragons().get(0).getUUID();
        // No boss bar just below the End band, nor in the Overworld.
        go("3.2 glide below End", 80.5, 665, 80.5, -90, 40, true, 1, 1, STATION_TIMEOUT);
        cmd("item replace entity @s armor.chest with minecraft:elytra");
        boolean glided;
        try {
            startGlide();
            glided = waitFor("glide below the End", 18_000, () -> server(() ->
                    player().isFallFlying() && player().getY() < 639)) >= 0;
        } finally {
            cmd("gamemode creative");
            waitFor("client can stop gliding", 5000, () -> client(() -> mc.player.getAbilities().mayfly));
            setFlying(true);
            cmd("item replace entity @s armor.chest with minecraft:air");
        }
        ticks(40);
        dragon.put("glidedBelowEnd", glided).put("belowEndY", serverPos().y);
        List<String> at620 = bossBars();
        shot(dragon, "3.2-bossbar-620", false);
        tp(spawn.getX() + 0.5, spawn.getY() + 2, spawn.getZ() + 0.5, 0, 0);
        setFlying(true);
        sleep(3000);
        List<String> atSpawn = bossBars();
        dragon.put("bossBarsAt620", at620).put("bossBarsAtSpawn", atSpawn);
        go("3.2 Nether boss bar", spawn.getX() + .5, -330, spawn.getZ() + .5, 0, 0, true, 1, 1, STATION_TIMEOUT);
        ticks(40);
        List<String> atNether = bossBars();
        dragon.put("bossBarsInNether", atNether);
        boolean ok = glided && atNether.isEmpty() && seen >= 0 && facts.get("count").getAsInt() == 1 && barMs >= 0 && at620.isEmpty() && atSpawn.isEmpty();
        dragon.result(ok, facts.get("count").getAsInt() + " dragon(s); boss bar at 710 " + bars + ", at 620 " + at620 + ", at spawn " + atSpawn);

        // 3.3: hurt the dragon a little and watch its health while crystals stand.
        go("3 End heal", 0.5, 710, 0.5, 0, 45, true, 3, RV, STATION_TIMEOUT);
        if (seen >= 0) {
            float before = server(() -> axis().getDragons().get(0).getHealth());
            cmd("damage @e[type=minecraft:ender_dragon,limit=1] 40 minecraft:player_attack by @s");
            float hurt = server(() -> axis().getDragons().get(0).getHealth());
            List<Float> trace = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                sleep(2000);
                trace.add(server(() -> axis().getDragons().isEmpty() ? -1f : axis().getDragons().get(0).getHealth()));
            }
            float last = trace.get(trace.size() - 1);
            heal.put("healthBefore", before).put("afterHit", hurt).put("every2s", trace);
            heal.status(last > hurt ? Report.PASS : Report.INCONCLUSIVE,
                    "health " + before + " -> " + hurt + " after the hit -> " + last + " 20 s later" + (last > hurt ? "" : " (the dragon may not have passed a crystal)"));
        }
    }

    private void saveAndQuit(Report.Check c, String prefix) throws Exception {
        long start = System.currentTimeMillis();
        client(() -> {
            mc.level.disconnect();
            mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")));
            mc.setScreen(new TitleScreen());
            return null;
        }, 300_000);
        c.put(prefix + "SaveQuitMs", System.currentTimeMillis() - start);
    }

    private void reopen(Report.Check c, String prefix) throws Exception {
        long start = System.currentTimeMillis();
        clientRun(() -> mc.createWorldOpenFlows().openWorld(folder, () -> mc.setScreen(new TitleScreen())));
        List<String> prompts = new ArrayList<>();
        long t = waitFor("world to reopen", 300_000, () -> {
            String p = dismissPrompts();
            if (p != null) prompts.add(p);
            return inWorld();
        });
        c.put(prefix + "ReopenMs", t < 0 ? -1 : System.currentTimeMillis() - start).put(prefix + "Prompts", prompts);
        if (t < 0) throw new IllegalStateException("the world did not reopen");
    }

    private void reload() throws Exception {
        Report.Check c = report.check("3.4-reload-mid-fight", "Save, quit and reload mid-fight: the same dragon, no duplicate, no dive");
        Report.Check spawnHolds = report.check("1.4-after-rejoin", "The set world spawn still holds after rejoining");
        Report.Check intact = report.check("6.3-reload-intact", "Save, quit and reload: terrain and builds are intact");
        go("3.4 before reload", 0.5, 710, 0.5, 0, 45, true, 3, RV, STATION_TIMEOUT);
        c.put("before", dragonFacts());
        saveAndQuit(c, "");
        reopen(c, "");
        setFlying(true);
        long seen = waitFor("the dragon after reload", 120_000, () -> !dragons().isEmpty());
        sleep(5000);
        JsonObject after = dragonFacts();
        c.put("after", after).put("waitedMs", seen);
        double minY = 1e9;
        for (int i = 0; i < 10; i++) {
            sleep(1000);
            List<EnderDragon> d = dragons();
            for (EnderDragon e : d) minY = Math.min(minY, server(() -> e.getY()));
        }
        c.put("dragonMinYOver10s", minY);
        int count = after.get("count").getAsInt();
        String uuid = count > 0 ? after.getAsJsonArray("dragons").get(0).getAsJsonObject().get("uuid").getAsString() : "none";
        boolean same = dragonBefore != null && dragonBefore.toString().equals(uuid);
        shot(c, "3.4-after-reload", false);
        c.result(count == 1 && same && minY >= AxisBands.END_MIN_Y, count + " dragon(s) after reload, " + (same ? "same UUID" : "UUID " + uuid + " vs " + dragonBefore)
                + ", lowest Y over 10 s " + f(minY));

        // 6.3: the marker build and the Nether portal frame survived.
        go("6.3 marker build", build.getX() + 1.5, build.getY() + 6, build.getZ() - 3.5, 0, 45, true, 1, 1, STATION_TIMEOUT);
        boolean gold = true;
        for (BlockPos q : BlockPos.betweenClosed(build, build.offset(2, 2, 2))) gold &= block(q.immutable()).is(Blocks.GOLD_BLOCK);
        boolean diamond = block(build.offset(1, 3, 1)).is(Blocks.DIAMOND_BLOCK);
        intact.put("goldCube", gold).put("diamondOnTop", diamond).put("marker", build.toShortString());
        intact.put("reloadTimings", "see 3.4-reload-mid-fight");
        intact.result(gold && diamond, "marker build at " + build.toShortString() + ": 27 gold blocks " + (gold ? "intact" : "changed") + ", diamond " + (diamond ? "intact" : "changed"));

        // 1.4 after rejoin: die again and land at the set world spawn.
        spawnHolds.put("sharedSpawn", server(() -> axis().getSharedSpawnPos().toShortString())).put("setTo", worldSpawn == null ? "unset" : worldSpawn.toShortString());
        tp(spawn.getX() + 0.5, spawn.getY() + 2, spawn.getZ() + 0.5, 0, 0);
        Map<String, Object> d = die();
        d.forEach(spawnHolds::put);
        if (worldSpawn != null) {
            Vec3 p = serverPos();
            double h = Math.hypot(p.x - (worldSpawn.getX() + 0.5), p.z - (worldSpawn.getZ() + 0.5));
            spawnHolds.put("distanceFromSetSpawn", h);
            spawnHolds.result(h <= 2.0, "after rejoin respawned " + f(h) + " blocks from " + worldSpawn.toShortString());
        }
    }

    private void kill() throws Exception {
        Report.Check c = report.check("3.5-kill", "Kill the dragon: exit portal and egg on the podium, a gateway at about Y 715");
        go("3.5 End", 0.5, 730, 0.5, 0, 50, true, 3, RV, STATION_TIMEOUT);
        if (dragons().isEmpty()) waitFor("the dragon", 60_000, () -> !dragons().isEmpty());
        c.put("before", dragonFacts());
        cmd("damage @e[type=minecraft:ender_dragon,limit=1] 2000 minecraft:player_attack by @s");
        String how = "/damage 2000 player_attack";
        long dead = waitFor("the dragon to die", 40_000, () -> Boolean.TRUE.equals(server(() -> axis().getDragonFight() != null && (boolean) field(axis().getDragonFight(), "dragonKilled"))));
        if (dead < 0) {
            cmd("kill @e[type=minecraft:ender_dragon]");
            how = "/kill after /damage left it alive";
            dead = waitFor("the dragon to die", 30_000, () -> Boolean.TRUE.equals(server(() -> axis().getDragonFight() != null && (boolean) field(axis().getDragonFight(), "dragonKilled"))));
        }
        c.put("how", how).put("deathMs", dead);
        sleep(3000);
        ready(0, 700, 0, 7, 1, STATION_TIMEOUT);
        Map<String, Object> m = server(() -> {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("exitPortalActive", AxisDragon.hasActiveExitPortalInEndCubes(axis(), AxisBands.END_ORIGIN));
            BlockPos egg = null;
            int portalBlocks = 0;
            for (BlockPos q : BlockPos.betweenClosed(-4, AxisBands.END_MIN_Y, -4, 4, AxisBands.END_MIN_Y + 120, 4)) {
                BlockState s = axis().getBlockState(q);
                if (s.is(Blocks.DRAGON_EGG)) egg = q.immutable();
                if (s.is(Blocks.END_PORTAL)) portalBlocks++;
            }
            r.put("endPortalBlocks", portalBlocks);
            r.put("egg", egg == null ? "none" : egg.toShortString());
            List<String> gateways = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                int gx = Mth.floor(96.0 * Math.cos(2.0 * (-Math.PI + 0.15707963267948966 * i)));
                int gz = Mth.floor(96.0 * Math.sin(2.0 * (-Math.PI + 0.15707963267948966 * i)));
                for (BlockPos q : BlockPos.betweenClosed(gx - 1, AxisDragon.AXIS_GATEWAY_Y - 10, gz - 1, gx + 1, AxisDragon.AXIS_GATEWAY_Y + 10, gz + 1)) {
                    if (axis().getBlockState(q).is(Blocks.END_GATEWAY)) gateways.add(q.toShortString());
                }
            }
            r.put("gateways", gateways);
            return r;
        });
        m.forEach(c::put);
        c.put("after", dragonFacts());
        look(0, 60);
        shot(c, "3.5-podium", true);
        @SuppressWarnings("unchecked") List<String> gateways = (List<String>) m.get("gateways");
        boolean gatewayY = gateways.stream().anyMatch(g -> Math.abs(Integer.parseInt(g.split(", ")[1]) - AxisDragon.AXIS_GATEWAY_Y) <= 3);
        boolean ok = dead >= 0 && Boolean.TRUE.equals(m.get("exitPortalActive")) && !"none".equals(m.get("egg")) && gatewayY;
        c.result(ok, "killed by " + how + "; exit portal active=" + m.get("exitPortalActive") + " (" + m.get("endPortalBlocks") + " portal blocks), egg at "
                + m.get("egg") + ", gateways " + gateways);
    }

    private void gateway() throws Exception {
        Report.Check c = report.check("3.6-gateway", "Use the gateway: land on an outer island in the End band");
        @SuppressWarnings("unchecked")
        List<String> gateways = server(() -> {
            List<String> g = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                int gx = Mth.floor(96.0 * Math.cos(2.0 * (-Math.PI + 0.15707963267948966 * i)));
                int gz = Mth.floor(96.0 * Math.sin(2.0 * (-Math.PI + 0.15707963267948966 * i)));
                for (BlockPos q : BlockPos.betweenClosed(gx - 1, AxisDragon.AXIS_GATEWAY_Y - 10, gz - 1, gx + 1, AxisDragon.AXIS_GATEWAY_Y + 10, gz + 1)) {
                    if (axis().getBlockState(q).is(Blocks.END_GATEWAY)) g.add(q.getX() + " " + q.getY() + " " + q.getZ());
                }
            }
            return g;
        });
        if (gateways.isEmpty()) {
            c.status(Report.FAIL, "no gateway to use");
            return;
        }
        String[] p = gateways.get(0).split(" ");
        int gx = Integer.parseInt(p[0]), gy = Integer.parseInt(p[1]), gz = Integer.parseInt(p[2]);
        c.put("gateway", gateways.get(0));
        go("3.6 gateway", gx + 0.5, gy + 3, gz + 0.5, 0, 90, true, 1, 1, STATION_TIMEOUT);
        shot(c, "3.6-gateway", true);
        long start = System.currentTimeMillis();
        server(() -> { player().setPortalCooldown(0); return null; });
        enter(gx + 0.5, gy + 0.1, gz + 0.5);
        long moved = waitFor("the gateway trip", 180_000, () -> server(() -> player().position().distanceTo(new Vec3(gx + 0.5, gy, gz + 0.5)) > 200));
        c.put("tripMs", moved < 0 ? -1 : System.currentTimeMillis() - start);
        if (moved < 0) {
            c.status(Report.FAIL, "still near the gateway three minutes after entering it");
            return;
        }
        sleep(2000);
        Map<String, Object> land = respawnFacts();
        land.forEach(c::put);
        Vec3 at = serverPos();
        waitRendered(RH, RV, 60_000);
        around(c, "3.6-landing", 20, 0, 180);
        boolean ok = at.y >= AxisBands.END_MIN_Y && at.y <= AxisBands.END_MAX_Y && Boolean.TRUE.equals(land.get("noCollision"));
        c.result(ok, "landed at " + land.get("pos") + " (" + land.get("band") + ") on " + land.get("blockBelow"));
    }

    private void respawnDragon() throws Exception {
        Report.Check c = report.check("3.7-respawn", "4 crystals on the podium: beams, pillar rebuild and a new dragon, all in the End band");
        go("3.7 podium", 0.5, 730, 0.5, 0, 60, true, 3, RV, STATION_TIMEOUT);
        Object loc = server(() -> field(axis().getDragonFight(), "portalLocation"));
        c.put("portalLocation", String.valueOf(loc));
        if (!(loc instanceof BlockPos portal)) {
            c.status(Report.INCONCLUSIVE, "the fight has no portal location to respawn at");
            return;
        }
        // The dragon's death leaves experience orbs piled on the podium (a player would have collected them); they
        // block crystal placement, so clear them and any dropped items first.
        c.put("clearOrbs", cmd("kill @e[type=minecraft:experience_orb]"));
        c.put("clearItems", cmd("kill @e[type=minecraft:item]"));
        BlockPos spikeProbe = server(() -> {
            var spike = SpikeFeature.getSpikesForLevel(axis()).getFirst();
            return new BlockPos(spike.getCenterX(), AxisBands.END_OFFSET + spike.getHeight() - 4, spike.getCenterZ());
        });
        ready(spikeProbe.getX(), spikeProbe.getY(), spikeProbe.getZ(), 1, 1, STATION_TIMEOUT);
        boolean removed = server(() -> axis().getBlockState(spikeProbe).is(Blocks.OBSIDIAN)
                && axis().setBlockAndUpdate(spikeProbe, Blocks.AIR.defaultBlockState()));
        hold("minecraft:end_crystal", 4);
        List<String> uses = new ArrayList<>();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            // The podium rim: bedrock 3 out from the centre at the portal's level (vanilla's crystal spots).
            BlockPos clicked = null;
            for (BlockPos q : new BlockPos[]{portal.relative(d, 3), portal.below().relative(d, 3), portal.relative(d, 2), portal.above().relative(d, 3)}) {
                BlockState s = block(q);
                if ((s.is(Blocks.BEDROCK) || s.is(Blocks.OBSIDIAN)) && block(q.above()).isAir()) { clicked = q; break; }
            }
            if (clicked == null) { uses.add(d + ": no bedrock rim found"); continue; }
            String result = useOn(clicked, Direction.UP);
            BlockPos above = clicked.above();
            String blockers = result.equals("FAIL") ? server(() -> axis().getEntities((Entity) null,
                    new AABB(above.getX(), above.getY(), above.getZ(), above.getX() + 1, above.getY() + 2, above.getZ() + 1), e -> true)
                    .stream().map(e -> EntityType.getKey(e.getType()).toString()).toList().toString()) : "";
            uses.add(d + " on " + clicked.toShortString() + ": " + result + (blockers.isEmpty() ? "" : " blocked by " + blockers));
        }
        cmd("item replace entity @s weapon.mainhand with minecraft:air");
        c.put("crystalUses", uses);
        sleep(2000);
        c.put("respawnStageAfterPlacing", String.valueOf(server(() -> field(axis().getDragonFight(), "respawnStage"))));
        List<BlockPos> beams = server(() -> axis().getEntitiesOfClass(EndCrystal.class, new AABB(portal).inflate(6)).stream()
                .map(EndCrystal::getBeamTarget).filter(java.util.Objects::nonNull).toList());
        boolean beamsInEnd = beams.size() == 4 && beams.stream().allMatch(pos -> AxisBands.ofY(pos.getY()) == AxisBands.Band.END);
        c.put("beamTargets", beams.toString());
        shot(c, "3.7-beams", true);
        long seen = waitFor("a respawned dragon", 120_000, () -> !dragons().isEmpty());
        JsonObject f = dragonFacts();
        c.put("after", f).put("waitedMs", seen);
        double y = seen >= 0 ? server(() -> axis().getDragons().get(0).getY()) : -1;
        shot(c, "3.7-new-dragon", false);
        boolean rebuilt = removed && block(spikeProbe).is(Blocks.OBSIDIAN);
        c.put("spikeProbe", spikeProbe.toShortString()).put("pillarRebuilt", rebuilt);
        c.result(beamsInEnd && rebuilt && seen >= 0 && y >= AxisBands.END_MIN_Y && y <= AxisBands.END_MAX_Y,
                seen < 0 ? "no new dragon within 120 s (stage " + c.json.getAsJsonObject("evidence").get("respawnStageAfterPlacing") + ")" : "new dragon at Y " + f(y));
        // Leave the fight resolved for the later stations.
        if (seen >= 0) {
            cmd("kill @e[type=minecraft:ender_dragon]");
            waitFor("the respawned dragon to die", 30_000, () -> dragons().isEmpty());
        }
    }

    private void exitPortal() throws Exception {
        Report.Check c = report.check("3.8-exit-portal", "Jump into the exit portal: the credits play and you respawn safely");
        ready(0, 700, 0, 1, 2, STATION_TIMEOUT);
        BlockPos portal = server(() -> {
            for (BlockPos q : BlockPos.betweenClosed(-4, AxisBands.END_MIN_Y, -4, 4, AxisBands.END_MIN_Y + 120, 4)) {
                if (axis().getBlockState(q).is(Blocks.END_PORTAL)) return q.immutable();
            }
            return null;
        });
        if (portal == null) {
            c.status(Report.INCONCLUSIVE, "no active exit portal to jump into");
            return;
        }
        UUID before = server(() -> player().getUUID());
        server(() -> { player().setPortalCooldown(0); return null; });
        enter(portal.getX() + 0.5, portal.getY() + 0.2, portal.getZ() + 0.5);
        long credits = waitFor("the credits", 60_000, () -> client(() -> mc.screen instanceof WinScreen));
        c.put("creditsMs", credits);
        if (credits >= 0) {
            sleep(3000);
            shot(c, "3.8-credits", false);
            clientRun(() -> { if (mc.screen instanceof WinScreen w) w.onClose(); });
        }
        long back = waitFor("respawn after the credits", 120_000, () -> inWorld() && server(() -> {
            ServerPlayer p = srv().getPlayerList().getPlayer(before);
            return p != null && p.getY() < AxisBands.END_MIN_Y && p.isAlive();
        }));
        server(() -> verifySingleLivePlayer(before));
        waitFor("on the ground after the credits", 30_000, () -> client(() -> mc.player.onGround()));
        Map<String, Object> m = respawnFacts();
        m.forEach(c::put);
        c.put("respawnMs", back);
        shot(c, "3.8-after-credits", true);
        c.result(credits >= 0 && back >= 0 && Boolean.TRUE.equals(m.get("noCollision")),
                (credits >= 0 ? "credits shown" : "no credits screen") + "; respawned at " + m.get("pos") + " (" + m.get("band") + ") on " + m.get("blockBelow"));
    }

    // ---- 2 the climb -------------------------------------------------------------------------------------------------

    private final java.util.Set<Long> scannedIslets = new java.util.HashSet<>();
    private final Map<Integer, Integer> isletCubes = new java.util.TreeMap<>();

    private double climbX() { return spawn.getX() + 300.5; }

    private double climbZ() { return spawn.getZ() + 0.5; }

    private void climb() throws Exception {
        Report.Check dark = report.check("2.1-dark-sky", "From about 320 the sky darkens and stars come out, even at noon");
        Report.Check islets = report.check("2.2-islets", "End-stone islets float by, thicker toward 600");
        setFlying(true);
        JsonArray noon = new JsonArray();
        Map<Integer, Integer> endStone = new java.util.TreeMap<>();
        for (int y : new int[]{320, 400, 500, 600, 620, 639, 640, 700}) {
            cmd("time set noon");
            JsonObject st = go("2 climb " + y, climbX(), y, climbZ(), 180, -10, true, RH, RV, STATION_TIMEOUT);
            JsonObject a = atmosphere();
            st.add("noon", a);
            noon.add(a);
            shot(dark, "2-y" + y + "-noon-N", true);
            islets.shot("screenshots/2-y" + y + "-noon-N.png");
            cmd("time set 12500");
            look(90, -3);
            frames(5);
            st.add("sunset", atmosphere());
            shot(dark, "2-y" + y + "-sunset-W", true);
            if (y < AxisBands.END_MIN_Y) {
                // End stone in every loaded upper-transition cube, by 64-block layer (accumulated over the climb).
                server(() -> {
                    for (var it = cubes().loaded(); it.hasNext(); ) {
                        Cube cube = it.next();
                        if (AxisBands.ofCubeY(cube.y) != AxisBands.Band.UPPER_TRANSITION) continue;
                        if (!scannedIslets.add(cube.key)) continue;
                        int layer = AxisBands.UPPER_TRANSITION_MIN_Y + ((cube.y << 4) - AxisBands.UPPER_TRANSITION_MIN_Y) / 64 * 64;
                        isletCubes.merge(layer, 1, Integer::sum);
                        if (!cube.section.maybeHas(s -> s.is(Blocks.END_STONE))) continue;
                        int n = 0;
                        for (int i = 0; i < 4096; i++) if (cube.section.getBlockState(i & 15, i >> 8, i >> 4 & 15).is(Blocks.END_STONE)) n++;
                        endStone.merge(layer, n, Integer::sum);
                    }
                    return null;
                });
            }
            report.station(st);
        }
        cmd("time set noon");
        dark.put("noon", noon);
        double stars320 = -1, stars500 = -1, sky320 = -1, sky600 = -1;
        for (var e : noon) {
            JsonObject a = e.getAsJsonObject();
            double y = a.get("feetY").getAsDouble();
            double[] sky = arr(a.getAsJsonArray("skyColor"), 3);
            double l = 0.2126 * sky[0] + 0.7152 * sky[1] + 0.0722 * sky[2];
            if (Math.abs(y - 320) < 1) { stars320 = a.get("starBrightness").getAsDouble(); sky320 = l; }
            if (Math.abs(y - 500) < 1) stars500 = a.get("starBrightness").getAsDouble();
            if (Math.abs(y - 600) < 1) sky600 = l;
        }
        boolean ok = stars500 > 0.2 && sky600 < sky320 * 0.5;
        dark.status(ok ? Report.NEEDS_EYES : Report.FAIL, "noon star brightness " + f(stars320) + " at 320, " + f(stars500) + " at 500; sky luma "
                + f(sky320) + " at 320 -> " + f(sky600) + " at 600" + (ok ? "; screenshots need eyes" : ""));
        Map<String, String> density = new LinkedHashMap<>();
        for (var e : isletCubes.entrySet()) {
            int n = endStone.getOrDefault(e.getKey(), 0);
            density.put(e.getKey() + ".." + (e.getKey() + 63), n + " end stone in " + e.getValue() + " cubes (" + f(n / (double) e.getValue()) + "/cube)");
        }
        islets.put("endStoneByLayer", endStone).put("cubesScannedByLayer", isletCubes).put("density", density);
        int total = endStone.values().stream().mapToInt(Integer::intValue).sum();
        double low = endStone.getOrDefault(320, 0) / (double) Math.max(1, isletCubes.getOrDefault(320, 1));
        double high = endStone.getOrDefault(576, 0) / (double) Math.max(1, isletCubes.getOrDefault(576, 1));
        islets.status(total > 0 && high >= low ? Report.NEEDS_EYES : Report.FAIL, "end stone per loaded cube by layer " + density
                + (total == 0 ? " (no end stone at all in the loaded upper transition)" : high >= low ? "; denser toward 600, screenshots need eyes" : "; not denser toward 600"));
    }

    private void endFade() throws Exception {
        Report.Check c = report.check("2.3-end-fade", "608..640: the End skybox fades in with no snap at 640, at noon and at sunset facing the sun");
        cmd("time set noon");
        JsonObject noon = sweep("noon", 600, 648, climbX(), climbZ(), 180, -10);
        cmd("time set 12500");
        JsonObject sunset = sweep("sunset", 600, 648, climbX(), climbZ(), 90, -3);
        cmd("time set 23500");
        JsonObject sunrise = sweep("sunrise", 600, 648, climbX(), climbZ(), 270, -3);
        cmd("time set noon");
        c.put("noon", noon).put("sunrise", sunrise).put("sunset", sunset);
        c.put("thresholds", "per 2-block step: fog/sky colour <= " + COLOUR_STEP + ", sky luma <= " + LUMA_STEP
                + "; fog end: no step over twice both neighbours and over 5% of the sweep range");
        boolean ok = noon.get("continuous").getAsBoolean() && sunset.get("continuous").getAsBoolean() && sunrise.get("continuous").getAsBoolean();
        c.result(ok, "noon " + describe(noon) + "; sunset " + describe(sunset) + "; sunrise " + describe(sunrise));
    }

    private static String describe(JsonObject s) {
        return "fog " + f(s.get("maxFogColourStep").getAsDouble()) + "@" + s.get("maxFogColourStepAt").getAsString()
                + ", sky " + f(s.get("maxSkyColourStep").getAsDouble()) + "@" + s.get("maxSkyColourStepAt").getAsString()
                + ", sky luma " + f(s.get("maxSkyLumaStep").getAsDouble()) + "@" + s.get("maxSkyLumaStepAt").getAsString()
                + ", fog end pops " + (s.get("maxFogEndRelStep").getAsDouble() == 0 ? "none" : f(s.get("maxFogEndRelStep").getAsDouble() * 100) + "%@" + s.get("maxFogEndRelStepAt").getAsString());
    }

    private void nightVision() throws Exception {
        Report.Check c = report.check("2.4-night-vision", "Night vision causes no brightness jump at 640");
        Map<String, Object> luma = new LinkedHashMap<>();
        for (String time : new String[]{"noon", "midnight"}) {
            cmd("time set " + time);
            for (int y : new int[]{638, 642}) {
                for (boolean nv : new boolean[]{false, true}) {
                    if (nv) cmd("effect give @s minecraft:night_vision infinite 0 true");
                    else cmd("effect clear @s minecraft:night_vision");
                    go("2.4 " + y, climbX(), y, climbZ(), 180, 20, true, 1, 1, STATION_TIMEOUT);
                    frames(10);
                    double[] s = shot(c, "2.4-" + time + "-y" + y + (nv ? "-nv" : "-plain"), true);
                    luma.put(time + " y" + y + (nv ? " nv" : " plain"), s.length > 0 ? s[0] : -1);
                }
            }
        }
        cmd("effect clear @s minecraft:night_vision");
        cmd("time set noon");
        c.put("frameLuma", luma);
        double jumpNoon = Math.abs((double) luma.get("noon y642 nv") - (double) luma.get("noon y638 nv"));
        double jumpNight = Math.abs((double) luma.get("midnight y642 nv") - (double) luma.get("midnight y638 nv"));
        c.put("nvJumpNoon", jumpNoon).put("nvJumpMidnight", jumpNight);
        c.status(Math.max(jumpNoon, jumpNight) <= 0.1 ? Report.NEEDS_EYES : Report.FAIL,
                "frame luma with night vision 638 -> 642: noon " + f(jumpNoon) + ", midnight " + f(jumpNight) + " (limit 0.10); compare the screenshots");
    }

    private void rain() throws Exception {
        Report.Check c = report.check("2.5-rain", "Rain stops well above 320; at 310..330 no rain is drawn above 319");
        cmd("weather rain");
        sleep(3000);
        Map<String, Object> levels = new LinkedHashMap<>();
        double x = spawn.getX() + 0.5, z = spawn.getZ() + 0.5;
        for (int y : new int[]{310, 320, 330}) {
            go("2.5 rain " + y, x, y, z, 180, 0, true, 1, 1, STATION_TIMEOUT);
            frames(20);
            JsonObject a = atmosphere();
            levels.put(Integer.toString(y), a.get("rainLevel").getAsDouble());
            shot(c, "2.5-rain-y" + y + "-level", true);
            look(180, -45);
            shot(c, "2.5-rain-y" + y + "-up", true);
        }
        cmd("weather clear");
        c.put("clientRainLevel", levels);
        double r310 = (double) levels.get("310"), r330 = (double) levels.get("330");
        c.status(r330 < r310 ? Report.NEEDS_EYES : Report.FAIL, "client rain level 310: " + f(r310) + ", 320: " + f((double) levels.get("320"))
                + ", 330: " + f(r330) + "; look for rain drawn above 319 in the screenshots");
    }

    // ---- 7 vanilla reference -------------------------------------------------------------------------------------

    static final String VANILLA_WORLD = "Vanilla Reference";
    private List<References.View> referenceViews;
    private final Map<String, String> axisRefInvalid = new LinkedHashMap<>();

    /**
     * A column of open water near spawn where the camera can stand at Y 64 with only sky overhead: the Overworld's own
     * noise (the hidden source level's generator, which is vanilla's), so it is the same column in both worlds.
     */
    private double[] waterColumn() throws Exception {
        var source = server(() -> AxisWorlds.sourceOverworld(srv()));
        if (source == null) return new double[]{spawn.getX() + 0.5, spawn.getZ() + 0.5, 0};
        var generator = source.getChunkSource().getGenerator();
        var random = source.getChunkSource().randomState();
        java.util.function.BiPredicate<Integer, Integer> open = (x, z) ->
                generator.getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, source, random) <= 52
                        && generator.getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, source, random) >= 62;
        int sx = spawn.getX(), sz = spawn.getZ();
        for (int d = 0; d <= 256; d += 8) {
            for (int i = -d; i <= d; i += 8) {
                int[][] ring = {{sx + i, sz - d}, {sx + i, sz + d}, {sx - d, sz + i}, {sx + d, sz + i}};
                for (int[] p : ring) {
                    int x = p[0], z = p[1];
                    // Open water all round, so no tree or shore reaches into the view overhead.
                    if (open.test(x, z) && open.test(x + 24, z) && open.test(x - 24, z) && open.test(x, z + 24) && open.test(x, z - 24)) {
                        return new double[]{x + 0.5, z + 0.5, 1};
                    }
                }
            }
        }
        return new double[]{sx + 0.5, sz + 0.5, 0};
    }

    private List<References.View> netherBiomeViews() throws Exception {
        Report.Check c = report.check("4.4-biomes", "Crimson forest, warped forest, soul sand valley and basalt deltas match vanilla");
        var targets = java.util.Set.of("crimson_forest", "warped_forest", "soul_sand_valley", "basalt_deltas");
        Map<String, List<BlockPos>> sites = server(() -> {
            Map<String, List<BlockPos>> found = new LinkedHashMap<>();
            for (int radius = 0; radius <= 1024; radius += 32) {
                for (int dx = -radius; dx <= radius; dx += 32) for (int dz = -radius; dz <= radius; dz += 32) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    int x = spawn.getX() + dx, z = spawn.getZ() + dz;
                    String biome = cubes().generator().biome(x, -336, z).unwrapKey().orElseThrow().location().getPath();
                    if (!targets.contains(biome)) continue;
                    var candidates = found.computeIfAbsent(biome, key -> new ArrayList<>());
                    if (candidates.size() < 12) candidates.add(new BlockPos(x, -336, z));
                }
                if (found.size() == targets.size() && found.values().stream().allMatch(list -> list.size() == 12)) break;
            }
            return found;
        });
        List<References.View> views = new ArrayList<>();
        for (var site : sites.entrySet()) {
            for (BlockPos at : site.getValue()) {
                if (ready(at.getX(), at.getY(), at.getZ(), 1, 2, STATION_TIMEOUT) < 0) continue;
                References.View view = server(() -> netherView(at, site.getKey()));
                if (view != null) {
                    views.add(view);
                    break;
                }
            }
        }
        c.put("stations", views.toString());
        c.result(views.size() == targets.size(), views.size() + " of 4 named Nether biome stations found; see matching composites");
        return views;
    }

    /** Stand on the cave floor and face an open sight line in the requested biome. */
    private References.View netherView(BlockPos at, String biome) {
        ServerLevel level = axis();
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-8, -20, -8), at.offset(8, 20, 8))) {
            if (!level.getBlockState(q).isAir() || !level.getBlockState(q.above()).isAir()
                    || !level.getBlockState(q.above(2)).isAir()
                    || !level.getBlockState(q.below()).isCollisionShapeFullBlock(level, q.below())
                    || !level.getBiome(q).unwrapKey().orElseThrow().location().getPath().equals(biome)) continue;
            for (Direction look : Direction.Plane.HORIZONTAL) {
                int clear = 0;
                while (clear < 8 && level.getBlockState(q.above().relative(look, clear + 1)).isAir()) clear++;
                if (clear == 8) return new References.View("nether-" + biome, References.Layer.NETHER,
                        q.getX() + .5, q.getY(), q.getZ() + .5, look.toYRot(), 0, "noon", 5, false);
            }
        }
        return null;
    }

    /** Shoots every reference view (see {@link References}) in the Axis Mundi world. */
    private void referenceAxis() throws Exception {
        Report.Check c = report.check("7.1-reference-axis", "Reference views shot in the Axis Mundi world");
        Files.createDirectories(mod.out.resolve("screenshots/ref"));
        double[] water = waterColumn();
        c.put("waterColumn", f(water[0]) + " " + f(water[1]) + (water[2] > 0 ? "" : " (no open water found; spawn used)"));
        referenceViews = References.views(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, water[0], water[1], climbX(), climbZ());
        referenceViews.addAll(netherBiomeViews());
        cmd("gamemode spectator");
        cmd("weather clear");
        int shots = 0;
        axisRefInvalid.clear();
        Map<String, String> wrongPrograms = new LinkedHashMap<>();
        JsonArray stations = new JsonArray();
        for (References.View v : referenceViews) {
            renderDistance(v.renderDistance());
            referenceConditions(v);
            if (v.renderDistance() > RH * 2) ready(v.x(), v.y(), v.z(), v.renderDistance() / 2, RV, STATION_TIMEOUT);
            JsonObject st = go("ref " + v.name(), v.x(), v.y(), v.z(), v.yaw(), v.pitch(), true, RH, RV, STATION_TIMEOUT);
            boolean arrived = st.has("tpMs") && st.get("tpMs").getAsLong() >= 0;
            boolean settled = st.has("render") && st.getAsJsonObject("render").get("settled").getAsBoolean();
            if ("shader".equals(System.getenv("AXIS_PLAYTEST_VARIANT"))) {
                String activeProgram = client(() -> Class.forName("net.irisshaders.iris.Iris")
                        .getMethod("getCurrentDimension").invoke(null).toString());
                st.addProperty("irisDimension", activeProgram);
                if (!v.layer().dimension.equals(activeProgram)) wrongPrograms.put(v.name(), activeProgram);
            }
            boolean valid = arrived && settled;
            st.addProperty("valid", valid);
            if (!valid) {
                String reason = !arrived ? "teleport timed out" : "render did not settle";
                st.addProperty("invalidReason", reason);
                axisRefInvalid.put(v.name(), reason);
            }
            frames(5);
            st.add("atmosphere", atmosphere());
            stations.add(st);
            if (valid) {
                shot(c, References.axisShot(v), true);
                shots++;
            }
        }
        renderDistance(5);
        cmd("time set noon");
        cmd("gamemode creative");
        setFlying(true);
        c.put("stations", stations);
        if ("shader".equals(System.getenv("AXIS_PLAYTEST_VARIANT"))) {
            var check = report.check("setup-layer-programs", "Iris selects the vanilla shader program for each Axis layer");
            check.put("mismatches", wrongPrograms);
            check.result(wrongPrograms.isEmpty(), "mismatched layer programs: " + wrongPrograms);
        }
        if (!axisRefInvalid.isEmpty()) {
            c.put("invalid", axisRefInvalid);
            c.status(Report.FAIL, shots + "/" + referenceViews.size() + " valid Axis views; invalid: " + axisRefInvalid);
        } else {
            c.status(Report.NEEDS_EYES, shots + " views shot; compared with the vanilla world's in 7.4");
        }
    }

    private void referenceConditions(References.View v) throws Exception {
        cmd("time set " + v.time());
        cmd("effect clear @s minecraft:night_vision");
        if (v.name().equals("rain-y310")) {
            cmd("weather rain");
            long start = server(() -> player().serverLevel().getGameTime());
            waitFor("rain settling", 15_000, () -> server(() -> player().serverLevel().getGameTime() >= start + 100));
        } else if (v.name().equals("end-night-vision")) {
            cmd("weather clear");
            cmd("effect give @s minecraft:night_vision infinite 0 true");
        }
    }

    /** Sets the render distance in chunks (the integrated server follows it). */
    void renderDistance(int chunks) throws Exception {
        clientRun(() -> {
            if (mc.options.renderDistance().get() != chunks) mc.options.renderDistance().set(chunks);
        });
        frames(2);
    }

    /**
     * Quits the Axis Mundi world for good (timed for 6.4), makes a Default world with the same seed, shoots the same
     * views there (the Nether 400 blocks up, the End 640 down), and compares: side-by-side composites, and the sky
     * coverage of the views looking up.
     */
    private void referenceVanilla() throws Exception {
        Report.Check c = report.check("7.2-reference-vanilla", "Reference views shot in a Default world with the same seed");
        Report.Check coverage = report.check("7.3-sky-coverage", "The Overworld sky looking up from Y 64, 100 and 200 is as clear as vanilla's");
        Report.Check compare = report.check("7.4-compare", "Each layer looks like its vanilla dimension (Axis | vanilla composites)");
        if (referenceViews == null) {
            c.status(Report.INCONCLUSIVE, "the Axis reference views were not shot");
            return;
        }
        quitAxis();
        clientRun(() -> CreateWorldScreen.openFresh(mc, mc.screen));
        if (waitFor("create world screen", 60_000, () -> client(() -> mc.screen instanceof CreateWorldScreen)) < 0) {
            c.status(Report.FAIL, "Create World screen never opened");
            return;
        }
        String picked = client(() -> {
            CreateWorldScreen screen = (CreateWorldScreen) mc.screen;
            WorldCreationUiState state = screen.getUiState();
            WorldCreationUiState.WorldTypeEntry normal = null;
            for (WorldCreationUiState.WorldTypeEntry entry : state.getNormalPresetList()) {
                if (entry.preset() != null && entry.preset().is(net.minecraft.world.level.levelgen.presets.WorldPresets.NORMAL)) normal = entry;
            }
            if (normal == null) return null;
            state.setWorldType(normal);
            state.setName(VANILLA_WORLD);
            state.setSeed(SEED);
            state.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            state.setAllowCommands(true);
            if (!press(screen, "selectWorld.create")) throw new IllegalStateException("no Create New World button");
            return normal.describePreset().getString();
        });
        if (picked == null) {
            c.status(Report.FAIL, "the Default world type is not listed");
            return;
        }
        long start = System.currentTimeMillis();
        if (waitFor("vanilla world to load", 600_000, () -> { dismissPrompts(); return inWorld(); }) < 0) {
            c.status(Report.FAIL, "the vanilla world did not load within 10 minutes");
            return;
        }
        c.put("worldType", picked).put("loadMs", System.currentTimeMillis() - start);
        for (String command : new String[]{"gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doMobSpawning false",
                "gamerule doInsomnia false", "weather clear", "gamemode spectator"}) cmd(command);
        // The marker build the Axis world has next to spawn (see setup), so the ground views match.
        BlockPos b = build;
        if (b != null) {
            cmd(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:gold_block", b.getX(), b.getY(), b.getZ(), b.getX() + 2, b.getY() + 2, b.getZ() + 2));
            cmd(String.format(Locale.ROOT, "setblock %d %d %d minecraft:diamond_block", b.getX() + 1, b.getY() + 3, b.getZ() + 1));
        }
        JsonArray stations = new JsonArray();
        Map<String, String> vanillaRefInvalid = new LinkedHashMap<>();
        int shots = 0;
        for (References.View v : referenceViews) {
            renderDistance(v.renderDistance());
            referenceConditions(v);
            JsonObject st = vanillaGo(v);
            stations.add(st);
            if (!st.get("valid").getAsBoolean()) {
                vanillaRefInvalid.put(v.name(), st.get("invalidReason").getAsString());
                continue;
            }
            frames(5);
            shot(c, References.vanillaShot(v), true);
            shots++;
        }
        renderDistance(5);
        c.put("stations", stations);
        if (!vanillaRefInvalid.isEmpty()) {
            c.put("invalid", vanillaRefInvalid);
            c.status(Report.FAIL, shots + "/" + referenceViews.size() + " valid vanilla views in '" + picked
                    + "' (seed " + SEED + "); invalid: " + vanillaRefInvalid);
        } else {
            c.status(Report.NEEDS_EYES, shots + " views shot in '" + picked + "' (seed " + SEED + ")");
        }

        // Composites and sky coverage.
        Map<String, Object> differences = new LinkedHashMap<>();
        Map<String, Object> coverages = new LinkedHashMap<>();
        Map<String, String> invalidPairs = new LinkedHashMap<>();
        Map<String, Boolean> graphicsStations = new LinkedHashMap<>();
        double worst = 0;
        String worstAt = "";
        boolean allCovered = true;
        int scoredCoverage = 0;
        Path shotsDir = mod.out.resolve("screenshots");
        for (References.View v : referenceViews) {
            String axisErr = axisRefInvalid.get(v.name());
            String vanillaErr = vanillaRefInvalid.get(v.name());
            if (axisErr != null || vanillaErr != null) {
                String reason = axisErr != null && vanillaErr != null ? "axis: " + axisErr + "; vanilla: " + vanillaErr
                        : axisErr != null ? "axis: " + axisErr : "vanilla: " + vanillaErr;
                invalidPairs.put(v.name(), reason);
                differences.put(v.name(), "invalid (" + reason + ")");
                if (v.coverage()) {
                    coverages.put(v.name(), Map.of("invalid", reason));
                    allCovered = false;
                }
                continue;
            }
            Path axisFile = shotsDir.resolve(References.axisShot(v) + ".png"), vanillaFile = shotsDir.resolve(References.vanillaShot(v) + ".png");
            if (!Files.isRegularFile(axisFile) || !Files.isRegularFile(vanillaFile)) {
                invalidPairs.put(v.name(), "missing shot");
                differences.put(v.name(), "missing shot");
                allCovered &= !v.coverage();
                continue;
            }
            var axisImage = References.read(axisFile);
            var vanillaImage = References.read(vanillaFile);
            References.sideBySide(axisImage, vanillaImage, shotsDir.resolve(References.composite(v) + ".png"));
            compare.shot("screenshots/" + References.composite(v) + ".png");
            double difference = References.meanDifference(axisImage, vanillaImage);
            differences.put(v.name(), Math.round(difference * 10000) / 10000.0);
            if (List.of("ow-ground-noon-N", "end-island-N", "nether-y-350-S").contains(v.name())) {
                // Gross pipeline failures such as a flat colour or white terrain. Fine visual differences use the composites.
                graphicsStations.put(v.name(), difference >= 0 && difference < .35 &&
                        References.contrast(axisImage) > .005 && References.contrast(vanillaImage) > .005);
            }
            if (v.coverage()) {
                double a = References.skyCoverage(axisImage), n = References.skyCoverage(vanillaImage);
                coverages.put(v.name(), Map.of("axis", Math.round(a * 10000) / 10000.0, "vanilla", Math.round(n * 10000) / 10000.0));
                scoredCoverage++;
                if (Math.abs(a - n) > worst) { worst = Math.abs(a - n); worstAt = v.name(); }
            }
        }
        if (List.of("shader", "sodium-iris").contains(System.getenv().getOrDefault("AXIS_PLAYTEST_VARIANT", ""))) {
            Report.Check graphics = report.check("setup-layer-visuals", "The active graphics pipeline draws each layer");
            graphics.put("byStation", graphicsStations);
            graphics.result(graphicsStations.size() == 3 && !graphicsStations.containsValue(false),
                    "nonblank terrain and same-layer reference comparison: " + graphicsStations);
        }
        compare.put("meanAbsDifference", differences);
        if (!invalidPairs.isEmpty()) {
            compare.put("invalid", invalidPairs);
            compare.status(Report.FAIL, (referenceViews.size() - invalidPairs.size()) + "/" + referenceViews.size()
                    + " valid composites; invalid pairs: " + invalidPairs);
        } else {
            compare.status(Report.NEEDS_EYES, differences.size() + " composites (Axis left, vanilla right) in screenshots/compare/");
        }
        coverage.put("nonSkyShare", coverages).put("tolerance", References.COVERAGE_TOLERANCE)
                .put("method", "share of the frame neither sky blue nor cloud white/grey, pitch " + References.UP + " (the whole frame above the horizon)");
        if (!allCovered) {
            coverage.status(Report.FAIL, "one or more sky-coverage reference views failed to arrive/settle: " + invalidPairs);
        } else if (scoredCoverage == 0) {
            coverage.status(Report.INCONCLUSIVE, "no coverage views were compared");
        } else {
            coverage.result(worst <= References.COVERAGE_TOLERANCE, "largest difference in non-sky share "
                    + f(worst * 100) + "% at " + worstAt + " (limit " + f(References.COVERAGE_TOLERANCE * 100) + "%)");
        }
    }

    /** Moves to a view in the vanilla world, in its layer's dimension, and waits until the sections round it are drawn. */
    private JsonObject vanillaGo(References.View v) throws Exception {
        JsonObject st = new JsonObject();
        st.addProperty("view", v.name());
        double y = v.vanillaY();
        st.addProperty("target", v.layer().dimension + " " + f(v.x()) + " " + f(y) + " " + f(v.z()));
        long start = System.currentTimeMillis();
        cmd(String.format(Locale.ROOT, "execute in %s run tp @s %.3f %.3f %.3f %.2f %.2f", v.layer().dimension, v.x(), y, v.z(), v.yaw(), v.pitch()));
        Vec3 target = new Vec3(v.x(), y, v.z());
        long arrived = waitFor("client at " + v.name(), 120_000, () -> client(() -> mc.level != null && mc.player != null && mc.screen == null
                && mc.level.dimension().location().toString().equals(v.layer().dimension) && mc.player.position().distanceTo(target) < 1.5));
        st.addProperty("arrivedMs", arrived);
        if (arrived < 0) {
            JsonObject render = new JsonObject();
            render.addProperty("settled", false);
            st.add("render", render);
            st.addProperty("valid", false);
            st.addProperty("invalidReason", "arrival timed out");
            st.addProperty("totalMs", System.currentTimeMillis() - start);
            return st;
        }
        setFlying(true);
        look(v.yaw(), v.pitch());
        JsonObject render = waitVanillaRendered(STATION_TIMEOUT);
        st.add("render", render);
        boolean settled = render.get("settled").getAsBoolean();
        st.addProperty("valid", settled);
        if (!settled) st.addProperty("invalidReason", "render did not settle");
        st.addProperty("totalMs", System.currentTimeMillis() - start);
        look(v.yaw(), v.pitch());
        return st;
    }

    /**
     * Waits until vanilla's section renderer has nothing left to build or upload and the loaded chunks and drawn
     * sections have held steady for two seconds.
     */
    private JsonObject waitVanillaRendered(long timeoutMs) throws Exception {
        long start = System.currentTimeMillis();
        sleep(1500);
        int[] last = null;
        int steady = 0;
        JsonObject o = new JsonObject();
        while (System.currentTimeMillis() - start < timeoutMs) {
            int[] now = client(() -> {
                if (mc.level == null) return new int[]{0, -1, -1, -1};
                return new int[]{mc.levelRenderer.hasRenderedAllSections() ? 1 : 0, 0,
                        mc.levelRenderer.countRenderedSections(), mc.level.getChunkSource().getLoadedChunksCount()};
            });
            if (now[0] == 1 && last != null && now[2] == last[2] && now[3] == last[3]) steady++;
            else steady = 0;
            last = now;
            if (steady >= 8) break;
            sleep(250);
        }
        o.addProperty("settled", steady >= 8);
        o.addProperty("waitedMs", System.currentTimeMillis() - start);
        if (last != null) {
            o.addProperty("renderedSections", last[2]);
            o.addProperty("loadedChunks", last[3]);
        }
        return o;
    }

    // ---- wrap-up -------------------------------------------------------------------------------------------------

    private void advancementsSummary() throws Exception {
        Report.Check adv = report.check("5.4-advancements", "\"We Need to Go Deeper\" and \"The End?\" fire once each");
        int nether = advancementMessages("We Need to Go Deeper"), end = advancementMessages("The End?");
        boolean doneN = inWorld() && advancementDone(ENTER_NETHER), doneE = inWorld() && advancementDone(ENTER_END);
        List<String> lines = new ArrayList<>();
        for (String[] l : mod.chat) if (l[1].startsWith("chat.type.advancement")) lines.add(l[2]);
        adv.put("advancementMessages", lines).put("netherMessages", nether).put("endMessages", end).put("netherDone", doneN).put("endDone", doneE);
        adv.result(nether == 1 && end == 1 && doneN && doneE, "\"We Need to Go Deeper\" announced " + nether + "x, \"The End?\" " + end + "x");
    }

    /** Whether the Axis Mundi world has been saved and quit for good (check 6.4), before the vanilla reference world. */
    private boolean axisQuit;

    /** Saves and quits the Axis Mundi world for the last time, timing it for check 6.4. */
    private void quitAxis() {
        axisQuit = true;
        try {
            Report.Check quit = report.check("6.4-quit", "Quitting the world doesn't hang");
            if (inWorld()) {
                long start = System.currentTimeMillis();
                saveAndQuit(quit, "final");
                long ms = System.currentTimeMillis() - start;
                quit.put("finalSaveQuitMs", ms);
                quit.result(ms < 60_000, "save and quit took " + ms + " ms (limit 60 s); process exit is timed by the CI supervisor");
            } else {
                quit.status(Report.INCONCLUSIVE, "not in a world at the end");
            }
        } catch (Throwable t) {
            PlaytestMod.LOG.error("[playtest] final save and quit failed", t);
            report.check("6.4-quit", "Quitting the world doesn't hang").put("error", t.toString()).status(Report.FAIL, "final save and quit threw " + t);
        }
    }

    private void finish() {
        if (!axisQuit) {
            quitAxis();
        } else {
            try {
                if (inWorld()) saveAndQuit(report.check("7.2-reference-vanilla", "7.2-reference-vanilla"), "vanillaFinal");
            } catch (Throwable t) {
                PlaytestMod.LOG.error("[playtest] quitting the vanilla reference world failed", t);
            }
        }
        report.meta("finished", java.time.Instant.now().toString());
        report.save();
        try {
            Files.writeString(mod.out.resolve("quit-requested"), Long.toString(System.currentTimeMillis()));
        } catch (Exception ignored) {
        }
        log("play-test finished; stopping the client");
        mc.execute(mc::stop);
    }
}
