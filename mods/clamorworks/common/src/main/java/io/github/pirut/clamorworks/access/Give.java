package io.github.pirut.clamorworks.access;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.access.Cables;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.PowerNode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A battery gives to whatever of another mod stands against it and takes energy, be it a cable or a machine: on one loader cables never
 * fetch anything by themselves. It looks at one place beside it each tick, round and round.
 */
public final class Give {
    /** Blocks beside three by three, two high. */
    private static final int PLACES = 24;
    /** Most in one go, which has to last for a whole round. */
    private static final int MOST = Cables.theirs(Cables.Plug.FLOW * PLACES);

    public static void around(ServerLevel level, BlockPos middle, PowerNode battery) {
        Outside out = Outside.Holder.instance;
        if (out == null || !out.energy() || battery.stored() < 1) return;
        int i = (int) Math.floorMod(level.getGameTime(), PLACES);
        Direction to = Direction.from2DDataValue(i % 4);
        Direction along = to.getClockWise();
        BlockPos at = middle.relative(to, 2).relative(along, i / 4 % 3 - 1).above(i / 12);
        BlockState there = Chunks.state(level, at);
        // Between ours the power goes over wires
        if (there == null || there.isAir() || BuiltInRegistries.BLOCK.getKey(there.getBlock()).getNamespace().equals(Clamorworks.MOD_ID)) return;
        int gone = out.charge(level, at, to.getOpposite(), Math.min(MOST, Cables.theirs(battery.stored())), false);
        if (gone > 0) battery.addStored(-Cables.ours(gone));
    }

    private Give() {}
}
