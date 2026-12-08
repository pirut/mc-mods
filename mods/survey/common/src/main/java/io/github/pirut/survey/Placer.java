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
    private static int clock;

    private Placer() {
    }

    public static void reset() {
        XZ.clear();
        COMPLAINED.clear();
    }

    public static void tick(MinecraftServer server) {
        if (++clock % EVERY_TICKS != 0 || !Earth.present() || Discrepancies.all().isEmpty()) return;
        SurveyData data = SurveyData.of(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator()) continue;
            ServerLevel level = player.serverLevel();
            String dim = level.dimension().location().toString();
            for (Discrepancy d : Discrepancies.all()) {
                SurveyData.Placed at = data.placed(d.id());
                if (at == null) {
                    tryPlace(level, dim, player, d, data);
                } else if (at.dimension().equals(dim) && near(player, at.pos(), d.findRadius())) {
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
