package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.gear.WagonGun;
import io.github.pirut.clamorworks.rail.RailWorld;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.world.Chunks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Two loops of the game's own rails that cross each other twice, with two stations each and signals before and after the crossings. One
 * train brings iron from barrel to barrel, loaded and unloaded by arms; the other brings oil from a well to the tanks. Round both of them goes a third
 * line, most of it high-speed rail: the same short train shows what either kind is good for. A gun wagon is its second car, and on a
 * piece of floor outside on the right some Skarn come up to be shot at from it in passing.
 */
final class TrainPart extends Tracks {
    private static final String YARD = "Iron Yard", WORKS = "Works", WELL = "Oil Well", TANKS = "Tanks", GATE = "Gate", LOOKOUT = "Lookout";
    private static final int SKARN_X = 42, SKARN_Z = 26;

    private BlockPos tanks;
    private BlockPos[] unloaded;
    /** Where the third train was a tick ago, and the most it went in one on each kind of rail. */
    private long was, laid;
    private double plainTop, fastTop;
    /** Skarn: how many were sent and how many died there, whether more are to come, and when the last came. */
    private int sent, killed;
    private boolean more = true;
    private long came;
    /** Bolts in the wagon a tick ago, and how many it has fired with the train under way. */
    private long bolts = -1;
    private int firedMoving;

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
        // Out of reach of every turret of the other parts
        floor(35, 48, 18, 34, 9);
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
        train("Round Trip", 10, -1, LEFT, List.of(CarKind.ENGINE, CarKind.WAGON), new Stop(GATE, Stop.Leave.TIME, 3, 0), new Stop(LOOKOUT, Stop.Leave.TIME, 2, 0));
        RailWorld.gun(net().train(trips.get(2).id).cars().get(1)).insert(ModItems.stack("hard_clip", 40), false);
    }

    /** More Skarn on the right, for when the train is on its way there. */
    @Override
    public void again() {
        more = true;
    }

    /** They come up as it runs along the far side, two seconds before it is there. What two rounds leave over goes away again. */
    private void skarn(Train t) {
        WagonGun gun = RailWorld.gun(t.cars().get(t.cars().size() - 1));
        long now = gun == null ? 0 : gun.shots();
        if (bolts > now && t.speed() > 0.3) firedMoving += (int) (bolts - now);
        bolts = now;
        long time = level.getGameTime();
        RailGraph.Cell front = t.stepCell(t.noseStep());
        if (more && there() && Chunks.there(level, site.at(SKARN_X, 0, SKARN_Z), 8) && new BlockPos(front.x, front.y, front.z).closerThan(site.at(-12, 0, 49), 5)) {
            more = false;
            came = time;
            sent += SkarnWorld.spawn(level, site.at(SKARN_X, 0, SKARN_Z), site.at(SKARN_X - 3, 0, SKARN_Z), new Waking.Wave(6, 0, 0, 0, 0), 3);
        }
        if (came > 0 && time > came + 900) {
            came = 0;
            // Once more with the next round if it got none
            more = firedMoving == 0 && sent < 30;
            for (SkarnEntity e : level.getEntitiesOfClass(SkarnEntity.class, new AABB(site.at(SKARN_X, 0, SKARN_Z)).inflate(30, 12, 30))) e.discard();
        }
    }

    @Override
    protected void died(LivingEntity entity, DamageSource source) {
        if (entity instanceof SkarnEntity && entity.level() == level && entity.distanceToSqr(Vec3.atCenterOf(site.at(SKARN_X, 0, SKARN_Z))) < 30 * 30) killed++;
    }

    @Override
    protected void watch() {
        super.watch();
        Train t = trips.size() < 3 ? null : net().train(trips.get(2).id);
        if (t == null) return;
        skarn(t);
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
        Train guarded = trips.size() < 3 ? null : net().train(trips.get(2).id);
        float weakest = 1;
        if (guarded != null) for (Car c : guarded.cars()) weakest = Math.min(weakest, RailWorld.health(c));
        f.put("skarn_sent", sent).put("skarn_killed", killed).put("fired_moving", firedMoving).put("train_health", Math.round(weakest * 100) + "%");
        f.need("wagon_fires_moving", firedMoving > 0).need("train_whole", guarded != null && guarded.cars().size() == 2);
        // The pipes at the tanks start with a few drops in them
        f.need("iron_delivered", iron > 0).need("oil_delivered", oil > 500);
    }
}
