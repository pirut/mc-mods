package io.github.pirut.biblestudy.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/**
 * A scrolling column of rows of any height, drawn and clicked by the screen that owns it. Kept small and free of the
 * vanilla list widgets so it reads the same on every Minecraft version.
 */
final class RowList {
    interface Row {
        int height();

        void render(GuiGraphics g, int x, int y, int width, int mouseX, int mouseY, boolean hovered);

        /** Click at (mouseX, mouseY) in screen space; the row's top-left is (x, y). Returns true if handled. */
        default boolean click(int x, int y, int width, double mouseX, double mouseY, int button) {
            return false;
        }

        default boolean hoverable() {
            return true;
        }
    }

    int x, y, width, height;
    private final List<Row> rows = new ArrayList<>();
    private double scroll;

    void bounds(int x, int y, int width, int height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        clamp();
    }

    void set(List<? extends Row> list) {
        rows.clear();
        rows.addAll(list);
        clamp();
    }

    void add(Row r) {
        rows.add(r);
    }

    List<Row> rows() {
        return rows;
    }

    int contentHeight() {
        int h = 0;
        for (Row r : rows) h += r.height();
        return h;
    }

    double scroll() {
        return scroll;
    }

    void scrollTo(double s) {
        scroll = s;
        clamp();
    }

    /** Scrolls so the row at this index sits near the top. */
    void scrollToRow(int index) {
        int h = 0;
        for (int i = 0; i < index && i < rows.size(); i++) h += rows.get(i).height();
        scrollTo(h - 4);
    }

    int rowTop(int index) {
        int h = y - (int) scroll;
        for (int i = 0; i < index && i < rows.size(); i++) h += rows.get(i).height();
        return h;
    }

    private void clamp() {
        scroll = Mth.clamp(scroll, 0, Math.max(0, contentHeight() - height));
    }

    boolean inside(double mx, double my) {
        return mx >= x && mx < x + width && my >= y && my < y + height;
    }

    void render(GuiGraphics g, int mouseX, int mouseY) {
        g.enableScissor(x, y, x + width, y + height);
        int top = y - (int) scroll;
        boolean mouseIn = inside(mouseX, mouseY);
        int rowWidth = width - 6;
        for (Row r : rows) {
            int h = r.height();
            if (top + h >= y && top <= y + height) {
                boolean hovered = mouseIn && mouseY >= top && mouseY < top + h;
                if (hovered && r.hoverable()) g.fill(x, top, x + rowWidth, top + h, Theme.HOVER);
                r.render(g, x, top, rowWidth, mouseX, mouseY, hovered);
            }
            top += h;
        }
        g.disableScissor();
        int content = contentHeight();
        if (content > height) {
            int barH = Math.max(12, height * height / content);
            int barY = y + (int) ((height - barH) * (scroll / (content - height)));
            g.fill(x + width - 3, y, x + width, y + height, 0x20000000);
            g.fill(x + width - 3, barY, x + width, barY + barH, 0x806B4A2B);
        }
    }

    boolean mouseClicked(double mx, double my, int button) {
        if (!inside(mx, my)) return false;
        int top = y - (int) scroll;
        for (Row r : rows) {
            int h = r.height();
            if (my >= top && my < top + h) return r.click(x, top, width - 6, mx, my, button);
            top += h;
        }
        return false;
    }

    boolean mouseScrolled(double mx, double my, double amount) {
        if (!inside(mx, my)) return false;
        scroll -= amount * 18;
        clamp();
        return true;
    }
}
