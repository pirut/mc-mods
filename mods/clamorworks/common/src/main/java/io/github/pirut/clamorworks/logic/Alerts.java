package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Net;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Tower;
import io.github.pirut.clamorworks.core.ledger.AlertBook;
import io.github.pirut.clamorworks.core.ledger.Ledger;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.drone.ItemKey;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.clamorworks.world.Works;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;

/** Trouble in the works, told to everyone of the team they belong to in that dimension. Which of it a player wants to hear is up to their own client. */
final class Alerts {
    private static final Map<ServerLevel, AlertBook> BOOKS = new IdentityHashMap<>();
    /** Ticks a network has to be short of power before it is worth telling. */
    private static final int SHORT = 100;

    static void raise(ServerLevel level, BlockPos at, Works.Alert kind, Component what, int team) {
        if (kind == Works.Alert.DESTROYED) LedgerData.of(level.getServer(), team).stat(Ledger.LOST, 1);
        AlertBook book = BOOKS.computeIfAbsent(level, l -> new AlertBook());
        AlertBook.Entry e = book.raise(team, kind.ordinal(), at.getX(), at.getY(), at.getZ(), what.getString(), level.getGameTime());
        if (e == null) return;
        CompoundTag t = new CompoundTag();
        t.putInt("kind", kind.ordinal());
        Spot.put(t, "pos", at);
        t.putString("what", Component.Serializer.toJson(what, RegistryAccess.EMPTY));
        for (ServerPlayer p : Teams.online(level.getServer(), team)) if (p.level() == level) LogicNet.alert(p, t);
    }

    /** What is going on right now, for the map of somebody of this team. */
    static List<AlertBook.Entry> going(ServerLevel level, int team) {
        AlertBook book = BOOKS.get(level);
        return book == null ? List.of() : book.going(team, level.getGameTime());
    }

    /** Ticks drones have to look for something in vain before it is worth telling, and until the same is told again. */
    private static final int IN_VAIN = 1200, AGAIN = 20 * 60 * 15;

    /** What drones look for, by the tower that misses it: since when, and when that was last told. */
    private static final Map<String, long[]> MISSING = new HashMap<>();

    private static void drones(ServerLevel level) {
        long now = level.getGameTime();
        Set<Net<ItemKey>> nets = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<String> still = new HashSet<>();
        String here = level.dimension().location() + "/";
        for (Tower<ItemKey> t : DroneLevel.of(level).grid().towers()) {
            Net<ItemKey> net = t.net();
            if (net == null || !nets.add(net)) continue;
            List<Component> names = new ArrayList<>();
            int more = 0;
            for (ItemKey item : net.shortages(8).keySet()) {
                String key = here + t.id + "/" + ModItems.id(item.item());
                still.add(key);
                long[] m = MISSING.computeIfAbsent(key, k -> new long[] {now, -AGAIN});
                if (now - m[0] < IN_VAIN || now - m[1] < AGAIN && now >= m[1]) continue;
                m[1] = now;
                if (names.size() < 2) names.add(item.stack(1).getHoverName());
                else more++;
            }
            if (names.isEmpty()) continue;
            MutableComponent what = Component.empty().append(names.get(0));
            if (names.size() > 1) what.append(", ").append(names.get(1));
            if (more > 0) what.append(", ").append(Txt.of("look.now.more", "%s more", more));
            raise(level, Spot.of(t.id), Works.Alert.DRONES_SHORT, what, Teams.team(level, Spot.of(t.id)));
        }
        MISSING.keySet().removeIf(k -> k.startsWith(here) && !still.contains(k));
    }

    static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        if (server.getTickCount() % 100 == 0) for (ServerLevel level : server.getAllLevels()) drones(level);
        for (Map.Entry<ServerLevel, AlertBook> e : BOOKS.entrySet()) e.getValue().tidy(e.getKey().getGameTime());
        for (ServerLevel level : server.getAllLevels()) {
            PowerGrid.forShort(level, SHORT, at -> {
                BlockState s = Chunks.state(level, at);
                if (s != null) raise(level, at, Works.Alert.NO_POWER, s.getBlock().getName(), Teams.about(level, at));
            });
        }
    }

    static void clear() {
        BOOKS.clear();
        MISSING.clear();
    }

    private Alerts() {}
}
