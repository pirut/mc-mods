package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.machine.TipItem;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * Plans, the book and the two markers. Used from the main hand, and worked by the client, which knows what the player aims at and sends
 * the finished wish to the server ({@link PlanNet}). In either hand they also let the player do by hand what is planned nearby ({@link HandWork}).
 */
public class PlanTool extends TipItem {
    /** Set by the client: a click with a tool in the main hand, at a block or at nothing. */
    static Runnable click = () -> {};

    public PlanTool(Properties properties) {
        super(properties);
    }

    static boolean is(ItemStack stack) {
        return stack.getItem() instanceof PlanTool;
    }

    /** At nothing, or something far off. */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (level.isClientSide) click.run();
        return InteractionResultHolder.success(stack);
    }

    /** At a block: {@link PlanContent} has seen to it before the block did. This is for other mods that use items on blocks. */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        return InteractionResult.PASS;
    }
}
