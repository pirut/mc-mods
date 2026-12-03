package io.github.pirut.biblestudy.client;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

/** Every Bible screen: a page of paper in the middle of the screen, a title, and a way back. */
abstract class BibleScreen extends Screen {
    protected final Screen parent;
    protected int px, py, pw, ph;
    protected final RowList list = new RowList();

    protected BibleScreen(Component title, Screen parent) {
        super(title);
        this.parent = parent;
    }

    /** Lays out the page. Subclasses call this first in init(). */
    protected void page(int maxWidth) {
        pw = Math.min(maxWidth, width - 16);
        ph = height - 16;
        px = (width - pw) / 2;
        py = 8;
    }

    /** The top of the content under the title. */
    protected int contentTop() {
        return py + 24;
    }

    protected Button back() {
        return addRenderableWidget(Button.builder(Component.literal("<"), b -> onClose()).bounds(px + 4, py + 4, 16, 16)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.back"))).build());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        // A leather cover with a gilt edge, and the page on it.
        g.fill(px - 4, py - 4, px + pw + 4, py + ph + 4, 0xFF3A2414);
        g.fill(px - 2, py - 2, px + pw + 2, py + ph + 2, Theme.GILT);
        g.fill(px, py, px + pw, py + ph, Theme.PAPER);
        g.fill(px, py + 22, px + pw, py + 23, Theme.PAPER_DARK);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        drawTitle(g);
        list.render(g, mouseX, mouseY);
        renderPage(g, mouseX, mouseY);
    }

    protected void drawTitle(GuiGraphics g) {
        g.drawString(font, getTitle(), px + (pw - font.width(getTitle())) / 2, py + 8, Theme.INK, false);
    }

    /** Anything drawn on the page after the list. */
    protected void renderPage(GuiGraphics g, int mouseX, int mouseY) {}

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        return list.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (list.mouseScrolled(mx, my, scrollY)) return true;
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    protected List<FormattedCharSequence> wrap(String text, int width) {
        return font.split(FormattedText.of(text), width);
    }

    protected int drawWrapped(GuiGraphics g, String text, int x, int y, int width, int color, int maxLines) {
        List<FormattedCharSequence> lines = wrap(text, width);
        int n = Math.min(lines.size(), maxLines);
        for (int i = 0; i < n; i++) g.drawString(font, lines.get(i), x, y + i * (font.lineHeight + 1), color, false);
        return n * (font.lineHeight + 1);
    }

    /** A plain text row in a list. */
    protected RowList.Row label(String text, int color) {
        return new RowList.Row() {
            public int height() {
                return font.lineHeight + 6;
            }

            public void render(GuiGraphics g, int x, int y, int w, int mx, int my, boolean hovered) {
                g.drawString(font, text, x + 4, y + 4, color, false);
            }

            public boolean hoverable() {
                return false;
            }
        };
    }
}
