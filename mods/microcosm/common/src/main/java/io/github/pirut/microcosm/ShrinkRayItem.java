package io.github.pirut.microcosm;

import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.HitResult;

/** The Shrink Ray: use it to shrink into the micro-world, and again to grow back. */
public final class ShrinkRayItem extends Item {
    /** Ticks before the ray can be used again after a trip starts. */
    private static final int COOLDOWN = 200;

    public ShrinkRayItem(Properties properties) { super(properties.stacksTo(1)); }

    @Override public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !context.isSecondaryUseActive() || !Shrinking.inside(player)) return InteractionResult.PASS;
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        var generator = level instanceof ServerLevel server ? Microcosm.generator(server) : null;
        Slots slots = generator == null || Shrinking.onTrip(player) || player.getCooldowns().isOnCooldown(this)
                ? null : generator.slots();
        return useBanner(level.isClientSide(), level.getBlockState(pos).getBlock(), pos, context.getItemInHand(),
                slots, key -> SmallBlocks.say(player, key));
    }

    static InteractionResult useBanner(boolean client, Block block, BlockPos pos, ItemStack stack,
            @Nullable Slots slots, Consumer<String> feedback) {
        DyeColor color = block instanceof AbstractBannerBlock banner ? banner.getColor()
                : Waymark.lanternColor(BuiltInRegistries.BLOCK.getKey(block));
        return useMarker(client, color, pos, stack, slots, feedback);
    }

    static InteractionResult useMarker(boolean client, @Nullable DyeColor color, BlockPos pos, ItemStack stack,
            @Nullable Slots slots, Consumer<String> feedback) {
        if (color == null) return InteractionResult.PASS;
        if (!client && slots != null) {
            Waymark mark = Waymark.at(slots, pos, color);
            if (mark != null) feedback.accept(mark.toggle(stack));
        }
        // Returning PASS while the client's slot map catches up would send a second use and start a trip.
        return InteractionResult.sidedSuccess(client);
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer server && !Shrinking.onTrip(server) && !player.getCooldowns().isOnCooldown(this)) {
            if (server.isSecondaryUseActive() && server.pick(server.blockInteractionRange(), 1, false).getType() == HitResult.Type.MISS) {
                FieldJournal.open(server);
            } else if (Shrinking.start(server)) {
                server.getCooldowns().addCooldown(this, COOLDOWN);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("item.microcosm.shrink_ray.hint").withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable("item.microcosm.shrink_ray.grow").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.microcosm.shrink_ray.cooldown", COOLDOWN / 20).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.microcosm.shrink_ray.journal").withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("item.microcosm.shrink_ray.banner").withStyle(ChatFormatting.GOLD));
        if (Waymark.read(stack) != null) {
            lines.add(Component.translatable("item.microcosm.shrink_ray.clear").withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.translatable("item.microcosm.shrink_ray.lost").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.microcosm.shrink_ray.rescue").withStyle(ChatFormatting.GRAY));
    }
}
