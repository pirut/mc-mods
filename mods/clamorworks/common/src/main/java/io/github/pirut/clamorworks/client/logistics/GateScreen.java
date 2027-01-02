package io.github.pirut.clamorworks.client.logistics;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.logistics.GateNet;
import io.github.pirut.clamorworks.machine.Txt;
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
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;

/** An Echo Gate: its name and colour, what is in its battery, and which of the team's other gates it leads to, with what that costs. */
public final class GateScreen extends Screen {
    private static final int W = 236, H = 196, SWATCH = 13, LINES = 7, LINE = 12, LIST_Y = 82, POWER = 0xFFE0B050;

    private final BlockPos pos;
    private String name;
    private int color, goal, stored, scroll;
    private boolean may;
    private ListTag goals = new ListTag();
    private EditBox box;
    private int left, top, ticks;
    private boolean edited;

    /** A message about a gate: opens its screen, or brings the one that is open up to date. */
    public static void heard(CompoundTag tag) {
        Minecraft mc = Minecraft.getInstance();
        BlockPos pos = Spot.get(tag, "pos");
        if (tag.getBoolean("open")) mc.setScreen(new GateScreen(pos, tag));
        else if (mc.screen instanceof GateScreen s && s.pos.equals(pos)) s.read(tag);
    }

    private GateScreen(BlockPos pos, CompoundTag tag) {
        super(Txt.of("gate.title", "Echo Gate"));
        this.pos = pos;
        name = tag.getString("name");
        color = tag.getInt("color");
        read(tag);
        // So that the chosen one can be seen
        for (int i = 0; i < goals.size(); i++) if (goals.getCompound(i).getInt("id") == goal) scroll = i - LINES / 2;
        scroll(0);
    }

    private void read(CompoundTag tag) {
        goal = tag.getInt("goal");
        stored = tag.getInt("stored");
        may = tag.getBoolean("may");
        goals = tag.getList("goals", Tag.TAG_COMPOUND);
        scroll(0);
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        box = addRenderableWidget(new EditBox(font, left + 8, top + 18, W - 16, 16, Txt.of("gate.name", "Name")));
        box.setMaxLength(24);
        box.setValue(name);
        box.setEditable(may);
        box.setResponder(s -> {
            name = s;
            edited = true;
        });
        addRenderableWidget(Button.builder(Txt.of("gate.done", "Done"), b -> onClose()).bounds(left + W - 78, top + H - 22, 70, 16).build());
    }

    private void save() {
        edited = false;
        if (!may) return;
        CompoundTag tag = new CompoundTag();
        Spot.put(tag, "pos", pos);
        tag.putString("name", name);
        tag.putInt("color", color);
        tag.putInt("goal", goal);
        GateNet.send(tag);
    }

    @Override
    public void tick() {
        if (++ticks % 20 != 0) return;
        CompoundTag ask = new CompoundTag();
        Spot.put(ask, "pos", pos);
        GateNet.send(ask);
    }

    @Override
    public void removed() {
        if (edited) save();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void scroll(int by) {
        scroll = Mth.clamp(scroll + by, 0, Math.max(0, goals.size() - LINES));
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

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        scroll(dy > 0 ? -1 : dy < 0 ? 1 : 0);
        return true;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (may) {
            for (int i = 0; i < 16; i++) {
                if (!Ui.in(x - left, y - top, 9 + i * SWATCH, 38, SWATCH, SWATCH)) continue;
                color = i;
                Ui.click();
                save();
                return true;
            }
            int line = lineAt(x, y);
            if (line >= 0) {
                int id = goals.getCompound(line).getInt("id");
                // Once more on the one that is chosen: nowhere
                goal = goal == id ? 0 : id;
                Ui.click();
                save();
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    private int lineAt(double x, double y) {
        for (int i = 0; i < Math.min(LINES, goals.size() - scroll); i++) if (Ui.in(x - left, y - top, 9, LIST_Y + 1 + i * LINE, W - 18, LINE)) return i + scroll;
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
            int x = 9 + i * SWATCH, c = DyeColor.byId(i).getTextureDiffuseColor() | 0xFF000000;
            Ui.fill(g, x, 38, SWATCH, SWATCH, i == color ? Theme.EDGE : Theme.SLOT);
            Ui.fill(g, x + 1, 39, SWATCH - 2, SWATCH - 2, c);
            if (i == color) Ui.outline(g, x + 1, 39, SWATCH - 2, SWATCH - 2, Theme.WHITE);
        }
        int holds = GateNet.holds();
        Ui.text(g, Txt.of("gate.battery", "Battery"), 8, 57, Theme.LABEL);
        Ui.gauge(g, 54, 56, 90, 10, stored / (float) holds, POWER);
        Ui.right(g, Txt.of("gate.power", "%s of %s", stored, holds), W - 8, 57, Theme.SOFT);
        Ui.text(g, Txt.of("gate.leads", "Leads to"), 8, 71, Theme.LABEL);
        Ui.right(g, Txt.of("gate.price", "Power"), W - 10, 71, Theme.SOFT);
        Ui.sunken(g, 8, LIST_Y, W - 16, LINES * LINE + 2, Theme.PLATE);
        if (goals.isEmpty()) Ui.clipped(g, Txt.of("gate.alone", "No other gate yet. Build a second one"), 12, LIST_Y + 4, W - 24, Theme.SOFT);
        int over = lineAt(mx, my);
        for (int i = scroll; i < Math.min(goals.size(), scroll + LINES); i++) {
            CompoundTag t = goals.getCompound(i);
            int y = LIST_Y + 1 + (i - scroll) * LINE, price = t.getInt("price");
            boolean chosen = t.getInt("id") == goal;
            if (chosen || i == over) Ui.fill(g, 9, y, W - 18, LINE, chosen ? Theme.COPPER : Theme.SLOT);
            Ui.fill(g, 12, y + 3, 6, 6, DyeColor.byId(t.getInt("color")).getTextureDiffuseColor() | 0xFF000000);
            Component where = Component.Serializer.fromJson(t.getString("where"), RegistryAccess.EMPTY);
            int ink = chosen ? Theme.WHITE : Theme.LABEL, w = where == null ? 0 : font.width(where), end = W - 46 - w;
            Ui.text(g, font.plainSubstrByWidth(t.getString("name"), end - 26), 22, y + 2, ink);
            if (where != null) Ui.text(g, where, end, y + 2, chosen ? Theme.WHITE : Theme.SOFT);
            Ui.right(g, Component.literal(String.valueOf(price)), W - 12, y + 2, ink);
        }
        if (goals.size() > LINES) {
            int room = LINES * LINE, bar = Math.max(8, room * LINES / goals.size()), at = (room - bar) * scroll / (goals.size() - LINES);
            Ui.fill(g, W - 10, LIST_Y + 1 + at, 1, bar, Theme.EDGE);
        }
        List<FormattedCharSequence> company = font.split(Txt.of("gate.company", "A quarter more for each who comes along"), W - 92);
        for (int i = 0; i < company.size(); i++) g.drawString(font, company.get(i), 8, H - 14 - 5 * company.size() + 10 * i, Theme.SOFT, false);
        g.pose().popPose();
        if (over >= 0 && may) Ui.note(g, List.of(goals.getCompound(over).getInt("id") == goal ? Txt.of("gate.unset", "Click to lead nowhere") : Txt.of("gate.set", "Click to lead there")), mx, my);
    }
}
