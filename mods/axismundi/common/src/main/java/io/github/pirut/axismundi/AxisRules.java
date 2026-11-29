package io.github.pirut.axismundi;

import java.util.function.IntSupplier;
import javax.annotation.Nullable;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;

/**
 * Dimension rules by height band in {@code axismundi:world}. Vanilla reads these from the level's
 * {@code DimensionType}, which in Axis Mundi is one Overworld-like carrier for all three layers, so the rule
 * mixins ask here instead, by block Y:
 * <ul>
 *   <li>Water evaporates and lava flows fast and far in the Nether band ({@link #ultrawarm}).</li>
 *   <li>Beds work from the lower transition up to the upper transition and explode in the Nether and End bands;
 *       respawn anchors work only in the Nether band ({@link AxisBands#bedsWork}, {@link AxisBands#respawnAnchorsWork}).</li>
 *   <li>Rain, snow and lightning only in the Overworld band ({@link AxisBands#hasWeather}).</li>
 *   <li>Piglins and hoglins zombify outside the Nether band ({@link #piglinSafe}).</li>
 *   <li>Monsters in the Nether band spawn by the Nether's light rule (block light up to 15, light level 7);
 *       everywhere else by the Overworld's ({@link #netherSpawnLight}).</li>
 *   <li>Phantoms spawn only in the Overworld band and the upper transition, never in the Nether, lower transition
 *       or End, with vanilla's night and open-sky checks ({@link #phantomsSpawn}).</li>
 * </ul>
 * Everything is gated on {@link AxisWorlds#isAxisWorld}: other levels keep their own dimension type.
 */
public final class AxisRules {
    /** Vanilla the_nether {@code monster_spawn_block_light_limit}. */
    public static final int NETHER_SPAWN_BLOCK_LIGHT_LIMIT = 15;
    /** Vanilla the_nether {@code monster_spawn_light_level}. */
    public static final IntProvider NETHER_SPAWN_LIGHT_TEST = ConstantInt.of(7);

    private AxisRules() {}

    public static boolean applies(@Nullable LevelReader level) {
        return level instanceof Level l && AxisWorlds.isAxisWorld(l);
    }

    public static boolean ultrawarm(int y) {
        return AxisBands.isUltrawarm(y);
    }

    public static boolean piglinSafe(int y) {
        return y <= AxisBands.NETHER_MAX_Y;
    }

    public static boolean netherSpawnLight(int y) {
        return y <= AxisBands.NETHER_MAX_Y;
    }

    /** Phantoms come only to players in the Overworld band or the upper transition, and only into those bands. */
    public static boolean phantomsSpawn(int playerY) {
        return playerY >= AxisBands.OVERWORLD_MIN_Y && playerY <= AxisBands.UPPER_TRANSITION_MAX_Y;
    }

    public static boolean phantomsSpawn(int playerY, int spawnY) {
        return phantomsSpawn(playerY) && phantomsSpawn(spawnY);
    }

    /**
     * The Y of the fluid being ticked or scheduled on this thread, for the lava rules whose vanilla methods take
     * only a level ({@code getTickDelay}, {@code getDropOff}, {@code getSlopeFindDistance}). Unset means no fluid
     * context, and the lava keeps Overworld behaviour. Always set it with {@link #withFluidY} or {@link #runWithFluidY}, which restore the
     * previous value in {@code finally}.
     */
    public static final class FluidContext {
        public static final int NONE = Integer.MIN_VALUE;
        private static final ThreadLocal<int[]> Y = ThreadLocal.withInitial(() -> new int[]{NONE});

        private FluidContext() {}

        public static int current() {
            return Y.get()[0];
        }

        /** Lava's ultrawarm flag in the Axis world: the fluid's band if known, otherwise Overworld (false). */
        public static boolean ultrawarm() {
            int y = current();
            return y != NONE && AxisRules.ultrawarm(y);
        }
    }

    public static int withFluidY(int y, IntSupplier action) {
        int[] slot = FluidContext.Y.get();
        int previous = slot[0];
        slot[0] = y;
        try {
            return action.getAsInt();
        } finally {
            slot[0] = previous;
        }
    }

    public static void runWithFluidY(int y, Runnable action) {
        int[] slot = FluidContext.Y.get();
        int previous = slot[0];
        slot[0] = y;
        try {
            action.run();
        } finally {
            slot[0] = previous;
        }
    }
}
