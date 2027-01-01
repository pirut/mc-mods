package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Act;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Drone;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Kind;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Load;
import io.github.pirut.lib.Net;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Tells players near them about drones: each leg once, when it begins, in {@link #INTS} whole numbers. */
final class DroneFeed {
    /** A leg: id, what ({@link #what}), from x y z, to x y z, start, fly, hold, item, count. Places in eighths of a block. */
    static final int INTS = 13;
    /** Blocks around a player. Farther off a drone is a dot. */
    private static final int VIEW = 112;
    /** After this many blocks everything in view is sent anew. */
    private static final int STEP = 28;
    private static final int LEGS_AT_ONCE = 1200;

    private final DroneGrid<ItemKey> grid;
    private final Map<Integer, Drone<ItemKey>> legs = new LinkedHashMap<>();
    private final IntArrayList landed = new IntArrayList();
    private final List<Small> small = new ArrayList<>();
    /** Where each player was when they last got everything. */
    private final Map<ServerPlayer, Vec3> full = new WeakHashMap<>();

    DroneFeed(DroneGrid<ItemKey> grid) {
        this.grid = grid;
    }

    void leg(Drone<ItemKey> d) {
        legs.put(d.id, d);
    }

    /** A flight of a small drone, which no grid knows of: {@code id} is below 0. */
    void small(int id, Vec3 from, Vec3 to, int start, int fly, int hold, DroneGrid.Act act, ItemStack cargo) {
        small.add(new Small(id, from, to, start, fly, hold, act, cargo));
    }

    void gone(int id) {
        landed.add(id);
    }

    boolean busy() {
        return !small.isEmpty() || !landed.isEmpty();
    }

    private record Small(int id, Vec3 from, Vec3 to, int start, int fly, int hold, DroneGrid.Act act, ItemStack cargo) {
        void write(IntArrayList out) {
            out.add(id);
            out.add(1 | act.ordinal() << 1 | (act == DroneGrid.Act.WORK ? DroneGrid.Task.PLACE.ordinal() + 1 : 0) << 5);
            out.add(eighths(from.x));
            out.add(eighths(from.y));
            out.add(eighths(from.z));
            out.add(eighths(to.x));
            out.add(eighths(to.y));
            out.add(eighths(to.z));
            out.add(start);
            out.add(fly);
            out.add(hold);
            out.add(cargo.isEmpty() ? 0 : Item.getId(cargo.getItem()));
            out.add(cargo.getCount());
        }
    }

    void landed(Drone<ItemKey> d) {
        legs.remove(d.id);
        landed.add(d.id);
    }

    void tick(ServerLevel level) {
        // Somebody who comes back to this level later has forgotten everything
        full.keySet().removeIf(p -> p.level() != level || p.hasDisconnected());
        for (ServerPlayer p : level.players()) {
            Vec3 at = p.position(), was = full.get(p);
            boolean all = was == null || was.distanceToSqr(at) > STEP * STEP;
            if (all) {
                if (!Net.canSend(p, DroneNet.DRONES)) continue;
                full.put(p, at);
            }
            send(level, p, at, all ? grid.drones() : legs.values(), all);
        }
        legs.clear();
        small.clear();
        landed.clear();
    }

    private void send(ServerLevel level, ServerPlayer p, Vec3 eye, Iterable<Drone<ItemKey>> which, boolean all) {
        IntArrayList out = new IntArrayList();
        boolean first = true;
        for (Drone<ItemKey> d : which) {
            if (!near(d, eye)) continue;
            write(d, out);
            if (out.size() < LEGS_AT_ONCE * INTS) continue;
            send(level, p, out, first && all, null);
            first = false;
            out.clear();
        }
        for (Small s : small) if (s.from.distanceToSqr(eye) < VIEW * VIEW) s.write(out);
        int[] gone = all || landed.isEmpty() ? null : landed.toIntArray();
        if (!out.isEmpty() || gone != null || first && all) send(level, p, out, first && all, gone);
    }

    private static void send(ServerLevel level, ServerPlayer p, IntArrayList legs, boolean all, int[] gone) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("now", (int) level.getGameTime());
        if (!legs.isEmpty()) tag.putIntArray("legs", legs.toIntArray());
        if (gone != null) tag.putIntArray("gone", gone);
        if (all) tag.putBoolean("all", true);
        Net.send(p, DroneNet.DRONES, tag);
    }

    private static boolean near(Drone<ItemKey> d, Vec3 eye) {
        return eye.x > Math.min(d.x0, d.x1) - VIEW && eye.x < Math.max(d.x0, d.x1) + VIEW && eye.z > Math.min(d.z0, d.z1) - VIEW && eye.z < Math.max(d.z0, d.z1) + VIEW;
    }

    private static void write(Drone<ItemKey> d, IntArrayList out) {
        out.add(d.id);
        out.add(what(d));
        out.add(eighths(d.x0));
        out.add(eighths(d.y0));
        out.add(eighths(d.z0));
        out.add(eighths(d.x1));
        out.add(eighths(d.y1));
        out.add(eighths(d.z1));
        out.add((int) d.start);
        out.add(d.fly);
        out.add(d.hold);
        Load<ItemKey> l = d.cargo().isEmpty() ? null : d.cargo().get(0);
        out.add(l == null ? 0 : Item.getId(l.item.item()));
        out.add(l == null ? 0 : l.n);
    }

    private static int eighths(double v) {
        return (int) Math.round(v * 8);
    }

    /** Kind in the lowest bit, then the act, then the task plus 1. */
    private static int what(Drone<ItemKey> d) {
        return (d.kind == Kind.BUILDER ? 1 : 0) | d.act().ordinal() << 1 | (d.act() == Act.WORK && d.task() != null ? d.task().ordinal() + 1 : 0) << 5;
    }
}
