package io.github.pirut.microcosm;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** The Dandelion Glider: held in either hand, it lets a falling player drift down slowly (see {@link Shrinking#tick}). */
public final class GliderItem extends Item {
    public GliderItem(Properties properties) { super(properties.stacksTo(1)); }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("item.microcosm.dandelion_glider.hint").withStyle(ChatFormatting.GRAY));
    }
}
