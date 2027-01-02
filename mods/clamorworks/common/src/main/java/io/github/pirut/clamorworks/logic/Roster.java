package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.clamorworks.world.Works;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

/**
 * Every machine in the loaded part of the world: how much of its time it works, and what it waits for when it doesn't. That is what somebody
 * with a hundred of them wants to know. Each machine tells once a second; one that no longer does is forgotten. Server thread only.
 */
public final class Roster {
    /** How a machine is doing, in the five ways that matter. */
    public enum Kind {
        WORKS(0xFF6FB093), WAITS(0xFFF6D24A), FULL(0xFF6FA8FF), TROUBLE(0xFFE0523A), RESTS(0xFFA9A8A4);

        public final int color;

        Kind(int color) {
            this.color = color;
        }

        public static Kind of(Status s) {
            if (s.moving()) return WORKS;
            return switch (s) {
                case NEEDS_ITEM, NEEDS_FLUID -> WAITS;
                case FULL, FLUID_FULL -> FULL;
                case IDLE, HELD, SWITCHED_OFF, SHUT, DARK, NO_TECH, BELL_CASTS, BELL_READY, MENDING -> RESTS;
                default -> TROUBLE;
            };
        }
    }

    private static final class Entry {
        final Block block;
        /** The share of its time it works, over the last half minute or so. */
        float pace;
        Status status = Status.IDLE;
        int arg;
        /** Seconds since it last moved; the tick it last told. */
        int still;
        long seen;

        Entry(Block block) {
            this.block = block;
        }
    }

    /** Ticks without a word until a machine counts as gone. */
    private static final int GONE = 60;
    /** Seconds a machine has to stand still before it counts: many stop for a moment between two swings of an arm. */
    private static final int STILL = 4;
    private static final float SLOW = 1 / 30f;

    private static final Map<ServerLevel, Long2ObjectOpenHashMap<Entry>> ALL = new IdentityHashMap<>();

    static void clear() {
        ALL.clear();
    }

    /** From every machine, once a second. */
    static void say(ServerLevel level, BlockPos pos, Block block, int status, int arg, double rate) {
        Long2ObjectOpenHashMap<Entry> here = ALL.computeIfAbsent(level, l -> new Long2ObjectOpenHashMap<>());
        Entry e = here.get(Spot.key(pos));
        Status s = Status.byOrdinal(status);
        boolean moves = s.moving();
        if (e == null || e.block != block) {
            here.put(Spot.key(pos), e = new Entry(block));
            e.pace = moves ? (float) rate : 0;
        }
        e.pace += ((moves ? (float) rate : 0) - e.pace) * SLOW;
        e.still = moves ? 0 : e.still + 1;
        e.status = s;
        e.arg = arg;
        e.seen = level.getGameTime();
    }

    static void tick(MinecraftServer server) {
        if (server.getTickCount() % 100 != 0) return;
        for (Map.Entry<ServerLevel, Long2ObjectOpenHashMap<Entry>> l : ALL.entrySet()) {
            long now = l.getKey().getGameTime();
            for (Iterator<Entry> i = l.getValue().values().iterator(); i.hasNext(); ) {
                Entry e = i.next();
                if (now - e.seen > GONE || now < e.seen) i.remove();
            }
        }
    }

    // ------------------------------------------------------------------ for the map

    /** Those that stand still though they should work; what is broken first. */
    static void marks(ServerLevel level, Works.MapSink out) {
        Long2ObjectOpenHashMap<Entry> here = ALL.get(level);
        if (here == null) return;
        for (Kind k : new Kind[] {Kind.TROUBLE, Kind.FULL, Kind.WAITS}) {
            for (Long2ObjectMap.Entry<Entry> e : here.long2ObjectEntrySet()) {
                Entry m = e.getValue();
                int x = Spots.x(e.getLongKey()), z = Spots.z(e.getLongKey());
                if (m.still < STILL || Kind.of(m.status) != k || !out.sees(x, z) || Teams.team(level, Spot.of(e.getLongKey())) != out.team()) continue;
                out.mark(x + 0.5, z + 0.5, Float.NaN, k.color, Component.empty().append(m.block.getName()).append(": ").append(m.status.text(m.arg)));
            }
        }
    }

    // ------------------------------------------------------------------ for the ledger

    private static final class Sum {
        int n, moving;
        double pace;
        /** What those that stand still wait for: status and its number in one, and how many. */
        final Map<Long, Integer> why = new LinkedHashMap<>();
    }

    /** One line for each kind of machine, those that waste the most time first: {id, n, moving, pace, why: [status, arg, how many, ...]}. */
    static ListTag page(int team) {
        Map<Block, Sum> sums = new LinkedHashMap<>();
        for (Map.Entry<ServerLevel, Long2ObjectOpenHashMap<Entry>> here : ALL.entrySet()) {
            for (Long2ObjectMap.Entry<Entry> one : here.getValue().long2ObjectEntrySet()) {
                if (Teams.team(here.getKey(), Spot.of(one.getLongKey())) != team) continue;
                Entry e = one.getValue();
                Sum s = sums.computeIfAbsent(e.block, b -> new Sum());
                s.n++;
                s.pace += e.pace;
                if (e.still < STILL) s.moving++;
                else s.why.merge((long) e.status.ordinal() << 32 | e.arg & 0xFFFFFFFFL, 1, Integer::sum);
            }
        }
        List<Map.Entry<Block, Sum>> order = new ArrayList<>(sums.entrySet());
        order.sort((a, b) -> Double.compare(b.getValue().n - b.getValue().pace, a.getValue().n - a.getValue().pace));
        ListTag out = new ListTag();
        for (Map.Entry<Block, Sum> e : order) {
            Sum s = e.getValue();
            CompoundTag t = new CompoundTag();
            t.putString("id", ModItems.id(e.getKey().asItem()));
            t.putInt("n", s.n);
            t.putInt("moving", s.moving);
            t.putFloat("pace", (float) (s.pace / s.n));
            List<Map.Entry<Long, Integer>> why = new ArrayList<>(s.why.entrySet());
            why.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
            int[] flat = new int[Math.min(12, why.size()) * 3];
            for (int i = 0; i < flat.length / 3; i++) {
                flat[3 * i] = (int) (why.get(i).getKey() >> 32);
                flat[3 * i + 1] = why.get(i).getKey().intValue();
                flat[3 * i + 2] = why.get(i).getValue();
            }
            t.putIntArray("why", flat);
            out.add(t);
        }
        return out;
    }

    private Roster() {}
}
