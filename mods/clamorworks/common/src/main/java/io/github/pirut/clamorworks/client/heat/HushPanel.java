package io.github.pirut.clamorworks.client.heat;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** The hush post: its crystals, what is left of the one at work, and how much noise goes in. */
final class HushPanel extends HeatPanel {
    private static final int X = 32, Y = 28, W = 96, LEFT_Y = 54;

    HushPanel(MachineMenu menu) {
        super(menu);
    }

    @Override
    void draw(GuiGraphics g) {
        int took = menu.count(), most = (int) menu.spec.speed();
        if (!menu.slots.get(0).hasItem()) {
            ItemStack crystal = ModItems.stack("echo_crystal", 1);
            Ui.faint(g, crystal, 8, 34, Theme.SLOT_VEIL);
            if (in(7, 33, 18, 18)) note = List.of(crystal.getHoverName(), Txt.of("hush.crystal", "Goes cloudy with the noise it takes"));
        }
        // What is left of the one in the cage, right under those that wait
        Ui.gauge(g, 7, LEFT_Y, 18, 5, menu.progress(), 0xFF8FF0DF);
        if (in(7, LEFT_Y - 1, 18, 7)) note = List.of(Txt.of("hush.left", "%s of the crystal at work is left", percent(menu.progress())));
        Ui.block(g, Txt.of("hush.swallows", "Swallows"), Txt.of("hush.a_second", "%s a second", took), X, Y, W, took / (float) most, Theme.COPPER);
        if (in(X, Y, W, 28)) {
            note = List.of(Txt.of("hush.most", "%s of up to %s noise a second", took, most), Txt.of("hush.reach", "Out of its own chunk and the eight around it"),
                    Txt.of("hush.plates", "Quiet plates make less noise to begin with. Then a crystal lasts longer"));
        }
    }

    @Override
    Component status(Status s) {
        return s == Status.WORKING ? Txt.of("hush.status", "Swallowing noise") : super.status(s);
    }
}
