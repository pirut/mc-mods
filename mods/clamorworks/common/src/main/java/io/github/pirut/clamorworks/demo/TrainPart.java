package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.core.rail.Train;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.RailShape;

/**
 * Two loops of the game's own rails that cross each other twice, with two stations each and signals before and after the crossings. One
 * train brings iron from barrel to barrel, loaded and unloaded by arms; the other brings oil from a well to the tanks. Round both of them goes a third
 * line, most of it high-speed rail: the same short train shows what either kind is good for.
 */
final class TrainPart extends Tracks {
    private static final String YARD = "Iron Yard", WORKS = "Works", WELL = "Oil Well", TANKS = "Tanks", GATE = "Gate", LOOKOUT = "Lookout";

    private BlockPos tanks;
    private BlockPos[] unloaded;
    /** Where the third train was a tick ago, and the most it went in one on each kind of rail. */
    private long was, laid;
    private double plainTop, fastTop;

    TrainPart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "trains";
    }

    @Override
    protected void build() {
        clearTrains(site.at(0, 0, 22), 45);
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
            loop(Blocks.RAIL, -30, 10, 2, 22);
            loop(Blocks.RAIL, -10, 30, 12, 42);
            loop(Blocks.RAIL, -33, 33, -1, 49);
        }
        // Its far and its right side, and most of the left: behind the Lookout the train has room to get going
        Block fast = block("high_speed_rail");
        for (int x = -33; x <= 33; x++) rail(fast, x, 0, 49, x == -33 ? RailShape.SOUTH_EAST : x == 33 ? RailShape.SOUTH_WEST : RailShape.EAST_WEST);
        for (int z = 0; z < 49; z++) rail(fast, 33, 0, z, RailShape.NORTH_SOUTH);
        for (int z = 11; z < 49; z++) rail(fast, -33, 0, z, RailShape.NORTH_SOUTH);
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
        station(GATE, 10, -1, LEFT, DyeColor.LIGHT_BLUE, 0);
        station(LOOKOUT, -33, 10, AHEAD, DyeColor.CYAN, 0);
        // The railway first has to find its rails
        later(40, this::trains);
    }

    private void trains() {
        train("Iron Train", 6, 22, RIGHT, List.of(CarKind.ENGINE, CarKind.CARGO, CarKind.CARGO), new Stop(YARD, Stop.Leave.TIME, 12, 0), new Stop(WORKS, Stop.Leave.EMPTY, 0, 30));
        train("Oil Train", -2, 42, LEFT, List.of(CarKind.ENGINE, CarKind.TANK), new Stop(WELL, Stop.Leave.FULL, 0, 20), new Stop(TANKS, Stop.Leave.EMPTY, 0, 20));
        train("Round Trip", 10, -1, LEFT, List.of(CarKind.ENGINE, CarKind.CARGO), new Stop(GATE, Stop.Leave.TIME, 3, 0), new Stop(LOOKOUT, Stop.Leave.TIME, 2, 0));
    }

    @Override
    protected void watch() {
        super.watch();
        Train t = trips.size() < 3 ? null : net().train(trips.get(2).id);
        if (t == null) return;
        // By the way it went, not by what it says
        double went = t.relaid() == laid ? (t.nose() - was) / (double) RailGraph.BLOCK : 0;
        if (t.onFast()) fastTop = Math.max(fastTop, went);
        else if (!t.stepCell(t.noseStep()).fast() && !t.stepCell(t.firstStep()).fast()) plainTop = Math.max(plainTop, went);
        was = t.nose();
        laid = t.relaid();
    }

    @Override
    protected void facts(Facts f) {
        usual(f);
        trainFacts(f, 3);
        int iron = 0;
        for (BlockPos p : unloaded) iron += count(p, Items.IRON_INGOT);
        int oil = amount(tanks, Fluid.CRUDE);
        f.put("iron_delivered", iron).put("oil_delivered", oil);
        f.put("plain_top", plainTop * 20).put("fast_top", fastTop * 20).need("fast_rail_is_fast", plainTop > 0.7 && fastTop >= 1.8 * plainTop);
        // The pipes at the tanks start with a few drops in them
        f.need("iron_delivered", iron > 0).need("oil_delivered", oil > 500);
    }
}
