package io.github.pirut.clamorworks.plan;

import com.mojang.authlib.GameProfile;
import io.github.pirut.clamorworks.Platform;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Whose land it is: before a block is put down or broken in somebody's name, spawn protection and the mods that guard claims are asked, as
 * they are for a click. Drones act in the name of whoever pasted or marked, who may be far away or offline.
 */
final class Land {
    private static final String NAME = "[Drone]";

    /** {@code by} null: nobody asked for it. That is a repair, of something that was allowed to stand there. */
    static boolean mayPlace(ServerLevel level, BlockPos pos, @Nullable UUID by) {
        if (by == null) return true;
        ServerPlayer p = who(level, by);
        return level.mayInteract(p, pos) && Platform.get().mayPlace(level, pos, p);
    }

    static boolean mayBreak(ServerLevel level, BlockPos pos, @Nullable UUID by) {
        if (by == null) return true;
        ServerPlayer p = who(level, by);
        return level.mayInteract(p, pos) && Platform.get().mayBreak(level, pos, p);
    }

    private static ServerPlayer who(ServerLevel level, UUID by) {
        ServerPlayer p = level.getServer().getPlayerList().getPlayer(by);
        return p != null ? p : Platform.get().standIn(level, new GameProfile(by, NAME));
    }

    private Land() {}
}
