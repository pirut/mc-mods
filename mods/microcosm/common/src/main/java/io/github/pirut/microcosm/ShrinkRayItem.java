package io.github.pirut.microcosm;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** The Shrink Ray: use it to shrink into the micro-world, and again to grow back. */
public final class ShrinkRayItem extends Item {
    /** Ticks before the ray can be used again after a trip starts. */
    private static final int COOLDOWN = 200;

    public ShrinkRayItem(Properties properties) { super(properties.stacksTo(1)); }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer server && Shrinking.start(server)) player.getCooldowns().addCooldown(this, COOLDOWN);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("item.microcosm.shrink_ray.hint").withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable("item.microcosm.shrink_ray.grow").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.microcosm.shrink_ray.lost").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.microcosm.shrink_ray.rescue").withStyle(ChatFormatting.GRAY));
    }
}
