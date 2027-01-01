package io.github.pirut.clamorworks.client.rail;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.rail.RailMsg;
import io.github.pirut.clamorworks.world.Spot;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** Every train of this world, from any station: what it is doing, where it is, stop and go. A click opens its route. */
public final class TrainListScreen extends Screen {
    private static final int W = 288, ROW = 24;

    private final BlockPos post;
    private final List<Line> lines = new ArrayList<>();
    private final List<Button> buttons = new ArrayList<>();
    private boolean known;
    private int left, top, h, rows, first, ticks;

    private record Line(int id, String name, Component status, String route, BlockPos at, int cars, boolean auto, boolean trouble) {}

    public static void heard(CompoundTag tag) {
        if (Minecraft.getInstance().screen instanceof TrainListScreen s && s.post.equals(Spot.get(tag, "pos"))) s.read(tag.getList("trains", Tag.TAG_COMPOUND));
    }

    public TrainListScreen(BlockPos post) {
        super(Txt.of("trains.title", "Trains"));
        this.post = post;
        RailMsg.ask(post, null, null, false);
    }

    private void read(ListTag trains) {
        known = true;
        lines.clear();
        for (int i = 0; i < trains.size(); i++) {
            CompoundTag t = trains.getCompound(i);
            Component status = Component.Serializer.fromJson(t.getString("status"), RegistryAccess.EMPTY);
            lines.add(new Line(t.getInt("id"), t.getString("name"), status == null ? Component.empty() : status, t.getString("route"),
                    new BlockPos(t.getInt("x"), t.getInt("y"), t.getInt("z")), t.getInt("cars"), t.getBoolean("auto"), t.getBoolean("trouble")));
        }
        refresh();
    }

    @Override
    protected void init() {
        h = Mth.clamp(height - 24, 120, 236);
        rows = (h - 46) / ROW;
        h = 46 + rows * ROW;
        left = (width - W) / 2;
        top = (height - h) / 2;
        buttons.clear();
        for (int r = 0; r < rows; r++) {
            int row = r;
            buttons.add(addRenderableWidget(Button.builder(Component.empty(), b -> {
                if (first + row < lines.size()) RailMsg.ask(post, lines.get(first + row).id, !lines.get(first + row).auto, false);
            }).bounds(left + W - 52, top + 20 + r * ROW + 3, 40, 16).build()));
        }
        addRenderableWidget(Button.builder(Txt.of("station.done", "Done"), b -> onClose()).bounds(left + W - 96, top + h - 22, 88, 16).build());
        refresh();
    }

    private void refresh() {
        first = Mth.clamp(first, 0, Math.max(0, lines.size() - rows));
        for (int r = 0; r < buttons.size(); r++) {
            Button b = buttons.get(r);
            b.visible = first + r < lines.size();
            if (b.visible) b.setMessage(lines.get(first + r).auto ? Txt.of("train.stop", "Stop") : Txt.of("train.go", "Go"));
        }
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) RailMsg.ask(post, null, null, false);
    }

    private int lineAt(double x, double y) {
        if (!Ui.in(x - left, y - top, 8, 20, W - 64, rows * ROW)) return -1;
        int i = first + (int) (y - top - 20) / ROW;
        return i < lines.size() ? i : -1;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        int i = lineAt(x, y);
        if (i < 0) return super.mouseClicked(x, y, button);
        Ui.click();
        RailMsg.ask(post, lines.get(i).id, null, true);
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        first -= (int) Math.signum(dy);
        refresh();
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
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, W, h);
        Ui.text(g, title, 8, 7, Theme.LABEL);
        Ui.right(g, Txt.of("trains.count", "%s here", lines.size()), W - 9, 7, Theme.SOFT);
        int on = lineAt(mx, my);
        for (int r = 0; r < rows; r++) {
            int y = 20 + r * ROW;
            Ui.sunken(g, 8, y, W - 16, ROW - 1, Theme.PLATE);
            if (first + r >= lines.size()) continue;
            Line l = lines.get(first + r);
            if (first + r == on) Ui.fill(g, 9, y + 1, W - 64, ROW - 3, Theme.PLATE_LIGHT);
            Ui.text(g, font.plainSubstrByWidth(l.name, 130), 12, y + 3, Theme.LABEL);
            Ui.right(g, Txt.of("trains.cars", "%s cars", l.cars), W - 60, y + 3, Theme.SOFT);
            Ui.clipped(g, l.status, 12, y + 13, W - 76, l.trouble ? Theme.ALERT : Theme.SOFT);
        }
        if (known && lines.isEmpty()) Ui.text(g, Txt.of("trains.none", "No trains yet. Put an Engine on a rail"), 12, 26, Theme.SOFT);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        int i = lineAt(mx, my);
        if (i < 0) return;
        Line l = lines.get(i);
        List<Component> note = new ArrayList<>(List.of(Component.literal(l.name), l.status));
        if (!l.route.isEmpty()) note.add(Txt.of("trains.route", "Route: %s", l.route));
        note.add(Txt.of("trains.at", "At %s, %s, %s", l.at.getX(), l.at.getY(), l.at.getZ()));
        Ui.note(g, note, mx, my);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
