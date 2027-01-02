package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.RailNet;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.logistics.Ports;
import io.github.pirut.clamorworks.rail.RailWorld;
import io.github.pirut.clamorworks.world.Builder;
import io.github.pirut.clamorworks.world.ItemPort;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.RailShape;

/** A part with a railway: laying track, posts and trains, and watching where the trains have been. */
abstract class Tracks extends Part {
    /** One train, and where it has been. */
    protected static final class Trip {
        final int id;
        RailGraph.Station last;
        int arrivals;
        /** The fastest it ever was, in blocks a tick. */
        double top;

        Trip(int id) {
            this.id = id;
        }
    }

    protected final List<Trip> trips = new ArrayList<>();

    Tracks(Site site) {
        super(site);
    }

    /** Takes away what is left on these rails from the last time. */
    protected final void clearTrains(BlockPos middle, int reach) {
        RailNet net = net();
        for (Train t : RailWorld.of(level).trains()) {
            RailGraph.Cell c = t.stepCell(t.noseStep());
            BlockPos own = new BlockPos(c.x, c.y, c.z);
            if (Math.abs(own.getY() - site.origin().getY()) < 8 && own.closerThan(middle, reach)) net.remove(t);
        }
    }

    protected final RailNet net() {
        return RailWorld.of(level).net;
    }

    /** A rail that lies as it is told. Put down twice: the first time it looks round and turns to its neighbours. */
    protected final void rail(Block rail, int x, int y, int z, RailShape shape) {
        put(x, y, z, rail.defaultBlockState().setValue(RailBlock.SHAPE, shape));
    }

    /** A loop of rails on the floor. Near is towards who built it. */
    protected final void loop(Block rail, int x0, int x1, int z0, int z1) {
        for (int x = x0; x <= x1; x++) {
            rail(rail, x, 0, z1, x == x0 ? RailShape.SOUTH_EAST : x == x1 ? RailShape.SOUTH_WEST : RailShape.EAST_WEST);
            rail(rail, x, 0, z0, x == x0 ? RailShape.NORTH_EAST : x == x1 ? RailShape.NORTH_WEST : RailShape.EAST_WEST);
        }
        for (int z = z0 + 1; z < z1; z++) {
            if (!hill(z)) rail(rail, x0, 0, z, RailShape.NORTH_SOUTH);
            rail(rail, x1, 0, z, RailShape.NORTH_SOUTH);
        }
    }

    /** Where the left side of a loop leaves the floor: what lies there is the part's own business. */
    protected boolean hill(int z) {
        return false;
    }

    /** A post at the right hand of who drives past a rail, looking at the train that comes. */
    protected final BlockPos post(String id, int x, int z, Direction way) {
        Direction right = way.getClockWise();
        return put(x + right.getStepX(), 0, z - right.getStepZ(), id, way.getOpposite());
    }

    /** @param pipes what pipes do at it: 0 as the route says, 1 fill, 2 empty */
    protected final void station(String name, int x, int z, Direction way, DyeColor color, int pipes) {
        name(level, post("station_post", x, z, way), name, color, pipes);
    }

    protected static void name(ServerLevel level, BlockPos p, String name, DyeColor color, int pipes) {
        if (!(level.getBlockEntity(p) instanceof Builder b)) throw new IllegalStateException("no station at " + p);
        CompoundTag tag = new CompoundTag();
        tag.putString("name", name);
        tag.putByte("color", (byte) color.getId());
        tag.putByte("limit", (byte) 1);
        tag.putByte("pipes", (byte) pipes);
        b.pasteSettings(tag, Mirror.NONE, Rotation.NONE);
    }

    /** A train that stands there with its front on a rail. Only once the railway has found its rails. */
    protected final Train parked(String name, int x, int z, Direction way, List<CarKind> cars) {
        net().settle();
        BlockPos front = site.at(x, 0, z);
        Train t = RailWorld.of(level).build(front, site.turn(way), cars.toArray(CarKind[]::new));
        if (t == null || t.cars().size() != cars.size()) {
            if (t != null) net().remove(t);
            throw new IllegalStateException("no room for all of the " + name + " at " + front);
        }
        t.name = name;
        return t;
    }

    /** One with the engine first, fuelled and on its way. */
    protected final Train train(String name, int x, int z, Direction way, List<CarKind> cars, Stop... stops) {
        Train t = parked(name, x, z, way, cars);
        BlockPos front = site.at(x, 0, z);
        ItemPort engine = Ports.at(level, front);
        if (engine == null) throw new IllegalStateException("nothing takes coal at " + front);
        engine.insert(new ItemStack(Items.COAL, 64), 0, 0, false);
        RailNet net = net();
        net.setStops(t, List.of(stops), 0);
        net.start(t);
        trips.add(new Trip(t.id));
        return t;
    }

    @Override
    protected void watch() {
        RailNet net = net();
        for (Trip trip : trips) {
            Train t = net.train(trip.id);
            if (t == null) continue;
            trip.top = Math.max(trip.top, t.speed());
            RailGraph.Station at = t.station();
            if (at == null || at == trip.last) continue;
            trip.last = at;
            trip.arrivals++;
        }
    }

    /** How every train is doing. All have to run and to have been at a station three times. */
    protected final void trainFacts(Facts f, int trains) {
        int running = 0, fewest = trips.isEmpty() ? 0 : Integer.MAX_VALUE;
        RailNet net = net();
        for (Trip trip : trips) {
            Train t = net.train(trip.id);
            if (t != null && t.auto()) running++;
            fewest = Math.min(fewest, trip.arrivals);
            f.put("train_" + (trips.indexOf(trip) + 1), t == null ? "gone" : (t.mood() + "/" + trip.arrivals + "_arrivals").toLowerCase(Locale.ROOT));
        }
        f.need("trains_running", running == trains).need("all_arrived", fewest >= 3);
    }
}
