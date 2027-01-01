package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Course;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.world.Spot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * What a client knows of a train it can see: the track under it and a little ahead, where its front is and how fast it goes. The train rolls on by itself
 * between two messages and is nudged to where the server says it should be, so its cars run smoothly along the very curve of the rails.
 */
public final class TrainView extends Course {
    /** Train id to view: one world at a time. */
    private static final Map<Integer, TrainView> ALL = new HashMap<>();
    private static final double B = RailGraph.BLOCK;
    /** Counts client ticks, so a train moves once a tick whichever of its cars asks first. */
    private static long clock;
    /** Set by the client: the world it is in. */
    public static Supplier<Object> where = () -> null;
    private static Object seen;

    // Steps of track, oldest first: where, which way as Course has it, whether in this world, and where on the train's way each begins
    private final List<BlockPos> cells = new ArrayList<>();
    private final List<Integer> ways = new ArrayList<>();
    private final List<Boolean> here = new ArrayList<>();
    private final List<Long> starts = new ArrayList<>();
    private long end, first;
    private int relaid;
    private int[] cars = {};
    /** Shown, and where the server's train should be by now. */
    private double nose, want, speed, gain, moved;
    private long moves, heard;
    /** What it is doing, in words. */
    @Nullable
    Component status;
    String name = "";

    @Nullable
    public static TrainView of(int id) {
        return ALL.get(id);
    }

    /** For the client: the end of every client tick. */
    public static void tick() {
        arrive();
        clock++;
        if (clock % 200 == 0) ALL.values().removeIf(v -> clock - v.heard > 1200);
    }

    /** In another world nothing is known yet. Asked before each message too: the first ones come before the first tick there. */
    private static void arrive() {
        Object now = where.get();
        if (now == seen) return;
        seen = now;
        ALL.clear();
    }

    // ------------------------------------------------------------------ messages

    /**
     * Everything about a train for somebody who doesn't know it yet, or what is new for somebody who does.
     *
     * @param world the one that player is in
     */
    static CompoundTag write(Train t, boolean all, long from, long to, int world) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("i", t.id);
        tag.putInt("k", t.relaid());
        tag.putLong("n", t.nose());
        tag.putFloat("v", (float) t.speed());
        tag.putFloat("a", t.speed() > 0 ? (float) t.gain() : 0);
        if (from < to) {
            long[] cells = new long[(int) (to - from)];
            byte[] ways = new byte[cells.length], away = new byte[cells.length];
            boolean any = false;
            for (int i = 0; i < cells.length; i++) {
                RailGraph.Cell c = t.stepCell(from + i);
                cells[i] = Spots.key(c.x, c.y, c.z);
                ways[i] = (byte) Course.way(c, t.stepWay(from + i));
                away[i] = (byte) (c.w == world ? 0 : 1);
                any |= c.w != world;
            }
            // Hardly ever
            if (any) tag.putByteArray("o", away);
            tag.putLongArray("c", Spots.out(cells));
            tag.putByteArray("w", ways);
            tag.putLong("f", from);
            if (all) tag.putLong("s", t.stepStart(from));
        }
        if (all) {
            int[] cars = new int[t.cars().size() * 2];
            for (int i = 0; i < t.cars().size(); i++) {
                cars[i * 2] = t.cars().get(i).id;
                cars[i * 2 + 1] = t.cars().get(i).kind.ordinal();
            }
            tag.putIntArray("cars", cars);
            tag.putString("name", t.name);
        }
        return tag;
    }

    static void read(CompoundTag tag) {
        arrive();
        int id = tag.getInt("i");
        if (tag.getBoolean("gone")) {
            ALL.remove(id);
            return;
        }
        boolean all = tag.contains("cars");
        TrainView v = ALL.get(id);
        if (v == null) {
            if (!all) return;
            ALL.put(id, v = new TrainView());
        }
        v.heard = clock;
        if (tag.contains("t")) v.status = Component.Serializer.fromJson(tag.getString("t"), RegistryAccess.EMPTY);
        if (!tag.contains("n")) return;
        long at = tag.getLong("n");
        if (all) {
            boolean jump = v.relaid != tag.getInt("k") || v.cells.isEmpty() || Math.abs(v.nose - at) > (4 + 5 * tag.getFloat("v")) * B;
            v.cells.clear();
            v.ways.clear();
            v.here.clear();
            v.starts.clear();
            v.first = tag.getLong("f");
            v.end = tag.getLong("s");
            v.relaid = tag.getInt("k");
            v.cars = tag.getIntArray("cars");
            v.name = tag.getString("name");
            if (jump) v.nose = at;
        } else if (v.relaid != tag.getInt("k")) {
            return;
        }
        long[] cells = Spots.in(tag.getLongArray("c"));
        byte[] ways = tag.getByteArray("w"), away = tag.getByteArray("o");
        long next = v.first + v.cells.size(), from = tag.getLong("f");
        for (int i = 0; i < Math.min(cells.length, ways.length); i++) {
            if (from + i != next) continue;
            next++;
            v.cells.add(Spot.of(cells[i]));
            v.ways.add(ways[i] & 255);
            v.here.add(i >= away.length || away[i] == 0);
            v.starts.add(v.end);
            v.end += Course.length(ways[i] & 255);
        }
        v.speed = tag.getFloat("v");
        // Messages come early and late by a tick or two, which is some blocks at high speed: only a part of the difference is believed at once
        double off = at - v.want;
        v.want = all || v.speed == 0 || Math.abs(off) > (6 + 6 * v.speed) * B ? at : v.want + off * 0.15;
        v.gain = tag.getFloat("a");
    }

    /** Blocks a second. */
    public double perSecond() {
        return speed * 20;
    }

    // ------------------------------------------------------------------ rolling

    private void roll() {
        if (moves == clock) return;
        moves = clock;
        // It goes on getting faster or slower until the next message says otherwise: a stop or a start is smooth, not in steps
        if (clock - heard <= 8) speed = Math.max(0, speed + gain);
        double was = nose, step = speed * B;
        want += step;
        nose += step;
        // What it is behind or ahead is made good bit by bit, so that nobody on board feels it
        double off = want - nose;
        nose = Math.abs(off) < 2000 || Math.abs(off) > (6 + 6 * speed) * B ? want : nose + Mth.clamp(off * 0.06, -0.1 * B, 0.1 * B);
        nose = Math.min(nose, end);
        moved = (nose - was) / B;
        long tail = (long) nose - length() - (long) (2 * B);
        while (starts.size() > 1 && starts.get(1) < tail) {
            cells.remove(0);
            ways.remove(0);
            here.remove(0);
            starts.remove(0);
            first++;
        }
    }

    private long length() {
        long n = 0;
        for (int i = 1; i < cars.length; i += 2) n += CarKind.of(cars[i]).length;
        return n;
    }

    /** Blocks a tick it gets faster by in every tick; below 0 it brakes. */
    double gain() {
        return speed > 0 ? gain : 0;
    }

    /** Blocks it went this tick. */
    double moved() {
        return moved;
    }

    private static final double[] FRONT = new double[3], BACK = new double[3];

    /** Puts a car where it is on the track now. False if this train has no such car. */
    boolean place(CarEntity e) {
        roll();
        long at = (long) nose;
        int id = e.carId();
        for (int i = 0; i + 1 < cars.length; i += 2) {
            CarKind kind = CarKind.of(cars[i + 1]);
            if (cars[i] == id) {
                if (cells.isEmpty()) return false;
                long middle = at - kind.length / 2, axle = (long) ((kind.vanilla() ? CarEntity.CART_AXLE : CarEntity.AXLE) * B);
                // The server says when a car comes to this world or leaves it. A little early or late, it goes on straight
                long step = step(middle, 0);
                if (step < 0) return false;
                point(step, middle + axle, FRONT);
                point(step, middle - axle, BACK);
                e.put(FRONT, BACK, e.flipped());
                return true;
            }
            at -= kind.length;
        }
        return false;
    }

    // ------------------------------------------------------------------ as a course

    @Override
    protected long first() {
        return first;
    }

    @Override
    protected long end() {
        return first + starts.size();
    }

    @Override
    protected long start(long step) {
        return starts.get((int) (step - first));
    }

    @Override
    protected int way(long step) {
        return ways.get((int) (step - first));
    }

    /** 0 is this world. */
    @Override
    protected int world(long step) {
        return here.get((int) (step - first)) ? 0 : 1;
    }

    @Override
    protected int x(long step) {
        return cells.get((int) (step - first)).getX();
    }

    @Override
    protected int y(long step) {
        return cells.get((int) (step - first)).getY();
    }

    @Override
    protected int z(long step) {
        return cells.get((int) (step - first)).getZ();
    }
}
