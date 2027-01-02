package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/** A charge that can be thrown, or set into the ground by somebody who crouches. */
public final class SetChargeItem extends BlockItem {
    private final Shell.Kind kind;

    public SetChargeItem(Block block, Shell.Kind kind, Item.Properties properties) {
        super(block, properties);
        this.kind = kind;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        // PASS lets the click go on to use(), which throws it
        if (player != null && !player.isSecondaryUseActive()) return InteractionResult.PASS;
        BlockPlaceContext place = new BlockPlaceContext(context);
        boolean holds = place.canPlace() && getBlock().defaultBlockState().canSurvive(context.getLevel(), place.getClickedPos());
        if (holds) return super.useOn(context);
        // On top of something it was meant to be set, so it doesn't fly off; at a wall it was meant to be thrown
        return context.getClickedFace() == Direction.UP ? InteractionResult.FAIL : InteractionResult.PASS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return ChargeItem.hurl(kind, level, player, hand);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        Txt.tip(getDescriptionId(), lines);
    }
}
