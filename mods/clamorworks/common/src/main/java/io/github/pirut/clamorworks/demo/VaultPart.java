package io.github.pirut.clamorworks.demo;

import com.mojang.authlib.GameProfile;
import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.core.drone.Role;
import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.drone.ItemKey;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.machine.Hands;
import io.github.pirut.clamorworks.rail.RailWorld;
import io.github.pirut.clamorworks.world.Spot;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;

/**
 * For tests, and not among the parts of {@code demo all}: a bit of everything that holds something, much of it across the borders of chunks.
 * Things go round in it, but nothing is made and nothing used up, so there is always as much of each as at first: also after the game was
 * closed in the middle of it and opened again. Each place has its own kind of item, so a wrong number says where it went wrong.
 */
final class VaultPart extends Tracks {
    private static final int GOLD = 40, COPPER = 64, REDSTONE = 27 * 64, ORE = 30, CARRIERS = 8, WATER = 2400, BEGUN = 200, CARGO = 128, CARS = 6;
    private static final double STORED = 1234;
    /** Of the water and the like, a drop may be lost to rounding. */
    private static final double DROP = 0.01;
    private static final int RING_X = 20, RING_NEAR = 6, RING_FAR = 9, TRACK = 12;

    private final List<BlockPos> ring = new ArrayList<>();

    VaultPart(Site site) {
        super(site);
        for (int x = -RING_X; x <= RING_X; x++) {
            ring.add(site.at(x, 0, RING_NEAR));
            ring.add(site.at(x, 0, RING_FAR));
        }
        for (int z = RING_NEAR + 1; z < RING_FAR; z++) {
            ring.add(site.at(-RING_X, 0, z));
            ring.add(site.at(RING_X, 0, z));
        }
    }

    @Override
    public String id() {
        return "vault";
    }

    @Override
    protected boolean lasting() {
        return true;
    }

    @Override
    protected void build() {
        clearTrains(site.at(0, 0, TRACK), 40);
        floor(-35, 35, -2, 31, 9);

        // One tank pours into another through 57 pipes
        tank(-30, 2, Fluid.WATER, WATER);
        run("pipe", -28, 2, 28, 2);
        tank(30, 2, Fluid.WATER, 0);

        belt("iron", true, -RING_X, RING_NEAR, RING_X, RING_NEAR, RING_X, RING_FAR, -RING_X, RING_FAR, -RING_X, RING_NEAR);
        stock(box(-RING_X - 2, 7), Items.GOLD_INGOT, GOLD);
        burner(-RING_X - 1, 7);

        for (int i = 0; i < 2; i++) for (int x = -32; x <= 32; x++) rail(Blocks.RAIL, x, 0, TRACK, RailShape.EAST_WEST);

        stock(box(-6, 18), Items.COPPER_INGOT, COPPER);
        burner(-5, 18);
        box(-4, 18);

        // No power reaches these: what they hold, they keep
        fill(machine("arc_kiln", "kiln", 2, 18, BACK), "minecraft:raw_copper", ORE);
        Recipe wet = mixed();
        if (!machine("mixer", "mixer", 10, 18, BACK).choose(wet.id())) throw new IllegalStateException("the mixer doesn't take " + wet.id());
        pour(wet.fluidIn().get(0).fluid(), BEGUN, run("pipe", 9, 20, 9, 21));

        machine("flywheel", "battery", 28, 26, BACK);
        CompoundTag work = new CompoundTag();
        work.putDouble("stored", STORED);
        loadWork(site.at(28, 0, 26), work);
        put(25, 0, 26, "pylon", null);

        // Drones that are on their way all the time
        powerhouse("vault", -32, 16);
        pylon(-24, 21);
        if (!(level.getBlockEntity(put(-20, 0, 24, "drone_tower", BACK)) instanceof Container home)) throw new IllegalStateException("the tower holds nothing");
        home.setItem(0, new ItemStack(item("carrier_drone"), CARRIERS));
        stock(chest(-12, 28, Blocks.CHEST, Role.SUPPLY), Items.REDSTONE, REDSTONE);
        chest(-4, 28, Blocks.CHEST, Role.REQUEST, Items.REDSTONE, REDSTONE);

        later(40, this::trains);
        busyHands();
    }

    // ------------------------------------------------------------------ somebody at work when the game is closed

    /** So many ticks into it: one part is made, the next one is in the making. */
    private static final int AT_WORK = 130;

    /** Starts anew, whoever it was before: twelve of each, and two relays to be made of that. */
    private ServerPlayer hands(String name) {
        ServerPlayer p = Platform.get().standIn(level, new GameProfile(UUID.nameUUIDFromBytes(("clamorworks " + name).getBytes(StandardCharsets.UTF_8)), name));
        Hands.died(p);
        p.getInventory().clearContent();
        return p;
    }

    private void work(ServerPlayer p) {
        for (Item i : List.of(Items.IRON_INGOT, Items.COPPER_INGOT, Items.COAL, Items.STONE)) p.getInventory().add(new ItemStack(i, 12));
        if (!Hands.work(p, "clamorworks:relay", 2, AT_WORK)) throw new IllegalStateException("nobody can make relays by hand");
    }

    /** Writes their file as the game does when it closes, where it looks for it when they come back. */
    private void busyHands() {
        ServerPlayer p = hands("Busy");
        work(p);
        try {
            NbtIo.writeCompressed(p.saveWithoutId(new CompoundTag()), level.getServer().getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(p.getStringUUID() + ".dat"));
        } catch (IOException e) {
            throw new IllegalStateException("can't write a player's file", e);
        }
    }

    /** What they get back when they give up, against somebody who does the same without leaving in between. */
    private void hands(Facts f) {
        ServerPlayer back = hands("Busy"), stayed = hands("Stayed");
        boolean known = level.getServer().getPlayerList().load(back).isPresent();
        Map<String, Integer> pockets = Hands.pockets(back);
        Hands.died(back);
        Map<String, Integer> now = Hands.pockets(back);
        work(stayed);
        Map<String, Integer> busy = Hands.pockets(stayed);
        Hands.died(stayed);
        Map<String, Integer> should = Hands.pockets(stayed);
        f.put("hands", now.values().stream().mapToInt(i -> i).sum() + "/" + should.values().stream().mapToInt(i -> i).sum());
        // And something really was on the workbench all the while
        f.need("hands", known && now.equals(should)).need("hands_were_busy", pockets.equals(busy) && !pockets.equals(now));
        hands("Busy");
        hands("Stayed");
    }

    private void burner(int x, int z) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("fuel", 100_000);
        BlockEntity arm = arm("burner_arm", x, z, RIGHT);
        if (arm == null) throw new IllegalStateException("no arm at " + x + " " + z);
        load(arm.getBlockPos(), tag);
    }

    private static Recipe mixed() {
        return Recipes.all().stream().filter(r -> r.category() == Category.CHEM && r.fluidIn().size() == 1 && r.fluidOut() == null).findFirst()
                .orElseThrow(() -> new IllegalStateException("no recipe with one fluid"));
    }

    /** One that just stands there, and one that loses a rail from under it. */
    private void trains() {
        List<CarKind> cars = List.of(CarKind.ENGINE, CarKind.CARGO, CarKind.CARGO);
        load(parked("Whole", -13, TRACK, RIGHT, cars), Items.IRON_INGOT);
        Train torn = parked("Torn", 20, TRACK, RIGHT, cars);
        load(torn, Items.EMERALD);
        level.removeBlock(site.at(17, 0, TRACK), false);
        // Nobody can do much with it now, but trying must not hurt
        later(40, () -> {
            Train t = net().train(torn.id);
            if (t != null && t.cars().size() > 1) net().split(t, 1);
        });
    }

    private static void load(Train t, Item item) {
        for (Car c : t.cars()) if (c.kind == CarKind.CARGO) for (int i = 0; i < CARGO / 64; i++) RailWorld.items(c).setItem(i, new ItemStack(item, 64));
    }

    // ------------------------------------------------------------------ counting

    @Override
    protected void facts(Facts f) {
        int belts = 0, drones = 0, flown = 0, cars = 0, iron = 0, emerald = 0;
        int[] on = beltItems(level, ring);
        belts = on[0];
        for (Train t : net().trains()) {
            if (t.name.equals(CrossingPart.HALF)) continue;
            for (Car c : t.cars()) {
                cars++;
                if (c.kind != CarKind.CARGO) continue;
                iron += in(RailWorld.items(c), Items.IRON_INGOT);
                emerald += in(RailWorld.items(c), Items.EMERALD);
            }
        }
        DroneGrid<ItemKey> grid = DroneLevel.of(level).grid();
        for (DroneGrid.Drone<ItemKey> d : grid.drones()) for (DroneGrid.Load<ItemKey> l : d.cargo()) if (l.item.item() == Items.REDSTONE) flown += l.n;
        DroneGrid.Tower<ItemKey> tower = grid.tower(Spot.key(site.at(-20, 0, 24)));
        DroneGrid.Net<ItemKey> net = tower == null ? null : tower.net();
        if (net != null) drones = net.idle(DroneGrid.Kind.CARRIER) + net.flying(DroneGrid.Kind.CARRIER);

        // Cars that fell apart aren't lost either
        cars += lying(item("engine")) + lying(item("cargo_car"));
        FluidAmount begun = mixed().fluidIn().get(0);
        BlockPos copper = site.at(-5, 0, 18), gold = site.at(-RING_X - 1, 0, 7);
        whole(f, "belts", belts, ring.size());
        whole(f, "gold_on_belts", on[1] + count(site.at(-RING_X - 2, 0, 7), Items.GOLD_INGOT) + held(gold) + lying(Items.GOLD_INGOT), GOLD);
        whole(f, "copper_by_arm", count(site.at(-6, 0, 18), null) + count(site.at(-4, 0, 18), null) + held(copper) + lying(Items.COPPER_INGOT), COPPER);
        whole(f, "ore_in_kiln", count(site.at(2, 0, 18), Items.RAW_COPPER), ORE);
        whole(f, "redstone_by_drone", count(site.at(-12, 0, 28), Items.REDSTONE) + count(site.at(-4, 0, 28), Items.REDSTONE) + flown + lying(Items.REDSTONE), REDSTONE);
        whole(f, "drones", drones, CARRIERS);
        whole(f, "cars", cars, CARS);
        whole(f, "iron_in_train", iron + lying(Items.IRON_INGOT), 2 * CARGO);
        whole(f, "emerald_in_torn_train", emerald + lying(Items.EMERALD), 2 * CARGO);
        // Both ends of the pipe see all of it, or there are two pipes
        nearly(f, "water", amount(site.at(-30, 0, 2), Fluid.WATER), WATER);
        nearly(f, "water_other_end", amount(site.at(30, 0, 2), Fluid.WATER), WATER);
        nearly(f, "mixer_fluid", fluids(site.at(10, 0, 18), List.of(site.at(9, 0, 20))).getOrDefault(begun.fluid(), 0), BEGUN);
        hands(f);
        nearly(f, "stored_power", PowerGrid.statsAt(level, site.at(25, 0, 26)).stored(), STORED);
    }

    private static void whole(Facts f, String name, int is, int should) {
        f.put(name, is + "/" + should).need(name, is == should);
    }

    private static void nearly(Facts f, String name, double is, double should) {
        f.put(name, Math.round(is) + "/" + Math.round(should)).need(name, Math.abs(is - should) <= should * DROP);
    }

    private static int in(Container box, Item item) {
        int n = 0;
        for (int i = 0; i < box.getContainerSize(); i++) if (box.getItem(i).is(item)) n += box.getItem(i).getCount();
        return n;
    }

    /** In the hand of an arm. */
    private int held(BlockPos arm) {
        BlockEntity be = level.getBlockEntity(arm);
        return be == null ? 0 : ItemStack.parseOptional(level.registryAccess(), be.saveWithoutMetadata(level.registryAccess()).getCompound("item")).getCount();
    }

    private int lying(Item item) {
        int n = 0;
        AABB here = new AABB(site.point(-40, -6, -6), site.point(40, 16, 36));
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, here)) if (e.getItem().is(item)) n += e.getItem().getCount();
        return n;
    }
}
