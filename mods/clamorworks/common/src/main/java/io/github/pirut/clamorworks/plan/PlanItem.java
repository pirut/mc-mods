package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** A plan, blank or with something on it; or the book of them, which acts as the plan it is open at. */
public final class PlanItem extends PlanTool {
    private final boolean book;

    public PlanItem(Properties properties, boolean book) {
        super(properties);
        this.book = book;
    }

    @Override
    public Component getName(ItemStack stack) {
        PlanRef ref = PlanRef.of(stack);
        Component name = super.getName(stack);
        return ref == null || ref.name().isEmpty() ? name : Txt.of("plan.named", "%s: %s", name, ref.name());
    }

    /** Shines once there is something on it. */
    @Override
    public boolean isFoil(ItemStack stack) {
        return PlanRef.of(stack) != null || super.isFoil(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        PlanRef ref = PlanRef.of(stack);
        if (book) lines.add(Txt.of("plan.pages", "%s plans", PlanRef.pages(stack).size()).withStyle(ChatFormatting.GRAY));
        if (ref == null) {
            super.appendHoverText(stack, context, lines, flag);
            return;
        }
        lines.add(Txt.of("plan.size", "%s blocks, %s x %s, %s high", ref.blocks(), ref.sx(), ref.sz(), ref.sy()).withStyle(ChatFormatting.GRAY));
        lines.add(Txt.of("plan.how", "Use to paste. Sneak and use to open").withStyle(ChatFormatting.DARK_GRAY));
    }
}
