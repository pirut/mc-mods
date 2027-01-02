package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.core.plate.Tuning;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Plates as items, for whoever holds some ({@link io.github.pirut.clamorworks.world.PlateHolder}). */
public final class Plates {
    /** The plate a stack is, or null. */
    @Nullable
    public static Plate of(ItemStack stack) {
        return stack.getItem() instanceof PlateItem p ? p.plate : null;
    }

    public static List<Plate> of(Iterable<ItemStack> stacks) {
        List<Plate> out = new ArrayList<>(4);
        for (ItemStack s : stacks) {
            Plate p = of(s);
            if (p != null) out.add(p);
        }
        return out;
    }

    /** What a machine's own plates and the masts round it make of it. Call it now and then, not every tick. */
    public static Tuning tune(ServerLevel level, BlockPos pos, MachineSpec spec, Iterable<ItemStack> own, double finer) {
        if (spec.plates() == 0) return Tuning.NONE;
        // A mast pays for what its plates cost, but doesn't hear itself, nor the next one
        return Tuning.of(of(own), spec == MachineSpec.TUNING_MAST ? List.of() : Masts.around(level, pos, spec.radius()), finer);
    }

    private Plates() {}
}
