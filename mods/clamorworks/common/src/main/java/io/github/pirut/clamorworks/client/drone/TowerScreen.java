package io.github.pirut.clamorworks.client.drone;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.drone.DroneContent;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.drone.TowerMenu;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A Drone Tower: its drones on the left, power and pads on the right, and below what the whole net is doing and short of. */
public final class TowerScreen extends AbstractContainerScreen<TowerMenu> {
    private static final int RIGHT = 126, WIDE = 42, LINES = 60;
    private int mx, my;
    private List<Component> note = List.of();

    public TowerScreen(TowerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = TowerMenu.HEIGHT;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        mx = mouseX - leftPos;
        my = mouseY - topPos;
        note = List.of();
        super.render(g, mouseX, mouseY, partial);
        renderTooltip(g, mouseX, mouseY);
        if (menu.getCarried().isEmpty() && (hoveredSlot == null || !hoveredSlot.hasItem())) Ui.note(g, note, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        if (hoveredSlot != null && hoveredSlot.isActive() && !hoveredSlot.isHighlightable()) renderSlotHighlight(g, hoveredSlot.x, hoveredSlot.y, 0);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        g.pose().pushPose();
        g.pose().translate(leftPos, topPos, 0);
        Ui.panel(g, imageWidth, imageHeight);
        Ui.text(g, title, 8, 7, Theme.LABEL);
        for (Slot s : menu.slots) Ui.slot(g, s.x, s.y);

        Component power = menu.wired() ? Component.literal(Math.round(menu.power() * 100) + "%") : Txt.of("screen.power_off", "Off");
        Ui.block(g, Txt.of("screen.power", "Power"), power, RIGHT, 7, WIDE, menu.power(), Theme.COPPER);
        if (!menu.wired() && Ui.in(mx, my, RIGHT, 7, WIDE, 28)) note = List.of(Txt.of("power.none", "No wire reaches it"));
        // One lamp a pad
        for (int i = 0; i < DroneGrid.PADS; i++) {
            Ui.sunken(g, RIGHT + i * 11, 40, 9, 9, Theme.WELL);
            if (i < menu.charging()) Ui.fill(g, RIGHT + 1 + i * 11, 41, 7, 7, menu.power() > 0.05f ? Theme.FIRE_CORE : Theme.PLATE_DARK);
        }
        if (Ui.in(mx, my, RIGHT, 40, WIDE, 9)) {
            note = List.of(Txt.of("tower.charging", "%s drones charging", menu.charging()), Txt.of("tower.queued", "%s waiting for a pad", menu.queued()));
        }

        drones(g, false, 8);
        drones(g, true, 62);
        Ui.groove(g, 8, LINES + 19, 160);
        status(g);
        cost(g);
        g.pose().popPose();
    }

    /** A picture, and how many of them rest and fly in the whole net. */
    private void drones(GuiGraphics g, boolean builders, int x) {
        ItemStack icon = new ItemStack((builders ? DroneContent.BUILDER : DroneContent.CARRIER).get());
        Ui.item(g, icon, x, LINES);
        Ui.text(g, menu.resting(builders) + " / " + (menu.resting(builders) + menu.flying(builders)), x + 20, LINES + 4, Theme.LABEL);
        if (!Ui.in(mx, my, x, LINES, 50, 16)) return;
        note = List.of(icon.getHoverName(), Txt.of("tower.resting", "%s at rest", menu.resting(builders)), Txt.of("tower.flying", "%s in the air", menu.flying(builders)),
                Txt.of("tower.net", "in %s linked towers", menu.towers()));
    }

    /** What they take now, and what that comes to for each piece. */
    private void cost(GuiGraphics g) {
        int y = LINES + 38;
        Ui.clipped(g, Txt.of("tower.takes", "They take %s power now", menu.draw()), 8, y, 160, Theme.LABEL);
        Ui.clipped(g, menu.each() == 0 ? Txt.of("tower.each_none", "Nothing brought lately") : Txt.of("tower.each", "Each item brought: about %s", menu.each()), 8, y + 11, 160, Theme.SOFT);
        if (!Ui.in(mx, my, 8, y, 160, 20)) return;
        note = List.of(Txt.of("tower.cost", "Every block flown costs power"), Txt.of("tower.cost_load", "More with a load. At rest they only sip"),
                Txt.of("tower.cost_belt", "Belts carry for nothing, trains for a little coal"));
    }

    private void status(GuiGraphics g) {
        int y = LINES + 25;
        boolean any = menu.resting(false) + menu.flying(false) + menu.resting(true) + menu.flying(true) > 0;
        if (!any) {
            Ui.clipped(g, Txt.of("tower.empty", "Put drones in"), 8, y, 160, Theme.ALERT);
            return;
        }
        if (menu.noStore()) {
            Ui.clipped(g, Txt.of("tower.no_store", "No room in a Store chest"), 8, y, 160, Theme.ALERT);
            if (Ui.in(mx, my, 8, y, 160, 10)) note = List.of(Txt.of("tower.no_store", "No room in a Store chest"),
                    Txt.of("tower.no_store_why", "What is taken down has to go somewhere"), Txt.of("tower.no_store_do", "Stick a Store Tag on a chest"));
            return;
        }
        if (menu.shortOf(0).isEmpty() && menu.queued() > 0) {
            Ui.clipped(g, Txt.of("tower.wait", "%s drones wait to be charged", menu.queued()), 8, y, 160, Theme.ALERT);
            if (Ui.in(mx, my, 8, y, 160, 10)) note = List.of(Txt.of("tower.wait_why", "A tower charges four at a time"), Txt.of("tower.wait_do", "Build another tower beside it, or let belts do some of it"));
            return;
        }
        if (menu.shortOf(0).isEmpty() && menu.habit() != Items.AIR) {
            Ui.clipped(g, DroneLevel.brief(menu.habit(), menu.far()), 8, y, 160, Theme.ALERT);
            if (Ui.in(mx, my, 8, y, 160, 10)) note = menu.habitNote();
            return;
        }
        if (menu.shortOf(0).isEmpty()) {
            Component line = menu.sites() > 0 ? Txt.of("tower.sites", "%s blocks to do", menu.sites())
                    : menu.waiting() > 0 ? Txt.of("tower.waiting", "%s deliveries waiting", menu.waiting()) : Txt.of("tower.fine", "%s tagged chests, all served", menu.chests());
            Ui.clipped(g, line, 8, y, 160, Theme.LABEL);
            return;
        }
        Component text = Txt.of("tower.short", "Short of");
        Ui.text(g, text, 8, y, Theme.ALERT);
        int x = 14 + font.width(text);
        for (int i = 0; i < 3 && !menu.shortOf(i).isEmpty(); i++, x += 26) {
            ItemStack s = menu.shortOf(i);
            Ui.item(g, s, x, y - 5);
            int n = menu.shortBy(i);
            Ui.count(g, n > 999 ? n / 1000 + "k" : String.valueOf(n), x, y - 5, Theme.WHITE);
            if (Ui.in(mx, my, x, y - 5, 16, 16)) note = List.of(s.getHoverName(), Txt.of("tower.short_by", "%s more wanted than there is in the chests", n));
        }
    }
}
