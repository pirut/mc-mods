package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.MachineNet;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/** The loom: every tech as a punch card, tied to the ones it needs by thread. Opened from a reckoner, whose menu stays open behind it. */
public final class LoomScreen extends Screen {
    private static final int CARD_W = 44, CARD_H = 28, STEP_X = 60, STEP_Y = 40, MARGIN = 12;

    private final Screen back;
    private final MachineMenu menu;
    /** The panel's corner and size. */
    private int left, top, w, h;
    /** The field's point at its top left corner. */
    private double camX, camY;
    /** Where it is easing to, if it is. */
    private double goalX, goalY;
    private boolean easing, placed;
    private boolean dragging;
    private double dragged;
    private Tech picked;

    LoomScreen(Screen back, MachineMenu menu) {
        super(Txt.of("screen.loom", "Loom"));
        this.back = back;
        this.menu = menu;
        Research r = ClientTech.research();
        picked = r.current == null ? null : TechTree.byId(r.current);
        if (picked == null) {
            for (Tech t : TechTree.all()) {
                if (!r.canStart(t.id())) continue;
                picked = t;
                break;
            }
        }
        if (picked == null) picked = TechTree.all().get(0);
    }

    @Override
    protected void init() {
        w = Mth.clamp(width - 16, 176, 400);
        h = Mth.clamp(height - 16, 200, 260);
        left = (width - w) / 2;
        top = (height - h) / 2;
        if (!placed) {
            placed = true;
            centre(picked);
            camX = goalX;
            camY = goalY;
            easing = false;
        }
        hold();
    }

    private int fieldW() {
        return w - 2;
    }

    private int fieldH() {
        return h - 88;
    }

    private static int cardX(Tech t) {
        return MARGIN + STEP_X * t.x();
    }

    private static int cardY(Tech t) {
        return MARGIN + STEP_Y * t.y();
    }

    private void centre(Tech t) {
        goalX = cardX(t) + CARD_W / 2.0 - fieldW() / 2.0;
        goalY = cardY(t) + CARD_H / 2.0 - fieldH() / 2.0;
        easing = true;
    }

    /** Keeps the cards in reach. */
    private void hold() {
        int right = 0, bottom = 0;
        for (Tech t : TechTree.all()) {
            right = Math.max(right, cardX(t) + CARD_W + MARGIN);
            bottom = Math.max(bottom, cardY(t) + CARD_H + MARGIN);
        }
        // A board smaller than the field sits in its middle
        camX = right <= fieldW() ? (right - fieldW()) / 2.0 : Mth.clamp(camX, 0, right - fieldW());
        camY = bottom <= fieldH() ? (bottom - fieldH()) / 2.0 : Mth.clamp(camY, 0, bottom - fieldH());
    }

    @Override
    public void tick() {
        if (!easing) return;
        double x = camX, y = camY;
        camX += (goalX - camX) * 0.25;
        camY += (goalY - camY) * 0.25;
        hold();
        if (Math.abs(camX - x) < 0.2 && Math.abs(camY - y) < 0.2) easing = false;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, w, h);
        Ui.fill(g, 0, h - 69, w, 1, Theme.INK);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        Research r = ClientTech.research();
        int mx = mouseX - left, my = mouseY - top;
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.text(g, title, 8, 7, Theme.INK);
        Tech now = r.current == null ? null : TechTree.byId(r.current);
        if (now != null) Ui.right(g, Component.literal(now.name() + " " + Mth.floor(r.fraction() * 100) + "%"), w - 8, 7, Theme.INK);
        footer(g, r, mx, my);

        g.enableScissor(left + 1, top + 19, left + 1 + fieldW(), top + 19 + fieldH());
        g.pose().translate(1 - Mth.floor(camX), 19 - Mth.floor(camY), 0);
        threads(g, r);
        for (Tech t : TechTree.all()) card(g, r, t);
        g.disableScissor();
        g.pose().popPose();

        Tech hot = at(mouseX, mouseY);
        if (hot != null && hot != picked && !dragging) Ui.note(g, List.of(Component.literal(hot.name())), mouseX, mouseY);
    }

    private void footer(GuiGraphics g, Research r, int mx, int my) {
        Ui.text(g, picked.name(), 8, h - 60, Theme.INK);
        List<FormattedCharSequence> blurb = font.split(FormattedText.of(picked.blurb()), w - 16);
        for (int i = 0; i < Math.min(2, blurb.size()); i++) g.drawString(font, blurb.get(i), 8, h - 48 + 10 * i, Theme.MID, false);
        int x = 8;
        List<Component> note = null;
        for (Map.Entry<String, Integer> e : picked.cards().entrySet()) {
            ItemStack card = ModItems.stack(e.getKey(), 1);
            Ui.item(g, card, x, h - 24);
            if (e.getValue() > 1) Ui.count(g, String.valueOf(e.getValue()), x, h - 24, Theme.INK);
            if (Ui.in(mx, my, x, h - 24, 18, 18)) note = List.of(card.getHoverName());
            x += 18;
        }
        Ui.text(g, "x " + picked.units(), x + 4, h - 20, Theme.INK);
        if (note == null && Ui.in(mx, my, 8, h - 62, w - 92, 36)) note = unlocks();
        boolean on = r.canStart(picked.id()) && !picked.id().equals(r.current);
        Component label = r.has(picked.id()) ? Txt.of("loom.done", "Done") : picked.id().equals(r.current) ? Txt.of("loom.working", "Working")
                : on ? Txt.of("loom.start", "Start") : Txt.of("loom.locked", "Locked");
        Ui.button(g, label, w - 75, h - 24, 67, on, onButton(mx, my));
        if (note == null && !on && !r.has(picked.id()) && onButton(mx, my)) note = missing(r);
        if (note == null) return;
        // The note wants screen coordinates
        g.pose().pushPose();
        g.pose().translate(-left, -top, 0);
        Ui.note(g, note, mx + left, my + top);
        g.pose().popPose();
    }

    /** What the picked tech brings. */
    private List<Component> unlocks() {
        List<Component> out = new ArrayList<>();
        for (Recipe r : Recipes.unlockedBy(picked.id())) out.add(Words.made(r));
        picked.bonus().forEach((key, by) -> {
            Component what = switch (key) {
                case TechTree.ARM_SPEED -> Txt.of("bonus.arm_speed", "arm speed");
                case TechTree.BORE_YIELD -> Txt.of("bonus.bore_yield", "drill yield");
                case TechTree.TURRET_DAMAGE -> Txt.of("bonus.turret_damage", "turret damage");
                case TechTree.FELT -> Txt.of("bonus.felt", "felt");
                default -> Component.literal(key);
            };
            MutableComponent line = Component.literal("+" + Math.round(by * 100) + "% ");
            out.add(line.append(what));
        });
        return out;
    }

    private List<Component> missing(Research r) {
        List<Component> out = new ArrayList<>();
        for (String id : picked.needs()) {
            Tech t = TechTree.byId(id);
            if (t != null && !r.has(id)) out.add(Txt.of("recipe.needs_tech", "Needs %s", t.name()));
        }
        return out;
    }

    /**
     * Ink where the needed card is done, grey where not. Uprights pass over the level runs with a gap on both sides, and
     * those of different rows keep to tracks of their own.
     */
    private void threads(GuiGraphics g, Research r) {
        for (int pass = 0; pass < 4; pass++) {
            boolean ink = pass % 2 == 1, upright = pass >= 2;
            for (Tech t : TechTree.all()) {
                for (String id : t.needs()) {
                    Tech from = TechTree.byId(id);
                    if (from == null || r.has(id) != ink) continue;
                    int color = ink ? Theme.INK : Theme.GREY, thick = r.has(t.id()) && ink ? 2 : 1;
                    int x0 = cardX(from) + CARD_W, y0 = cardY(from) + CARD_H / 2, x1 = cardX(t), y1 = cardY(t) + CARD_H / 2;
                    int mid = x1 - 4 - 3 * (t.y() % 4);
                    if (!upright) {
                        Ui.fill(g, x0, y0, mid - x0 + thick, thick, color);
                        Ui.fill(g, mid, y1, x1 - mid, thick, color);
                    } else if (y0 != y1) {
                        int high = Math.min(y0, y1), tall = Math.abs(y1 - y0) + thick;
                        Ui.fill(g, mid - 1, high, thick + 2, tall, Theme.PAPER);
                        Ui.fill(g, mid, high, thick, tall, color);
                        // Close the corners the gap has cut open
                        Ui.fill(g, mid - 2, y0, 2, thick, color);
                        Ui.fill(g, mid + thick, y1, 2, thick, color);
                    }
                }
            }
        }
    }

    private void card(GuiGraphics g, Research r, Tech t) {
        int x = cardX(t), y = cardY(t);
        if (x + CARD_W + 4 < camX || x - 4 > camX + fieldW() || y + CARD_H + 4 < camY || y - 4 > camY + fieldH()) return;
        boolean done = r.has(t.id()), working = t.id().equals(r.current), ready = !done && !working && r.canStart(t.id());
        if (t == picked) Ui.outline(g, x - 3, y - 3, CARD_W + 6, CARD_H + 6, Theme.INK);
        Ui.fill(g, x, y, CARD_W, CARD_H, done ? Theme.INK : working ? Theme.SIGNAL : Theme.PAPER);
        if (!done && !working) Ui.outline(g, x, y, CARD_W, CARD_H, ready ? Theme.INK : Theme.GREY);
        if (done || working) Ui.fill(g, x + 4, y + 5, 18, 18, Theme.PAPER);
        ItemStack icon = ModItems.stack(t.icon(), 1);
        if (done || working || ready) Ui.item(g, icon, x + 5, y + 6);
        else Ui.faint(g, icon, x + 5, y + 6, Theme.THIN_VEIL);
        if (!done && !working && !ready) return;
        // The holes: each tech has its own pattern, punched column by column as the work goes on
        int pattern = t.id().hashCode() * 0x9E3779B1;
        double progress = done ? 1 : working ? r.fraction() : 0;
        for (int c = 0; c < 6; c++) {
            for (int row = 0; row < 5; row++) {
                if ((pattern >>> c * 5 + row & 1) == 0) continue;
                int hx = x + 25 + c * 3, hy = y + 5 + row * 4;
                if (ready) Ui.fill(g, hx, hy + 1, 2, 1, Theme.GREY);
                else if (progress >= (c + 1) / 6.0) Ui.fill(g, hx, hy, 2, 3, Theme.PAPER);
                else Ui.fill(g, hx, hy + 1, 2, 1, Theme.PAPER);
            }
        }
    }

    // ------------------------------------------------------------------ input

    private boolean inField(double mouseX, double mouseY) {
        return Ui.in(mouseX - left, mouseY - top, 1, 19, fieldW(), fieldH());
    }

    private boolean onButton(double mx, double my) {
        return Ui.in(mx, my, w - 75, h - 24, 67, 16);
    }

    /** The card at a point of the screen, or null. */
    private Tech at(double mouseX, double mouseY) {
        if (!inField(mouseX, mouseY)) return null;
        double x = mouseX - left - 1 + Mth.floor(camX), y = mouseY - top - 19 + Mth.floor(camY);
        for (Tech t : TechTree.all()) if (Ui.in(x, y, cardX(t) - 2, cardY(t) - 2, CARD_W + 4, CARD_H + 4)) return t;
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        if (inField(mouseX, mouseY)) {
            dragging = true;
            dragged = 0;
            easing = false;
            return true;
        }
        Research r = ClientTech.research();
        if (onButton(mouseX - left, mouseY - top) && r.canStart(picked.id()) && !picked.id().equals(r.current)) {
            MachineNet.startTech(menu, picked.id());
            Ui.click();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (!dragging || button != 0) return super.mouseDragged(mouseX, mouseY, button, dx, dy);
        dragged += Math.abs(dx) + Math.abs(dy);
        camX -= dx;
        camY -= dy;
        hold();
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!dragging || button != 0) return super.mouseReleased(mouseX, mouseY, button);
        dragging = false;
        Tech t = dragged < 4 ? at(mouseX, mouseY) : null;
        if (t != null) {
            if (t != picked) Ui.click();
            picked = t;
            centre(t);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!inField(mouseX, mouseY)) return false;
        easing = false;
        // The board is wider than it is high: the wheel goes along it, shift goes up and down
        if (hasShiftDown()) camY -= scrollY * 20;
        else camX -= scrollY * 30;
        camX -= scrollX * 30;
        hold();
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
