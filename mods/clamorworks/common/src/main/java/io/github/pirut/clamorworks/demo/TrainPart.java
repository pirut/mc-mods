package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.rail.Car;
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
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.RailShape;

/**
 * Two loops of the game's own rails that cross each other twice, with two stations each and signals before and after the crossings. One
 * train brings iron from barrel to barrel, loaded and unloaded by arms; the other brings oil from a well to the tanks.
 */
final class TrainPart extends Part {
    private static final String YARD = "Iron Yard", WORKS = "Works", WELL = "Oil Well", TANKS = "Tanks";

    /** One train, and where it has been. */
    private static final class Trip {
        final int id;
        RailGraph.Station last;
        int arrivals;

        Trip(int id) {
            this.id = id;
        }
    }

    private final List<Trip> trips = new ArrayList<>();
    private BlockPos tanks;
    private BlockPos[] unloaded;

    TrainPart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "trains";
    }

    @Override
    protected void build() {
        clearTrains();
        floor(-34, 34, -2, 50, 9);
        powerhouse("trains", -24, 8);
        pylon(-15, 13);
        pylon(-15, 4);
        pylon(-4, 18);
        pylon(4, 26);
        pylon(-4, 44);

        // Iron: the train stands along the far side of the left loop, engine to the right
        for (int x : new int[] {2, 4}) {
            stock(box(x, 24), Items.IRON_INGOT, 27 * 64);
            arm("quick_arm", x, 23, BACK);
        }
        stock(box(6, 24), Items.COAL, 27 * 64);
        arm("quick_arm", 6, 23, BACK);
        // And gives it away at the near side
        arm("quick_arm", -20, 1, BACK);
        arm("quick_arm", -18, 1, BACK);
        unloaded = new BlockPos[] {box(-20, 0), box(-18, 0)};

        // Oil: a well that fills a tank, a pipe from there to the station post
        for (int x = -8; x <= -6; x++) for (int z = 45; z <= 47; z++) put(x, -1, z, "seep", null);
        machine("seep_jack", "seep_jack", -7, 46, BACK);
        pipe(Fluid.CRUDE, -5, 46, -4, 46);
        tank(-2, 46, Fluid.CRUDE, 2400);
        pipe(Fluid.CRUDE, -2, 44, -2, 44);
        pipe(Fluid.CRUDE, 22, 10, 22, 10);
        tanks = tank(22, 8, Fluid.CRUDE, 0);
        pipe(Fluid.CRUDE, 24, 8, 24, 8);
        tank(26, 8, Fluid.CRUDE, 0);
        pipe(Fluid.CRUDE, 28, 8, 28, 8);
        tank(30, 8, Fluid.CRUDE, 0);

        // Twice: a rail that is put down looks round and turns to its neighbours, the second time it stays as it is told
        for (int i = 0; i < 2; i++) {
            loop(-30, 10, 2, 22);
            loop(-10, 30, 12, 42);
        }
        // Before each crossing one that asks whether the train gets out again, behind it a plain one
        post("chain_signal", -12, 22, RIGHT);
        post("rail_signal", -8, 22, RIGHT);
        post("chain_signal", -10, 24, BACK);
        post("rail_signal", -10, 20, BACK);
        post("chain_signal", 10, 14, BACK);
        post("rail_signal", 10, 10, BACK);
        post("chain_signal", 8, 12, RIGHT);
        post("rail_signal", 12, 12, RIGHT);
        post("rail_signal", -10, 2, LEFT);
        post("rail_signal", -30, 12, AHEAD);
        post("rail_signal", 30, 27, AHEAD);
        post("rail_signal", 10, 42, LEFT);
        station(YARD, 6, 22, RIGHT, DyeColor.LIGHT_GRAY, 0);
        station(WORKS, -22, 2, LEFT, DyeColor.ORANGE, 0);
        station(WELL, -2, 42, LEFT, DyeColor.BLACK, 1);
        station(TANKS, 22, 12, RIGHT, DyeColor.BROWN, 2);
        // The railway first has to find its rails
        later(40, this::trains);
    }

    /** What is left on these rails from the last time. */
    private void clearTrains() {
        RailNet net = RailWorld.of(level).net;
        for (Train t : new ArrayList<>(net.trains())) {
            RailGraph.Cell c = t.stepCell(t.noseStep());
            BlockPos own = new BlockPos(c.x, c.y, c.z);
            if (Math.abs(own.getY() - site.origin().getY()) < 8 && own.closerThan(site.at(0, 0, 22), 45)) net.remove(t);
        }
    }

    /** A loop of rails. Its corners: near is towards who built it. */
    private void loop(int x0, int x1, int z0, int z1) {
        for (int x = x0; x <= x1; x++) {
            rail(x, z1, x == x0 ? RailShape.SOUTH_EAST : x == x1 ? RailShape.SOUTH_WEST : RailShape.EAST_WEST);
            rail(x, z0, x == x0 ? RailShape.NORTH_EAST : x == x1 ? RailShape.NORTH_WEST : RailShape.EAST_WEST);
        }
        for (int z = z0 + 1; z < z1; z++) {
            rail(x0, z, RailShape.NORTH_SOUTH);
            rail(x1, z, RailShape.NORTH_SOUTH);
        }
    }

    private void rail(int x, int z, RailShape shape) {
        put(x, 0, z, Blocks.RAIL.defaultBlockState().setValue(RailBlock.SHAPE, shape));
    }

    /** A post at the right hand of who drives past a rail, looking at the train that comes. */
    private BlockPos post(String id, int x, int z, Direction way) {
        Direction right = way.getClockWise();
        return put(x + right.getStepX(), 0, z - right.getStepZ(), id, way.getOpposite());
    }

    /** @param pipes what pipes do at it: 0 as the route says, 1 fill, 2 empty */
    private void station(String name, int x, int z, Direction way, DyeColor color, int pipes) {
        BlockPos p = post("station_post", x, z, way);
        if (!(level.getBlockEntity(p) instanceof Builder b)) throw new IllegalStateException("no station at " + p);
        CompoundTag tag = new CompoundTag();
        tag.putString("name", name);
        tag.putByte("color", (byte) color.getId());
        tag.putByte("limit", (byte) 1);
        tag.putByte("pipes", (byte) pipes);
        b.pasteSettings(tag, Mirror.NONE, Rotation.NONE);
    }

    private void trains() {
        train("Iron Train", 6, 22, RIGHT, CarKind.CARGO, 2, new Stop(YARD, Stop.Leave.TIME, 12, 0), new Stop(WORKS, Stop.Leave.EMPTY, 0, 30));
        train("Oil Train", -2, 42, LEFT, CarKind.TANK, 1, new Stop(WELL, Stop.Leave.FULL, 0, 20), new Stop(TANKS, Stop.Leave.EMPTY, 0, 20));
    }

    /** An engine with its front on a rail and cars behind it, fuelled and on its way. */
    private void train(String name, int x, int z, Direction way, CarKind kind, int cars, Stop... stops) {
        RailNet net = RailWorld.of(level).net;
        net.settle();
        BlockPos front = site.at(x, 0, z);
        RailGraph.Cell c = net.graph.get(front.getX(), front.getY(), front.getZ());
        if (c == null) throw new IllegalStateException("the railway knows no rail at " + front);
        // Sides count from north, clockwise
        Train t = net.place(c, site.turn(way).get2DDataValue() + 2 & 3, net.newCar(CarKind.ENGINE));
        if (t == null) throw new IllegalStateException("no room for an engine at " + front);
        for (int i = 0; i < cars; i++) {
            long tail = t.firstStep();
            RailGraph.Cell back = t.stepCell(tail).link(t.stepWay(tail) & 3);
            Car car = net.newCar(kind);
            Train next = back == null ? null : net.place(back, t.stepWay(tail) >> 2 & 3, car), one = next == null ? null : net.couple(t, false);
            if (one == null) throw new IllegalStateException("no room for a car behind the " + name);
            t = one;
        }
        t.name = name;
        ItemPort engine = Ports.at(level, front);
        if (engine == null) throw new IllegalStateException("nothing takes coal at " + front);
        engine.insert(new ItemStack(Items.COAL, 64), 0, 0, false);
        net.setStops(t, List.of(stops), 0);
        net.start(t);
        trips.add(new Trip(t.id));
    }

    @Override
    protected void watch() {
        RailNet net = RailWorld.of(level).net;
        for (Trip trip : trips) {
            Train t = net.train(trip.id);
            RailGraph.Station at = t == null ? null : t.station();
            if (at == null || at == trip.last) continue;
            trip.last = at;
            trip.arrivals++;
        }
    }

    @Override
    protected void facts(Facts f) {
        usual(f);
        int iron = 0, running = 0, fewest = trips.isEmpty() ? 0 : Integer.MAX_VALUE;
        for (BlockPos p : unloaded) iron += count(p, Items.IRON_INGOT);
        RailNet net = RailWorld.of(level).net;
        for (Trip trip : trips) {
            Train t = net.train(trip.id);
            if (t != null && t.auto()) running++;
            fewest = Math.min(fewest, trip.arrivals);
            f.put("train_" + (trips.indexOf(trip) + 1), t == null ? "gone" : (t.mood() + "/" + trip.arrivals + "_arrivals").toLowerCase(Locale.ROOT));
        }
        int oil = amount(tanks, Fluid.CRUDE);
        f.put("iron_delivered", iron).put("oil_delivered", oil);
        // The pipes at the tanks start with a few drops in them
        f.need("trains_running", running == 2).need("both_arrived", fewest >= 3).need("iron_delivered", iron > 0).need("oil_delivered", oil > 500);
    }
}
