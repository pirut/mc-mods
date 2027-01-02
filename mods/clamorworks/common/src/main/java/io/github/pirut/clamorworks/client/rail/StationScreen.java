package io.github.pirut.clamorworks.client.rail;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.rail.RailMsg;
import io.github.pirut.clamorworks.world.Spot;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;

/** A station post: its name, colour, how many trains may come at a time and what its pipes do; and who is on the way. */
public final class StationScreen extends Screen {
    private static final int W = 196, H = 176, SWATCH = 11, MOST = 20, LINES = 3;

    private final BlockPos pos;
    private String name;
    private int color, limit, pipes;
    private Component status = Component.empty();
    private ListTag trains = new ListTag();
    private EditBox box;
    private Button limitLess, pipe;
    private int left, top, ticks;
    private boolean edited;

    /** A message about a station: opens its screen, or brings the one that is open up to date. */
    public static void heard(CompoundTag tag) {
        Minecraft mc = Minecraft.getInstance();
        BlockPos pos = Spot.get(tag, "pos");
        if (tag.getBoolean("open")) mc.setScreen(new StationScreen(pos, tag));
        else if (mc.screen instanceof StationScreen s && s.pos.equals(pos)) s.read(tag);
    }

    private StationScreen(BlockPos pos, CompoundTag tag) {
        super(Txt.of("station.title", "Station"));
        this.pos = pos;
        name = tag.getString("name");
        color = tag.getInt("color");
        limit = tag.getInt("limit");
        pipes = tag.getInt("pipes");
        read(tag);
    }

    private void read(CompoundTag tag) {
        Component s = Component.Serializer.fromJson(tag.getString("status"), RegistryAccess.EMPTY);
        if (s != null) status = s;
        trains = tag.getList("trains", Tag.TAG_COMPOUND);
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        box = addRenderableWidget(new EditBox(font, left + 8, top + 18, 180, 16, Txt.of("station.name", "Name")));
        box.setMaxLength(24);
        box.setValue(name);
        box.setResponder(s -> {
            name = s;
            edited = true;
        });
        limitLess = button(Component.literal("-"), 134, 62, 14, 16, () -> limit(-1));
        button(Component.literal("+"), 174, 62, 14, 16, () -> limit(1));
        pipe = button(pipes(), 84, 81, 104, 16, () -> {
            pipes = (pipes + 1) % 3;
            pipe.setMessage(pipes());
            save();
        });
        button(Txt.of("station.all", "All trains"), 8, H - 24, 88, 16, () -> {
            save();
            minecraft.setScreen(new TrainListScreen(pos));
        });
        button(Txt.of("station.done", "Done"), 100, H - 24, 88, 16, this::onClose);
        limitLess.active = limit > 0;
    }

    private Button button(Component label, int x, int y, int w, int h, Runnable press) {
        return addRenderableWidget(Button.builder(label, b -> press.run()).bounds(left + x, top + y, w, h).build());
    }

    private Component pipes() {
        return switch (pipes) {
            case 1 -> Txt.of("station.pipes_fill", "fill tank cars");
            case 2 -> Txt.of("station.pipes_empty", "empty tank cars");
            default -> Txt.of("station.pipes_route", "as the route says");
        };
    }

    private void limit(int by) {
        limit = Mth.clamp(limit + by, 0, MOST);
        limitLess.active = limit > 0;
        save();
    }

    private void save() {
        edited = false;
        CompoundTag tag = new CompoundTag();
        Spot.put(tag, "pos", pos);
        tag.putString("name", name);
        tag.putInt("color", color);
        tag.putInt("limit", limit);
        tag.putInt("pipes", pipes);
        RailMsg.post(tag);
    }

    @Override
    public void tick() {
        if (++ticks % 20 != 0) return;
        CompoundTag ask = new CompoundTag();
        Spot.put(ask, "pos", pos);
        RailMsg.post(ask);
    }

    @Override
    public void removed() {
        if (edited) save();
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            onClose();
            return true;
        }
        if (super.keyPressed(key, scan, modifiers)) return true;
        if (!box.isFocused() && minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return false;
    }

    private static int swatchX(int i) {
        return 8 + i % 16 * SWATCH + i % 16 / 15;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        for (int i = 0; i < 16; i++) {
            if (!Ui.in(x - left, y - top, swatchX(i), 40, SWATCH, SWATCH + 4)) continue;
            color = i;
            Ui.click();
            save();
            return true;
        }
        int line = trainAt(x, y);
        if (line >= 0) {
            Ui.click();
            save();
            RailMsg.ask(pos, trains.getCompound(line).getInt("id"), null, true);
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    private int trainAt(double x, double y) {
        for (int i = 0; i < Math.min(LINES, trains.size()); i++) if (Ui.in(x - left, y - top, 10, 114 + i * 11, W - 20, 11)) return i;
        return -1;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, W, H);
        Ui.text(g, title, 8, 6, Theme.LABEL);
        for (int i = 0; i < 16; i++) {
            int x = swatchX(i), c = DyeColor.byId(i).getTextureDiffuseColor() | 0xFF000000;
            Ui.fill(g, x, 40, SWATCH, SWATCH + 4, i == color ? Theme.EDGE : Theme.SLOT);
            Ui.fill(g, x + 1, 41, SWATCH - 2, SWATCH + 2, c);
            if (i == color) Ui.outline(g, x + 1, 41, SWATCH - 2, SWATCH + 2, Theme.WHITE);
        }
        Ui.text(g, Txt.of("station.limit", "Trains at a time"), 8, 66, Theme.LABEL);
        String n = limit == 0 ? "any" : String.valueOf(limit);
        Component shown = limit == 0 ? Txt.of("station.any", "any") : Component.literal(n);
        Ui.sunken(g, 149, 62, 24, 16, Theme.PLATE);
        Ui.text(g, shown, 161 - font.width(shown) / 2, 66, Theme.LABEL);
        Ui.text(g, Txt.of("station.pipes", "Pipes here"), 8, 85, Theme.LABEL);
        Ui.groove(g, 8, 100, W - 16);
        Ui.clipped(g, status, 8, 104, W - 16, Theme.SOFT);
        Ui.sunken(g, 8, 113, W - 16, LINES * 11 + 2, Theme.PLATE);
        for (int i = 0; i < Math.min(LINES, trains.size()); i++) {
            CompoundTag t = trains.getCompound(i);
            boolean on = trainAt(mx, my) == i;
            if (on) Ui.fill(g, 9, 114 + i * 11, W - 18, 11, Theme.COPPER);
            Ui.text(g, font.plainSubstrByWidth(t.getString("name"), W - 24), 12, 116 + i * 11, on ? Theme.WHITE : Theme.LABEL);
        }
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        int x = mx - left, y = my - top;
        if (Ui.in(x, y, 8, 62, 120, 16)) {
            Ui.note(g, List.of(Txt.of("station.limit_tip", "How many trains may be here or on their way"),
                    Txt.of("station.limit_tip2", "Others wait where they are. Several posts may share a name: trains take the one that is free")), mx, my);
        } else if (Ui.in(x, y, 8, 81, 74, 16)) {
            Ui.note(g, List.of(Txt.of("station.pipes_tip", "What pipes joined to this post do with tank cars"),
                    Txt.of("station.pipes_tip2", "As the route says: a train that waits until it is empty is emptied, any other is filled")), mx, my);
        } else if (Ui.in(x, y, 8, 103, W - 16, 10)) {
            Ui.note(g, List.of(status), mx, my);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
