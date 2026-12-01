package io.github.pirut.chunks3.portal;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Remembers which overworld each player lives in, so trips to the Nether and the End, and deaths
 * there, bring them back to the cubic Earth when that is where they came from.
 */
public final class CubicTravel {
    private CubicTravel() {}

    public static void changedDimension(ServerPlayer player, ResourceKey<Level> from, ResourceKey<Level> to) {
        if (player.getServer() != null) {
            ServerLevel previous = player.getServer().getLevel(from);
            if (previous != null && CubicLevel.of(previous) instanceof ServerCubeWorld cubes) {
                cubes.zoom().removePlayer(player.getUUID());
            }
        }
        if (Cubic.isCubic(to)) {
            ReturnOrigin.remember(player.getTags(), to);
            player.addTag(CubicPortals.HOME_TAG);
        } else if (to == Level.OVERWORLD) {
            player.removeTag(CubicPortals.HOME_TAG);
            ReturnOrigin.clear(player.getTags());
        } else if (Cubic.isCubic(from)) {
            ReturnOrigin.remember(player.getTags(), from);
            player.addTag(CubicPortals.HOME_TAG);
        }
    }

    /**
     * Where a player respawns, and a respawn-style trip for one: dying anywhere without a bed or
     * anchor brings a cubic player back to the Earth's arrival point. A trip for a player: unchanged when they don't live in the cubic world or
     * when their bed or anchor still stands, else to the cubic world's arrival point.
     */
    public static DimensionTransition home(ServerPlayer player, DimensionTransition target) {
        if (!CubicPortals.livesInCubic(player) || Cubic.isCubic(target.newLevel().dimension())) return target;
        if (player.getRespawnPosition() != null && !target.missingRespawnBlock()) return target;
        // A first-life player may not have crossed a dimension yet; the current cubic level is authoritative.
        ServerLevel cubic = Cubic.isCubic(player.serverLevel().dimension())
                ? player.serverLevel() : ReturnOrigin.level(player.serverLevel(), player);
        if (cubic == null || !(CubicLevel.of(cubic) instanceof ServerCubeWorld cubes)) return target;
        // Its ground could not be loaded, or the landing search found the terrain unavailable: vanilla's respawn, rather than a hole or a crash.
        Vec3 arrival = CubicEvents.arrivalIfAvailable(cubes, null);
        if (arrival == null) return target;
        return new DimensionTransition(cubic, arrival, Vec3.ZERO, target.yRot(), 0.0F,
                target.missingRespawnBlock(), target.postDimensionTransition());
    }
}
