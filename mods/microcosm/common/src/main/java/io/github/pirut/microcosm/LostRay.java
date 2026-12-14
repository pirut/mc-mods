package io.github.pirut.microcosm;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

/** Progress belongs to one connected player. Releasing any part of the gesture resets it. */
final class LostRay {
    static final int LENGTH = 60;
    private int ticks;

    static boolean survival(ServerPlayer player) {
        return player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL;
    }

    static boolean hasRay(ServerPlayer player) {
        return player.getInventory().contains(stack -> stack.getItem() instanceof ShrinkRayItem)
                || player.containerMenu.getCarried().getItem() instanceof ShrinkRayItem;
    }

    static boolean pose(boolean survival, boolean inSlot, boolean crouching, float pitch, boolean emptyHands) {
        return survival && inSlot && crouching && pitch <= -85 && emptyHands;
    }

    int tick(boolean pose, boolean hasRay) {
        if (!pose || hasRay) ticks = 0;
        else if (ticks < LENGTH) ticks++;
        return ticks;
    }
}
