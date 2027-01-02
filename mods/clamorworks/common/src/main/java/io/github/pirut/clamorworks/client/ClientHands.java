package io.github.pirut.clamorworks.client;

import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.craft.Bench;
import io.github.pirut.clamorworks.machine.Hands;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;

/** The client's copy of its player's queue of hand work, as the server last told it, with the clock running on. */
public final class ClientHands {
    /** One line of it. {@code ticks} is 0 while nothing of it is in the making; {@code rest} is how long all of it will take. */
    public static final class Line {
        public final String item;
        public final int left, ticks;
        public final Bench.State state;
        public final Ing making;
        public final Map<String, Integer> missing;
        private int at, rest;

        private Line(CompoundTag t) {
            item = t.getString("item");
            left = t.getInt("left");
            Bench.State[] all = Bench.State.values();
            state = all[Math.floorMod(t.getByte("state"), all.length)];
            making = t.contains("making") ? Hands.one(t.getCompound("making")) : null;
            at = t.getInt("at");
            ticks = t.getInt("ticks");
            rest = t.getInt("rest");
            missing = Hands.counts(t.getCompound("missing"));
        }

        /** 0..1 of what is in the making. */
        public float done() {
            return ticks <= 0 ? 0 : Math.min(1, at / (float) ticks);
        }

        public int rest() {
            return rest;
        }
    }

    private static List<Line> lines = List.of();
    private static Map<String, Integer> bound = Map.of();

    public static List<Line> lines() {
        return lines;
    }

    /** What a player has in the pockets that the queue has no claim on. */
    public static Map<String, Integer> spare(Player player) {
        Map<String, Integer> out = new HashMap<>(Hands.pockets(player));
        bound.forEach((k, n) -> out.merge(k, -n, Integer::sum));
        out.values().removeIf(n -> n <= 0);
        return out;
    }

    static void accept(CompoundTag tag) {
        List<Line> out = new ArrayList<>();
        ListTag all = tag.getList("lines", Tag.TAG_COMPOUND);
        for (int i = 0; i < all.size(); i++) out.add(new Line(all.getCompound(i)));
        lines = List.copyOf(out);
        bound = Hands.counts(tag.getCompound("bound"));
    }

    static void tick() {
        for (Line l : lines) {
            if (l.state != Bench.State.BUSY || l.at >= l.ticks) continue;
            l.at++;
            l.rest--;
        }
    }

    static void forget() {
        lines = List.of();
        bound = Map.of();
    }

    private ClientHands() {}
}
