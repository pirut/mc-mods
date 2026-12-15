package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pirut.microcosm.FieldJournal;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.net.JournalPayload;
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
    private static final int WIDTH = 312, HEIGHT = 176, ROWS = 4, CHAPTERS = 8, SIZE = ROWS * CHAPTERS;
    private static final int INK = 0xff39222a, RUST = 0xff80351d, GREEN = 0xff13544b;
    private static final int PREVIOUS = CHAPTERS + ROWS, NEXT = PREVIOUS + 1, UP = NEXT + 1, DOWN = UP + 1, CLOSE = DOWN + 1;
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

    @Override protected void updateNarrationState(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, text("read", title, progress(), pageNumber(), chapterName(), chapterCount(),
                landscape(selected), status(), sources[selected].getHoverName(), observation()));
        output.add(NarratedElementType.USAGE, text("usage"));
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
            int x = 19 + i * 35, y = i == chapter() || hover == i ? 0 : 2;
            sprite(g, x, y, 72 + i * 29, 200, 29, 17);
            if (i == chapter()) g.fill(x + 3, y + 1, x + 26, y + 3, 0xffffd888);
            g.drawString(font, Integer.toString(i + 1), x + 12, y + 4, 0xffffefbc, true);
            if (count(i) == ROWS) g.fill(x + 20, y + 6, x + 23, y + 9, 0xffffd888);
        }
        sprite(g, 0, 0, 0, 0, WIDTH, HEIGHT);
        contents(g, hover);
        detail(g, hover);
        g.pose().popPose();
    }

    private void contents(GuiGraphics g, int hover) {
        label(g, title.copy().withStyle(ChatFormatting.BOLD), 32, 27, 80, INK);
        Component total = progress();
        label(g, total, 146 - Math.min(31, font.width(total)), 27, 31, GREEN);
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
        sprite(g, 17, 150, hover == PREVIOUS ? 32 : 0, 200, 16, 12);
        sprite(g, 129, 150, hover == NEXT ? 48 : 16, 200, 16, 12);
        Component number = pageNumber();
        label(g, number, 81 - Math.min(44, font.width(number) / 2), 152, 88, RUST);
    }

    private void detail(GuiGraphics g, int hover) {
        Component name = landscape(selected).withStyle(ChatFormatting.BOLD);
        label(g, name, 232 - Math.min(63, font.width(name) / 2), 27, 126, INK);
        g.blit(LANDSCAPES, 169, 40, selected % ROWS * 126f, chapter() * 54f, 126, 54, ROWS * 126, CHAPTERS * 54);
        label(g, sources[selected].getHoverName(), 169, 100, 92, INK);
        Component mark = status();
        label(g, mark, 295 - Math.min(font.width(mark), 31), 100, 31, found(selected) ? GREEN : RUST);

        // Leave space for longer translations and resource packs with a wider font.
        var lines = font.split(observation(), 126);
        float size = Math.min(1, 4f / Math.max(1, lines.size()));
        if (size < 1) lines = font.split(observation(), (int) (126 / size));
        g.pose().pushPose();
        g.pose().translate(169, 112, 0);
        g.pose().scale(size, size, 1);
        for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), 0, i * 9, INK, false);
        g.pose().popPose();

        sprite(g, 169, 152, hover == UP ? 290 : 268, 191, 9, 7);
        sprite(g, 183, 152, hover == DOWN ? 301 : 279, 191, 9, 7);
        label(g, text("entry"), 198, 152, 35, RUST);
        if (hover == CLOSE) g.fill(235, 151, 296, 162, 0xffffca74);
        Component close = text("close");
        label(g, close, 294 - Math.min(font.width(close), 57), 152, 57, RUST);
    }

    private static void sprite(GuiGraphics g, int x, int y, int u, int v, int w, int h) {
        RenderSystem.enableBlend();
        g.blit(BINDING, x, y, (float) u, (float) v, w, h, WIDTH, 224);
        RenderSystem.disableBlend();
    }

    private void label(GuiGraphics g, Component value, int x, int y, int space, int color) {
        float size = Math.min(1, space / (float) Math.max(1, font.width(value)));
        g.pose().pushPose();
        g.pose().translate(x, y + 4 * (1 - size), 0);
        g.pose().scale(size, size, 1);
        g.drawString(font, value, 0, 0, color, false);
        g.pose().popPose();
    }

    /** Tab numbers come first, then the four entries, then the controls along the foot of the spread. */
    private int control(double mouseX, double mouseY) {
        int x = (int) Math.floor((mouseX - left) / scale), y = (int) Math.floor((mouseY - top) / scale);
        if (y >= 0 && y < 14 && x >= 19 && x < 299 && (x - 19) % 35 < 29) return (x - 19) / 35;
        if (y >= 55 && y < 146 && x >= 15 && x < 149) return CHAPTERS + (y - 55) / 23;
        if (y >= 148 && y < 165) {
            if (x >= 14 && x < 40) return PREVIOUS;
            if (x >= 122 && x < 149) return NEXT;
            if (x >= 166 && x < 180) return UP;
            if (x >= 180 && x < 195) return DOWN;
            if (x >= 235 && x < 298) return CLOSE;
        }
        return -1;
    }

    private void move(int entries) { selected = Math.floorMod(selected + entries, SIZE); }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int hit = control(mouseX, mouseY);
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT || hit < 0) return false;
        if (hit == CLOSE) onClose();
        else if (hit == PREVIOUS) move(-ROWS);
        else if (hit == NEXT) move(ROWS);
        else if (hit == UP) move(-1);
        else if (hit == DOWN) move(1);
        else if (hit < CHAPTERS) move((hit - chapter()) * ROWS);
        else selected = chapter() * ROWS + hit - CHAPTERS;
        return true;
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (vertical == 0) return false;
        move(vertical > 0 ? -ROWS : ROWS);
        return true;
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        switch (key) {
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_PAGE_UP -> move(-ROWS);
            case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_PAGE_DOWN -> move(ROWS);
            case GLFW.GLFW_KEY_UP -> move(-1);
            case GLFW.GLFW_KEY_DOWN -> move(1);
            default -> { return super.keyPressed(key, scanCode, modifiers); }
        }
        return true;
    }
}
