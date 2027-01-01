package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.heat.HeatContent;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** What items carry that were something in the world before: machines and tanks the spanner picked up, and reactor cells already begun. */
final class Packed {
    private static final String CELL = "clamorworks_cell";
    /** A cell with no more gone than this is as good as new. */
    private static final double WHOLE = 0.99;

    // ------------------------------------------------------------------ cells

    /** The cell in a reactor, as an item that knows how much of it is left. */
    static ItemStack cell(Reactor reactor) {
        ItemStack cell = new ItemStack(reactor.bright() ? HeatContent.BRIGHT_CELL.get() : HeatContent.EMBER_CELL.get());
        if (reactor.left() >= WHOLE) return cell;
        CompoundTag begun = new CompoundTag();
        begun.putDouble("left", reactor.left());
        begun.putDouble("sung", reactor.sung());
        CustomData.update(DataComponents.CUSTOM_DATA, cell, tag -> tag.put(CELL, begun));
        return cell;
    }

    /** Puts such an item, or a new cell, into a reactor. */
    static void load(Reactor reactor, ItemStack cell) {
        boolean bright = cell.is(HeatContent.BRIGHT_CELL.get());
        CompoundTag begun = begun(cell);
        if (begun.isEmpty()) reactor.load(bright);
        else reactor.load(bright, begun.getDouble("left"), begun.getDouble("sung"));
    }

    private static CompoundTag begun(ItemStack cell) {
        CustomData data = cell.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag().getCompound(CELL);
    }

    // ------------------------------------------------------------------ tooltips

    /** Says what is in it, if anything is. */
    static void tip(ItemStack stack, List<Component> lines) {
        CompoundTag begun = begun(stack);
        if (!begun.isEmpty()) say(lines, Txt.of("packed.left", "%s%% of it left", percent(begun.getDouble("left"))));
        CustomData data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
        if (data == null) return;
        CompoundTag tag = data.copyTag();
        // A tank has one fluid, a machine a list of them
        fluid(tag, lines);
        ListTag tanks = tag.getList("tanks", Tag.TAG_COMPOUND);
        for (int i = 0; i < tanks.size(); i++) fluid(tanks.getCompound(i), lines);
        CompoundTag work = tag.getCompound("work");
        if (work.contains("stored")) say(lines, Txt.of("packed.power", "Holds %s power", Math.round(work.getDouble("stored"))));
        if (work.contains("reactor")) {
            Reactor r = new Reactor();
            r.restore(ReactorWork.numbers(work));
            if (r.cracked()) say(lines, Txt.of("packed.cracked", "Cracked. Takes a frame to mend"));
            else if (!r.empty()) say(lines, Txt.of("packed.cell", "A cell is in it, %s%% left", percent(r.left())));
        }
        if (work.contains("tuned")) say(lines, Txt.of("packed.tuned", "Tuned to %s%%", percent(work.getDouble("tuned"))));
        if (work.contains("rung")) say(lines, Txt.of("packed.rung", "Times it was rung: %s", work.getInt("rung")));
    }

    private static void fluid(CompoundTag tag, List<Component> lines) {
        Fluid f = Fluid.byId(tag.getString("fluid"));
        if (f != null && tag.getInt("amount") > 0) say(lines, Txt.of("packed.fluid", "Holds %s %s", tag.getInt("amount"), Status.fluid(f)));
    }

    private static void say(List<Component> lines, Component line) {
        lines.add(line.copy().withStyle(ChatFormatting.GOLD));
    }

    /** Never 0 while there is something. */
    private static long percent(double part) {
        return Math.max(1, Math.round(100 * part));
    }

    private Packed() {}
}
