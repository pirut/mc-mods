package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.logic.SignalGraph;
import io.github.pirut.clamorworks.core.logic.Signals;
import io.github.pirut.clamorworks.logic.SignalWorld;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.nether.RelayBlockEntity;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.world.Nether;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * The Nether's works, on land that only counts as nether (see {@link Nether#pretend}), so they stand anywhere. On the left a lake of lava with two
 * engines on it, a deep drill and its grease; in the middle an echo chamber between two bores, which make the noise it lives on, a dynamo that
 * listens in, and a bore on old bones. Two relays pass a number from one end to the other. On the right, outside, a bore with a hush post beside it.
 *
 * <p>Power: two lava engines make 300 and the dynamo up to 240, one network; the deep drill wants 220, everything else about 80.
 */
final class NetherPart extends Part {
    private static final int EDGE = 17, SIGNAL = 7;
    private static final String NUMBER = "color:red";

    private BlockPos crystals, scrap, ore, grease, from, to, hush;

    NetherPart(Site site) {
        super(site);
    }

    @Override
    protected boolean closed() {
        return true;
    }

    @Override
    public String id() {
        return "nether";
    }

    @Override
    protected void build() {
        TechState state = TechState.get(level.getServer());
        for (String tech : new String[] {"down_to_the_floor", "the_quiet_machine", "word_from_below"}) DemoTech.learn(state, tech);
        floor(-24, 30, -2, 26, 9);
        Nether.pretend(level, BoundingBox.fromCorners(site.at(-24, -3, -2), site.at(EDGE, 9, 26)));
        lava();
        sound();
        deep();
        relays();
        quiet();
        pylon(-10, 9);
        pylon(0, 13);
        pylon(-10, 12);
        pylon(19, 10);
    }

    /** Five by five of lava in the floor, far from anything that burns. */
    private void lava() {
        for (int x = -21; x <= -15; x++) for (int z = 1; z <= 7; z++) level.setBlock(site.at(x, -2, z), FLOOR, QUIET);
        for (int x = -20; x <= -16; x++) for (int z = 2; z <= 6; z++) level.setBlock(site.at(x, -1, z), Blocks.LAVA.defaultBlockState(), QUIET);
        machine("intake_pump", "lava_pump", -18, 4, BACK);
        pipe(Fluid.LAVA, -17, 4, -7, 4);
        machine("lava_engine", "lava_engine_1", -12, 6, BACK);
        machine("lava_engine", "lava_engine_2", -8, 6, BACK);
    }

    /** Quartz from the left, glowstone from the right, crystals to the front. */
    private void sound() {
        lode("lode_quartz", -7, -3, 8, 12);
        machine("bore", "bore_quartz", -5, 10, RIGHT);
        stock(box(-3, 10), Items.QUARTZ, 20);
        arm("swing_arm", -2, 10, RIGHT);
        lode("lode_glow", 3, 7, 8, 12);
        machine("bore", "bore_glow", 5, 10, LEFT);
        stock(box(3, 10), Items.GLOWSTONE_DUST, 12);
        arm("swing_arm", 2, 10, LEFT);
        if (!machine("echo_chamber", "echo_chamber", 0, 10, BACK).choose("echo_crystal")) throw new IllegalStateException("the chamber makes no crystals");
        arm("swing_arm", 0, 8, BACK);
        crystals = box(0, 7);
        machine("din_dynamo", "din_dynamo", -5, 17, BACK);
        lode("lode_ancient", 3, 7, 15, 19);
        machine("bore", "bore_ancient", 5, 17, LEFT);
        scrap = box(3, 17);
    }

    private void deep() {
        put(-14, -2, 16, Blocks.BEDROCK.defaultBlockState());
        if (!machine("deep_drill", "deep_drill", -14, 16, BACK).choose("deep_iron")) throw new IllegalStateException("the deep drill brings up no iron");
        arm("swing_arm", -11, 16, RIGHT);
        ore = box(-10, 16);
        pipe(Fluid.GREASE, -14, 19, -14, 20);
        grease = tank(-14, 22, Fluid.GREASE, 2000);
    }

    /** A board says seven, far on the left; a lamp on the right goes on by it. */
    private void relays() {
        BlockPos board = put(-22, 0, 10, "constant_board", RIGHT), lamp = put(14, 0, 24, Blocks.REDSTONE_LAMP.defaultBlockState());
        from = put(-22, 0, 13, "echo_relay", RIGHT);
        to = put(14, 0, 21, "echo_relay", LEFT);
        CompoundTag set = new CompoundTag();
        set.putString("set", "1\t" + SIGNAL + "\t" + NUMBER);
        SignalWorld.paste(level, board, set, UnaryOperator.identity());
        cable(board, from);
        cable(to, lamp);
        if (!RelayBlockEntity.tie(level, from, level, to)) throw new IllegalStateException("the relays are not tied");
    }

    private void cable(BlockPos a, BlockPos b) {
        BlockPos step = b.subtract(a);
        CompoundTag tag = new CompoundTag(), one = new CompoundTag();
        one.putIntArray("to", new int[] {step.getX(), step.getY(), step.getZ(), SignalGraph.BLUE, SignalGraph.IN, SignalGraph.IN});
        ListTag cables = new ListTag();
        cables.add(one);
        tag.put("cables", cables);
        SignalWorld.paste(level, a, tag, UnaryOperator.identity());
    }

    /** In the open land beside it, where noise is another matter: a bore, and a post that takes its noise away. */
    private void quiet() {
        lode("lode_iron", 22, 26, 4, 8);
        machine("bore", "bore_outside", 24, 6, BACK);
        box(24, 4);
        MachineBlockEntity post = machine("hush_post", "hush_post", 24, 12, BACK);
        hush = post.getBlockPos();
        fill(post, "echo_crystal", 8);
    }

    private int dial(String machine, int i) {
        return level.getBlockEntity(machines.get(machine)) instanceof MachineBlockEntity m ? m.reading(i) : 0;
    }

    @Override
    protected void facts(Facts f) {
        usual(f);
        Signals passed = level.getBlockEntity(to) instanceof RelayBlockEntity r ? r.passes() : Signals.NONE;
        int pace = dial("echo_chamber", 1), made = count(crystals, item("echo_crystal")), old = count(scrap, Items.NETHERITE_SCRAP), iron = count(ore, Items.RAW_IRON);
        f.put("noise", Din.at(level, machines.get("echo_chamber"))).put("echo_pace", pace + "%").put("echo_crystals", made).put("ancient_scrap", old)
                .put("deep_iron", iron).put("grease_left", amount(grease, Fluid.GREASE)).put("dynamo", dial("din_dynamo", 1) + "%").put("signals", passed.toString().replace(' ', '_'))
                .put("noise_outside", Din.at(level, hush)).put("hushed", level.getBlockEntity(hush) instanceof MachineBlockEntity m ? m.tally() : 0);
        f.need("enough_power", power().satisfaction() > 0.85).need("lava_power", runs("lava_engine_1") && runs("lava_engine_2")).need("loud", pace > 110).need("crystals", made > 2)
                .need("ancient", old > 0).need("deep", iron > 8).need("dynamo_hums", dial("din_dynamo", 1) > 10).need("relay", passed.get(NUMBER) == SIGNAL)
                .need("hush", runs("hush_post"));
    }
}
