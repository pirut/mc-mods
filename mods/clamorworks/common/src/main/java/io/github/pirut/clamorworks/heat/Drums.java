package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.logistics.FluidGrid;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Drums, for fluids that travel by belt, chest and train. A tank fills an empty one and drains a full one, by hand or from an arm: what
 * goes in comes out changed. The game's own buckets work the same way for water.
 */
public final class Drums {
    /** What a drum can hold; steam and hot water would be cold before they got anywhere. */
    static final List<String> FLUIDS = List.of("water", "crude", "heavy", "light", "vapor", "acid", "grease", "lava");
    public static final int HOLDS = Ways.DRUM;
    /** Arms stack up this many changed drums in a tank before it takes no more. */
    private static final int WAITING = 8;

    /** What is in a full drum (or a bucket of water or lava); null for anything else. */
    @Nullable
    private static Fluid in(ItemStack stack) {
        if (stack.is(Items.WATER_BUCKET)) return Fluid.WATER;
        if (stack.is(Items.LAVA_BUCKET)) return Fluid.LAVA;
        String id = ModItems.id(stack);
        return id.startsWith("clamorworks:drum_") ? Fluid.byId(id.substring("clamorworks:drum_".length())) : null;
    }

    private static boolean empty(ItemStack stack) {
        return stack.is(Items.BUCKET) || ModItems.id(stack).equals("clamorworks:drum");
    }

    /** Whether a tank has any business with this item. */
    public static boolean is(ItemStack stack) {
        return !stack.isEmpty() && (empty(stack) || in(stack) != null);
    }

    /**
     * Fills or drains one at a tank (any block of it). Returns what becomes of it, or EMPTY if that can't be: no fluid, no room, or
     * another fluid in there.
     */
    public static ItemStack change(ServerLevel level, BlockPos tank, ItemStack stack, boolean simulate) {
        FluidGrid grid = FluidGrid.of(level);
        Fluid full = in(stack);
        boolean bucket = stack.is(Items.BUCKET) || stack.is(Items.WATER_BUCKET) || stack.is(Items.LAVA_BUCKET);
        if (full != null) {
            if (!grid.takes(tank, full, HOLDS)) return ItemStack.EMPTY;
            if (!simulate) {
                // The pipes have the last word: they may still be meant for something else
                int in = grid.push(tank, full, HOLDS);
                if (in < HOLDS) {
                    grid.pull(tank, full, in);
                    return ItemStack.EMPTY;
                }
            }
            return bucket ? new ItemStack(Items.BUCKET) : ModItems.stack("drum", 1);
        }
        if (!empty(stack)) return ItemStack.EMPTY;
        Fluid have = grid.gives(tank, HOLDS);
        if (have == null || (bucket ? have != Fluid.WATER && have != Fluid.LAVA : !FLUIDS.contains(have.id()))) return ItemStack.EMPTY;
        if (!simulate) {
            int out = grid.pull(tank, have, HOLDS);
            if (out < HOLDS) {
                grid.push(tank, have, out);
                return ItemStack.EMPTY;
            }
        }
        return bucket ? new ItemStack(have == Fluid.LAVA ? Items.LAVA_BUCKET : Items.WATER_BUCKET) : ModItems.stack("drum_" + have.id(), 1);
    }

    /** By hand. True if it was a drum or a bucket, whatever came of it. */
    public static boolean use(ServerLevel level, BlockPos tank, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!is(stack)) return false;
        ItemStack got = change(level, tank, stack, false);
        if (got.isEmpty()) {
            Fluid full = in(stack), other = full == null ? null : FluidGrid.of(level).instead(tank, full);
            player.displayClientMessage(other != null ? Txt.of("drum.other", "This tank is for %s", Status.fluid(other)) : full != null ? Txt.of("drum.no_room", "No room for that in here") : Txt.of("drum.too_little", "Not enough in here to fill it"), true);
            return true;
        }
        boolean filled = in(got) != null;
        level.playSound(null, tank, filled ? SoundEvents.BUCKET_FILL : SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.8f, 0.8f);
        stack.consume(1, player);
        player.getInventory().placeItemBackInInventory(got);
        return true;
    }

    /** From an arm: {@code done} is what waits to be taken away. Returns the new {@code done} if one more was changed, or null if not. */
    @Nullable
    public static ItemStack add(ServerLevel level, BlockPos tank, ItemStack stack, ItemStack done, boolean simulate) {
        if (!is(stack) || done.getCount() >= WAITING) return null;
        ItemStack got = change(level, tank, stack, true);
        if (got.isEmpty() || !done.isEmpty() && (!ItemStack.isSameItemSameComponents(done, got) || done.getCount() >= done.getMaxStackSize())) return null;
        if (simulate) return got;
        return change(level, tank, stack, false).isEmpty() ? null : got.copyWithCount(done.getCount() + 1);
    }

    private Drums() {}
}
