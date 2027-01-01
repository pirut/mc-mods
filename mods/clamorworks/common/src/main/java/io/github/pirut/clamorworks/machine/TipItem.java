package io.github.pirut.clamorworks.machine;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** An item that shows its one-line tip under its name. */
public class TipItem extends Item {
    public TipItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Packed.tip(stack, lines);
        Txt.tip(getDescriptionId(), lines);
    }
}
