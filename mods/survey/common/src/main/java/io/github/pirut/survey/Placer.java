package io.github.pirut.survey;

import io.github.pirut.lib.Titles;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Once a second: places each point when a player is near enough for its ground to be loaded, and logs a find when a
 * player reaches a placed point.
 */
public final class Placer {
    private static final int EVERY_TICKS = 20;
    /** Points are placed when a player is this close horizontally, so the ground under them is loaded. */
    private static final int PLACE_RANGE = 64;

    /** Each point's block x and z in each level (a world's projection never changes), cleared on reload. */
    private static final Map<String, double[]> XZ = new HashMap<>();
    /** Points already reported as unplaceable, so the log says it once. */
    private static final Set<String> COMPLAINED = new HashSet<>();
    /** Blocks a site may lay per tick, across all sites. */
    private static final int BLOCKS_PER_TICK = 16_384;
    /** A site keeps building while a player is this close to its base. */
    private static final int SITE_RANGE = 256;
    private static int clock;

    private Placer() {
    }

    public static void reset() {
        XZ.clear();
        COMPLAINED.clear();
        WORK.clear();
        PREVIEWS.clear();
        Generation.reset();
    }

    /** Operator previews ({@code /survey admin build}): sites built at a fixed base in any world, cube by cube. */
    private static final List<Work> PREVIEWS = new ArrayList<>();

    /** Builds a point at {@code base} in any level, for testing content. Nothing is recorded. */
    public static void preview(ServerLevel level, Discrepancy d, BlockPos base, net.minecraft.commands.CommandSourceStack source) {
        if (d.kind() != Discrepancy.Kind.SITE) {
            boolean ok = place(level, d, base);
            source.sendSuccess(() -> Component.literal(ok ? "Built " + d.id() : "Couldn't build " + d.id() + " (see the log)"), true);
            return;
        }
        Work w = new Work(level);
        w.preview = d;
        w.source = source;
        w.building = new SurveyData.Building(level.dimension().location().toString(), base, 0);
        PREVIEWS.add(w);
    }

    private static void runPreview() {
        if (PREVIEWS.isEmpty()) return;
        int each = BLOCKS_PER_TICK / PREVIEWS.size();
        PREVIEWS.removeIf(w -> !runSite(w.preview, w.building, w, null, each));
    }

    public static void tick(MinecraftServer server) {
        clock++;
        runPreview();
        if (!Earth.present() || Discrepancies.all().isEmpty()) return;
        SurveyData data = SurveyData.of(server);
        if (!WORK.isEmpty()) runJobs(server, data);
        if (clock % EVERY_TICKS != 0) return;
        java.time.Instant now = java.time.Instant.now();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator()) continue;
            ServerLevel level = player.serverLevel();
            String dim = level.dimension().location().toString();
            for (Discrepancy d : Discrepancies.all()) {
                if (!d.conditions().released(now)) continue;
                SurveyData.Placed at = data.placed(d.id());
                // A point that waits on other finds is built only once someone who has made them comes near, and
                // only they can log it. A site that has started keeps building for anyone.
                boolean unlocked = d.conditions().unlocked(data.finds(player.getUUID()));
                if (!unlocked && at == null && data.building(d.id()) == null) continue;
                if (d.kind() == Discrepancy.Kind.SITE && (at == null || data.building(d.id()) != null)) {
                    startSite(level, dim, player, d, data);
                }
                if (at == null && d.kind() == Discrepancy.Kind.SITE) {
                    // still being built
                } else if (at == null) {
                    tryPlace(level, dim, player, d, data);
                } else if (at.dimension().equals(dim)) {
                    BlockPos heart = at.pos().offset(d.findOffset());
                    boolean findable = unlocked && d.conditions().findable(level);
                    if (findable && near(player, heart, d.findRadius())) found(player, d, data);
                    Sound s = d.sound();
                    if (s != null && findable && s.due(d.id(), clock / EVERY_TICKS) && near(player, heart, s.radius())
                            && !(s.untilFound() && data.finds(player.getUUID()).contains(d.id()))) s.play(player, heart);
                }
            }
        }
    }

    /** The block x and z of a point in this level, or null when the level is not an Earth world. */
    public static double[] xz(ServerLevel level, Discrepancy d) {
        String key = level.dimension().location() + "|" + d.id();
        if (XZ.containsKey(key)) return XZ.get(key);
        double[] xz = Earth.toBlock(level, d.latitude(), d.longitude());
        XZ.put(key, xz);
        return xz;
    }

    private static void tryPlace(ServerLevel level, String dim, ServerPlayer player, Discrepancy d, SurveyData data) {
        if (d.anchor() != null) {
            BlockPos base = anchoredBase(data, dim, d);
            if (base == null || !near(player, base, PLACE_RANGE) || !level.isLoaded(base)) return;
            if (place(level, d, base)) data.place(d.id(), dim, base);
            return;
        }
        double[] xz = xz(level, d);
        if (xz == null) return;
        int x = (int) Math.floor(xz[0]), z = (int) Math.floor(xz[1]);
        double dx = player.getX() - x, dz = player.getZ() - z;
        if (dx * dx + dz * dz > (double) PLACE_RANGE * PLACE_RANGE) return;
        Integer y = baseY(level, d, x, z);
        if (y == null) return;
        BlockPos pos = new BlockPos(x, y, z);
        if (place(level, d, pos)) {
            data.place(d.id(), dim, pos);
            Survey.LOG.debug("Placed discrepancy {} at {} in {}", d.id(), pos.toShortString(), dim);
        }
    }

    /**
     * An anchored point's base: its anchor's base plus its offset, once the anchor is built in this level; else null.
     */
    private static BlockPos anchoredBase(SurveyData data, String dim, Discrepancy d) {
        SurveyData.Placed a = data.placed(d.anchor());
        return a == null || !a.dimension().equals(dim) ? null : a.pos().offset(d.anchorOffset());
    }

    /** Starts a site once a player is near its base, and keeps it building while one is. */
    private static void startSite(ServerLevel level, String dim, ServerPlayer player, Discrepancy d, SurveyData data) {
        SurveyData.Building b = data.building(d.id());
        if (b == null && data.placed(d.id()) != null) return; // built and paid off
        if (b == null && d.anchor() != null) {
            BlockPos base = anchoredBase(data, dim, d);
            if (base == null || !near(player, base, PLACE_RANGE)) return;
            b = new SurveyData.Building(dim, base, 0);
            data.build(d.id(), b);
            Survey.LOG.info("Building site {} at {} on {} ({} steps)", d.id(), base.toShortString(), d.anchor(), d.steps().size());
        }
        if (b == null) {
            double[] xz = xz(level, d);
            if (xz == null) return;
            int x = (int) Math.floor(xz[0]), z = (int) Math.floor(xz[1]);
            double dx = player.getX() - x, dz = player.getZ() - z;
            if (dx * dx + dz * dz > (double) PLACE_RANGE * PLACE_RANGE) return;
            BlockPos base;
            if (builtIntoTerrain(d)) {
                // Its shapes are already in the generated ground: the base must be the one the cube workers used.
                base = Generation.base(level, d, (gx, gz) -> Earth.groundY(level, gx, gz));
            } else {
                Integer y = baseY(level, d, x, z);
                base = y == null ? null : new BlockPos(x, y, z);
            }
            if (base == null) return;
            b = new SurveyData.Building(dim, base, 0);
            data.build(d.id(), b);
            Survey.LOG.info("Building site {} at {} ({} steps)", d.id(), b.base().toShortString(), d.steps().size());
        }
        if (!b.dimension().equals(dim) || !near(player, b.base(), SITE_RANGE)) return;
        Work w = WORK.get(d.id());
        if (w == null || w.level != level) WORK.put(d.id(), w = new Work(level));
        w.seen = clock;
    }

    /**
     * A site in hand. Each step is laid one 16-block cube at a time, so the parts of the world that are loaded get
     * built now and the rest wait. A cube that is not loaded, or that still owes an earlier step, takes the step as a
     * debt; debts are paid in step order when the cube is loaded, so every cube sees its steps in the order written.
     */
    private static final class Work {
        final ServerLevel level;
        int seen;
        /** Cubes of the current step still to visit. */
        java.util.ArrayDeque<Long> cells;
        Site.Job job;
        long jobCell;
        boolean jobIsDebt;
        int nextDebtScan;
        /** For previews only: the point, who asked, and the building (kept here, not in the world's data). */
        Discrepancy preview;
        net.minecraft.commands.CommandSourceStack source;
        SurveyData.Building building;
        boolean told;

        Work(ServerLevel level) {
            this.level = level;
        }
    }

    private static final Map<String, Work> WORK = new HashMap<>();
    /** Sites keep building for this long after the last time a player was seen near them. */
    private static final int LINGER_TICKS = 3 * EVERY_TICKS;

    private static void runJobs(MinecraftServer server, SurveyData data) {
        int each = BLOCKS_PER_TICK / Math.max(1, WORK.size());
        for (var it = WORK.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            Discrepancy d = Discrepancies.get(e.getKey());
            SurveyData.Building b = data.building(e.getKey());
            Work w = e.getValue();
            if (d == null || b == null || clock - w.seen > LINGER_TICKS) {
                it.remove();
                continue;
            }
            if (!runSite(d, b, w, data, each)) it.remove();
        }
    }

    /**
     * Spends up to {@code budget} blocks on a site. Returns false once nothing is left to do there. {@code data} is
     * null for a preview, which keeps its progress in the work itself.
     */
    private static boolean runSite(Discrepancy d, SurveyData.Building b, Work w, @org.jetbrains.annotations.Nullable SurveyData data, int budget) {
        ServerLevel level = w.level;
        List<Site.Step> steps = d.steps();
        for (int guard = 0; budget > 0 && guard < 4096; guard++) {
            if (w.job != null) {
                Boolean done = w.job.run(level, budget);
                budget -= w.job.spent;
                if (done != null && !done) continue;
                int k = w.jobIsDebt ? b.debts().get(w.jobCell).get(0) : b.stepsDone();
                if (done == null && COMPLAINED.add(d.id() + "/" + k))
                    Survey.LOG.error("Site {} step {} ({}) could not be built; skipping it", d.id(), k + 1, Site.describe(steps.get(k)));
                if (w.jobIsDebt) {
                    List<Integer> owed = b.debts().get(w.jobCell);
                    owed.remove(0);
                    if (owed.isEmpty()) b.debts().remove(w.jobCell);
                    if (data != null) data.touched();
                    w.job = owed.isEmpty() ? null : cellJob(level, steps.get(owed.get(0)), b, w.jobCell); // same cube, next step
                    continue;
                }
                w.job = null;
                continue;
            }
            // Pay a debt where a cube has come in.
            if (!b.debts().isEmpty() && clock >= w.nextDebtScan) {
                boolean found = false;
                for (var debt : b.debts().entrySet()) {
                    long cell = debt.getKey();
                    Site.Step step = steps.get(debt.getValue().get(0));
                    Site.Job job = cellJob(level, step, b, cell);
                    if (job == null) continue;
                    w.job = job;
                    w.jobCell = cell;
                    w.jobIsDebt = true;
                    found = true;
                    break;
                }
                if (found) continue;
                w.nextDebtScan = clock + EVERY_TICKS;
            }
            // Lay the next cube of the current step.
            if (b.stepsDone() >= steps.size() && data == null) {
                if (!w.told) {
                    w.told = true;
                    int waiting = b.debts().size();
                    Survey.LOG.info("Preview of {} built at {}{}", d.id(), b.base().toShortString(), waiting == 0 ? "" : " (" + waiting + " cubes wait to load)");
                    w.source.sendSuccess(() -> Component.literal("Built " + d.id() + (waiting == 0 ? "" : "; " + waiting
                            + " far parts will fill in when they load")), true);
                }
                if (b.debts().isEmpty()) Survey.LOG.info("Preview of {} is complete", d.id());
                return !b.debts().isEmpty();
            }
            if (b.stepsDone() >= steps.size()) {
                if (data.placed(d.id()) == null) {
                    data.place(d.id(), b.dimension(), b.base());
                    Survey.LOG.info("Site {} is built{}", d.id(), b.debts().isEmpty() ? "" : " (" + b.debts().size() + " cubes wait for players)");
                }
                if (b.debts().isEmpty()) {
                    Survey.LOG.info("Site {} is complete", d.id());
                    data.build(d.id(), null);
                    return false;
                }
                return true;
            }
            Site.Step step = steps.get(b.stepsDone());
            if (data != null && step instanceof Site.Shape && builtIntoTerrain(d)) {
                // Laid as the ground generated (see Generation); laying it again would only flicker.
                b = new SurveyData.Building(b.dimension(), b.base(), b.stepsDone() + 1, b.debts());
                data.build(d.id(), b);
                continue;
            }
            if (w.cells == null) {
                BlockPos[] bounds = Site.bounds(level, step, b.base());
                if (bounds == null) {
                    if (COMPLAINED.add(d.id())) Survey.LOG.error("Site {} step {}: {} is missing", d.id(), b.stepsDone() + 1, Site.describe(step));
                    return true;
                }
                w.cells = new java.util.ArrayDeque<>();
                if (step instanceof Site.Shape) {
                    for (int cx = bounds[0].getX() >> 4; cx <= bounds[1].getX() >> 4; cx++)
                        for (int cz = bounds[0].getZ() >> 4; cz <= bounds[1].getZ() >> 4; cz++)
                            for (int cy = bounds[0].getY() >> 4; cy <= bounds[1].getY() >> 4; cy++)
                                w.cells.add(net.minecraft.core.SectionPos.asLong(cx, cy, cz));
                } else {
                    w.cells.add(net.minecraft.core.SectionPos.asLong(bounds[0]));
                }
            }
            Long cell = w.cells.poll();
            if (cell == null) {
                w.cells = null;
                b = new SurveyData.Building(b.dimension(), b.base(), b.stepsDone() + 1, b.debts());
                if (data != null) data.build(d.id(), b);
                else w.building = b;
                continue;
            }
            Site.Job job = b.debts().containsKey(cell) ? null : cellJob(level, step, b, cell);
            if (job == null) {
                b.debts().computeIfAbsent(cell, c -> new ArrayList<>()).add(b.stepsDone());
                if (data != null) data.touched();
                budget -= 64; // looking costs a little
                continue;
            }
            w.job = job;
            w.jobCell = cell;
            w.jobIsDebt = false;
        }
        return true;
    }

    /** The part of a step inside one cube, ready to lay; null while that cube (or the whole of a non-shape) is not loaded. */
    private static Site.Job cellJob(ServerLevel level, Site.Step step, SurveyData.Building b, long cell) {
        BlockPos[] bounds = Site.bounds(level, step, b.base());
        if (bounds == null) return null;
        if (!(step instanceof Site.Shape)) {
            return Site.loaded(level, bounds[0], bounds[1]) ? new Site.Job(step, b.base(), bounds[0], bounds[1]) : null;
        }
        int x0 = net.minecraft.core.SectionPos.sectionToBlockCoord(net.minecraft.core.SectionPos.x(cell));
        int y0 = net.minecraft.core.SectionPos.sectionToBlockCoord(net.minecraft.core.SectionPos.y(cell));
        int z0 = net.minecraft.core.SectionPos.sectionToBlockCoord(net.minecraft.core.SectionPos.z(cell));
        if (!level.isLoaded(new BlockPos(x0 + 8, y0 + 8, z0 + 8))) return null;
        BlockPos lo = new BlockPos(Math.max(x0, bounds[0].getX()), Math.max(y0, bounds[0].getY()), Math.max(z0, bounds[0].getZ()));
        BlockPos hi = new BlockPos(Math.min(x0 + 15, bounds[1].getX()), Math.min(y0 + 15, bounds[1].getY()), Math.min(z0 + 15, bounds[1].getZ()));
        Site.Job job = new Site.Job(step, b.base(), lo, hi);
        job.open = c -> !b.debts().containsKey(c);
        return job;
    }

    /** Whether a site's shapes are built into Earth's terrain as it generates, rather than here. */
    private static boolean builtIntoTerrain(Discrepancy d) {
        return Earth.decorating() && Generation.generated(d);
    }

    /** Where the point's base goes: its elevation if it has one, or the ground; null while that is not loaded. */
    private static Integer baseY(ServerLevel level, Discrepancy d, int x, int z) {
        int y;
        if (d.elevation().isPresent()) {
            y = Earth.seaLevel(level) + (int) Math.round(d.elevation().getAsDouble());
        } else {
            if (!level.isLoaded(new BlockPos(x, 0, z)) && !level.hasChunk(x >> 4, z >> 4)) return null;
            y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (y <= level.getMinBuildHeight()) return null; // no ground known here yet
        }
        BlockPos pos = new BlockPos(x, y, z);
        return level.isLoaded(pos) && level.isLoaded(pos.below()) ? y : null;
    }

    /** Puts the point in the world. Returns false (and tries again later) if it cannot be placed yet. */
    public static boolean place(ServerLevel level, Discrepancy d, BlockPos pos) {
        return switch (d.kind()) {
            case SIGN -> sign(level, d, pos);
            case STRUCTURE -> structure(level, d, pos);
            case SITE -> false; // built step by step, see startSite
            case SOUND -> true; // nothing to build: it is only heard
        };
    }

    private static boolean sign(ServerLevel level, Discrepancy d, BlockPos pos) {
        level.setBlock(pos, Blocks.OAK_SIGN.defaultBlockState(), 3);
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) return false;
        SignText text = new SignText();
        for (int i = 0; i < d.text().size(); i++) text = text.setMessage(i, Component.literal(d.text().get(i)));
        sign.setText(text, true);
        sign.setText(text, false);
        sign.setWaxed(true); // players read it; nobody edits it
        sign.setChanged();
        level.sendBlockUpdated(pos, sign.getBlockState(), sign.getBlockState(), 3);
        return true;
    }

    private static boolean structure(ServerLevel level, Discrepancy d, BlockPos pos) {
        Optional<StructureTemplate> found = level.getStructureManager().get(d.structure());
        if (found.isEmpty()) {
            if (COMPLAINED.add(d.id())) Survey.LOG.error("Discrepancy {}: no structure {}", d.id(), d.structure());
            return false;
        }
        StructureTemplate template = found.get();
        Vec3i size = template.getSize();
        BlockPos origin = pos.offset(-size.getX() / 2, 0, -size.getZ() / 2);
        BlockPos far = origin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1);
        if (!level.isLoaded(origin) || !level.isLoaded(far)
                || !level.isLoaded(new BlockPos(origin.getX(), origin.getY(), far.getZ()))
                || !level.isLoaded(new BlockPos(far.getX(), origin.getY(), origin.getZ()))) return false;
        return template.placeInWorld(level, origin, origin, new StructurePlaceSettings(), level.random, 2);
    }

    private static boolean near(ServerPlayer player, BlockPos pos, int radius) {
        double dx = player.getX() - (pos.getX() + 0.5), dz = player.getZ() - (pos.getZ() + 0.5);
        double dy = player.getY() - pos.getY();
        return dx * dx + dz * dz <= (double) radius * radius && Math.abs(dy) <= radius + 4;
    }

    private static void found(ServerPlayer player, Discrepancy d, SurveyData data) {
        if (!data.find(player.getUUID(), d.id())) return;
        String code = Codes.forPlayer(d, player.getGameProfile().getName());
        Titles.show(player, Component.translatableWithFallback("survey.found.title", "Discrepancy %s", d.id()),
                code == null ? Component.translatableWithFallback("survey.found.logged", "Logged")
                        : Component.translatableWithFallback("survey.found.subtitle", "Logged. Code: %s", code));
        player.sendSystemMessage(codeLine(d, code));
        FindReport.send(player.getGameProfile().getName(), code);
        FoundTrigger.INSTANCE.trigger(player, d.id(), data.finds(player.getUUID()).size());
        Compass.found(player, d.id(), data.finds(player.getUUID()));
    }

    /** "Discrepancy 001 logged. Code: XXXX", with the code a click away from the clipboard. */
    public static Component codeLine(Discrepancy d, String codeText) {
        if (codeText == null) return Component.translatableWithFallback("survey.found.chat_nocode", "Discrepancy %s logged.", d.id());
        Component code = Component.literal(codeText).withStyle(s -> s.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, codeText))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.translatableWithFallback("survey.found.copy", "Click to copy the code"))));
        return Component.translatableWithFallback("survey.found.chat", "Discrepancy %s logged. Code: %s", d.id(), code);
    }
}
