package io.github.pirut.clamorworks.fabric;

import io.github.pirut.clamorworks.access.Access;
import io.github.pirut.clamorworks.fabric.FabricPipes.Deals;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.lookup.v1.block.BlockApiCache;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import team.reborn.energy.api.EnergyStorage;

/** Poles and batteries for the cables of mods that use Team Reborn's energy. Only loaded if that library is there. */
final class FabricCables {
    static void init(Block[] blocks, FabricPipes.Pipe pipe) {
        EnergyStorage.SIDED.registerForBlocks((level, pos, state, be, side) -> {
            Access.Power at = Access.power(level, pos, state);
            return at == null ? null : new Energy(at);
        }, blocks);
        pipe.cables(new FabricCables());
    }

    private record Energy(Access.Power at) implements EnergyStorage {
        @Override
        public long insert(long max, TransactionContext tx) {
            Object holder = max <= 0 ? null : at.holder();
            return holder == null ? 0 : Deals.of(Deals.POWER, holder, at.level(), at.pos()).in(at, Access.Power.kind(), max, tx);
        }

        @Override
        public long extract(long max, TransactionContext tx) {
            Object holder = max <= 0 ? null : at.holder();
            return holder == null ? 0 : Deals.of(Deals.POWER, holder, at.level(), at.pos()).out(at, Access.Power.kind(), max, tx);
        }

        @Override
        public long getAmount() {
            return at.stored();
        }

        @Override
        public long getCapacity() {
            return at.capacity();
        }
    }

    int charge(ServerLevel level, BlockPos pos, Direction side, int amount, boolean simulate) {
        EnergyStorage s = EnergyStorage.SIDED.find(level, pos, side);
        return s == null ? 0 : (int) FabricPipes.Pipe.move(simulate, tx -> s.insert(amount, tx));
    }

    int discharge(ServerLevel level, BlockPos pos, Direction side, int amount, boolean simulate) {
        EnergyStorage s = EnergyStorage.SIDED.find(level, pos, side);
        return s == null ? 0 : (int) FabricPipes.Pipe.move(simulate, tx -> s.extract(amount, tx));
    }

    BooleanSupplier watch(ServerLevel level, BlockPos pos, Direction side) {
        BlockApiCache<EnergyStorage, Direction> cache = BlockApiCache.create(EnergyStorage.SIDED, level, pos);
        return () -> cache.find(side) != null;
    }

    private FabricCables() {}
}
