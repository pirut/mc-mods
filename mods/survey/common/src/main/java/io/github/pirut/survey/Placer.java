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
import java.util.HashSet;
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
    /** The step each site is laying now. */
    private static final Map<String, Site.Job> JOBS = new HashMap<>();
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
        JOBS.clear();
        PREVIEWS.clear();
        previewJob = null;
    }

    /** Operator previews ({@code /survey admin build}): steps queued at a fixed base, built in any world. */
    private static final java.util.ArrayDeque<Preview> PREVIEWS = new java.util.ArrayDeque<>();

    private record Preview(ServerLevel level, Discrepancy d, BlockPos base, int step, net.minecraft.commands.CommandSourceStack source) {
    }

    /** Builds a point at {@code base} in any level, for testing content. Nothing is recorded. */
    public static void preview(ServerLevel level, Discrepancy d, BlockPos base, net.minecraft.commands.CommandSourceStack source) {
        if (d.kind() != Discrepancy.Kind.SITE) {
            boolean ok = place(level, d, base);
            source.sendSuccess(() -> Component.literal(ok ? "Built " + d.id() : "Couldn't build " + d.id() + " (see the log)"), true);
            return;
        }
        PREVIEWS.add(new Preview(level, d, base, 0, source));
    }

    private static Site.Job previewJob;

    private static void runPreview() {
        Preview p = PREVIEWS.peek();
        if (p == null) return;
        if (p.step() >= p.d().steps().size()) {
            PREVIEWS.poll();
            p.source().sendSuccess(() -> Component.literal("Built " + p.d().id() + " (" + p.d().steps().size() + " steps)"), true);
            Survey.LOG.info("Preview of {} built at {}", p.d().id(), p.base().toShortString());
            return;
        }
        Site.Step step = p.d().steps().get(p.step());
        if (previewJob == null) {
            BlockPos[] bounds = Site.bounds(p.level(), step, p.base());
            if (bounds == null || !Site.loaded(p.level(), bounds[0], bounds[1])) {
                PREVIEWS.poll();
                previewJob = null;
                Survey.LOG.warn("Preview of {} stopped at step {}", p.d().id(), p.step() + 1);
                p.source().sendFailure(Component.literal("Stopped " + p.d().id() + " at step " + (p.step() + 1) + " ("
                        + Site.describe(step) + "): " + (bounds == null ? "its structure is missing" : "not all of it is loaded")));
                return;
            }
            previewJob = new Site.Job(step, p.base(), bounds[0], bounds[1]);
        }
        Boolean done = previewJob.run(p.level(), BLOCKS_PER_TICK);
        if (done == null) {
            PREVIEWS.poll();
            p.source().sendFailure(Component.literal("Step " + (p.step() + 1) + " (" + Site.describe(step) + ") failed; see the log"));
            Survey.LOG.warn("Preview of {} failed at step {} ({})", p.d().id(), p.step() + 1, Site.describe(step));
            previewJob = null;
        } else if (done) {
            previewJob = null;
            PREVIEWS.poll();
            PREVIEWS.addFirst(new Preview(p.level(), p.d(), p.base(), p.step() + 1, p.source()));
        }
    }

    public static void tick(MinecraftServer server) {
        runPreview();
        if (!Earth.present() || Discrepancies.all().isEmpty()) return;
        SurveyData data = SurveyData.of(server);
        if (!JOBS.isEmpty()) runJobs(server, data);
        if (++clock % EVERY_TICKS != 0) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator()) continue;
            ServerLevel level = player.serverLevel();
            String dim = level.dimension().location().toString();
            for (Discrepancy d : Discrepancies.all()) {
                SurveyData.Placed at = data.placed(d.id());
                if (at == null && d.kind() == Discrepancy.Kind.SITE) {
                    startSite(level, dim, player, d, data);
                } else if (at == null) {
                    tryPlace(level, dim, player, d, data);
                } else if (at.dimension().equals(dim) && near(player, at.pos().offset(d.findOffset()), d.findRadius())) {
                    found(player, d, data);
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

    /** Starts (or picks up) a site's next step once a player is near its base. */
    private static void startSite(ServerLevel level, String dim, ServerPlayer player, Discrepancy d, SurveyData data) {
        if (JOBS.containsKey(d.id())) return;
        SurveyData.Building b = data.building(d.id());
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
            Integer y = baseY(level, d, x, z);
            if (y == null) return;
            b = new SurveyData.Building(dim, new BlockPos(x, y, z), 0);
            data.build(d.id(), b);
            Survey.LOG.info("Building site {} at {} ({} steps)", d.id(), b.base().toShortString(), d.steps().size());
        }
        if (!b.dimension().equals(dim) || !near(player, b.base(), SITE_RANGE)) return;
        if (b.stepsDone() >= d.steps().size()) {
            finishSite(d, b, data);
            return;
        }
        Site.Step step = d.steps().get(b.stepsDone());
        BlockPos[] bounds = Site.bounds(level, step, b.base());
        if (bounds == null) {
            if (COMPLAINED.add(d.id())) Survey.LOG.error("Site {} step {}: {} is missing", d.id(), b.stepsDone() + 1, Site.describe(step));
            return;
        }
        if (!Site.loaded(level, bounds[0], bounds[1])) return;
        JOBS.put(d.id(), new Site.Job(step, b.base(), bounds[0], bounds[1]));
    }

    private static void runJobs(MinecraftServer server, SurveyData data) {
        int budget = BLOCKS_PER_TICK;
        for (var it = JOBS.entrySet().iterator(); it.hasNext() && budget > 0; ) {
            var e = it.next();
            Discrepancy d = Discrepancies.get(e.getKey());
            SurveyData.Building b = data.building(e.getKey());
            ServerLevel level = b == null ? null : server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION, net.minecraft.resources.ResourceLocation.parse(b.dimension())));
            if (d == null || b == null || level == null) {
                it.remove();
                continue;
            }
            Boolean done = e.getValue().run(level, budget);
            budget -= BLOCKS_PER_TICK / Math.max(1, JOBS.size());
            if (done == null) {
                if (COMPLAINED.add(d.id())) Survey.LOG.error("Site {} step {} ({}) could not be built; it will be tried again",
                        d.id(), b.stepsDone() + 1, Site.describe(e.getValue().step));
                it.remove();
            } else if (done) {
                it.remove();
                SurveyData.Building next = new SurveyData.Building(b.dimension(), b.base(), b.stepsDone() + 1);
                data.build(d.id(), next);
                if (next.stepsDone() >= d.steps().size()) finishSite(d, next, data);
            }
        }
    }

    private static void finishSite(Discrepancy d, SurveyData.Building b, SurveyData data) {
        data.build(d.id(), null);
        data.place(d.id(), b.dimension(), b.base());
        Survey.LOG.info("Site {} is built", d.id());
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
