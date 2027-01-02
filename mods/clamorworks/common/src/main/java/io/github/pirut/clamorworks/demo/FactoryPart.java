package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.logistics.BeltBlockEntity;
import io.github.pirut.clamorworks.logistics.Ports;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.world.ItemPort;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * The works: ore to ingots to parts to punch cards, steam and sun for power, oil, the first evening by hand, clips for the
 * turrets, and three rings of belt that show off each tier.
 */
final class FactoryPart extends Part {
    /** Brass cards in the research desk before any have been made. */
    private static final int CARDS_AT_START = 5;

    /** What the desk works on, and how far that was when the demo was built. */
    private String tech;
    private double unitsBefore;

    FactoryPart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return Demos.FACTORY;
    }

    @Override
    protected void build() {
        floor(-46, 48, -2, 74, 12);
        loops();
        ore();
        line();
        byHand();
        steam();
        crude();
        defence();

        // The end of the road, cast and tuned: use it to ring it
        CompoundTag work = new CompoundTag();
        work.putInt("casts", 60);
        work.putDouble("tuned", 1);
        machine("great_bell", "great_bell", -38, 8, BACK);
        loadWork(machines.get("great_bell"), work);
        MachineBlockEntity diamond = machine("diamond_fabricator", "diamond_fabricator", 38, 8, BACK);
        diamond.choose("relay");
        fill(diamond, "wire_coil", 64);
        fill(diamond, "cog", 64);
        fill(diamond, "minecraft:coal", 64);

        pylons();
        research();
    }

    /** One closed loop of each tier, full of items: a dive in front, a bridge behind, four curves, a side road. */
    private void loops() {
        loop("stone", -28, 4, "minecraft:iron_ingot", "minecraft:copper_ingot");
        loop("iron", -7, 6, "cog", "wire_coil");
        loop("diamond", 14, 8, "relay", "brass_card");
    }

    private void loop(String tier, int x, int reach, String left, String right) {
        int from = belts.size();
        belt(tier, true, x, 6, x + 14, 6, x + 14, 11, x, 11, x, 6);
        int in = x + (13 - reach) / 2;
        dive(tier, in, 6, in + reach + 1, 6, RIGHT);
        bridge(tier, x + 10, 11, x + 4, LEFT);
        // And one that comes in from the side
        belt(tier, false, x + 12, 13, x + 12, 12);
        List<BlockPos> ring = List.copyOf(belts.subList(from, belts.size()));
        later(5, () -> {
            for (BlockPos p : ring) {
                if (!(level.getBlockEntity(p) instanceof BeltBlockEntity be) || be.cell() == null) continue;
                for (int at : new int[] {190, 62}) {
                    be.cell().insert(BeltGraph.LEFT, at, ModItems.stack(left, 1));
                    be.cell().insert(BeltGraph.RIGHT, at, ModItems.stack(right, 1));
                }
            }
        });
    }

    /** Two bores on each ore, one on either side of the belt, so each fills a lane. */
    private void ore() {
        lode("lode_copper", -35, -29, 17, 27);
        machine("bore", "bore_copper_1", -32, 24, BACK);
        machine("bore", "bore_copper_2", -32, 20, AHEAD);
        belt("stone", false, -33, 22, -9, 22);
        bridge("stone", -25, 22, -20, RIGHT);

        lode("lode_iron", -35, -29, 35, 45);
        machine("bore", "bore_iron_1", -32, 42, BACK);
        machine("bore", "bore_iron_2", -32, 38, AHEAD);
        belt("stone", false, -33, 40, -9, 40);
        dive("stone", -25, 40, -20, 40, RIGHT);
        // Something for the dive to go under
        for (int x = -24; x <= -21; x++) for (int z = 39; z <= 41; z++) for (int y = 0; y < 3; y++) bricks(x, y, z);

        lode("lode_coal", -1, 5, 50, 56);
        machine("bore", "bore_coal", 2, 53, BACK);
    }

    /** Ore to kilns, two ingot belts onto one, a lane each, past the fabricators and the reckoner to the boxes. */
    private void line() {
        for (int x : new int[] {-16, -9}) {
            arm("swing_arm", x, 23, AHEAD);
            machine("arc_kiln", "arc_kiln_copper_" + (x == -16 ? 1 : 2), x, 25, BACK);
            arm("swing_arm", x, 27, AHEAD);
            arm("swing_arm", x, 39, BACK);
            machine("arc_kiln", "arc_kiln_iron_" + (x == -16 ? 1 : 2), x, 37, BACK);
            arm("swing_arm", x, 35, BACK);
        }
        belt("stone", false, -16, 28, -2, 28, -2, 30);
        belt("stone", false, -16, 34, -2, 34, -2, 32);
        belt("iron", false, -3, 31, 32, 31);
        belt("stone", false, 2, 51, 2, 37, 21, 37);

        fabricator("stone_fabricator", "fabricator_cards", 6, "brass_card");
        arm("swing_arm", 7, 32, BACK);
        fabricator("stone_fabricator", "fabricator_cogs", 14, "cog");
        arm("swing_arm", 16, 34, RIGHT);
        box(17, 34);
        fabricator("iron_fabricator", "fabricator_clips", 22, "bolt_clip");
        arm("swing_arm", 23, 36, AHEAD);

        arm("swing_arm", 28, 30, BACK);
        MachineBlockEntity reckoner = machine("reckoner", "reckoner", 28, 28, BACK);
        fill(reckoner, "brass_card", CARDS_AT_START);
        fill(reckoner, "verdigris_card", 64);
        fill(reckoner, "iron_card", 64);

        divider("iron", 33, 31, RIGHT);
        belt("iron", false, 34, 31, 35, 31);
        arm("swing_arm", 36, 31, RIGHT);
        box(37, 31);
        put(33, 0, 32, "iron_belt", AHEAD);
        arm("swing_arm", 33, 33, AHEAD);
        box(33, 34);
        put(33, 0, 30, "iron_belt", BACK);
        arm("swing_arm", 33, 29, BACK);
        box(33, 28);
        belts.add(site.at(33, 0, 32));
        belts.add(site.at(33, 0, 30));
    }

    /** In at the left end, coal from the other belt behind. The way out differs. */
    private void fabricator(String id, String name, int x, String recipe) {
        arm("swing_arm", x - 1, 32, AHEAD);
        machine(id, name, x, 34, BACK).choose(recipe);
        arm("swing_arm", x - 1, 36, BACK);
    }

    /** The first evening: no wires, everything burns coal. */
    private void byHand() {
        lode("lode_iron", -37, -35, 51, 53);
        fuel(machine("burner_drill", "burner_drill", -36, 52, RIGHT));
        belt("stone", false, -35, 52, -32, 52);
        burner(-31, 52);
        furnace(-30, 52);
        burner(-29, 52);
        box(-28, 52);
    }

    /** The game's own, with coal in it. */
    private void furnace(int x, int z) {
        BlockPos p = site.at(x, 0, z);
        level.setBlock(p, face(Blocks.FURNACE, BACK), Block.UPDATE_ALL);
        if (level.getBlockEntity(p) instanceof Container c) c.setItem(1, new ItemStack(Items.COAL, 64));
    }

    private void burner(int x, int z) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("fuel", 24000);
        arm("burner_arm", x, z, RIGHT);
        load(site.at(x, 0, z), tag);
    }

    /** Water to three boilers, steam to three engines, a tank between, a flywheel and sunplates behind. */
    private void steam() {
        for (int x = -36; x <= -32; x++) for (int z = 58; z <= 62; z++) level.setBlock(site.at(x, -2, z), FLOOR, QUIET);
        for (int x = -35; x <= -33; x++) for (int z = 59; z <= 61; z++) level.setBlock(site.at(x, -1, z), Blocks.WATER.defaultBlockState(), QUIET);
        machine("intake_pump", "intake_pump", -34, 60, BACK);
        pipe(-33, 60, -13, 60);
        pipe(-27, 64, -6, 64);
        for (int i = 0; i < 3; i++) {
            fuel(machine("boiler", "boiler_" + (i + 1), -26 + 6 * i, 62, BACK));
            machine("steam_engine", "steam_engine_" + (i + 1), -26 + 6 * i, 66, BACK);
        }
        put(-4, 0, 64, "tank", BACK);
        machine("flywheel", "flywheel", 4, 64, BACK);
        int n = 0;
        for (int x : new int[] {11, 17}) for (int z : new int[] {62, 66}) machine("sunplate", "sunplate_" + ++n, x, z, BACK);
        // Wool round the loud end: it takes the edge off the noise
        for (int x = -28; x <= -12; x++) for (int y = 0; y < 2; y++) level.setBlock(site.at(x, y, 57), Blocks.LIGHT_GRAY_WOOL.defaultBlockState(), Block.UPDATE_ALL);
    }

    /** A seep, the jack on it, the still, and the mixer that turns its tar and vapor into resin. */
    private void crude() {
        for (int x = 29; x <= 31; x++) for (int z = 59; z <= 61; z++) put(x, -1, z, "seep", null);
        machine("seep_jack", "seep_jack", 30, 60, BACK);
        pipe(32, 60, 35, 60);
        machine("still", "still", 37, 60, BACK).choose("plain_cut");
        pipe(37, 62, 37, 64);
        arm("long_arm", 36, 63, AHEAD);
        machine("mixer", "mixer", 37, 66, BACK).choose("resin");
        arm("swing_arm", 39, 66, RIGHT);
        box(40, 66);
    }

    /** The clip belt splits along the turrets; a wall in front of them. */
    private void defence() {
        belt("stone", false, 23, 37, 39, 37);
        divider("stone", 40, 37, RIGHT);
        belt("stone", false, 40, 38, 40, 47);
        belt("stone", false, 40, 36, 40, 21);
        for (int z : new int[] {21, 27, 41, 47}) {
            arm("swing_arm", 41, z, RIGHT);
            put(42, 0, z, "bolt_turret", RIGHT);
            ItemPort turret = Ports.at(level, site.at(42, 0, z));
            if (turret != null) turret.insert(ModItems.stack("bolt_clip", 10), 0, 0, false);
        }
        put(42, 0, 34, "lens_turret", RIGHT);
        // Too high to step over, and low enough to shoot over
        for (int z = 15; z <= 53; z++) level.setBlock(site.at(46, 0, z), Blocks.DEEPSLATE_BRICK_WALL.defaultBlockState(), Block.UPDATE_ALL);
        for (int z : new int[] {24, 31, 37, 44}) put(41, 0, z, "line_post", null);
    }

    private void pylons() {
        int[][] at = {{-28, 25}, {-28, 37}, {-12, 25}, {-12, 37}, {-4, 40}, {10, 34}, {18, 34}, {31, 34}, {38, 34}, {6, 50},
                {1, 68}, {-11, 69}, {-23, 69}, {14, 64}, {24, 64}, {34, 64}, {-33, 12}, {34, 20}, {34, 10}};
        for (int[] p : at) put(p[0], 0, p[1], "pylon", null);
        post = site.at(18, 0, 34);
    }

    /** What the demo's recipes need, and something for the reckoner to work on. */
    private void research() {
        TechState state = TechState.get(level.getServer());
        DemoTech.learn(state, "stirring_rods");
        Research research = state.research();
        if (research.current == null && !state.start("second_shift")) {
            for (Tech t : TechTree.all()) if (state.start(t.id())) break;
        }
        tech = research.current;
        unitsBefore = research.progress;
    }

    @Override
    protected void facts(Facts f) {
        usual(f);
        int boxed = 0;
        for (BlockPos p : boxes) boxed += count(p, null);
        f.put("boxed_items", boxed).need("items_on_belts", beltItems(level, this)[1] > 200).need("boxed_items", boxed > 0);

        Research research = TechState.get(level.getServer()).research();
        f.put("research", research.current == null ? "none" : research.current);
        double units = tech == null ? 0 : research.has(tech) ? TechTree.byId(tech).units() : tech.equals(research.current) ? research.progress : 0;
        f.put("research_units", units);
        int cards = level.getBlockEntity(machines.get("reckoner")) instanceof MachineBlockEntity m ? m.getItem(0).getCount() : 0;
        // Each unit of the demo's research eats one; what is there beyond those it started with came over the belts
        int arrived = Mth.ceil(units - unitsBefore - 1e-6) + cards - CARDS_AT_START;
        f.put("cards_arrived", arrived).need("cards_arrived", arrived > 0);
        f.put("din", Din.at(level, site.at(0, 0, 31)));
    }
}
