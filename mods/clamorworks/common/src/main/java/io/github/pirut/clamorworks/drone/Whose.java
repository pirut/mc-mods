package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.team.Owners;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Lands;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/** What drones and plans have to know of teams ({@link Teams}): all of it is asked here. Server thread only. */
public final class Whose {
    /** The team somebody is in; nobody is in Everyone. */
    public static int team(MinecraftServer server, @Nullable UUID who) {
        return Teams.team(server, who);
    }

    /** The team of whoever built what stands at a place. */
    static int team(ServerLevel level, BlockPos pos) {
        return Teams.team(level, pos);
    }

    /** Whoever something at a place belongs to, or the tag on it; null if nobody is known for it. */
    @Nullable
    public static UUID owner(ServerLevel level, BlockPos pos) {
        UUID who = Teams.builder(level, pos);
        DroneLevel.Tagged tag = who != null ? null : DroneLevel.of(level).tagged(pos);
        return tag == null ? who : tag.by;
    }

    /** For the grid: a team, and in which of a level's lands. Drones of the Nether that lies under the open land don't come up, nor the others down. */
    public static int side(ServerLevel level, double y, int team) {
        return DroneGrid.side(team, Lands.at(level, y));
    }

    /** A block was put down or changed for somebody: it is theirs, as if they had done it themselves. */
    public static void built(ServerLevel level, BlockPos pos, @Nullable UUID who) {
        Owners.set(level, pos, who);
    }

    private Whose() {}
}
