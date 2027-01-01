package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** A tuning plate. Its tooltip says what it gives and what it takes. */
public final class PlateItem extends TipItem {
    public final Plate plate;

    public PlateItem(Plate plate, Properties properties) {
        super(properties);
        this.plate = plate;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        line(lines, plate.extra, true, Txt.of("plate.extra", "extra output"));
        line(lines, plate.speed, true, Txt.of("plate.speed", "speed"));
        line(lines, plate.power, false, Txt.of("plate.power", "power or fuel"));
        line(lines, plate.noise, false, Txt.of("plate.noise", "noise"));
        // The same as a price: a faster machine also makes more with it
        double made = (1 + plate.speed) * (1 + plate.extra);
        lines.add(Txt.of("plate.each", "Each thing made: %s%% power, %s%% noise", Math.round(100 * (1 + plate.power) / made), Math.round(100 * (1 + plate.noise) / made)).withStyle(ChatFormatting.GRAY));
    }

    /** "+35% speed", in blue when that is welcome and red when it is the price, as the game does for potions. */
    private static void line(List<Component> lines, double by, boolean moreIsGood, Component what) {
        if (by == 0) return;
        lines.add(Component.literal((by > 0 ? "+" : "-") + Math.round(Math.abs(by) * 100) + "% ").append(what)
                .withStyle(by > 0 == moreIsGood ? ChatFormatting.BLUE : ChatFormatting.RED));
    }
}
