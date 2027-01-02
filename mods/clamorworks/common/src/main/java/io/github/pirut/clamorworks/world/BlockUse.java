package io.github.pirut.clamorworks.world;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A right click on any block, vanilla ones included, before the block itself or the item in hand gets to see it: how a tag goes onto a
 * chest without opening the chest. Add listeners while the mod starts up; both loaders call {@link #click}.
 */
public final class BlockUse {
    public interface Listener {
        /**
         * Called on both sides, for each hand in turn; the player is not a spectator. Return true if the click was for you: nothing else
         * happens with it then. Both sides must come to the same answer, and only the server may change anything.
         */
        boolean use(Player player, InteractionHand hand, BlockHitResult hit);
    }

    private static final List<Listener> ALL = new CopyOnWriteArrayList<>(), SWALLOWED = new CopyOnWriteArrayList<>();

    public static void listen(Listener l) {
        ALL.add(l);
    }

    /** Clicks that are to come to nothing, for a gun whose trigger is that key: if {@code l} says so, no block, item or hand does anything. Asked first. */
    public static void swallow(Listener l) {
        SWALLOWED.add(l);
    }

    private static boolean quiet;

    /** Runs something that looks like a click to others, such as a question to a mod that guards land, without our own listeners taking it for one. Server thread only. */
    public static <T> T quietly(Supplier<T> ask) {
        boolean before = quiet;
        quiet = true;
        try {
            return ask.get();
        } finally {
            quiet = before;
        }
    }

    /** For the loaders. PASS: go on as usual. Anything else ends the click with that result; only a success swings the arm. */
    public static InteractionResult click(Player player, InteractionHand hand, BlockHitResult hit) {
        if (player.isSpectator() || quiet && !player.level().isClientSide) return InteractionResult.PASS;
        for (Listener l : SWALLOWED) if (l.use(player, hand, hit)) return InteractionResult.FAIL;
        for (Listener l : ALL) if (l.use(player, hand, hit)) return InteractionResult.sidedSuccess(player.level().isClientSide);
        return InteractionResult.PASS;
    }

    private BlockUse() {}
}
