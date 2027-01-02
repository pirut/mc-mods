package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.core.gear.Plug;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** A plug-in for armour. Using it opens the plug-in screen. */
public final class PlugItem extends TipItem {
    public final Plug plug;

    public PlugItem(Plug plug, Properties properties) {
        super(properties);
        this.plug = plug;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide()) GearNet.openPlugs.run();
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        lines.add(Txt.of("plug.size", "For armour. Takes %s x %s cells", plug.w, plug.h).withStyle(ChatFormatting.DARK_GRAY));
    }
}
