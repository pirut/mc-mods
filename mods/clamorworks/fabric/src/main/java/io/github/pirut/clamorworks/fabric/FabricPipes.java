package io.github.pirut.clamorworks.fabric;

import io.github.pirut.clamorworks.access.Access;
import io.github.pirut.clamorworks.access.GameFluids;
import io.github.pirut.clamorworks.access.Outside;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.access.Exchange;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.world.FluidPort;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import net.fabricmc.fabric.api.lookup.v1.block.BlockApiCache;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributeHandler;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext;
import net.fabricmc.fabric.api.transfer.v1.transaction.base.SnapshotParticipant;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * {@link Access} in the terms of Fabric's Transfer API. There everything is part of a transaction that may still come to nothing, so our
 * machines are only told when it is sure: see {@link Exchange}.
 */
final class FabricPipes {
    /** How many of theirs one of our units of a fluid is. */
    static final long DROPLETS = FluidConstants.BUCKET / GameFluids.BUCKET;

    static void init() {
        Block[] blocks = Access.blocks();
        ItemStorage.SIDED.registerForBlocks((level, pos, state, be, side) -> {
            Access.Items at = Access.items(level, pos, state, side);
            return at == null ? null : new Items(new ItemsPort(at));
        }, blocks);
        FluidStorage.SIDED.registerForBlocks((level, pos, state, be, side) -> {
            Access.Fluids at = Access.fluids(level, pos, state);
            return at == null ? null : new Fluids(at);
        }, blocks);
        GameFluids.registered().forEach((f, r) -> FluidVariantAttributes.register(r.get(), new FluidVariantAttributeHandler() {
            @Override
            public Component getName(FluidVariant variant) {
                return Status.fluidTitle(f);
            }
        }));
        Pipe pipe = new Pipe();
        // Their energy is a library that other mods bring along
        if (FabricLoader.getInstance().isModLoaded("team_reborn_energy")) FabricCables.init(blocks, pipe);
        Outside.Holder.instance = pipe;
        ServerEvents.onStopped(server -> {
            Deals.ITEMS.clear();
            Deals.FLUIDS.clear();
            Deals.POWER.clear();
        });
    }

    /** What a machine, a train or a network of pipes has promised in the transaction that is going on. There is one for each of them, whoever asks. */
    static final class Deals<K> extends SnapshotParticipant<Exchange.Deal<K>> {
        static final Map<Object, Deals<ItemVariant>> ITEMS = new WeakHashMap<>();
        static final Map<Object, Deals<Fluid>> FLUIDS = new WeakHashMap<>();
        static final Map<Object, Deals<String>> POWER = new WeakHashMap<>();

        private final Exchange<K> exchange = new Exchange<>();
        private final Level level;
        private final BlockPos pos;

        private Deals(Level level, BlockPos pos) {
            this.level = level;
            this.pos = pos;
        }

        static <K> Deals<K> of(Map<Object, Deals<K>> all, Object holder, Level level, BlockPos pos) {
            return all.computeIfAbsent(holder, h -> new Deals<>(level, pos));
        }

        int in(Exchange.Port<K> port, K kind, long max, TransactionContext tx) {
            updateSnapshots(tx);
            return exchange.promiseIn(port, kind, (int) Math.min(Integer.MAX_VALUE, max));
        }

        int out(Exchange.Port<K> port, K kind, long max, TransactionContext tx) {
            updateSnapshots(tx);
            return exchange.promiseOut(port, kind, (int) Math.min(Integer.MAX_VALUE, max));
        }

        @Override
        protected Exchange.Deal<K> createSnapshot() {
            return exchange.now();
        }

        @Override
        protected void readSnapshot(Exchange.Deal<K> snapshot) {
            exchange.back(snapshot);
        }

        @Override
        protected void onFinalCommit() {
            Exchange.Deal<K> deal = exchange.now();
            int missing = exchange.settle((kind, n) -> {
                if (kind instanceof ItemVariant v) for (int left = n; left > 0; left -= 64) Containers.dropItemStack(level, pos.getX(), pos.getY() + 1, pos.getZ(), v.toStack(Math.min(64, left)));
            });
            if (missing > 0) Access.broken(level, pos, deal.kind(), missing);
        }
    }

    // ------------------------------------------------------------------ items

    private record ItemsPort(Access.Items at) implements Exchange.Port<ItemVariant> {
        @Override
        public int put(ItemVariant kind, int n, boolean simulate) {
            return at.put(kind.toStack(), n, simulate);
        }

        @Override
        public int take(ItemVariant kind, int n, boolean simulate) {
            return at.take(kind.toStack(), n, simulate);
        }
    }

    private record Items(ItemsPort port) implements Storage<ItemVariant> {
        @Override
        public long insert(ItemVariant kind, long max, TransactionContext tx) {
            Object holder = kind.isBlank() || max <= 0 ? null : port.at.holder();
            return holder == null ? 0 : Deals.of(Deals.ITEMS, holder, port.at.level(), port.at.pos()).in(port, kind, max, tx);
        }

        @Override
        public long extract(ItemVariant kind, long max, TransactionContext tx) {
            Object holder = kind.isBlank() || max <= 0 ? null : port.at.holder();
            return holder == null ? 0 : Deals.of(Deals.ITEMS, holder, port.at.level(), port.at.pos()).out(port, kind, max, tx);
        }

        @Override
        public Iterator<StorageView<ItemVariant>> iterator() {
            List<StorageView<ItemVariant>> out = new ArrayList<>();
            for (ItemStack s : port.at.offers()) out.add(new View<>(this, ItemVariant.of(s), s.getCount(), s.getMaxStackSize()));
            return out.iterator();
        }
    }

    private record View<T extends net.fabricmc.fabric.api.transfer.v1.storage.TransferVariant<?>>(Storage<T> of, T kind, long amount, long capacity) implements StorageView<T> {
        @Override
        public long extract(T resource, long max, TransactionContext tx) {
            return resource.equals(kind) ? of.extract(resource, max, tx) : 0;
        }

        @Override
        public boolean isResourceBlank() {
            return kind.isBlank();
        }

        @Override
        public T getResource() {
            return kind;
        }

        @Override
        public long getAmount() {
            return amount;
        }

        @Override
        public long getCapacity() {
            return capacity;
        }
    }

    // ------------------------------------------------------------------ fluids

    @Nullable
    private static Fluid ours(FluidVariant kind) {
        return kind.isBlank() || kind.hasComponents() ? null : GameFluids.ours(kind.getFluid());
    }

    private record Fluids(Access.Fluids at) implements Storage<FluidVariant> {
        @Override
        public long insert(FluidVariant kind, long max, TransactionContext tx) {
            Fluid f = ours(kind);
            Object holder = f == null || max < DROPLETS ? null : at.holder();
            return holder == null ? 0 : Deals.of(Deals.FLUIDS, holder, at.level(), at.pos()).in(at, f, max / DROPLETS, tx) * DROPLETS;
        }

        @Override
        public long extract(FluidVariant kind, long max, TransactionContext tx) {
            Fluid f = ours(kind);
            Object holder = f == null || max < DROPLETS ? null : at.holder();
            return holder == null ? 0 : Deals.of(Deals.FLUIDS, holder, at.level(), at.pos()).out(at, f, max / DROPLETS, tx) * DROPLETS;
        }

        @Override
        public Iterator<StorageView<FluidVariant>> iterator() {
            List<StorageView<FluidVariant>> out = new ArrayList<>();
            for (FluidPort.Content c : at.contents()) {
                boolean empty = c.fluid() == null || c.amount() <= 0;
                out.add(new View<>(this, empty ? FluidVariant.blank() : FluidVariant.of(GameFluids.of(c.fluid())), empty ? 0 : c.amount() * DROPLETS, c.capacity() * DROPLETS));
            }
            return out.iterator();
        }
    }

    // ------------------------------------------------------------------ and how they use it

    static final class Pipe implements Outside {
        @Nullable
        private FabricCables cables;

        void cables(FabricCables cables) {
            this.cables = cables;
        }

        /** As a careful pipe does it: every second time what it wants is tried inside first and thrown away. */
        static long move(boolean simulate, Function<TransactionContext, Long> what) {
            try (Transaction outer = Transaction.openOuter()) {
                try (Transaction inner = outer.openNested()) {
                    what.apply(inner);
                    inner.abort();
                }
                long n;
                try (Transaction inner = outer.openNested()) {
                    n = what.apply(inner);
                    inner.commit();
                }
                if (!simulate) outer.commit();
                return n;
            }
        }

        @Override
        public ItemStack put(ServerLevel level, BlockPos pos, Direction side, ItemStack stack, boolean simulate) {
            Storage<ItemVariant> s = ItemStorage.SIDED.find(level, pos, side);
            if (s == null || stack.isEmpty()) return stack;
            int in = (int) move(simulate, tx -> s.insert(ItemVariant.of(stack), stack.getCount(), tx));
            return in == 0 ? stack : stack.copyWithCount(stack.getCount() - in);
        }

        @Override
        public ItemStack take(ServerLevel level, BlockPos pos, Direction side, int max, boolean simulate) {
            Storage<ItemVariant> s = ItemStorage.SIDED.find(level, pos, side);
            if (s == null) return ItemStack.EMPTY;
            for (StorageView<ItemVariant> v : s.nonEmptyViews()) {
                ItemVariant kind = v.getResource();
                int out = (int) move(simulate, tx -> v.extract(kind, max, tx));
                if (out > 0) return kind.toStack(out);
            }
            return ItemStack.EMPTY;
        }

        @Override
        public int fill(ServerLevel level, BlockPos pos, Direction side, Fluid f, int units, boolean simulate) {
            Storage<FluidVariant> s = FluidStorage.SIDED.find(level, pos, side);
            return s == null ? 0 : (int) (move(simulate, tx -> s.insert(FluidVariant.of(GameFluids.of(f)), units * DROPLETS, tx)) / DROPLETS);
        }

        @Override
        public int drain(ServerLevel level, BlockPos pos, Direction side, Fluid f, int units, boolean simulate) {
            Storage<FluidVariant> s = FluidStorage.SIDED.find(level, pos, side);
            return s == null ? 0 : (int) (move(simulate, tx -> s.extract(FluidVariant.of(GameFluids.of(f)), units * DROPLETS, tx)) / DROPLETS);
        }

        private record Cached(BlockApiCache<Storage<ItemVariant>, Direction> i, BlockApiCache<Storage<FluidVariant>, Direction> f, BooleanSupplier e, Direction side) implements Watch {
            @Override
            public boolean items() {
                return i.find(side) != null;
            }

            @Override
            public boolean fluids() {
                return f.find(side) != null;
            }

            @Override
            public boolean power() {
                return e.getAsBoolean();
            }
        }

        @Override
        public Watch watch(ServerLevel level, BlockPos pos, Direction side) {
            return new Cached(BlockApiCache.create(ItemStorage.SIDED, level, pos), BlockApiCache.create(FluidStorage.SIDED, level, pos),
                    cables == null ? () -> false : cables.watch(level, pos, side), side);
        }

        @Override
        public boolean energy() {
            return cables != null;
        }

        @Override
        public int charge(ServerLevel level, BlockPos pos, Direction side, int amount, boolean simulate) {
            return cables == null ? 0 : cables.charge(level, pos, side, amount, simulate);
        }

        @Override
        public int discharge(ServerLevel level, BlockPos pos, Direction side, int amount, boolean simulate) {
            return cables == null ? 0 : cables.discharge(level, pos, side, amount, simulate);
        }
    }

    private FabricPipes() {}
}
