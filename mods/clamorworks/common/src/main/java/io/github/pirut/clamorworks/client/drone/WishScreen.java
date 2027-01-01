package io.github.pirut.clamorworks.client.drone;

import io.github.pirut.clamorworks.client.Takes;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.drone.DroneNet;
import io.github.pirut.clamorworks.drone.TagUse;
import io.github.pirut.clamorworks.drone.WishKind;
import io.github.pirut.clamorworks.drone.WishMenu;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** What a tagged chest or a player asks for: click a slot with an item to choose it, then scroll over it or type for the amount. */
public final class WishScreen extends AbstractContainerScreen<WishMenu> implements Takes {
    private static final int MOST = 9999;

    private final WishKind kind;
    private int mx, my;
    /** The slot whose amount is in the box; -1 for none. */
    private int chosen = -1;
    private EditBox amount;
    private Button flip;
    /** What was typed, until the server has it. */
    private boolean typing;

    public WishScreen(WishMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        kind = menu.kind;
        imageWidth = 176;
        imageHeight = kind.height();
    }

    @Override
    protected void init() {
        super.init();
        amount = null;
        flip = null;
        if (kind.amounts) {
            amount = new EditBox(font, leftPos + 118, topPos + kind.rowY(), 50, 14, Txt.of("wish.amount", "Amount"));
            amount.setMaxLength(4);
            amount.setFilter(s -> s.chars().allMatch(c -> c >= '0' && c <= '9'));
            amount.setResponder(this::typed);
            addRenderableWidget(amount);
        }
        if (kind == WishKind.SUPPLY) flip = addRenderableWidget(Button.builder(Component.empty(), b -> DroneNet.flip(menu)).bounds(leftPos + 8, topPos + kind.rowY(), 160, 16).build());
        choose(chosen);
        containerTick();
    }

    private void choose(int i) {
        chosen = i >= 0 && i < menu.pictures() && menu.slots.get(i).hasItem() ? i : -1;
        if (amount == null) return;
        typing = true;
        amount.setValue(chosen < 0 ? "" : String.valueOf(menu.amount(chosen)));
        typing = false;
        amount.setEditable(chosen >= 0);
    }

    private void typed(String s) {
        if (typing || chosen < 0 || s.isEmpty()) return;
        int n = Integer.parseInt(s);
        if (n > 0) DroneNet.amount(menu, chosen, n);
    }

    @Override
    protected void containerTick() {
        if (flip != null) flip.setMessage(menu.on() ? Txt.of("wish.empty_on", "Empty it into Store chests: yes") : Txt.of("wish.empty_off", "Empty it into Store chests: no"));
        if (amount == null) return;
        if (chosen >= 0 && !menu.slots.get(chosen).hasItem()) choose(-1);
        // Changed by scrolling, or by somebody else
        if (chosen >= 0 && !amount.isFocused() && !amount.getValue().equals(String.valueOf(menu.amount(chosen)))) choose(chosen);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        mx = mouseX - leftPos;
        my = mouseY - topPos;
        super.render(g, mouseX, mouseY, partial);
        renderTooltip(g, mouseX, mouseY);
        if (!menu.getCarried().isEmpty() || hoveredSlot != null && hoveredSlot.hasItem()) return;
        if (Ui.in(mx, my, 4, 4, 168, 13)) Ui.note(g, List.of(TagUse.what(kind.role())), mouseX, mouseY);
        if (chosen >= 0 && menu.costs(chosen) > 0 && Ui.in(mx, my, 8, kind.costY(), 160, 10)) {
            Ui.note(g, List.of(Txt.of("wish.price_rate", "One every second takes %s power all the time", Math.max(1, Math.round(menu.costs(chosen) / 20f))),
                    Txt.of("wish.price_engine", "A steam engine makes %s", Math.round(MachineSpec.STEAM_ENGINE.powerMake())),
                    Txt.of("tower.cost_belt", "Belts carry for nothing, trains for a little coal")), mouseX, mouseY);
        }
        int i = picture(mx, my);
        if (i < 0) return;
        Component how = kind == WishKind.STORE ? Txt.of("wish.how_store", "Click with an item: only chosen items come here") : Txt.of("wish.how", "Click with an item to ask for it");
        Ui.note(g, List.of(how, Txt.of("wish.how_clear", "Right click clears a slot"),
                kind.amounts ? Txt.of("wish.how_scroll", "Scroll to change the amount") : Component.empty()), mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        if (hoveredSlot != null && hoveredSlot.isActive() && !hoveredSlot.isHighlightable()) renderSlotHighlight(g, hoveredSlot.x, hoveredSlot.y, 0);
        for (int i = 0; i < menu.pictures() && kind.amounts; i++) {
            Slot s = menu.slots.get(i);
            if (!s.hasItem()) continue;
            int n = menu.amount(i);
            Ui.count(g, n > 999 ? n / 1000 + "." + n / 100 % 10 + "k" : String.valueOf(n), s.x, s.y, Theme.WHITE);
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        g.pose().pushPose();
        g.pose().translate(leftPos, topPos, 0);
        Ui.panel(g, imageWidth, imageHeight);
        Ui.text(g, title, 8, 7, Theme.LABEL);
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot s = menu.slots.get(i);
            if (i == chosen && kind.amounts) Ui.raised(g, s.x - 1, s.y - 1, 18, 18, Theme.COPPER, Theme.COPPER_LIGHT, Theme.COPPER_DARK);
            if (i == chosen && kind.amounts) Ui.fill(g, s.x + 1, s.y + 1, 14, 14, Theme.PLATE);
            else Ui.slot(g, s.x, s.y);
        }
        if (kind.amounts) {
            Component line = chosen < 0 ? Txt.of("wish.choose", "Choose an item") : menu.slots.get(chosen).getItem().getHoverName();
            Ui.clipped(g, line, 8, kind.rowY() + 3, 106, chosen < 0 ? Theme.SOFT : Theme.LABEL);
            // What is under the pointer, or else what is chosen
            int over = picture(mx, my);
            Component price = over >= 0 && menu.slots.get(over).hasItem() ? menu.price(over) : chosen >= 0 ? menu.price(chosen) : null;
            if (price != null) Ui.clipped(g, price, 8, kind.costY(), 160, Theme.SOFT);
        }
        if (kind == WishKind.STORE) {
            boolean any = true;
            for (int i = 0; i < menu.pictures(); i++) any &= !menu.slots.get(i).hasItem();
            if (any) Ui.right(g, Txt.of("wish.anything", "Takes anything"), 168, 7, Theme.SOFT);
        }
        if (kind == WishKind.PLAYER) Ui.text(g, Txt.of("wish.bin", "Bin: drones take these away"), 8, kind.binY() - 12, Theme.SOFT);
        g.pose().popPose();
    }

    private int picture(double x, double y) {
        for (int i = 0; i < menu.pictures(); i++) if (Ui.in(x, y, menu.slots.get(i).x - 1, menu.slots.get(i).y - 1, 18, 18)) return i;
        return -1;
    }

    // ------------------------------------------------------------------ dragged here out of another mod's list

    @Override
    public List<Place> places(String id) {
        List<Place> out = new ArrayList<>();
        // Drones carry no fluids
        if (Ways.fluid(id) != null) return out;
        for (int i = 0; i < menu.pictures(); i++) {
            int n = i;
            out.add(new Place(leftPos + menu.slots.get(i).x, topPos + menu.slots.get(i).y, 16, 16, () -> DroneNet.picture(menu, n, id)));
        }
        return out;
    }

    @Override
    public int[] panel() {
        return new int[] {leftPos, topPos, imageWidth, imageHeight};
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int i = picture(mouseX - leftPos, mouseY - topPos);
        ItemStack held = menu.getCarried();
        if (i >= 0 && button == 0 && held.isEmpty() && kind.amounts && menu.slots.get(i).hasItem()) {
            Ui.click();
            choose(i);
            if (amount != null) setFocused(amount);
            return true;
        }
        if (amount != null && !amount.isMouseOver(mouseX, mouseY)) {
            amount.setFocused(false);
            setFocused(null);
        }
        if (i >= 0 && button == 0 && !held.isEmpty()) chosen = -1;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int i = picture(mouseX - leftPos, mouseY - topPos);
        if (i < 0 || !kind.amounts || scrollY == 0 || !menu.slots.get(i).hasItem()) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        int by = Screen.hasControlDown() ? 64 : Screen.hasShiftDown() ? 16 : 1, n = menu.amount(i);
        // From one to a round number, not to one more than that
        int to = scrollY > 0 ? n < by ? by : n + by : n - by;
        DroneNet.amount(menu, i, Mth.clamp(to, 1, MOST));
        if (amount != null) amount.setFocused(false);
        choose(i);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (amount != null && amount.isFocused()) {
            // Typing an amount must not close the screen or drop things, but Escape still does what it does
            if (key == 256) return super.keyPressed(key, scan, modifiers);
            if (key == 257 || key == 335) {
                amount.setFocused(false);
                setFocused(null);
                return true;
            }
            amount.keyPressed(key, scan, modifiers);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }
}
