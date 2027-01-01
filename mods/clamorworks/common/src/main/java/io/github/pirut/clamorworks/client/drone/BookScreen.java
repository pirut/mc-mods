package io.github.pirut.clamorworks.client.drone;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.logic.LibraryScreen;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.plan.PlanContent;
import io.github.pirut.clamorworks.plan.PlanNet;
import io.github.pirut.clamorworks.plan.PlanRef;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** The book of plans in the player's hand: click a page to open the book there, and the book pastes that plan from then on. */
final class BookScreen extends Screen {
    private static final int W = 184, H = 206, COLUMNS = 9, PAGES_Y = 20, LOOSE_Y = 134;

    private int left, top;
    private List<PlanRef> pages = List.of();
    private int page = -1;
    /** Slots of the inventory that hold a written plan. */
    private List<Integer> loose = List.of();
    private Button open, out, remove, text;
    private Component answer = Component.empty();

    BookScreen() {
        super(Txt.of("book.title", "Plan Book"));
    }

    private ItemStack book() {
        ItemStack s = minecraft == null || minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getMainHandItem();
        return s.is(PlanContent.BOOK.get()) ? s : ItemStack.EMPTY;
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        open = button(8, 160, 54, Txt.of("book.open", "Look at"), b -> {
            if (minecraft != null) minecraft.setScreen(new PlanScreen(this));
        });
        out = button(65, 160, 54, Txt.of("book.out", "Copy out"), b -> PlanNet.book("out", 0));
        remove = button(122, 160, 54, Txt.of("book.remove", "Remove"), b -> PlanNet.plain("erase"));
        text = button(8, 181, 62, Txt.of("book.text", "All as text"), b -> {
            String s = PlanClient.text(pages);
            if (s == null || minecraft == null) return;
            minecraft.keyboardHandler.setClipboard(s);
            answer = Txt.of("plan.text_copied", "Copied: %s letters", s.length());
        });
        button(73, 181, 54, Txt.of("book.read", "Read text"), b -> {
            Component said = PlanScreen.paste(this);
            answer = said == null ? Component.empty() : said;
        });
        button(130, 181, 46, Txt.of("library.button", "Library"), b -> {
            if (minecraft != null) minecraft.setScreen(LibraryScreen.of(this, page >= 0 && page < pages.size() ? pages.get(page) : null));
        });
        tick();
    }

    private Button button(int x, int y, int w, Component label, Button.OnPress press) {
        return addRenderableWidget(Button.builder(label, press).bounds(left + x, top + y, w, 18).build());
    }

    @Override
    public void tick() {
        ItemStack b = book();
        if (b.isEmpty() || minecraft == null || minecraft.player == null) {
            onClose();
            return;
        }
        pages = PlanRef.pages(b);
        page = PlanRef.page(b);
        // All of them, so that the text has every plan when it is asked for
        for (PlanRef r : pages) PlanClient.shape(r.id());
        Inventory in = minecraft.player.getInventory();
        List<Integer> found = new ArrayList<>();
        for (int i = 0; i < in.getContainerSize() && found.size() < COLUMNS; i++) {
            ItemStack s = in.getItem(i);
            if (s.is(PlanContent.PLAN.get()) && PlanRef.of(s) != null) found.add(i);
        }
        loose = found;
        open.active = out.active = remove.active = page >= 0 && page < pages.size();
        text.active = !pages.isEmpty();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, W, H);
        PlanRef now = page >= 0 && page < pages.size() ? pages.get(page) : null;
        Ui.text(g, title, 8, 7, Theme.LABEL);
        Component right = !answer.getString().isEmpty() ? answer : now == null ? Component.empty() : name(now);
        Ui.right(g, Component.literal(font.plainSubstrByWidth(right.getString(), W - 24 - font.width(title))), W - 8, 7, Theme.SOFT);
        for (int i = 0; i < PlanRef.BOOK_PAGES; i++) {
            int x = 11 + i % COLUMNS * 18, y = PAGES_Y + i / COLUMNS * 18;
            if (i >= pages.size()) Ui.slot(g, x, y);
            else plate(g, pages.get(i), x, y, i == page);
        }
        Ui.text(g, Txt.of("book.loose", "Plans you carry: click to copy one in"), 8, LOOSE_Y - 14, Theme.SOFT);
        for (int i = 0; i < COLUMNS; i++) {
            int x = 11 + i * 18;
            PlanRef r = i < loose.size() && minecraft != null && minecraft.player != null ? PlanRef.of(minecraft.player.getInventory().getItem(loose.get(i))) : null;
            if (r == null) Ui.slot(g, x, LOOSE_Y);
            else plate(g, r, x, LOOSE_Y, false);
        }
        g.pose().popPose();
    }

    private static void plate(GuiGraphics g, PlanRef r, int x, int y, boolean on) {
        Ui.raised(g, x - 1, y - 1, 18, 18, on ? Theme.COPPER : Theme.PLATE, on ? Theme.COPPER_LIGHT : Theme.PLATE_LIGHT, on ? Theme.COPPER_DARK : Theme.PLATE_DARK);
        Ui.item(g, r.icon().isEmpty() ? new ItemStack(PlanContent.PLAN.get()) : ModItems.stack(r.icon(), 1), x, y);
    }

    private static Component name(PlanRef r) {
        return r.name().isEmpty() ? Txt.of("book.unnamed", "Without a name") : Component.literal(r.name());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        PlanRef r = at(mouseX, mouseY);
        if (r != null) Ui.note(g, List.of(name(r), Txt.of("plan.size", "%s blocks, %s x %s, %s high", r.blocks(), r.sx(), r.sz(), r.sy())), mouseX, mouseY);
    }

    private int cell(double mouseX, double mouseY, int y, int rows) {
        double x = mouseX - left - 10, dy = mouseY - top - y + 1;
        return x < 0 || dy < 0 || x >= COLUMNS * 18 || dy >= rows * 18 ? -1 : (int) dy / 18 * COLUMNS + (int) x / 18;
    }

    @Nullable
    private PlanRef at(double mouseX, double mouseY) {
        int i = cell(mouseX, mouseY, PAGES_Y, PlanRef.BOOK_PAGES / COLUMNS), k = cell(mouseX, mouseY, LOOSE_Y, 1);
        if (i >= 0 && i < pages.size()) return pages.get(i);
        return k >= 0 && k < loose.size() && minecraft != null && minecraft.player != null ? PlanRef.of(minecraft.player.getInventory().getItem(loose.get(k))) : null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int i = cell(mouseX, mouseY, PAGES_Y, PlanRef.BOOK_PAGES / COLUMNS), k = cell(mouseX, mouseY, LOOSE_Y, 1);
        if (i >= 0 && i < pages.size()) {
            Ui.click();
            PlanNet.book("open", i == page ? -1 : i);
            return true;
        }
        if (k >= 0 && k < loose.size()) {
            Ui.click();
            PlanNet.book("add", loose.get(k));
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
