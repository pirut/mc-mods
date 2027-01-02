package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.access.Outside;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.access.Cables;
import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.logistics.PostBlockEntity;
import io.github.pirut.clamorworks.rail.RailWorld;
import io.github.pirut.clamorworks.rail.StationAccess;
import io.github.pirut.clamorworks.world.Awake;
import io.github.pirut.clamorworks.world.FluidPort;
import io.github.pirut.clamorworks.world.PowerNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.RailShape;

/**
 * For tests, and not among the parts of {@code demo all}: our blocks as pipes and cables of other mods find them. Somebody with a handful of
 * iron, oil and energy puts some in here and takes some out there, hundreds of times and at random, through nothing but what the loader
 * offers every mod. Some of their pipes stood there before the machines did. What is in hand and what is inside has to come to the same after every single move, and what was promised has to happen.
 */
final class OthersPart extends Tracks {
    private static final String DOCK = "Others' Dock";
    private static final int MOVES = 900, IRON = 400, OIL = 4000, ENERGY = 30_000;
    private static final Item THING = Items.RAW_IRON;

    /** A block to try, and how often something went in and out. */
    private static final class Place {
        final String name;
        final BlockPos pos;
        int in, out;

        Place(String name, BlockPos pos) {
            this.name = name;
            this.pos = pos;
        }
    }

    private final List<Place> things = new ArrayList<>(), fluids = new ArrayList<>(), powers = new ArrayList<>();
    private final Random random = new Random(7);
    private BlockPos sign, tank, still, battery, pole;
    private int items = IRON, oil = OIL, moves;
    private double energy = Cables.ours(ENERGY), powerAtFirst = -1;
    private String wrong;
    /** What pipes see that were there before the machines. */
    private final Map<String, BooleanSupplier> first = new LinkedHashMap<>();
    private boolean spareCame, spareWent;

    OthersPart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "others";
    }

    @Override
    protected void build() {
        clearTrains(site.at(0, 0, 16), 30);
        floor(-18, 18, -2, 22, 8);
        // Somebody's pipes stood here before any of our machines
        watch("kiln", -3, 1, 5, Outside.Watch::items);
        watch("still", 2, 0, 5, Outside.Watch::fluids);
        watch("tank", 9, 0, 4, Outside.Watch::fluids);
        watch("battery", -11, 1, 12, Outside.Watch::power);
        watch("pole", -6, 2, 11, Outside.Watch::power);
        // One that is taken away again
        watch("spare", 9, 1, 11, Outside.Watch::items);
        put(8, 0, 10, "arc_kiln", BACK);
        later(60, () -> {
            spareCame = sees("spare");
            level.removeBlock(site.at(8, 0, 10), false);
            spareWent = !sees("spare");
        });

        belt("iron", true, -15, 3, -9, 3, -9, 6, -15, 6, -15, 3);
        things.add(new Place("belt", site.at(-12, 0, 3)));
        things.add(new Place("belt_2", site.at(-15, 0, 5)));
        // None of them has power, so what goes in stays what it is
        machine("arc_kiln", "kiln", -4, 4, BACK);
        things.add(new Place("machine", site.at(-3, 1, 5)));

        if (!machine("still", "still", 2, 4, BACK).choose("plain_cut")) throw new IllegalStateException("the still doesn't take plain_cut");
        still = site.at(2, 0, 4);
        fluids.add(new Place("still", site.at(2, 0, 5)));
        tank = tank(8, 4, Fluid.CRUDE, 0);
        run("pipe", 10, 4, 15, 4);
        fluids.add(new Place("tank", tank));
        fluids.add(new Place("pipe", site.at(14, 0, 4)));

        for (int i = 0; i < 2; i++) for (int x = -16; x <= 16; x++) rail(Blocks.RAIL, x, 0, 16, RailShape.EAST_WEST);
        station(DOCK, 6, 16, RIGHT, DyeColor.PINK, 0);
        sign = site.at(6, 0, 15);
        things.add(new Place("train", sign));
        fluids.add(new Place("train", sign));
        later(40, () -> train("Others' Train", 6, 16, RIGHT, List.of(CarKind.ENGINE, CarKind.CARGO, CarKind.TANK, CarKind.CARGO), new Stop(DOCK, Stop.Leave.TIME, Stop.LONGEST, 0)));

        machine("flywheel", "battery", -10, 11, BACK);
        battery = site.at(-10, 0, 11);
        pole = put(-6, 0, 11, "pylon", null);
        powers.add(new Place("battery", site.at(-11, 1, 12)));
        powers.add(new Place("pole", pole));
    }

    private void watch(String name, int x, int y, int z, Predicate<Outside.Watch> what) {
        Outside pipe = Outside.Holder.instance;
        if (pipe == null) return;
        Outside.Watch w = pipe.watch(level, site.at(x, y, z), Direction.UP);
        // Asked once, so that there is something to remember
        if (what.test(w)) say("nothing stands there yet, but pipes find something for the " + name);
        first.put(name, () -> what.test(w));
    }

    private boolean sees(String name) {
        return first.containsKey(name) && first.get(name).getAsBoolean();
    }

    private Train standing() {
        return StationAccess.train(level, sign);
    }

    @Override
    protected void watch() {
        super.watch();
        Outside pipe = Outside.Holder.instance;
        if (moves >= MOVES || wrong != null || pipe == null || !there() || standing() == null) return;
        moves++;
        Direction side = Direction.values()[random.nextInt(6)];
        boolean in = random.nextBoolean();
        switch (moves % 3) {
            case 0 -> thing(pipe, things.get(random.nextInt(things.size())), side, in, 1 + random.nextInt(48));
            case 1 -> fluid(pipe, fluids.get(random.nextInt(fluids.size())), side, in, 1 + random.nextInt(700));
            default -> {
                if (pipe.energy()) power(pipe, powers.get(random.nextInt(powers.size())), side, in, 1 + random.nextInt(4000));
            }
        }
    }

    private void thing(Outside pipe, Place p, Direction side, boolean in, int n) {
        if (in) {
            ItemStack some = new ItemStack(THING, Math.min(n, items));
            if (some.isEmpty()) return;
            int would = some.getCount() - pipe.put(level, p.pos, side, some, true).getCount(), did = some.getCount() - pipe.put(level, p.pos, side, some, false).getCount();
            items -= did;
            if (did > 0) p.in++;
            if (would != did) say(p, "said " + would + " would go in, and " + did + " did");
        } else {
            ItemStack would = pipe.take(level, p.pos, side, n, true), did = pipe.take(level, p.pos, side, n, false);
            if (!did.isEmpty() && !did.is(THING)) {
                // The engine's coal, say: that was there before
                pipe.put(level, p.pos, side, did, false);
                return;
            }
            items += did.getCount();
            if (!did.isEmpty()) p.out++;
            if (!ItemStack.matches(would, did)) say(p, "said " + would + " would come out, and " + did + " did");
        }
        int now = items + inside();
        if (now != IRON) say(p, now + " things instead of " + IRON);
    }

    private int inside() {
        int n = beltItems(level, belts)[1];
        if (level.getBlockEntity(machines.get("kiln")) instanceof Container box) for (int i = 0; i < box.getContainerSize(); i++) if (box.getItem(i).is(THING)) n += box.getItem(i).getCount();
        Train t = standing();
        if (t == null) return n;
        for (Car c : t.cars()) {
            Container box = RailWorld.items(c);
            for (int i = 0; i < box.getContainerSize(); i++) if (box.getItem(i).is(THING)) n += box.getItem(i).getCount();
        }
        return n;
    }

    private void fluid(Outside pipe, Place p, Direction side, boolean in, int n) {
        if (in) {
            int some = Math.min(n, oil);
            if (some == 0) return;
            int would = pipe.fill(level, p.pos, side, Fluid.CRUDE, some, true), did = pipe.fill(level, p.pos, side, Fluid.CRUDE, some, false);
            oil -= did;
            if (did > 0) p.in++;
            if (would != did) say(p, "said " + would + " oil would go in, and " + did + " did");
        } else {
            int would = pipe.drain(level, p.pos, side, Fluid.CRUDE, n, true), did = pipe.drain(level, p.pos, side, Fluid.CRUDE, n, false);
            oil += did;
            if (did > 0) p.out++;
            if (would != did) say(p, "said " + would + " oil would come out, and " + did + " did");
        }
        int now = oil + amount(tank, Fluid.CRUDE) + inTanks(level.getBlockEntity(still) instanceof FluidPort f ? f : null) + inTanks(StationAccess.fluids(level, sign));
        if (now != OIL) say(p, now + " oil instead of " + OIL);
    }

    private static int inTanks(FluidPort port) {
        int n = 0;
        if (port != null) for (FluidPort.Content c : port.contents()) if (c.fluid() == Fluid.CRUDE) n += c.amount();
        return n;
    }

    private void power(Outside pipe, Place p, Direction side, boolean in, int n) {
        if (powerAtFirst < 0) powerAtFirst = energy + stored();
        if (in) {
            int some = Math.min(n, Cables.theirs(energy));
            int would = pipe.charge(level, p.pos, side, some, true), did = pipe.charge(level, p.pos, side, some, false);
            energy -= Cables.ours(did);
            if (did > 0) p.in++;
            if (would != did) say(p, "said " + would + " energy would go in, and " + did + " did");
        } else {
            int would = pipe.discharge(level, p.pos, side, n, true), did = pipe.discharge(level, p.pos, side, n, false);
            energy += Cables.ours(did);
            if (did > 0) p.out++;
            if (would != did) say(p, "said " + would + " energy would come out, and " + did + " did");
        }
        double now = energy + stored();
        if (Math.abs(now - powerAtFirst) > 0.01) say(p, now + " power instead of " + powerAtFirst);
    }

    private double stored() {
        double n = level.getBlockEntity(battery) instanceof PowerNode b ? b.stored() : 0;
        return level.getBlockEntity(pole) instanceof PostBlockEntity post ? n + post.plug().in() + post.plug().out() : n;
    }

    private void say(Place p, String what) {
        say(p.name + ": " + what);
    }

    private void say(String what) {
        if (wrong == null) wrong = what;
    }

    @Override
    protected void facts(Facts f) {
        Outside pipe = Outside.Holder.instance;
        boolean energy = pipe != null && pipe.energy();
        Map<String, List<Place>> all = new LinkedHashMap<>();
        all.put("items", things);
        all.put("fluids", fluids);
        if (energy) all.put("energy", powers);
        f.put("moves", moves + "/" + MOVES).put("energy", energy ? "yes" : "no_mod_has_any").put("wrong", wrong == null ? "nothing" : wrong.replace(' ', '_'));
        List<String> never = new ArrayList<>();
        all.forEach((what, places) -> places.forEach(p -> {
            f.put(what + "_" + p.name, p.in + "_in_" + p.out + "_out");
            if (p.in == 0 || p.out == 0 && !p.name.equals("machine") && !p.name.equals("still")) never.add(what + "_" + p.name);
        }));
        f.put("never_reached", never.isEmpty() ? "none" : String.join(",", never));
        List<String> blind = new ArrayList<>();
        for (String name : first.keySet()) if (!name.equals("spare") && !sees(name) && (energy || !name.equals("battery") && !name.equals("pole"))) blind.add(name);
        f.put("stood_first_and_blind", blind.isEmpty() ? "none" : String.join(",", blind));
        f.need("first_ones_see", blind.isEmpty()).need("spare_came", spareCame).need("spare_went", spareWent);
        // On a server without players it is the land kept loaded that keeps this running, and the loader has to know of it
        f.need("kept_running", Awake.awake(level));
        f.need("done", moves >= MOVES).need("nothing_wrong", wrong == null).need("all_reached", never.isEmpty());
    }
}
