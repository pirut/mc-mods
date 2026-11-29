package io.github.pirut.compat;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Warps held back until their Earth landing cubes are ready (see {@link EarthCompat#landingState}). Server thread.
 * Each tick, a held Warp Scroll is used again once its cubes are loaded, if the player still holds the same scroll
 * in the same world; it is dropped with a failure message when the wait runs out.
 */
public final class EarthWarps {
    private record Scroll(ServerPlayer player, ServerLevel level, InteractionHand hand, ItemStack stack, BlockPos dest) {}

    private static final Map<UUID, Scroll> scrolls = new HashMap<>();

    private EarthWarps() {}

    public static boolean pending(ServerPlayer player) {
        return scrolls.containsKey(player.getUUID());
    }

    public static void deferScroll(ServerPlayer player, ServerLevel level, InteractionHand hand, ItemStack stack, BlockPos dest) {
        scrolls.put(player.getUUID(), new Scroll(player, level, hand, stack, dest));
    }

    private record Warm(ServerLevel level, BlockPos dest, long untilNanos) {}

    /** Destinations whose landing cubes are kept requested, so a fizzled warp's retry finds them loaded. */
    private static final java.util.List<Warm> warm = new java.util.ArrayList<>();

    /** Keeps asking Earth Platform's workers for the cubes round {@code dest} every tick for {@code seconds}. No items. */
    public static void keepWarm(ServerLevel level, BlockPos dest, int seconds) {
        warm.removeIf(w -> w.level == level && w.dest.equals(dest));
        warm.add(new Warm(level, dest.immutable(), System.nanoTime() + seconds * 1_000_000_000L));
    }

    static void onServerTick(ServerTickEvent.Post event) {
        if (!warm.isEmpty()) {
            long now = System.nanoTime();
            warm.removeIf(w -> now > w.untilNanos);
            for (Warm w : warm) {
                EarthCompat.landingReady(w.level, w.dest);
            }
        }
        if (scrolls.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<UUID, Scroll>> it = scrolls.entrySet().iterator();
        while (it.hasNext()) {
            Scroll s = it.next().getValue();
            if (s.player.isRemoved() || s.player.level() != s.level || s.player.getItemInHand(s.hand) != s.stack) {
                it.remove();
                continue;
            }
            switch (EarthCompat.landingState(s.level, s.dest, s.player.getUUID(), EarthCompat.WarpKind.SCROLL)) {
                case WAITING -> {
                    if (s.level.getServer().getTickCount() % 20 == 0) {
                        s.player.displayClientMessage(EarthCompat.landingWaitMessage(), true);
                    }
                }
                case READY, HELD -> {
                    it.remove();
                    s.stack.use(s.level, s.player, s.hand);
                }
                case FAILED -> {
                    it.remove();
                    s.player.displayClientMessage(EarthCompat.landingFailedMessage("Warp Scroll"), false);
                }
            }
        }
    }
}
