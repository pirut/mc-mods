package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.logistics.ArmBlock;
import io.github.pirut.clamorworks.logistics.FlowBlock;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.Works;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.BlastFurnaceBlock;
import net.minecraft.world.level.block.SmokerBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The game's furnace, blast furnace and smoker as part of the works: arms reach every slot from every side, feed them only
 * what they can use and not too much of it, and take only what is done. Their smelting makes some noise.
 */
public final class Furnaces {
    private static final int INPUT = 0, FUEL = 1, RESULT = 2;
    /** An arm stops at this many pieces: the one in the fire and the next, and a handful of fuel. */
    private static final int KEEP_ORE = 2, KEEP_FUEL = 5;
    /** Din per tick of smelting: less than any machine of ours. */
    private static final double DIN = 0.08;

    /** What smelts, by kind of furnace. Looking a recipe up means going through all of them, and arms ask every tick. */
    private static final Map<RecipeType<?>, Map<Item, Optional<AbstractCookingRecipe>>> KNOWN = new IdentityHashMap<>();
    private static RecipeManager knownFrom;

    public static ItemPort port(AbstractFurnaceBlockEntity furnace) {
        return new Port(furnace);
    }

    private record Port(AbstractFurnaceBlockEntity box) implements ItemPort {
        @Override
        public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
            if (max <= 0) return ItemStack.EMPTY;
            ItemStack got = take(RESULT, want, max, simulate);
            // And the empty bucket that lava leaves behind, or the fuel slot would be stuck for good
            return got.isEmpty() && Fuel.ticks(box.getItem(FUEL)) <= 0 ? take(FUEL, want, max, simulate) : got;
        }

        /** Nobody knows who placed a furnace: it goes with the works it stands in. */
        private int whose() {
            return box.getLevel() instanceof ServerLevel level ? Teams.about(level, box.getBlockPos()) : Teams.EVERYONE;
        }

        private ItemStack take(int slot, Predicate<ItemStack> want, int max, boolean simulate) {
            ItemStack have = box.getItem(slot);
            if (have.isEmpty() || !want.test(have)) return ItemStack.EMPTY;
            int n = Math.min(max, have.getCount());
            if (simulate) return have.copyWithCount(n);
            ItemStack got = box.removeItem(slot, n);
            box.setChanged();
            if (slot == RESULT) Works.made(box.getLevel(), got.getItem(), n, whose());
            return got;
        }

        @Override
        public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
            if (stack.isEmpty() || !(box.getLevel() instanceof ServerLevel level)) return stack;
            ItemStack left = stack;
            if (Fuel.ticks(stack) > 0) left = put(FUEL, left, KEEP_FUEL, simulate);
            if (left.isEmpty() || box.getItem(INPUT).getCount() >= KEEP_ORE) return left;
            Optional<AbstractCookingRecipe> recipe = recipe(level, type(box), left);
            if (recipe.isEmpty()) return left;
            int before = left.getCount();
            left = put(INPUT, left, KEEP_ORE, simulate);
            int in = before - left.getCount();
            if (in > 0 && !simulate) Din.emit(level, box.getBlockPos(), DIN * recipe.get().getCookingTime() * in);
            return left;
        }

        private ItemStack put(int slot, ItemStack stack, int keep, boolean simulate) {
            ItemStack have = box.getItem(slot);
            if (!have.isEmpty() && !ItemStack.isSameItemSameComponents(have, stack)) return stack;
            int n = Math.min(stack.getCount(), Math.min(keep, stack.getMaxStackSize()) - have.getCount());
            if (n <= 0) return stack;
            if (!simulate) {
                // Through setItem for the first piece: that is where a furnace works out how long it will take
                if (have.isEmpty()) box.setItem(slot, stack.copyWithCount(n));
                else have.grow(n);
                box.setChanged();
                Works.used(box.getLevel(), stack.getItem(), n, whose());
            }
            return n == stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - n);
        }
    }

    private static RecipeType<? extends AbstractCookingRecipe> type(AbstractFurnaceBlockEntity box) {
        return box instanceof BlastFurnaceBlockEntity ? RecipeType.BLASTING : box instanceof SmokerBlockEntity ? RecipeType.SMOKING : RecipeType.SMELTING;
    }

    /** What an item becomes in a kind of furnace, looked up once for each. Server thread only. */
    static Optional<AbstractCookingRecipe> recipe(Level level, RecipeType<? extends AbstractCookingRecipe> type, ItemStack stack) {
        RecipeManager now = level.getRecipeManager();
        if (now != knownFrom) {
            KNOWN.clear();
            knownFrom = now;
        }
        return KNOWN.computeIfAbsent(type, t -> new IdentityHashMap<>())
                .computeIfAbsent(stack.getItem(), i -> level.getRecipeManager().getRecipeFor(type, new SingleRecipeInput(stack), level).map(RecipeHolder::value));
    }

    static void stopped() {
        KNOWN.clear();
        knownFrom = null;
    }

    // ------------------------------------------------------------------ the label at the crosshair

    /** Whether a furnace is part of a line: an arm or a belt stands beside it. */
    public static boolean inWorks(BlockGetter level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof AbstractFurnaceBlock)) return false;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (level.getBlockState(pos.relative(d)).getBlock() instanceof FlowBlock) return true;
            for (int away = 1; away <= 2; away++) {
                BlockState s = level.getBlockState(pos.relative(d, away));
                // It has to reach this far, and to lie along this line
                if (s.getBlock() instanceof ArmBlock arm && arm.kind.reach == away && s.getValue(ArmBlock.FACING).getAxis() == d.getAxis()) return true;
            }
        }
        return false;
    }

    static MutableComponent what(BlockState state) {
        if (state.getBlock() instanceof BlastFurnaceBlock) return Txt.of("look.blast_furnace", "Smelts ore that arms put in, twice as fast. Burns fuel");
        if (state.getBlock() instanceof SmokerBlock) return Txt.of("look.smoker", "Cooks food that arms put in, twice as fast. Burns fuel");
        return Txt.of("look.furnace", "Smelts what arms put in. Burns fuel");
    }

    /** How it is doing. */
    static Component now(ServerLevel level, AbstractFurnaceBlockEntity box) {
        ItemStack in = box.getItem(INPUT), done = box.getItem(RESULT);
        if (in.isEmpty()) return done.isEmpty() ? Txt.of("look.now.smelt_idle", "Waiting for something to smelt") : ready(done);
        Optional<AbstractCookingRecipe> recipe = recipe(level, type(box), in);
        if (recipe.isEmpty()) return Look.todo(Txt.of("look.now.wont_smelt", "%s doesn't smelt here", in.getHoverName()));
        ItemStack makes = recipe.get().assemble(new SingleRecipeInput(in), level.registryAccess());
        boolean room = done.isEmpty() || ItemStack.isSameItemSameComponents(done, makes) && done.getCount() + makes.getCount() <= done.getMaxStackSize();
        if (!room) return Look.todo(Txt.of("look.now.full", "Full. Take %s out", done.getHoverName()));
        // How far along it is, a furnace only tells its own screen and the save file
        CompoundTag saved = box.saveCustomOnly(level.registryAccess());
        if (saved.getInt("BurnTime") <= 0 && Fuel.ticks(box.getItem(FUEL)) <= 0) {
            return Look.todo(Txt.of("look.now.no_fuel", "Needs fuel, such as coal"));
        }
        int percent = 100 * saved.getInt("CookTime") / Math.max(1, saved.getInt("CookTimeTotal"));
        return Txt.of("look.now.smelting", "Smelting %s: %s%%", makes.getHoverName(), Mth.clamp(percent, 0, 100));
    }

    private static Component ready(ItemStack done) {
        return Txt.of("look.now.ready", "%s %s ready", done.getCount(), done.getHoverName());
    }

    private Furnaces() {}
}
