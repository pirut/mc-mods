package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pirut.microcosm.FieldJournal;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.SailProgress;
import io.github.pirut.microcosm.net.JournalPayload;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/** A read-only spread. Each row of the landscape atlas is one chapter, in journal bit order. */
public final class JournalScreen extends Screen {
    private static final ResourceLocation BINDING = Microcosm.id("textures/gui/journal/binding.png");
    private static final ResourceLocation LANDSCAPES = Microcosm.id("textures/gui/journal/landscapes.png");
    private static final ResourceLocation GEAR = Microcosm.id("textures/gui/journal/gear.png");
    private static final int WIDTH = 312, HEIGHT = 176, ROWS = 4, CHAPTERS = 8, SIZE = ROWS * CHAPTERS;
    private static final int INK = 0xff39222a, RUST = 0xff80351d, GREEN = 0xff13544b;
    private static final int PREVIOUS = CHAPTERS + ROWS, NEXT = PREVIOUS + 1, UP = NEXT + 1, DOWN = UP + 1, CLOSE = DOWN + 1;
    private static final int TOGGLE = CLOSE + 1, GEAR_PAGE = TOGGLE + 1, INGREDIENT = GEAR_PAGE + 3, LIFT = INGREDIENT + 4;
    private static final int DEW = LIFT + 1, SUN = DEW + 1;
    private final List<JournalGear> gear = JournalGear.pages();
    private boolean gearOpen;
    private int gearPage;
    private final long seen;
    private final ItemStack[] sources = new ItemStack[SIZE];
    private int selected;
    private float scale, left, top;

    private JournalScreen(JournalPayload payload) {
        super(text("title"));
        seen = payload.seen() & ((1L << SIZE) - 1);
        selected = payload.current() >= 0 && payload.current() < SIZE ? payload.current() : 0;
        for (int i = 0; i < SIZE; i++) sources[i] = FieldJournal.icon(i).getDefaultInstance();
    }

    public static void open(JournalPayload payload) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null && client.level != null && (client.screen == null || client.screen instanceof JournalScreen)) {
            client.setScreen(new JournalScreen(payload));
        }
    }

    public long seen() { return seen; }
    public int selected() { return selected; }
    public boolean gearOpen() { return gearOpen; }
    @Override public boolean isPauseScreen() { return false; }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable("microcosm.journal." + key, args);
    }

    private static MutableComponent landscape(int i) {
        return Component.translatable("microcosm.landscape." + FieldJournal.key(i));
    }

    private boolean found(int i) { return (seen & (1L << i)) != 0; }
    private int chapter() { return selected / ROWS; }
    private int count(int page) { return Long.bitCount((seen >>> (page * ROWS)) & 15); }
    private Component progress() { return text("count", Long.bitCount(seen), SIZE); }
    private Component pageNumber() { return text("page", chapter() + 1, CHAPTERS); }
    private Component chapterName() { return text("chapter." + chapter()); }
    private Component chapterCount() { return text("count", count(chapter()), ROWS); }
    private Component status() { return text(found(selected) ? "note" : "clue"); }
    private Component observation() { return text((found(selected) ? "note." : "clue.") + FieldJournal.key(selected)); }

    private Component drop(boolean sun) {
        return text("gear.drop", Component.translatable(sun ? "block.microcosm.sunbell" : "block.microcosm.dewbell"),
                Component.translatable(sun ? "item.microcosm.sun_resin" : "item.microcosm.dew_silk"));
    }

    private Component rank() { return text("gear.rank." + SailProgress.rank(seen)); }
    private Component goal() { return text("gear.next." + SailProgress.rank(seen)); }
    private Component chapters() { return text("gear.chapters", text("count", SailProgress.completed(seen), CHAPTERS)); }

    @Override protected void updateNarrationState(NarrationElementOutput output) {
        if (gearOpen) {
            JournalGear page = gear.get(gearPage);
            output.add(NarratedElementType.TITLE, text("gear.read", text("gear.title"), text("gear.harvest"),
                    text("gear.dew_hint"), text("gear.sun_hint"), page.recipe(), text("gear.shapeless"),
                    page.instructions(), rank(), chapters(), goal()));
            output.add(NarratedElementType.USAGE, text("gear.usage"));
            return;
        }
        output.add(NarratedElementType.TITLE, text("read", title, progress(), pageNumber(), chapterName(), chapterCount(),
                landscape(selected), status(), sources[selected].getHoverName(), observation()));
        output.add(NarratedElementType.USAGE, text("usage").append(" ").append(text("gear.open_hint")));
    }

    @Override protected void init() {
        // Stay at native size on the smallest GUI. Prefer whole physical pixels on larger displays.
        float fit = Math.min(width / (float) WIDTH, height / (float) HEIGHT);
        float pixels = (float) minecraft.getWindow().getGuiScale();
        scale = Math.min(fit, Math.max(1, Math.round(fit * 0.84f * pixels) / pixels));
        left = Math.round((width - WIDTH * scale) * pixels / 2) / pixels;
        top = Math.round((height - HEIGHT * scale) * pixels / 2) / pixels;
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int hover = control(mouseX, mouseY);
        g.fill(0, 0, width, height, 0x86201629);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        g.pose().scale(scale, scale, 1);
        for (int i = 0; i < CHAPTERS; i++) {
            boolean active = !gearOpen && i == chapter();
            int x = 19 + i * 35, y = active || hover == i ? 0 : 2;
            sprite(g, x, y, 72 + i * 29, 200, 29, 17);
            if (active) g.fill(x + 3, y + 1, x + 26, y + 3, 0xffffd888);
            g.drawString(font, Integer.toString(i + 1), x + 12, y + 4, 0xffffefbc, true);
            if (count(i) == ROWS) g.fill(x + 20, y + 6, x + 23, y + 9, 0xffffd888);
        }
        sprite(g, 0, 0, 0, 0, WIDTH, HEIGHT);
        plate(g, 15, 22, hover == TOGGLE ? 55 : 0, 184, 55, 16);
        plate(g, 18, 24, gearOpen ? 53 : 37, 166, 13, 11);
        centered(g, text(gearOpen ? "gear.back" : "gear.open"), 33, 26, 34, 0xffffefbc);
        centered(g, gearOpen ? text("gear.title") : title, 72, 27, 75, INK);
        if (gearOpen) {
            guide(g, hover);
        } else {
            contents(g, hover);
            detail(g, hover);
        }
        sprite(g, 17, 150, hover == PREVIOUS ? 32 : 0, 200, 16, 12);
        sprite(g, 129, 150, hover == NEXT ? 48 : 16, 200, 16, 12);
        int closeWidth = gearOpen ? 30 : 57;
        if (hover == CLOSE) g.fill(292 - closeWidth, 151, 296, 162, 0xffffca74);
        Component close = text(gearOpen ? "gear.close" : "close");
        label(g, close, 294 - Math.min(font.width(close), closeWidth), 152, closeWidth, RUST);
        g.pose().popPose();

        Component hint = hint(hover);
        if (hint != null) g.renderTooltip(font, font.split(hint, Math.clamp(width / 2 - 20, 1, 200)), mouseX, mouseY);
    }

    private Component hint(int hover) {
        if (hover == TOGGLE) return text(gearOpen ? "gear.back_hint" : "gear.open_hint");
        if (hover == DEW || hover == SUN) return text(hover == DEW ? "gear.dew_hint" : "gear.sun_hint");
        if (hover == LIFT) return text("gear.progress_hint");
        if (gearOpen && (hover == PREVIOUS || hover == NEXT)) {
            return gear.get(Math.floorMod(gearPage + (hover == PREVIOUS ? -1 : 1), gear.size())).result().getHoverName();
        }
        if (gearOpen && hover == CLOSE) return text("close");
        if (hover >= GEAR_PAGE && hover < INGREDIENT) return gear.get(hover - GEAR_PAGE).recipe();
        if (hover >= INGREDIENT && hover < LIFT) return gear.get(gearPage).ingredients().get(hover - INGREDIENT).getHoverName();
        return null;
    }

    private void contents(GuiGraphics g, int hover) {
        label(g, chapterName(), 18, 44, 101, RUST);
        label(g, chapterCount(), 126, 44, 20, RUST);
        for (int row = 0; row < ROWS; row++) {
            int index = chapter() * ROWS + row, y = 55 + row * 23;
            if (selected == index || hover == CHAPTERS + row) {
                sprite(g, 15, y, selected == index ? 0 : 134, 176, 134, 21);
            }
            g.renderItem(sources[index], 17, y + 2);
            label(g, landscape(index), 36, y + 7, 94, INK);
            sprite(g, 133, y + 4, found(index) ? 268 : 280, 176, 12, 12);
        }
        centered(g, pageNumber(), 34, 152, 60, RUST);
        g.fill(95, 152, 96, 160, 0xffb57e46);
        centered(g, progress(), 97, 152, 30, GREEN);
    }

    private void detail(GuiGraphics g, int hover) {
        Component name = landscape(selected).withStyle(ChatFormatting.BOLD);
        label(g, name, 232 - Math.min(63, font.width(name) / 2), 27, 126, INK);
        g.blit(LANDSCAPES, 169, 40, selected % ROWS * 126f, chapter() * 54f, 126, 54, ROWS * 126, CHAPTERS * 54);
        label(g, sources[selected].getHoverName(), 169, 100, 92, INK);
        Component mark = status();
        label(g, mark, 295 - Math.min(font.width(mark), 31), 100, 31, found(selected) ? GREEN : RUST);

        // Leave space for longer translations and resource packs with a wider font.
        paragraph(g, observation(), 169, 112, 126, 4);

        sprite(g, 169, 152, hover == UP ? 290 : 268, 191, 9, 7);
        sprite(g, 183, 152, hover == DOWN ? 301 : 279, 191, 9, 7);
        label(g, text("entry"), 198, 152, 35, RUST);
    }

    private void guide(GuiGraphics g, int hover) {
        centered(g, text("gear.harvest"), 16, 44, 131, RUST);
        for (int i = 0; i < 2; i++) {
            int y = 55 + 23 * i;
            plate(g, 17, y + 2, 18 * i, 164, 17, 17);
            label(g, drop(i == 1), 38, y + 2, 108, i == 0 ? GREEN : RUST);
            label(g, text(i == 0 ? "gear.dew" : "gear.sun"), 38, y + 12, 108, INK);
        }
        for (int i = 0; i < gear.size(); i++) {
            int x = 16 + 45 * i;
            int style = i == gearPage ? 2 : hover == GEAR_PAGE + i ? 1 : 0;
            plate(g, x, 101, 42 * style, 202, 42, 21);
            g.drawString(font, Integer.toString(i + 1), x + 6, 108, i == gearPage ? 0xffffefbc : RUST, false);
            g.renderItem(gear.get(i).result(), x + 15, 103);
        }
        centered(g, rank(), 16, 126, 131, GREEN);
        centered(g, chapters(), 16, 137, 131, INK);
        centered(g, goal(), 35, 152, 92, RUST);

        JournalGear page = gear.get(gearPage);
        centered(g, page.result().getHoverName().copy().withStyle(ChatFormatting.BOLD), 169, 27, 126, INK);
        plate(g, 169, 40, 0, gearPage * 54, 126, 54);
        for (int i = 0; i < 4; i++) {
            int x = 169 + 19 * (i % 2), y = 103 + 19 * (i / 2);
            g.fill(x, y, x + 19, y + 19, 0xff9d633a);
            g.fill(x + 1, y + 1, x + 19, y + 19, 0xfffff1bc);
            g.fill(x + 1, y + 1, x + 18, y + 18, hover == INGREDIENT + i ? 0xffffda73 : 0xffe0b679);
            if (i < page.ingredients().size()) g.renderItem(page.ingredients().get(i), x + 1, y + 1);
        }
        paragraph(g, page.instructions(), 212, 100, 84, 5);
        label(g, text("gear.shapeless"), 169, 152, 91, GREEN);
    }

    private static void plate(GuiGraphics g, int x, int y, int u, int v, int w, int h) {
        RenderSystem.enableBlend();
        g.blit(GEAR, x, y, (float) u, (float) v, w, h, 126, 226);
        RenderSystem.disableBlend();
    }

    private static void sprite(GuiGraphics g, int x, int y, int u, int v, int w, int h) {
        RenderSystem.enableBlend();
        g.blit(BINDING, x, y, (float) u, (float) v, w, h, WIDTH, 224);
        RenderSystem.disableBlend();
    }

    private void paragraph(GuiGraphics g, Component value, int x, int y, int space, int rows) {
        var lines = font.split(value, space);
        float size = Math.min(1, (float) rows / Math.max(1, lines.size()));
        if (size < 1) lines = font.split(value, (int) (space / size));
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size, size, 1);
        for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), 0, i * 9, INK, false);
        g.pose().popPose();
    }

    private void centered(GuiGraphics g, Component value, int x, int y, int space, int color) {
        label(g, value, x + Math.max(0, (space - font.width(value)) / 2), y, space, color);
    }

    private void label(GuiGraphics g, Component value, int x, int y, int space, int color) {
        float size = Math.min(1, space / (float) Math.max(1, font.width(value)));
        g.pose().pushPose();
        g.pose().translate(x, y + 4 * (1 - size), 0);
        g.pose().scale(size, size, 1);
        g.drawString(font, value, 0, 0, color, false);
        g.pose().popPose();
    }

    /** Both views share the numbered tabs, top-left toggle, page arrows and close control. */
    private int control(double mouseX, double mouseY) {
        int x = (int) Math.floor((mouseX - left) / scale), y = (int) Math.floor((mouseY - top) / scale);
        if (y >= 0 && y < 14 && x >= 19 && x < 299 && (x - 19) % 35 < 29) return (x - 19) / 35;
        if (y >= 22 && y < 38 && x >= 15 && x < 70) return TOGGLE;
        if (gearOpen) {
            if (y >= 55 && y < 99 && x >= 15 && x < 149) return y < 77 ? DEW : SUN;
            if (y >= 101 && y < 122 && x >= 16 && x < 148 && (x - 16) % 45 < 42) return GEAR_PAGE + (x - 16) / 45;
            if (x >= 169 && x < 207 && y >= 103 && y < 141) {
                int slot = (y - 103) / 19 * 2 + (x - 169) / 19;
                if (slot < gear.get(gearPage).ingredients().size()) return INGREDIENT + slot;
            }
            if (y >= 124 && y < 147 && x >= 15 && x < 149) return LIFT;
        } else if (y >= 55 && y < 146 && x >= 15 && x < 149) return CHAPTERS + (y - 55) / 23;
        if (y >= 148 && y < 165) {
            if (x >= 14 && x < 40) return PREVIOUS;
            if (gearOpen && x >= 40 && x < 122) return LIFT;
            if (x >= 122 && x < 149) return NEXT;
            if (!gearOpen && x >= 166 && x < 180) return UP;
            if (!gearOpen && x >= 180 && x < 195) return DOWN;
            if (x >= (gearOpen ? 262 : 235) && x < 298) return CLOSE;
        }
        return -1;
    }

    private void move(int entries) {
        if (gearOpen) gearPage = Math.floorMod(gearPage + Integer.signum(entries), gear.size());
        else selected = Math.floorMod(selected + entries, SIZE);
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int hit = control(mouseX, mouseY);
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT || hit < 0) return false;
        if (hit == CLOSE) onClose();
        else if (hit == PREVIOUS) move(-ROWS);
        else if (hit == NEXT) move(ROWS);
        else if (hit == UP) move(-1);
        else if (hit == DOWN) move(1);
        else if (hit == TOGGLE) gearOpen = !gearOpen;
        else if (hit < CHAPTERS) {
            gearOpen = false;
            move((hit - chapter()) * ROWS);
        } else if (gearOpen) {
            if (hit < GEAR_PAGE || hit >= INGREDIENT) return false;
            gearPage = hit - GEAR_PAGE;
        } else selected = chapter() * ROWS + hit - CHAPTERS;
        return true;
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (vertical == 0) return false;
        move(vertical > 0 ? -ROWS : ROWS);
        return true;
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (gearOpen && key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_3) {
            gearPage = key - GLFW.GLFW_KEY_1;
            return true;
        }
        switch (key) {
            case GLFW.GLFW_KEY_G -> gearOpen = !gearOpen;
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_PAGE_UP -> move(-ROWS);
            case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_PAGE_DOWN -> move(ROWS);
            case GLFW.GLFW_KEY_UP -> move(-1);
            case GLFW.GLFW_KEY_DOWN -> move(1);
            default -> { return super.keyPressed(key, scanCode, modifiers); }
        }
        return true;
    }
}
