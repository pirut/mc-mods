package io.github.pirut.clamorworks.access;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.access.Beside;
import io.github.pirut.clamorworks.core.access.Cables;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.PowerNode;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A battery gives to whatever of another mod touches it and takes energy, be it a cable or a machine, on any side, on top or below: on one
 * loader cables never fetch anything by themselves. Each tick it gives to those that took something lately, and tries one more place.
 */
public final class Give {
    private static final List<Beside.Place> PLACES = Beside.all(MachineSpec.FLYWHEEL.radius(), MachineSpec.FLYWHEEL.height());
    /** Most for one place in a tick. */
    private static final int MOST = Cables.theirs(Cables.Plug.FLOW);

    /** A bit for each place: who gets some every tick, and who has taken any since it was last their turn. */
    private long takers, took;

    public void around(ServerLevel level, BlockPos middle, PowerNode battery) {
        Outside out = Outside.Holder.instance;
        if (out == null || !out.energy() || battery.stored() < 1) return;
        int turn = (int) Math.floorMod(level.getGameTime(), (long) PLACES.size());
        for (int i = 0; i < PLACES.size() && battery.stored() >= 1; i++) {
            long bit = 1L << i;
            if (i != turn && (takers & bit) == 0) continue;
            int gone = give(out, level, middle, PLACES.get(i), battery);
            if (gone > 0) {
                takers |= bit;
                took |= bit;
            } else if (i == turn) {
                // Full for a moment is no reason to forget it, only when it has taken nothing for a whole round
                if ((took & bit) == 0) takers &= ~bit;
                took &= ~bit;
            }
        }
    }

    private static int give(Outside out, ServerLevel level, BlockPos middle, Beside.Place p, PowerNode battery) {
        BlockPos at = middle.offset(p.x(), p.y(), p.z());
        BlockState there = Chunks.state(level, at);
        // Between ours the power goes over wires
        if (there == null || there.isAir() || BuiltInRegistries.BLOCK.getKey(there.getBlock()).getNamespace().equals(Clamorworks.MOD_ID)) return 0;
        // The side of theirs that we are at
        Direction side = Direction.getNearest(p.toX(), p.toY(), p.toZ());
        int gone = out.charge(level, at, side, Math.min(MOST, Cables.theirs(battery.stored())), false);
        if (gone > 0) battery.addStored(-Cables.ours(gone));
        return gone;
    }
}
