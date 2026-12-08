package io.github.pirut.survey;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.LodestoneTracker;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The Survey compass: a vanilla compass aimed (like a lodestone compass) at a point the player has not logged yet.
 * When they log it, every Survey compass they carry turns to the nearest point they still have not logged, and goes
 * dead once there is nothing left. A pack hands it out with {@code /survey admin compass}; its name and lore are
 * translation keys a resource pack can reword. A point with {@code "compass": false} is never chosen as the nearest;
 * a compass aimed at it by id still points there.
 */
public final class Compass {
    /** The custom data key that marks a Survey compass and holds the id it points at ("" when it points nowhere). */
    static final String TAG = "survey_compass";

    private Compass() {
    }

    /** A new compass for this player, aimed at {@code id}, or at the nearest point they have not logged when null. */
    public static ItemStack make(ServerPlayer player, @Nullable String id) {
        ItemStack stack = new ItemStack(Items.COMPASS);
        stack.set(DataComponents.CUSTOM_NAME, Component.translatableWithFallback("survey.compass.name", "Survey Compass")
                .withStyle(s -> s.withItalic(false)));
        aim(player, stack, id != null ? Discrepancies.get(id) : nearest(player, SurveyData.of(player.server).finds(player.getUUID())));
        return stack;
    }

    static boolean is(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return stack.is(Items.COMPASS) && data != null && data.contains(TAG);
    }

    /** After a find: every Survey compass the player carries that pointed at {@code id} turns to the next point. */
    static void found(ServerPlayer player, String id, Set<String> finds) {
        for (ItemStack stack : player.getInventory().items) retarget(player, stack, id, finds);
        for (ItemStack stack : player.getInventory().offhand) retarget(player, stack, id, finds);
    }

    private static void retarget(ServerPlayer player, ItemStack stack, String id, Set<String> finds) {
        if (!is(stack)) return;
        String target = stack.get(DataComponents.CUSTOM_DATA).copyTag().getString(TAG);
        if (!target.equals(id)) return;
        aim(player, stack, nearest(player, finds));
    }

    private static void aim(ServerPlayer player, ItemStack stack, @Nullable Discrepancy d) {
        BlockPos pos = d == null ? null : target(player, d);
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG, pos == null ? "" : d.id());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        if (pos == null) {
            // Not tracked and no target: the needle spins, as a lodestone compass's does when its lodestone is gone.
            stack.set(DataComponents.LODESTONE_TRACKER, new LodestoneTracker(Optional.empty(), false));
            stack.set(DataComponents.LORE, new ItemLore(List.of(Component.translatableWithFallback("survey.compass.dead",
                    "The needle has nothing left to find.").withStyle(s -> s.withItalic(true).withColor(0x7f7f7f)))));
            return;
        }
        stack.set(DataComponents.LODESTONE_TRACKER, new LodestoneTracker(Optional.of(GlobalPos.of(player.serverLevel().dimension(), pos)), false));
        stack.set(DataComponents.LORE, new ItemLore(List.of(Component.translatableWithFallback("survey.compass.lore",
                "It points at something that should not be there.").withStyle(s -> s.withItalic(true).withColor(0x7f7f7f)))));
    }

    /** The nearest point in the player's world that exists now and that they have not logged, or null. */
    static @Nullable Discrepancy nearest(ServerPlayer player, Set<String> finds) {
        Instant now = Instant.now();
        Discrepancy best = null;
        double bestD = Double.MAX_VALUE;
        for (Discrepancy d : Discrepancies.all()) {
            if (!d.compass() || finds.contains(d.id()) || !d.conditions().released(now) || !d.conditions().unlocked(finds)) continue;
            BlockPos pos = target(player, d);
            if (pos == null) continue;
            double dx = pos.getX() - player.getX(), dz = pos.getZ() - player.getZ();
            double dist = dx * dx + dz * dz;
            if (dist < bestD) {
                bestD = dist;
                best = d;
            }
        }
        return best;
    }

    /** Where a compass aims for this point in the player's world: its heart once built, else its place on the map. */
    static @Nullable BlockPos target(ServerPlayer player, Discrepancy d) {
        return target(player, d, 0);
    }

    private static @Nullable BlockPos target(ServerPlayer player, Discrepancy d, int depth) {
        ServerLevel level = player.serverLevel();
        String dim = level.dimension().location().toString();
        SurveyData data = SurveyData.of(player.server);
        SurveyData.Placed at = data.placed(d.id());
        if (at != null) return at.dimension().equals(dim) ? at.pos().offset(d.findOffset()) : null;
        if (d.anchor() != null) {
            // Inside another point: aim at that one until this one is built.
            Discrepancy anchor = Discrepancies.get(d.anchor());
            return anchor == null || depth > 8 ? null : target(player, anchor, depth + 1);
        }
        double[] xz = Placer.xz(level, d);
        if (xz == null) return null;
        return BlockPos.containing(xz[0], player.getY(), xz[1]);
    }
}
