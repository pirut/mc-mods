package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.world.FluidPort;
import io.github.pirut.clamorworks.world.ItemPort;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * A station's sign as pipes of other mods see it: all the cars of the train that stands there, as one box and one tank. Cargo cars come
 * before what guns and engines take for themselves.
 */
public final class StationAccess {
    /** The train that stands at a station's sign and can be loaded, or null. */
    @Nullable
    public static Train train(ServerLevel level, BlockPos post) {
        RailGraph.Station s = RailWorld.of(level).stationAt(post);
        Train t = s == null ? null : s.here();
        return t != null && t.standing() ? t : null;
    }

    @Nullable
    public static ItemPort items(ServerLevel level, BlockPos post) {
        Train t = train(level, post);
        if (t == null) return null;
        List<ItemPort> ports = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++) {
            for (Car c : t.cars()) {
                ItemPort p = c.kind.carries() == (pass == 0) ? CarBox.of(c).port() : null;
                if (p != null) ports.add(p);
            }
        }
        return ports.isEmpty() ? null : new Cars(t, ports);
    }

    private record Cars(Train train, List<ItemPort> ports) implements ItemPort {
        @Override
        public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
            for (ItemPort p : ports) {
                ItemStack got = p.extract(want, max, simulate);
                if (got.isEmpty()) continue;
                if (!simulate) train.touched();
                return got;
            }
            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
            ItemStack left = stack;
            for (ItemPort p : ports) {
                if (left.isEmpty()) break;
                left = p.insert(left, stepX, stepZ, simulate);
            }
            if (!simulate && left.getCount() < stack.getCount()) train.touched();
            return left;
        }
    }

    @Nullable
    public static FluidPort fluids(ServerLevel level, BlockPos post) {
        Train t = train(level, post);
        if (t == null) return null;
        List<CarBox> tanks = new ArrayList<>();
        for (Car c : t.cars()) if (c.kind == CarKind.TANK) tanks.add(CarBox.of(c));
        return tanks.isEmpty() ? null : new Tanks(t, tanks);
    }

    private record Tanks(Train train, List<CarBox> boxes) implements FluidPort {
        @Override
        public List<Content> contents() {
            List<Content> out = new ArrayList<>();
            for (CarBox b : boxes) out.add(new Content(b.fluid, b.amount, CarBox.TANK));
            return out;
        }

        @Override
        public int fill(Fluid f, int n, boolean simulate) {
            int in = 0;
            for (CarBox b : boxes) {
                if (b.amount > 0 && b.fluid != f) continue;
                int part = Math.min(n - in, CarBox.TANK - b.amount);
                if (part <= 0) continue;
                in += part;
                if (simulate) continue;
                b.fluid = f;
                b.amount += part;
                b.changed = true;
            }
            if (!simulate && in > 0) train.touched();
            return in;
        }

        @Override
        public int drain(Fluid f, int n, boolean simulate) {
            int out = 0;
            for (CarBox b : boxes) {
                int part = b.fluid == f ? Math.min(n - out, b.amount) : 0;
                if (part <= 0) continue;
                out += part;
                if (simulate) continue;
                b.amount -= part;
                if (b.amount == 0) b.fluid = null;
                b.changed = true;
            }
            if (!simulate && out > 0) train.touched();
            return out;
        }
    }

    private StationAccess() {}
}
