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
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/** The loom: every tech as a small plate that turns to copper as it is worked out, tied to the ones it needs by thread. Opened from a reckoner, whose menu stays open behind it. */
public final class LoomScreen extends Screen {
    /** The game's own deepslate tiles, darkened, behind the plates. */
    private static final ResourceLocation GROUND = ResourceLocation.withDefaultNamespace("textures/block/deepslate_tiles.png");
    private static final int GROUND_SHADE = 0x78000000, THREAD_EDGE = 0xFF17171A;
    /** The board's corner in the panel. */
    private static final int FIELD_X = 8, FIELD_Y = 19;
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
    private Button start;
    private int ticks;

    LoomScreen(Screen back, MachineMenu menu) {
        super(Txt.of("screen.loom", "Research"));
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
        start = addRenderableWidget(Button.builder(Component.empty(), b -> {
            if (ready(ClientTech.research())) MachineNet.startTech(menu, picked.id());
        }).bounds(left + w - 75, top + h - 25, 67, 18).build());
        refresh();
        if (!placed) {
            placed = true;
            centre(picked);
            camX = goalX;
            camY = goalY;
            easing = false;
        }
        hold();
    }

    /** Whether the picked tech can be started now. */
    private boolean ready(Research r) {
        return r.canStart(picked.id()) && !picked.id().equals(r.current);
    }

    private void refresh() {
        Research r = ClientTech.research();
        start.active = ready(r);
        start.setMessage(r.has(picked.id()) ? Txt.of("loom.done", "Done") : picked.id().equals(r.current) ? Txt.of("loom.working", "Working")
                : start.active ? Txt.of("loom.start", "Start") : Txt.of("loom.locked", "Locked"));
    }

    private int fieldW() {
        return w - 16;
    }

    private int fieldH() {
        return h - 90;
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
        ticks++;
        refresh();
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
        Ui.sunken(g, FIELD_X - 1, FIELD_Y - 1, fieldW() + 2, fieldH() + 2, Theme.WELL);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        Research r = ClientTech.research();
        int mx = mouseX - left, my = mouseY - top;
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.text(g, title, 8, 7, Theme.LABEL);
        Tech now = r.current == null ? null : TechTree.byId(r.current);
        if (now != null) Ui.right(g, Component.literal(now.name() + " " + Mth.floor(r.fraction() * 100) + "%"), w - 8, 7, Theme.LABEL);
        List<Component> note = footer(g, r, mx, my);

        g.enableScissor(left + FIELD_X, top + FIELD_Y, left + FIELD_X + fieldW(), top + FIELD_Y + fieldH());
        int cx = Mth.floor(camX), cy = Mth.floor(camY);
        for (int x = -Math.floorMod(cx, 16); x < fieldW(); x += 16) {
            for (int y = -Math.floorMod(cy, 16); y < fieldH(); y += 16) g.blit(GROUND, FIELD_X + x, FIELD_Y + y, 0, 0, 16, 16, 16, 16);
        }
        Ui.fill(g, FIELD_X, FIELD_Y, fieldW(), fieldH(), GROUND_SHADE);
        g.pose().translate(FIELD_X - cx, FIELD_Y - cy, 0);
        threads(g, r);
        for (Tech t : TechTree.all()) card(g, r, t);
        g.disableScissor();
        g.pose().popPose();

        if (note != null) Ui.note(g, note, mouseX, mouseY);
        Tech hot = at(mouseX, mouseY);
        if (hot != null && hot != picked && !dragging) Ui.note(g, List.of(Component.literal(hot.name())), mouseX, mouseY);
    }

    /** The picked tech in words, and what the pointer should say about it (or null). */
    private List<Component> footer(GuiGraphics g, Research r, int mx, int my) {
        Ui.text(g, picked.name(), 8, h - 60, Theme.LABEL);
        List<FormattedCharSequence> blurb = font.split(FormattedText.of(picked.blurb()), w - 16);
        for (int i = 0; i < Math.min(2, blurb.size()); i++) g.drawString(font, blurb.get(i), 8, h - 48 + 10 * i, Theme.SOFT, false);
        int x = 8;
        List<Component> note = null;
        for (Map.Entry<String, Integer> e : picked.cards().entrySet()) {
            ItemStack card = ModItems.stack(e.getKey(), 1);
            Ui.item(g, card, x, h - 24);
            if (e.getValue() > 1) Ui.count(g, String.valueOf(e.getValue()), x, h - 24, Theme.WHITE);
            if (Ui.in(mx, my, x, h - 24, 18, 18)) note = List.of(card.getHoverName());
            x += 18;
        }
        Ui.text(g, "x " + picked.units(), x + 4, h - 20, Theme.LABEL);
        if (note == null && Ui.in(mx, my, 8, h - 62, w - 92, 36)) note = unlocks();
        if (note == null && !r.has(picked.id()) && !ready(r) && Ui.in(mx, my, w - 75, h - 25, 67, 18)) note = missing(r);
        return note == null || note.isEmpty() ? null : note;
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
     * Copper where both ends are done, light stone where only the needed one is, dark where neither. Uprights pass over
     * the level runs, and those of different rows keep to tracks of their own.
     */
    private void threads(GuiGraphics g, Research r) {
        for (int pass = 0; pass < 6; pass++) {
            int kind = pass % 3;
            boolean upright = pass >= 3;
            for (Tech t : TechTree.all()) {
                for (String id : t.needs()) {
                    Tech from = TechTree.byId(id);
                    if (from == null || (r.has(t.id()) ? 2 : r.has(id) ? 1 : 0) != kind) continue;
                    int color = kind == 2 ? Theme.COPPER : kind == 1 ? Theme.PLATE_LIGHT : Theme.DIM_LIGHT;
                    int x0 = cardX(from) + CARD_W, y0 = cardY(from) + CARD_H / 2 - 1, x1 = cardX(t), y1 = cardY(t) + CARD_H / 2 - 1;
                    int mid = x1 - 5 - 3 * (t.y() % 4);
                    if (!upright) {
                        run(g, x0, y0, mid + 2 - x0, 2, color);
                        run(g, mid, y1, x1 - mid, 2, color);
                    } else if (y0 != y1) {
                        int high = Math.min(y0, y1), tall = Math.abs(y1 - y0) + 2;
                        run(g, mid, high, 2, tall, color);
                        // Open the corners the edge has closed
                        Ui.fill(g, mid - 1, y0, 1, 2, color);
                        Ui.fill(g, mid + 2, y1, 1, 2, color);
                    }
                }
            }
        }
    }

    /** A stretch of thread with a dark edge. */
    private static void run(GuiGraphics g, int x, int y, int w, int h, int color) {
        Ui.fill(g, x - 1, y - 1, w + 2, h + 2, THREAD_EDGE);
        Ui.fill(g, x, y, w, h, color);
    }

    private void card(GuiGraphics g, Research r, Tech t) {
        int x = cardX(t), y = cardY(t);
        if (x + CARD_W + 4 < camX || x - 4 > camX + fieldW() || y + CARD_H + 4 < camY || y - 4 > camY + fieldH()) return;
        boolean done = r.has(t.id()), working = t.id().equals(r.current), ready = !done && !working && r.canStart(t.id());
        boolean open = done || working || ready;
        Ui.outline(g, x - 1, y - 1, CARD_W + 2, CARD_H + 2, t == picked ? Theme.WHITE : THREAD_EDGE);
        if (t == picked) Ui.outline(g, x - 2, y - 2, CARD_W + 4, CARD_H + 4, Theme.WHITE);
        double progress = done ? 1 : working ? r.fraction() : 0;
        if (done) Ui.raised(g, x, y, CARD_W, CARD_H, Theme.COPPER, Theme.COPPER_LIGHT, Theme.COPPER_DARK);
        else if (open) Ui.raised(g, x, y, CARD_W, CARD_H, Theme.PLATE, Theme.PLATE_LIGHT, Theme.PLATE_DARK);
        else Ui.raised(g, x, y, CARD_W, CARD_H, Theme.DIM, Theme.DIM_LIGHT, Theme.DIM_DARK);
        if (working) {
            // Copper creeps over the plate from the left, its front glowing now and then
            int lit = Mth.clamp((int) Math.round(CARD_W * progress), 2, CARD_W - 2);
            Ui.raised(g, x, y, lit, CARD_H, Theme.COPPER, Theme.COPPER_LIGHT, Theme.COPPER_DARK);
            Ui.fill(g, x + lit - 1, y + 1, 1, CARD_H - 2, ticks / 10 % 2 == 0 ? Theme.FIRE_CORE : Theme.FIRE);
        }
        Ui.sunken(g, x + 4, y + 5, 18, 18, open ? Theme.SLOT : Theme.DIM_DARK);
        ItemStack icon = ModItems.stack(t.icon(), 1);
        if (open) Ui.item(g, icon, x + 5, y + 6);
        else Ui.faint(g, icon, x + 5, y + 6, Theme.DIM_VEIL);
        if (!open) return;
        // The holes: each tech has its own pattern, punched column by column as the work goes on
        int pattern = t.id().hashCode() * 0x9E3779B1;
        for (int c = 0; c < 6; c++) {
            for (int row = 0; row < 5; row++) {
                if ((pattern >>> c * 5 + row & 1) == 0) continue;
                int hx = x + 25 + c * 3, hy = y + 5 + row * 4;
                if (progress >= (c + 1) / 6.0) Ui.fill(g, hx, hy, 2, 3, Theme.WELL);
                else Ui.fill(g, hx, hy + 1, 2, 1, Theme.PLATE_DARK);
            }
        }
    }

    // ------------------------------------------------------------------ input

    private boolean inField(double mouseX, double mouseY) {
        return Ui.in(mouseX - left, mouseY - top, FIELD_X, FIELD_Y, fieldW(), fieldH());
    }

    /** The card at a point of the screen, or null. */
    private Tech at(double mouseX, double mouseY) {
        if (!inField(mouseX, mouseY)) return null;
        double x = mouseX - left - FIELD_X + Mth.floor(camX), y = mouseY - top - FIELD_Y + Mth.floor(camY);
        for (Tech t : TechTree.all()) if (Ui.in(x, y, cardX(t) - 2, cardY(t) - 2, CARD_W + 4, CARD_H + 4)) return t;
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || !inField(mouseX, mouseY)) return super.mouseClicked(mouseX, mouseY, button);
        dragging = true;
        dragged = 0;
        easing = false;
        return true;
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
            refresh();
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
