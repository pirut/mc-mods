package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.core.drone.Role;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.plan.Ghosts;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;

/** A drone tower among the game's own chests: one asks for iron and redstone, a hut stands there as a plan, and an old wall is to go. */
final class DronePart extends Part {
    private static final int IRON = 100, REDSTONE = 40;
    /** Lines of a 5 x 5 hut, from the floor up; the letters are those of {@link Ghosts#demo}. */
    private static final String[][] HUT = {
            {"lpppl", "p...p", "p...p", "p...p", "lpdpl"},
            {"lpgpl", "p...p", "g...g", "p...p", "lp.pl"},
            {"lpppl", "p...p", "p.o.p", "p...p", "lpppl"},
            {"nnnnn", "ppppp", "ppppp", "ppppp", "sssss"}};

    private BlockPos tower, asks, store, hut, wallA, wallB;

    DronePart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "drones";
    }

    @Override
    protected void build() {
        floor(-25, 14, -2, 32, 12);
        powerhouse("drones", -22, 12);
        battery("battery", -11, 24);
        pylon(-4, 17);
        pylon(-13, 19);

        tower = put(0, 0, 16, "drone_tower", BACK);
        if (!(level.getBlockEntity(tower) instanceof Container home)) throw new IllegalStateException("the tower holds nothing");
        home.setItem(0, new ItemStack(item("carrier_drone"), 8));
        home.setItem(1, new ItemStack(item("builder_drone"), 6));

        chest(-9, 3, Blocks.CHEST, Role.SUPPLY);
        BlockPos supply = site.at(-9, 0, 3);
        for (Item item : new Item[] {Items.IRON_INGOT, Items.REDSTONE, Items.COPPER_INGOT, Items.OAK_PLANKS, Items.GLASS}) stock(supply, item, 128);
        chest(9, 3, Blocks.BARREL, Role.SUPPLY);
        BlockPos parts = site.at(9, 0, 3);
        for (Item item : new Item[] {Items.OAK_STAIRS, Items.SPRUCE_LOG, Items.LANTERN, Items.OAK_DOOR}) stock(parts, item, 32);
        asks = chest(0, 5, Blocks.CHEST, Role.REQUEST, Items.IRON_INGOT, IRON, Items.REDSTONE, REDSTONE);
        store = chest(11, 16, Blocks.BARREL, Role.STORE);
        chest(4, 28, Blocks.CHEST, Role.BUFFER, Items.COPPER_INGOT, 32);

        for (int x = 6; x <= 11; x++) for (int y = 0; y < 3; y++) level.setBlock(site.at(x, y, 23), Blocks.BRICKS.defaultBlockState(), Block.UPDATE_ALL);
        wallA = site.at(6, 0, 23);
        wallB = site.at(11, 2, 23);
        // Plans are written along the world's own axes: the corner is the lowest one, whichever way the demo looks
        BlockPos a = site.at(-9, 0, 9), b = site.at(-5, 0, 13);
        hut = new BlockPos(Math.min(a.getX(), b.getX()), a.getY(), Math.min(a.getZ(), b.getZ()));
        // Drones first have to be let into the tower, and somebody may want to see the hut as a plan
        later(60, () -> Ghosts.of(level).demo(hut, wallA, wallB, HUT));
    }

    /** A chest or barrel with a tag on it. {@code wishes}: an item and how many, and so on. */
    private BlockPos chest(int x, int z, Block block, Role role, Object... wishes) {
        BlockPos p = put(x, 0, z, block == Blocks.CHEST ? block.defaultBlockState().setValue(ChestBlock.FACING, BACK)
                : block.defaultBlockState().setValue(BarrelBlock.FACING, BACK));
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (int i = 0; i + 1 < wishes.length; i += 2) {
            CompoundTag wish = new CompoundTag();
            wish.putByte("at", (byte) (i / 2));
            wish.putInt("n", (Integer) wishes[i + 1]);
            wish.put("item", new ItemStack((Item) wishes[i]).save(level.registryAccess()));
            list.add(wish);
        }
        if (!list.isEmpty()) tag.put("items", list);
        tag.putString("role", role.id);
        // On the side that looks at the player
        tag.putByte("face", (byte) site.turn(BACK).get3DDataValue());
        DroneLevel drones = DroneLevel.of(level);
        // One that hung here before this was built anew
        drones.peel(p);
        if (!drones.stick(p, tag, UnaryOperator.<Direction>identity())) throw new IllegalStateException("no tag on the chest at " + p);
        boxes.add(p);
        return p;
    }

    @Override
    protected void facts(Facts f) {
        usual(f);
        DroneGrid.Tower<?> t = DroneLevel.of(level).grid().tower(tower.asLong());
        DroneGrid.Net<?> net = t == null ? null : t.net();
        if (net != null) {
            f.put("drones_resting", net.idle(DroneGrid.Kind.CARRIER) + net.idle(DroneGrid.Kind.BUILDER))
                    .put("drones_flying", net.flying(DroneGrid.Kind.CARRIER) + net.flying(DroneGrid.Kind.BUILDER)).put("sites_left", net.sites());
        }
        int iron = count(asks, Items.IRON_INGOT), redstone = count(asks, Items.REDSTONE), built = 0, planned = 0, wall = 0;
        // Which block, where, and why: "oak_door@4,70,13:failed:tries=3"
        List<String> missing = new ArrayList<>();
        for (int y = 0; y < HUT.length; y++) {
            for (int z = 0; z < 5; z++) {
                for (int x = 0; x < 5; x++) {
                    if (HUT[y][z].charAt(x) == '.') continue;
                    planned++;
                    BlockPos p = hut.offset(x, y, z);
                    if (!level.getBlockState(p).isAir()) {
                        built++;
                        continue;
                    }
                    String why = Ghosts.of(level).missing(p);
                    missing.add(why != null ? why : HUT[y][z].charAt(x) + "@" + p.getX() + "," + p.getY() + "," + p.getZ() + ":not_planned");
                }
            }
        }
        for (BlockPos p : BlockPos.betweenClosed(wallA, wallB)) if (level.getBlockState(p).is(Blocks.BRICKS)) wall++;
        f.put("request_iron", iron + "/" + IRON).put("request_redstone", redstone + "/" + REDSTONE).put("hut", built + "/" + planned)
                .put("hut_missing", missing.isEmpty() ? "none" : String.join(";", missing.subList(0, Math.min(4, missing.size())))).put("wall_left", wall)
                .put("bricks_stored", count(store, Items.BRICKS));
        f.need("tower", net != null).need("request_filled", iron >= IRON && redstone >= REDSTONE).need("plan_built", built == planned).need("wall_gone", wall == 0);
    }
}
