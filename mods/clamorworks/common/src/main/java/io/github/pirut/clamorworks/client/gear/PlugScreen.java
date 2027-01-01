package io.github.pirut.clamorworks.client.gear;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.gear.Plug;
import io.github.pirut.clamorworks.core.gear.PlugGrid;
import io.github.pirut.clamorworks.gear.GearNet;
import io.github.pirut.clamorworks.gear.Plugs;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.lib.Net;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * The cells inside the armour one wears: pieces on the left, the grid of the chosen one in the middle, the plug-ins in the bag below. Click a
 * plug-in and then a cell. The server does the moving; this only shows what it says.
 */
public final class PlugScreen extends Screen {
    private static final int W = 214, H = 178, CELL = 18, GRID_X = 44, GRID_Y = 24, GRID_W = 7 * CELL, GRID_H = 5 * CELL, BAG_Y = 146;

    private int left, top;
    private static PlugGrid.Piece piece = PlugGrid.Piece.CHEST;
    /** What is picked up from the bag, to be put down. Only its kind: the item stays in the bag until the server moves it. */
    private Plug carried;

    public PlugScreen() {
        super(Txt.of("plug.title", "Plug-ins"));
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        // Begin with something that can be filled
        if (size(piece) == null) for (PlugGrid.Piece p : PlugGrid.Piece.values()) if (size(p) != null) piece = p;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static LocalPlayer player() {
        return Minecraft.getInstance().player;
    }

    private static ItemStack worn(PlugGrid.Piece p) {
        Player player = player();
        return player == null ? ItemStack.EMPTY : Plugs.worn(player, p);
    }

    private static int[] size(PlugGrid.Piece p) {
        return Plugs.size(worn(p), p);
    }

    /** One kind of plug-in in the bag. */
    private record Pile(Plug plug, int slot, int count) {}

    private static List<Pile> piles() {
        List<Pile> out = new ArrayList<>();
        NonNullList<ItemStack> bag = player().getInventory().items;
        for (Plug p : Plug.values()) {
            int n = 0, slot = -1;
            for (int i = 0; i < bag.size(); i++) {
                if (Plugs.plug(bag.get(i)) != p) continue;
                n += bag.get(i).getCount();
                if (slot < 0) slot = i;
            }
            if (n > 0) out.add(new Pile(p, slot, n));
        }
        return out;
    }

    /** Where the grid begins: it stands in the middle of its tray. */
    private static int gridX(int[] size) {
        return GRID_X + (GRID_W - size[0] * CELL) / 2;
    }

    private static int gridY(int[] size) {
        return GRID_Y + (GRID_H - size[1] * CELL) / 2;
    }

    @Override
    public void tick() {
        if (player() == null || !player().isAlive()) onClose();
        if (carried != null && piles().stream().noneMatch(p -> p.plug == carried)) carried = null;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, W, H);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        if (player() == null) return;
        int mx = mouseX - left, my = mouseY - top;
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        g.drawString(font, title, 8, 7, Theme.LABEL, false);

        for (PlugGrid.Piece p : PlugGrid.Piece.values()) {
            int y = GRID_Y + p.ordinal() * 23;
            boolean on = p == piece, can = size(p) != null;
            Ui.raised(g, 9, y, on ? 28 : 24, 21, on ? Theme.PLATE_LIGHT : can ? Theme.PLATE : Theme.DIM, on ? Theme.WHITE : can ? Theme.PLATE_LIGHT : Theme.DIM_LIGHT,
                    can ? Theme.PLATE_DARK : Theme.DIM_DARK);
            if (!worn(p).isEmpty()) g.renderItem(worn(p), 13, y + 2);
        }

        Ui.sunken(g, GRID_X - 2, GRID_Y - 2, GRID_W + 4, GRID_H + 4, Theme.PLATE);
        List<Component> tip = new ArrayList<>();
        int[] size = size(piece);
        if (size == null) {
            Component line = Txt.of("plug.no_armour", "Wear armour here first");
            g.drawString(font, line, GRID_X + (GRID_W - font.width(line)) / 2, GRID_Y + GRID_H / 2 - 4, Theme.SOFT, false);
        } else {
            grid(g, size, mx, my, tip);
        }

        gauges(g);
        Ui.groove(g, 8, BAG_Y - 15, W - 16);
        g.drawString(font, Txt.of("plug.bag", "In your bag"), 8, BAG_Y - 11, Theme.LABEL, false);
        List<Pile> piles = piles();
        for (int i = 0; i < 11; i++) {
            int x = 9 + i * CELL;
            Ui.slot(g, x, BAG_Y + 1);
            if (i >= piles.size()) continue;
            Pile p = piles.get(i);
            ItemStack s = new ItemStack(item(p.plug).getItem(), p.count);
            g.renderItem(s, x, BAG_Y + 1);
            g.renderItemDecorations(font, s, x, BAG_Y + 1);
            if (p.plug == carried) Ui.outline(g, x - 1, BAG_Y, 18, 18, Theme.COPPER);
            if (mx >= x - 1 && mx < x + 17 && my >= BAG_Y && my < BAG_Y + 18) {
                Ui.fill(g, x, BAG_Y + 1, 16, 16, 0x60FFFFFF);
                about(p.plug, tip);
                tip.add(Txt.of("plug.pick", "Click, then click a cell").withStyle(ChatFormatting.DARK_GRAY));
            }
        }
        g.pose().popPose();
        if (!tip.isEmpty()) g.renderComponentTooltip(font, tip, mouseX, mouseY);
    }

    private void grid(GuiGraphics g, int[] size, int mx, int my, List<Component> tip) {
        PlugGrid grid = Plugs.grid(worn(piece));
        int gx = gridX(size), gy = gridY(size);
        for (int x = 0; x < size[0]; x++) for (int y = 0; y < size[1]; y++) Ui.sunken(g, gx + x * CELL, gy + y * CELL, CELL, CELL, Theme.SLOT);
        for (PlugGrid.Spot s : grid.spots()) plate(g, s.plug(), gx + s.x() * CELL, gy + s.y() * CELL, s.on() ? 1 : 0.4f);
        int cx = Math.floorDiv(mx - gx, CELL), cy = Math.floorDiv(my - gy, CELL);
        if (cx < 0 || cy < 0 || cx >= size[0] || cy >= size[1]) return;
        if (carried != null) {
            int[] at = corner(carried, cx, cy, size);
            boolean fits = grid.fits(carried, at[0], at[1], size[0], size[1]);
            if (fits) plate(g, carried, gx + at[0] * CELL, gy + at[1] * CELL, 0.75f);
            Ui.fill(g, gx + at[0] * CELL + 1, gy + at[1] * CELL + 1, carried.w * CELL - 2, carried.h * CELL - 2, fits ? 0x4060C060 : 0x70C04030);
            return;
        }
        int i = grid.at(cx, cy);
        if (i < 0) return;
        PlugGrid.Spot s = grid.spots().get(i);
        Ui.outline(g, gx + s.x() * CELL, gy + s.y() * CELL, s.plug().w * CELL, s.plug().h * CELL, Theme.WHITE);
        about(s.plug(), tip);
        if (!s.on()) tip.add(Txt.of("plug.off", "Switched off").withStyle(ChatFormatting.RED));
        tip.add(Txt.of("plug.take", "Click to take it out").withStyle(ChatFormatting.DARK_GRAY));
        if (s.plug().hasSwitch()) tip.add(Txt.of("plug.flip", "Right click to switch it").withStyle(ChatFormatting.DARK_GRAY));
    }

    /** The cell for a plug's corner so that it lies under the mouse and, if it can, inside the grid. */
    private static int[] corner(Plug p, int cx, int cy, int[] size) {
        return new int[]{Math.max(0, Math.min(cx, size[0] - p.w)), Math.max(0, Math.min(cy, size[1] - p.h))};
    }

    /** A plug-in lying in its cells: an iron plate as large as they are, with its icon in the middle. {@code lit} below 1: off. */
    private static void plate(GuiGraphics g, Plug p, int x, int y, float lit) {
        int w = p.w * CELL, h = p.h * CELL;
        Ui.raised(g, x + 1, y + 1, w - 2, h - 2, lit >= 0.7f ? Theme.STONE : Theme.DIM, lit >= 0.7f ? Theme.STONE_LIGHT : Theme.DIM_LIGHT, lit >= 0.7f ? Theme.STONE_DARK : Theme.DIM_DARK);
        for (int i = 0; i < p.w; i++) Ui.fill(g, x + i * CELL + 6, y + h - 3, 6, 2, Theme.COPPER);
        g.renderItem(item(p), x + (w - 16) / 2, y + (h - 16) / 2);
        if (lit < 0.7f) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            Ui.fill(g, x + 2, y + 2, w - 4, h - 4, Theme.DIM_VEIL);
            g.pose().popPose();
        }
    }

    private void gauges(GuiGraphics g) {
        int x = GRID_X + GRID_W + 8, w = W - x - 9;
        gauge(g, Txt.of("plug.charge", "Charge"), x, GRID_Y, w, GearHud.charge(), GearHud.holds(), String.valueOf(GearHud.charge()), Theme.FIRE);
        gauge(g, Txt.of("plug.shield", "Shield"), x, GRID_Y + 42, w, GearHud.shield(), GearHud.full(), String.valueOf(GearHud.shield() / 10), 0xFF6FB6E0);
    }

    private void gauge(GuiGraphics g, Component name, int x, int y, int w, int now, int most, String text, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        // The column is narrow
        float k = Math.min(1, w / (float) font.width(name));
        g.pose().scale(k, k, 1);
        g.drawString(font, name, 0, 0, Theme.SOFT, false);
        g.pose().popPose();
        g.drawString(font, text, x, y + 10, Theme.LABEL, false);
        Ui.gauge(g, x, y + 20, w, 8, most <= 0 ? 0 : now / (float) most, color);
    }

    private static ItemStack item(Plug p) {
        return ModItems.stack("clamorworks:" + p.id, 1);
    }

    private static void about(Plug p, List<Component> tip) {
        ItemStack s = item(p);
        tip.add(s.getHoverName());
        Txt.tip(s.getItem().getDescriptionId(), tip);
    }

    // ------------------------------------------------------------------ clicking

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (player() == null) return false;
        double mx = mouseX - left, my = mouseY - top;
        for (PlugGrid.Piece p : PlugGrid.Piece.values()) {
            int y = GRID_Y + p.ordinal() * 23;
            if (mx < 9 || mx >= 37 || my < y || my >= y + 21) continue;
            piece = p;
            Ui.click();
            return true;
        }
        List<Pile> piles = piles();
        int i = (int) Math.floor((mx - 8) / CELL);
        if (my >= BAG_Y && my < BAG_Y + 18 && i >= 0 && i < 11) {
            carried = i < piles.size() && piles.get(i).plug != carried ? piles.get(i).plug : null;
            Ui.click();
            return true;
        }
        int[] size = size(piece);
        if (size != null) {
            int cx = (int) Math.floor((mx - gridX(size)) / CELL), cy = (int) Math.floor((my - gridY(size)) / CELL);
            if (cx >= 0 && cy >= 0 && cx < size[0] && cy < size[1]) {
                grid(cx, cy, size, button, piles);
                return true;
            }
        }
        carried = null;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void grid(int cx, int cy, int[] size, int button, List<Pile> piles) {
        PlugGrid grid = Plugs.grid(worn(piece));
        if (carried != null && button == 0) {
            int[] at = corner(carried, cx, cy, size);
            if (!grid.fits(carried, at[0], at[1], size[0], size[1])) return;
            for (Pile p : piles) {
                if (p.plug != carried) continue;
                CompoundTag t = ask("put", at[0], at[1]);
                t.putInt("slot", p.slot);
                Net.sendToServer(GearNet.PLUG, t);
                if (p.count <= 1 || !hasShiftDown()) carried = null;
                return;
            }
            return;
        }
        carried = null;
        if (grid.at(cx, cy) >= 0) Net.sendToServer(GearNet.PLUG, ask(button == 1 ? "flip" : "take", cx, cy));
    }

    private static CompoundTag ask(String op, int x, int y) {
        CompoundTag t = new CompoundTag();
        t.putString("op", op);
        t.putInt("piece", piece.ordinal());
        t.putInt("x", x);
        t.putInt("y", y);
        return t;
    }

    /** The key that opened it closes it, and so does the inventory key. */
    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (io.github.pirut.clamorworks.client.GearClient.PLUGS.matches(key, scan) || minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }
}
