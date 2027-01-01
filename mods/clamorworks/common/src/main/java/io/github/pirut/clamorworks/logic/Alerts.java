package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.core.ledger.AlertBook;
import io.github.pirut.clamorworks.core.ledger.Ledger;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.world.Works;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Trouble in the works, told to everyone in that dimension. Which of it a player wants to hear is up to their own client. */
final class Alerts {
    private static final Map<ServerLevel, AlertBook> BOOKS = new IdentityHashMap<>();
    /** Ticks a network has to be short of power before it is worth telling. */
    private static final int SHORT = 100;

    static void raise(ServerLevel level, BlockPos at, Works.Alert kind, Component what) {
        if (kind == Works.Alert.DESTROYED) LedgerData.of(level.getServer()).stat(Ledger.LOST, 1);
        AlertBook book = BOOKS.computeIfAbsent(level, l -> new AlertBook());
        AlertBook.Entry e = book.raise(kind.ordinal(), at.getX(), at.getY(), at.getZ(), what.getString(), level.getGameTime());
        if (e == null) return;
        CompoundTag t = new CompoundTag();
        t.putInt("kind", kind.ordinal());
        t.putLong("pos", at.asLong());
        t.putString("what", Component.Serializer.toJson(what, RegistryAccess.EMPTY));
        for (ServerPlayer p : level.players()) LogicNet.alert(p, t);
    }

    /** What is going on right now, for the map. */
    static List<AlertBook.Entry> going(ServerLevel level) {
        AlertBook book = BOOKS.get(level);
        return book == null ? List.of() : book.going(level.getGameTime());
    }

    static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        for (Map.Entry<ServerLevel, AlertBook> e : BOOKS.entrySet()) e.getValue().tidy(e.getKey().getGameTime());
        for (ServerLevel level : server.getAllLevels()) {
            PowerGrid.forShort(level, SHORT, at -> raise(level, at, Works.Alert.NO_POWER, level.getBlockState(at).getBlock().getName()));
        }
    }

    static void clear() {
        BOOKS.clear();
    }

    private Alerts() {}
}
