package io.github.pirut.clamorworks.world;

import io.github.pirut.clamorworks.Clamorworks;
import java.util.Locale;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * The steps of the Clamorworks advancement tab that the game can't see by itself. Call {@link #to}, {@link #near} or {@link #all} where the
 * thing happens, on the server thread, as often as it happens: who has the step already is passed over. All the other steps, and every
 * text, are in {@code tools/gen/steps.py}; a step here is one marked {@code code} there.
 */
public enum Step {
    /** A subject was finished at a research desk. */
    RESEARCH,
    /** An attack of the Skarn was held until the last one fell. */
    WAVE,
    /** A nest was broken. */
    NEST,
    /** A train that drives itself came to a station. */
    TRAIN,
    /** A drone brought something to where it belongs. */
    DRONE,
    /** A builder drone placed a block of a plan. */
    BUILDER,
    /** A signal cable was tied. */
    CABLE,
    /** A cell came out of an ember reactor glowing. */
    REACTOR,
    /** The great bell was rung. */
    BELL;

    /** The one criterion of each of them. */
    private static final String CRITERION = "code";
    private static final double NEAR = 200;

    private final ResourceLocation id = Clamorworks.id("works/" + name().toLowerCase(Locale.ROOT));

    /** For one player. */
    public void to(ServerPlayer player) {
        // Gone if a data pack took it out
        AdvancementHolder step = player.server.getAdvancements().get(id);
        if (step != null && !player.getAdvancements().getOrStartProgress(step).isDone()) player.getAdvancements().award(step, CRITERION);
    }

    /** For everyone within 200 blocks of a place. */
    public void near(ServerLevel level, BlockPos at) {
        for (ServerPlayer p : level.players()) {
            double dx = p.getX() - at.getX(), dz = p.getZ() - at.getZ();
            if (dx * dx + dz * dz < NEAR * NEAR) to(p);
        }
    }

    /** For everyone on the server: what the whole world shares. */
    public void all(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) to(p);
    }
}
