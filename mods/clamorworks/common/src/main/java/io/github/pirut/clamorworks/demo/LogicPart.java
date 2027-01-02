package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.core.logic.SignalGraph;
import io.github.pirut.clamorworks.logic.LogicBlock;
import io.github.pirut.clamorworks.logic.SignalWorld;
import io.github.pirut.clamorworks.logistics.BeltBlockEntity;
import java.util.Arrays;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A barrel that fills and empties by itself. A sensor counts what is in it; the comparer goes on at twelve iron and off at four; while it is
 * on the lamp is lit and the barrel is emptied, while it is off it is filled. What comes out goes round on belts, and the divider sends
 * the gold the short way. A sign shows the numbers, and a sum: how many are missing.
 */
final class LogicPart extends Part {
    private static final String IRON = "minecraft:iron_ingot", GOLD = "minecraft:gold_ingot";
    private static final int ENOUGH = 12, FEW = 4;
    /** Ticks the lamp, and the comparer before it, may take to follow: cables need a tick or two, lamps are looked at now and then. */
    private static final int SLOW = 20;
    private static final int IN = SignalGraph.IN, OUT = SignalGraph.OUT, BLUE = SignalGraph.BLUE, YELLOW = SignalGraph.YELLOW;

    private BlockPos counted, comparer, lamp, sign;
    private int from, until;
    private boolean lit;
    private String kept = "";
    private boolean keptAll;
    private int changes, late, latest, wrong, longestWrong, goldSorted, strays;

    LogicPart(Site site) {
        super(site);
    }

    @Override
    protected boolean closed() {
        return true;
    }

    @Override
    public String id() {
        return "logic";
    }

    @Override
    protected void build() {
        floor(-18, 9, -2, 14, 6);
        // While there is still room: where the ledger's corner of the floor stays empty
        Keeps keeps = new Keeps(level, site.at(7, 0, 6));
        kept = keeps.run();
        keptAll = keeps.fine();
        powerhouse("logic", -16, 4);
        pylon(1, 7);
        pylon(-7, 8);

        BlockPos store = box(0, 4);
        // The gold lies in front, so the arm takes that first
        stock(store, Items.GOLD_INGOT, 8);
        stock(store, Items.IRON_INGOT, 64);
        arm("swing_arm", 1, 4, RIGHT);
        counted = box(2, 4);
        arm("swing_arm", 3, 4, RIGHT);
        belt("stone", false, 4, 4, 4, 8);
        divider("iron", 4, 9, AHEAD);
        belt("stone", false, 4, 10, 4, 12, -2, 12, -2, 4);
        arm("swing_arm", -1, 4, RIGHT);
        from = belts.size();
        belt("stone", false, 3, 9, 0, 9, 0, 6);
        until = belts.size();
        arm("swing_arm", 0, 5, BACK);
        if (level.getBlockEntity(site.at(4, 0, 9)) instanceof BeltBlockEntity divider) divider.setRules(new ItemStack(Items.GOLD_INGOT), 0, 1, -1);

        BlockPos sensor = put(2, 1, 4, "sensor", Direction.DOWN);
        BlockPos board = put(-4, 0, 0, "constant_board", BACK);
        BlockPos calculator = put(-2, 0, 0, "calculator", RIGHT);
        sign = put(0, 0, 0, Blocks.OAK_SIGN.defaultBlockState());
        comparer = put(2, 0, 0, "comparer", RIGHT);
        // In front of the comparer: lit by its redstone. The other one hangs on the cable
        put(3, 0, 0, Blocks.REDSTONE_LAMP.defaultBlockState());
        bricks(5, 0, 0);
        lamp = put(5, 1, 0, Blocks.REDSTONE_LAMP.defaultBlockState());
        put(7, 0, 0, "ledger_board", BACK);

        set(sensor, "ALL\t");
        set(board, "1\t" + ENOUGH + "\tname:Wanted");
        set(calculator, "name:Wanted\tTAKE\t" + IRON + "\tname:Missing");
        set(comparer, IRON + "\tAT_LEAST\t=" + ENOUGH + "\t" + IRON + "\tAT_MOST\t=" + FEW + "\tcolor:green\t1\t=15");
        cable(BLUE, sensor, IN, comparer, IN);
        cable(BLUE, sensor, IN, calculator, IN);
        cable(BLUE, board, IN, calculator, IN);
        cable(BLUE, sensor, IN, sign, IN);
        cable(YELLOW, calculator, OUT, sign, IN);
        cable(YELLOW, comparer, OUT, lamp, IN);
        cable(YELLOW, comparer, OUT, site.at(1, 0, 4), IN);
        cable(YELLOW, comparer, OUT, site.at(3, 0, 4), IN);
        // Ties are set when they are tied: before that they are blocks like any other
        set(sign, "0\t0\t\t\t\t" + IRON + "\t" + GOLD + "\tname:Missing");
        set(lamp, "0\t0\tcolor:green\tAT_LEAST\t=1");
        set(site.at(1, 0, 4), "0\t0\tcolor:green\tSAME\t=0");
        set(site.at(3, 0, 4), "0\t0\tcolor:green\tAT_LEAST\t=1");
    }

    /** See the text forms in core.logic: fields with tabs between them. */
    private void set(BlockPos pos, String text) {
        CompoundTag tag = new CompoundTag();
        tag.putString("set", text);
        SignalWorld.paste(level, pos, tag, UnaryOperator.identity());
    }

    private void cable(int color, BlockPos a, int sideA, BlockPos b, int sideB) {
        BlockPos step = b.subtract(a);
        int[] to = {step.getX(), step.getY(), step.getZ(), color, sideA, sideB};
        CompoundTag tag = new CompoundTag(), one = new CompoundTag();
        one.putIntArray("to", to);
        ListTag cables = new ListTag();
        cables.add(one);
        tag.put("cables", cables);
        SignalWorld.paste(level, a, tag, UnaryOperator.identity());
        CompoundTag now = SignalWorld.copy(level, a);
        ListTag there = now == null ? new ListTag() : now.getList("cables", Tag.TAG_COMPOUND);
        for (int i = 0; i < there.size(); i++) if (Arrays.equals(there.getCompound(i).getIntArray("to"), to)) return;
        throw new IllegalStateException("no cable from " + level.getBlockState(a) + " to " + level.getBlockState(b));
    }

    @Override
    protected void watch() {
        if (!level.isLoaded(comparer) || !level.isLoaded(counted)) return;
        boolean on = on(comparer), now = level.getBlockState(lamp).is(Blocks.REDSTONE_LAMP) && level.getBlockState(lamp).getValue(RedstoneLampBlock.LIT);
        late = on == now ? 0 : late + 1;
        latest = Math.max(latest, late);
        if (now != lit) changes++;
        lit = now;
        int iron = count(counted, Items.IRON_INGOT);
        wrong = iron >= ENOUGH && !on || iron <= FEW && on ? wrong + 1 : 0;
        longestWrong = Math.max(longestWrong, wrong);
        if (level.getGameTime() % 5 != 0) return;
        for (int i = from; i < until; i++) {
            if (!(level.getBlockEntity(belts.get(i)) instanceof BeltBlockEntity be) || be.cell() == null) continue;
            for (int lane = 0; lane < 2; lane++) {
                for (int k = 0; k < be.cell().count(lane); k++) {
                    if (be.cell().item(lane, k).is(Items.GOLD_INGOT)) goldSorted++;
                    else strays++;
                }
            }
        }
    }

    private boolean on(BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.hasProperty(LogicBlock.ON) && s.getValue(LogicBlock.ON);
    }

    @Override
    protected void facts(Facts f) {
        usual(f);
        f.put("iron_counted", count(counted, Items.IRON_INGOT)).put("lamp", lit ? "lit" : "dark").put("lamp_changes", changes).put("lamp_latest", latest);
        StringBuilder text = new StringBuilder();
        BlockEntity be = level.getBlockEntity(sign);
        if (be instanceof SignBlockEntity s) for (int i = 0; i < 4; i++) text.append(i == 0 ? "" : "/").append(s.getFrontText().getMessage(i, false).getString().trim());
        f.put("sign", text.toString().replace(' ', '_')).put("settings", kept).need("settings_kept", keptAll);
        f.need("lamp_follows", changes >= 2 && latest <= SLOW).need("comparer_right", longestWrong <= SLOW).need("sign_counts", text.toString().matches("(?s).*\\d.*"))
                .need("gold_sorted", goldSorted > 0 && strays == 0);
    }
}
