package io.github.pirut.clamorworks.neoforge;

import io.github.pirut.clamorworks.access.Access;
import io.github.pirut.clamorworks.access.GameFluids;
import io.github.pirut.clamorworks.access.Outside;
import io.github.pirut.clamorworks.access.PipedFluid;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.access.Exchange;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.world.FluidPort;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

/** {@link Access} in NeoForge's terms: capabilities for items, fluids and energy, and a type for each of our fluids. */
final class NeoForgePipes {
    /** A bucket is a thousand of theirs. */
    private static final int MB = 1000 / GameFluids.BUCKET;
    private static final Map<Fluid, FluidType> TYPES = new EnumMap<>(Fluid.class);

    static void init(IEventBus modBus) {
        modBus.addListener((RegisterEvent e) -> e.register(NeoForgeRegistries.Keys.FLUID_TYPES,
                to -> GameFluids.registered().forEach((f, r) -> to.register(r.id, type(f)))));
        modBus.addListener((RegisterCapabilitiesEvent e) -> {
            Block[] blocks = Access.blocks();
            e.registerBlock(Capabilities.ItemHandler.BLOCK, (level, pos, state, be, side) -> {
                Access.Items at = Access.items(level, pos, state, side);
                return at == null ? null : new Items(at);
            }, blocks);
            e.registerBlock(Capabilities.FluidHandler.BLOCK, (level, pos, state, be, side) -> {
                Access.Fluids at = Access.fluids(level, pos, state);
                return at == null ? null : new Fluids(at);
            }, blocks);
            e.registerBlock(Capabilities.EnergyStorage.BLOCK, (level, pos, state, be, side) -> {
                Access.Power at = Access.power(level, pos, state);
                return at == null ? null : new Energy(at);
            }, blocks);
        });
        Outside.Holder.instance = new Pipe();
    }

    // ------------------------------------------------------------------ fluids in the registry

    static FluidType type(Fluid f) {
        return TYPES.computeIfAbsent(f, k -> new FluidType(FluidType.Properties.create().canSwim(false).canDrown(false).canPushEntity(false)) {
            @Override
            public Component getDescription() {
                return Status.fluidTitle(k);
            }

            @Override
            public Component getDescription(FluidStack stack) {
                return Status.fluidTitle(k);
            }
        });
    }

    static PipedFluid fluid(Fluid f) {
        return new PipedFluid(f) {
            @Override
            public FluidType getFluidType() {
                return type(f);
            }
        };
    }

    // ------------------------------------------------------------------ what others see

    /** The first slot takes things, the others show what can be had. */
    private record Items(Access.Items at) implements IItemHandler {
        @Override
        public int getSlots() {
            return 1 + Access.KINDS;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            if (slot <= 0 || slot > Access.KINDS) return ItemStack.EMPTY;
            List<ItemStack> offers = at.offers(slot);
            return offers.size() < slot ? ItemStack.EMPTY : offers.get(slot - 1);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (slot != 0 || stack.isEmpty()) return stack;
            int in = Exchange.put(at, stack, stack.getCount(), simulate);
            return in == 0 ? stack : stack.copyWithCount(stack.getCount() - in);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            ItemStack kind = amount <= 0 ? ItemStack.EMPTY : getStackInSlot(slot);
            if (kind.isEmpty()) return ItemStack.EMPTY;
            int out = Exchange.take(at, kind, Math.min(amount, kind.getMaxStackSize()), simulate);
            return out == 0 ? ItemStack.EMPTY : kind.copyWithCount(out);
        }

        @Override
        public int getSlotLimit(int slot) {
            return 64;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot == 0;
        }
    }

    private record Fluids(Access.Fluids at) implements IFluidHandler {
        private static FluidStack stack(Fluid f, int units) {
            return f == null || units <= 0 ? FluidStack.EMPTY : new FluidStack(GameFluids.of(f), units * MB);
        }

        private static Fluid ours(FluidStack s) {
            return s.isEmpty() || !s.getComponentsPatch().isEmpty() ? null : GameFluids.ours(s.getFluid());
        }

        @Override
        public int getTanks() {
            return Math.max(1, at.contents().size());
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            List<FluidPort.Content> all = at.contents();
            return tank < 0 || tank >= all.size() ? FluidStack.EMPTY : stack(all.get(tank).fluid(), all.get(tank).amount());
        }

        @Override
        public int getTankCapacity(int tank) {
            List<FluidPort.Content> all = at.contents();
            return tank < 0 || tank >= all.size() ? 0 : all.get(tank).capacity() * MB;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return ours(stack) != null;
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            Fluid f = ours(resource);
            return f == null ? 0 : Exchange.put(at, f, resource.getAmount() / MB, action.simulate()) * MB;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            Fluid f = ours(resource);
            return f == null ? FluidStack.EMPTY : stack(f, Exchange.take(at, f, resource.getAmount() / MB, action.simulate()));
        }

        @Override
        public FluidStack drain(int maxDrain, FluidAction action) {
            for (FluidPort.Content c : at.contents()) {
                if (c.fluid() == null || c.amount() <= 0) continue;
                int out = Exchange.take(at, c.fluid(), maxDrain / MB, action.simulate());
                if (out > 0) return stack(c.fluid(), out);
            }
            return FluidStack.EMPTY;
        }
    }

    private record Energy(Access.Power at) implements IEnergyStorage {
        @Override
        public int receiveEnergy(int toReceive, boolean simulate) {
            return at.put(toReceive, simulate);
        }

        @Override
        public int extractEnergy(int toExtract, boolean simulate) {
            return at.take(toExtract, simulate);
        }

        @Override
        public int getEnergyStored() {
            return at.stored();
        }

        @Override
        public int getMaxEnergyStored() {
            return at.capacity();
        }

        @Override
        public boolean canExtract() {
            return true;
        }

        @Override
        public boolean canReceive() {
            return true;
        }
    }

    // ------------------------------------------------------------------ and how they use it

    private static final class Pipe implements Outside {
        @Override
        public ItemStack put(ServerLevel level, BlockPos pos, Direction side, ItemStack stack, boolean simulate) {
            return ItemHandlerHelper.insertItem(level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side), stack, simulate);
        }

        @Override
        public ItemStack take(ServerLevel level, BlockPos pos, Direction side, int max, boolean simulate) {
            IItemHandler h = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side);
            if (h == null) return ItemStack.EMPTY;
            for (int i = 0; i < h.getSlots(); i++) {
                ItemStack got = h.extractItem(i, max, simulate);
                if (!got.isEmpty()) return got;
            }
            return ItemStack.EMPTY;
        }

        @Override
        public int fill(ServerLevel level, BlockPos pos, Direction side, Fluid f, int units, boolean simulate) {
            IFluidHandler h = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, side);
            return h == null ? 0 : h.fill(new FluidStack(GameFluids.of(f), units * MB), simulate ? IFluidHandler.FluidAction.SIMULATE : IFluidHandler.FluidAction.EXECUTE) / MB;
        }

        @Override
        public int drain(ServerLevel level, BlockPos pos, Direction side, Fluid f, int units, boolean simulate) {
            IFluidHandler h = level.getCapability(Capabilities.FluidHandler.BLOCK, pos, side);
            return h == null ? 0 : h.drain(new FluidStack(GameFluids.of(f), units * MB), simulate ? IFluidHandler.FluidAction.SIMULATE : IFluidHandler.FluidAction.EXECUTE).getAmount() / MB;
        }

        private record Cached(BlockCapabilityCache<IItemHandler, Direction> i, BlockCapabilityCache<IFluidHandler, Direction> f,
                              BlockCapabilityCache<IEnergyStorage, Direction> e) implements Watch {
            @Override
            public boolean items() {
                return i.getCapability() != null;
            }

            @Override
            public boolean fluids() {
                return f.getCapability() != null;
            }

            @Override
            public boolean power() {
                return e.getCapability() != null;
            }
        }

        @Override
        public Watch watch(ServerLevel level, BlockPos pos, Direction side) {
            return new Cached(BlockCapabilityCache.create(Capabilities.ItemHandler.BLOCK, level, pos, side), BlockCapabilityCache.create(Capabilities.FluidHandler.BLOCK, level, pos, side),
                    BlockCapabilityCache.create(Capabilities.EnergyStorage.BLOCK, level, pos, side));
        }

        @Override
        public boolean energy() {
            return true;
        }

        @Override
        public int charge(ServerLevel level, BlockPos pos, Direction side, int amount, boolean simulate) {
            IEnergyStorage h = level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, side);
            return h == null ? 0 : h.receiveEnergy(amount, simulate);
        }

        @Override
        public int discharge(ServerLevel level, BlockPos pos, Direction side, int amount, boolean simulate) {
            IEnergyStorage h = level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, side);
            return h == null ? 0 : h.extractEnergy(amount, simulate);
        }
    }

    private NeoForgePipes() {}
}
