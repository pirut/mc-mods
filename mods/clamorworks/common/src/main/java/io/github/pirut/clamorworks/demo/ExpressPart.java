package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.logistics.PostBlockEntity;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.RailShape;

/**
 * One loop of high-speed rail with a hill in it. A short train brings copper from one end to the other; bulk arms load and unload it by the
 * dozen. Inside the loop a gun car stands on a siding and is given shells, and a small line of its own gets its power over a pole that
 * redstone switches off for a while, and on again.
 */
final class ExpressPart extends Tracks {
    private static final String DOCK = "Copper Dock", DEPOT = "Copper Depot";
    private static final int X = 40, NEAR = 4, FAR = 28, UP = 10, DOWN = 20;
    /** Blocks a tick: faster than any train gets on plain rails, whatever the research. */
    private static final double QUICK = 1.3;
    private static final int PILE = 12, SHELLS = 64;

    private BlockPos loader, unloaded, shells, pole, beyond;
    private int pile;
    /** How far the switch has been tried: still on, off, off for good, on again, done. */
    private int step, wait, before;
    private boolean dark, back;

    ExpressPart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "express";
    }

    @Override
    protected void build() {
        clearTrains(site.at(0, 0, (NEAR + FAR) / 2), 50);
        floor(-X - 3, X + 3, -2, 34, 9);
        powerhouse("express", -28, 12);
        pylon(-32, 25);
        pylon(-20, 20);
        pylon(-2, 14);
        pylon(16, 12);
        pylon(32, 8);

        // The train stands along the far side, engine to the right, and gives its load away at the near side
        stock(box(-34, FAR + 2), Items.COAL, 27 * 64);
        arm("quick_arm", -34, FAR + 1, BACK);
        stock(box(-36, FAR + 2), Items.COPPER_INGOT, 27 * 64);
        arm("bulk_arm", -36, FAR + 1, BACK);
        loader = site.at(-36, 0, FAR + 1);
        arm("bulk_arm", 36, NEAR - 1, BACK);
        unloaded = box(36, NEAR - 2);

        Block rail = block("high_speed_rail");
        for (int z = UP + 1; z < DOWN; z++) bricks(-X, 0, z);
        for (int z = UP + 2; z < DOWN - 1; z++) bricks(-X, 1, z);
        for (int i = 0; i < 2; i++) {
            loop(rail, -X, X, NEAR, FAR);
            rail(rail, -X, 0, UP, RailShape.ASCENDING_NORTH);
            rail(rail, -X, 1, UP + 1, RailShape.ASCENDING_NORTH);
            for (int z = UP + 2; z < DOWN - 1; z++) rail(rail, -X, 2, z, RailShape.NORTH_SOUTH);
            rail(rail, -X, 1, DOWN - 1, RailShape.ASCENDING_SOUTH);
            rail(rail, -X, 0, DOWN, RailShape.ASCENDING_SOUTH);
        }
        station(DOCK, -34, FAR, RIGHT, DyeColor.CYAN, 0);
        station(DEPOT, 34, NEAR, LEFT, DyeColor.BROWN, 0);

        for (int i = 0; i < 2; i++) for (int x = -24; x <= -10; x++) rail(Blocks.RAIL, x, 0, 24, RailShape.EAST_WEST);
        shells = box(-17, 26);
        stock(shells, item("long_shell"), SHELLS);
        arm("quick_arm", -17, 25, BACK);

        // Behind the switch: the second pole reaches no other than the first
        pole = put(2, 0, 20, "line_post", null);
        put(9, 0, 22, "line_post", null);
        stock(box(9, 24), Items.COPPER_INGOT, 27 * 64);
        arm("quick_arm", 10, 24, RIGHT);
        beyond = box(11, 24);

        later(40, () -> {
            train("Copper Express", -34, FAR, RIGHT, List.of(CarKind.ENGINE, CarKind.CARGO), new Stop(DOCK, Stop.Leave.TIME, 12, 0), new Stop(DEPOT, Stop.Leave.EMPTY, 0, 20));
            parked("Gun Train", -15, 24, RIGHT, List.of(CarKind.ENGINE, CarKind.GUN));
        });
    }

    /** Two blocks up and down again. */
    @Override
    protected boolean hill(int z) {
        return z >= UP && z <= DOWN;
    }

    @Override
    protected void watch() {
        super.watch();
        if (!level.isLoaded(loader) || !level.isLoaded(pole) || !level.isLoaded(beyond)) return;
        BlockEntity arm = pile < PILE && level.getGameTime() % 4 == 0 ? level.getBlockEntity(loader) : null;
        if (arm != null) pile = Math.max(pile, ItemStack.parseOptional(level.registryAccess(), arm.saveWithoutMetadata(level.registryAccess()).getCompound("item")).getCount());
        tryPole();
    }

    private void tryPole() {
        if (wait > 0) wait--;
        int moved = step == 4 ? 0 : count(beyond, null);
        switch (step) {
            case 0 -> {
                if (moved < 4) return;
                put(3, 0, 20, Blocks.REDSTONE_BLOCK.defaultBlockState());
                next(40);
            }
            // What was in the hand may still get there
            case 1 -> {
                if (wait > 0) return;
                before = moved;
                next(120);
            }
            case 2 -> {
                if (wait > 0) return;
                dark = moved == before && level.getBlockEntity(pole) instanceof PostBlockEntity p && !p.conducts();
                put(3, 0, 20, Blocks.AIR.defaultBlockState());
                next(200);
            }
            case 3 -> {
                back = moved > before;
                if (back || wait == 0) next(0);
            }
            default -> {}
        }
    }

    private void next(int ticks) {
        step++;
        wait = ticks;
    }

    @Override
    protected void facts(Facts f) {
        usual(f);
        trainFacts(f, 1);
        double top = trips.isEmpty() ? 0 : trips.get(0).top;
        int copper = count(unloaded, Items.COPPER_INGOT);
        f.put("top_speed", top * 20).put("copper_delivered", copper).put("biggest_pile", pile).put("pole", step < 4 ? "trying_" + step : (dark ? "went_dark" : "stayed_live") + (back ? "_came_back" : "_stays_dark"));
        int loaded = SHELLS - count(shells, null);
        f.put("gun_car_shells", loaded).need("gun_car_loaded", loaded > 0);
        f.need("fast", top >= QUICK).need("copper_delivered", copper >= 4 * PILE).need("bulk_hand", pile >= PILE).need("pole_switches", step == 4 && dark && back);
    }
}
