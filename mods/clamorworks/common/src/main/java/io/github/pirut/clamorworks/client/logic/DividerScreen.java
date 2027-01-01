package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.logic.LogicNet;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Spot;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** A belt divider's choices: an item that goes one way only, the way out that is served first and the way in that is let through first. */
final class DividerScreen extends Screen {
    private static final int W = 176, H = 116;
    private static final int FILTER_X = 9, FILTER_Y = 30;

    private final CompoundTag tag;
    private ItemStack filter;
    private int out, sort, in, left, top;

    DividerScreen(CompoundTag tag, ItemStack filter) {
        super(Txt.of("divider.title", "Belt Divider"));
        this.tag = tag;
        this.filter = filter;
        out = tag.getByte("out");
        sort = tag.getByte("sort");
        in = tag.getByte("in");
    }

    private void send() {
        CompoundTag t = new CompoundTag();
        Spot.put(t, "pos", Spot.get(tag, "pos"));
        if (!filter.isEmpty()) t.put("filter", filter.save(minecraft.level.registryAccess()));
        t.putByte("out", (byte) out);
        t.putByte("sort", (byte) sort);
        t.putByte("in", (byte) in);
        LogicNet.setDivider(t);
    }

    private static Component way(int k, boolean coming) {
        return switch (k) {
            case 0 -> coming ? Txt.of("way.behind", "Behind") : Txt.of("way.front", "Front");
            case 1 -> Txt.of("way.left", "Left");
            case 2 -> Txt.of("way.right", "Right");
            default -> Txt.of("way.turns", "In turn");
        };
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        for (int k = 0; k < 3; k++) {
            int way = k;
            choice(56 + 38 * k, 30, 36, way(k, false), sort == k, () -> sort = way).active = !filter.isEmpty() && sort != k;
        }
        for (int k = -1; k < 3; k++) {
            int way = k;
            choice(8 + 41 * (k + 1), 62, 39, way(k, false), out == k, () -> out = way);
            choice(8 + 41 * (k + 1), 92, 39, way(k, true), in == k, () -> in = way);
        }
    }

    private Button choice(int x, int y, int w, Component label, boolean chosen, Runnable press) {
        Button b = addRenderableWidget(Button.builder(label, p -> {
            press.run();
            send();
            clearWidgets();
            init();
        }).bounds(left + x, top + y, w, 16).build());
        b.active = !chosen;
        return b;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, W, H);
        Ui.text(g, title, 8, 7, Theme.LABEL);
        Ui.text(g, Txt.of("divider.only", "This item only goes"), 8, 19, Theme.SOFT);
        Ui.slot(g, FILTER_X, FILTER_Y);
        Ui.item(g, filter, FILTER_X, FILTER_Y);
        Ui.arrow(g, 31, 38, 20, 0);
        Ui.text(g, Txt.of("divider.out", "Way out to fill first"), 8, 51, Theme.SOFT);
        Ui.text(g, Txt.of("divider.in", "Way in to empty first"), 8, 81, Theme.SOFT);
        g.pose().popPose();
    }

    private boolean onFilter(double x, double y) {
        return Ui.in(x - left, y - top, FILTER_X - 1, FILTER_Y - 1, 18, 18);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        if (onFilter(mouseX, mouseY)) {
            Ui.note(g, filter.isEmpty() ? List.of(Txt.of("divider.hint", "Click to choose an item")) : List.of(filter.getHoverName(), Txt.of("divider.hint_clear", "Right-click to clear")), mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (!onFilter(x, y)) return super.mouseClicked(x, y, button);
        Ui.click();
        if (button == 1) {
            filter = ItemStack.EMPTY;
            send();
            clearWidgets();
            init();
        } else {
            minecraft.setScreen(new PickScreen(this, Txt.of("divider.pick", "Which item?"), PickScreen.ITEMS | PickScreen.NOTHING,
                    filter.isEmpty() ? null : Term.of(ModItems.id(filter)), List.of(), t -> {
                filter = t == null ? ItemStack.EMPTY : ModItems.stack(t.signal(), 1);
                send();
            }));
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (super.keyPressed(key, scan, modifiers)) return true;
        if (!minecraft.options.keyInventory.matches(key, scan)) return false;
        onClose();
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
