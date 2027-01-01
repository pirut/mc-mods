package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.heat.HeatGrid;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.world.PlateHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Heavy industry. On the left an ember reactor at its second drive, one exchanger and two turbines; behind it a yard of masts with the bores
 * they tune. On the right oil is drawn off three ways, and the heavy oil goes through a pump and under a wall. The reactor comes with its
 * heat in it, or the first minutes would be a wait.
 *
 * <p>The power is two networks. A reactor whose power nobody wants runs hot, so the turbines (354 from this drive) share theirs with two
 * steam engines and have the masts to feed, which never stop: 414 with the bores' chests full, 463 with the bores running, of 474. All makers
 * are loaded alike, so with much less to do, or more engines, the turbines would leave steam behind: HeatChecks.demo has the sums. The
 * oil, which comes and goes, has two engines of its own, and line posts, too far from the pylons to be wired to them.
 */
final class HeatPart extends Part {
    private static final int DRIVE = 2;
    private static final double WARM = 600;
    /** More than the drops the pipes start with. */
    private static final int SOME = 100;

    private BlockPos heavy, light, vapor, oilPost;

    HeatPart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "heat";
    }

    @Override
    protected void build() {
        TechState state = TechState.get(level.getServer());
        DemoTech.learn(state, "heavy_and_light");
        floor(-29, 40, -2, 32, 9);
        plant();
        yard();
        oil();
        powerhouse("reactor_side_1", -26, 0);
        powerhouse("reactor_side_2", -26, 12);
        pylon(9, 10);
        pylon(-3, 11);
        pylon(-17, 12);
        pylon(-6, 25);
        pylon(6, 25);
        oilPost = put(26, 0, 6, "line_post", null);
        for (int[] at : new int[][] {{26, 12}, {27, 16}, {29, 22}, {33, 28}}) put(at[0], 0, at[1], "line_post", null);
    }

    /** Reactor, three heat pipes, exchanger, turbines; water goes in once and then round and round. */
    private void plant() {
        MachineBlockEntity reactor = machine("ember_reactor", "reactor", 0, 8, BACK);
        CompoundTag work = new CompoundTag();
        ListTag state = new ListTag();
        // Drive, pace, song, what is left of the cell, how it sang, bright, heat to come, cracked, mending: see Reactor.save
        for (double d : new double[] {DRIVE, DRIVE, 0.2, 1, 0, 0, 0, 0, 0}) state.add(DoubleTag.valueOf(d));
        work.put("reactor", state);
        work.putDouble("temp", WARM);
        loadWork(machines.get("reactor"), work);
        fill(reactor, "ember_cell", 4);
        stock(box(-3, 8), item("ember_cell"), 64);
        arm("swing_arm", -2, 8, RIGHT);
        arm("swing_arm", 0, 10, AHEAD);
        box(0, 11);

        CompoundTag warm = new CompoundTag();
        warm.putDouble("temp", WARM);
        for (BlockPos p : run("heat_pipe", 2, 8, 4, 8)) load(p, warm);
        machine("heat_exchanger", "exchanger", 6, 8, BACK);
        loadWork(machines.get("exchanger"), warm.copy());
        machine("turbine", "turbine_1", 12, 6, BACK);
        machine("turbine", "turbine_2", 12, 10, BACK);
        pool(6, 1);
        machine("intake_pump", "intake", 6, 1, BACK);
        pipe(Fluid.WATER, 6, 2, 6, 6);
        pipe(Fluid.DRY_STEAM, 8, 8, 12, 8);
        pipe(Fluid.HOT_WATER, 14, 6, 14, 12);
        pipe(Fluid.HOT_WATER, 13, 12, 6, 12);
        pipe(Fluid.HOT_WATER, 6, 11, 6, 10);
    }

    /** Six masts round two bores, the last with lesser plates. One bore has plates of its own, the other only what the masts give it. */
    private void yard() {
        int n = 0;
        for (int[] at : new int[][] {{-12, 22}, {0, 22}, {12, 22}, {-6, 28}, {6, 28}}) {
            plates(machine("tuning_mast", "mast_" + ++n, at[0], at[1], BACK), "diamond_swift_plate");
        }
        MachineBlockEntity last = machine("tuning_mast", "mast_" + ++n, 0, 28, BACK);
        for (int i = 0; i < 2; i++) last.setPlate(i, ModItems.stack("iron_swift_plate", 1));
        for (int x : new int[] {-6, 6}) {
            lode("lode_iron", x - 2, x + 2, 20, 24);
            MachineBlockEntity bore = machine("bore", x < 0 ? "bore_tuned" : "bore_plates", x, 22, BACK);
            if (x > 0) plates(bore, "iron_plenty_plate");
            box(x, 20);
        }
    }

    private static void plates(PlateHolder m, String plate) {
        for (int i = 0; i < m.plateSlots(); i++) m.setPlate(i, ModItems.stack(plate, 1));
    }

    /** One well, tuned to keep up with three stills: heavy, vapor, and light, which needs steam. The boiler for that has steam for an engine too. */
    private void oil() {
        for (int x = 21; x <= 23; x++) for (int z = 3; z <= 5; z++) put(x, -1, z, "seep", null);
        plates(machine("seep_jack", "seep_jack", 22, 4, BACK), "iron_swift_plate");
        pipe(Fluid.CRUDE, 22, 6, 22, 20);
        still("still_heavy", 9, "heavy_cut");
        still("still_vapor", 14, "plain_cut");
        still("still_light", 19, "light_cut");
        arm("swing_arm", 24, 7, BACK);
        box(24, 6);
        arm("swing_arm", 24, 16, AHEAD);
        box(24, 17);
        arm("swing_arm", 25, 17, BACK);
        box(25, 16);

        pipe(Fluid.HEAVY, 26, 9, 26, 9);
        machine("pump", "pump", 27, 9, RIGHT);
        pipe(Fluid.HEAVY, 28, 9, 28, 9);
        put(29, 0, 9, "pipe_dive", LEFT);
        put(36, 0, 9, "pipe_dive", RIGHT);
        for (int x = 31; x <= 34; x++) for (int z = 6; z <= 12; z++) for (int y = 0; y < 3; y++) if (y < 2 || x == 31 || x == 34) bricks(x, y, z);
        heavy = tank(38, 9, Fluid.HEAVY, 0);

        pipe(Fluid.VAPOR, 26, 14, 27, 14);
        vapor = tank(29, 14, Fluid.VAPOR, 0);

        pipe(Fluid.STEAM, 26, 19, 27, 19);
        pipe(Fluid.STEAM, 27, 20, 27, 22);
        machine("steam_engine", "oil_engine", 27, 24, BACK);
        powerhouse("oil_side", 31, 23);
        fuel(machine("boiler", "boiler", 29, 19, BACK));
        pipe(Fluid.WATER, 31, 19, 34, 19);
        pool(35, 19);
        machine("intake_pump", "intake_boiler", 35, 19, BACK);
        pipe(Fluid.LIGHT, 24, 21, 24, 22);
        light = tank(24, 24, Fluid.LIGHT, 0);
    }

    private void still(String name, int z, String recipe) {
        if (!machine("still", name, 24, z, BACK).choose(recipe)) throw new IllegalStateException("the still doesn't take " + recipe);
    }

    @Override
    protected void facts(Facts f) {
        usual(f);
        BlockPos at = machines.get("reactor");
        double temp = HeatGrid.of(level).temp(at);
        double song = 0;
        if (level.getBlockEntity(at) instanceof MachineBlockEntity m) {
            ListTag saved = m.saveWithoutMetadata(level.registryAccess()).getCompound("work").getList("reactor", Tag.TAG_DOUBLE);
            if (saved.size() > 2) song = saved.getDouble(2);
        }
        f.put("reactor_degrees", temp).put("reactor_song", Math.round(song * 100) + "%").put("heavy", amount(heavy, Fluid.HEAVY)).put("light", amount(light, Fluid.LIGHT))
                .put("vapor", amount(vapor, Fluid.VAPOR));
        double pace = level.getBlockEntity(machines.get("bore_tuned")) instanceof PlateHolder p ? p.tuning().speed() : 0;
        PowerGrid.Stats oil = PowerGrid.statsAt(level, oilPost);
        f.put("bore_by_masts", Math.round(pace * 100) + "%").put("oil_power_wanted", oil.demand()).put("oil_power_satisfied", Math.round(oil.satisfaction() * 100) + "%");
        f.need("enough_power", power().satisfaction() > 0.85 && oil.satisfaction() > 0.85).need("reactor_power", power().supply() > 300 && runs("turbine_1") && runs("turbine_2")).need("reactor_in_tune", temp >= Reactor.SONG_LOW && temp <= Reactor.SONG_HIGH && song > 0.3)
                .need("heavy_under_the_wall", amount(heavy, Fluid.HEAVY) > SOME).need("light", amount(light, Fluid.LIGHT) > SOME).need("vapor", amount(vapor, Fluid.VAPOR) > SOME)
                .need("masts_tune", pace > 1.2);
    }
}
