package io.github.pirut.clamorworks.client.settings;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.core.settings.Setting;
import io.github.pirut.clamorworks.core.settings.Setting.Side;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.settings.Words;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/**
 * All settings with a plain line each: the world's, with the presets above them, and the player's own. Everything on it comes from
 * {@link AllSettings}. Who may not change the world's sees them all the same.
 */
public final class SettingsScreen extends Screen {
    private static final int TOP = 21, LINE = 10, CONTROL = 96, PLATE = 12, TAB_Y = 3;

    @Nullable
    private final Screen back;
    private Side side = Side.WORLD;
    private final List<Row> rows = new ArrayList<>();
    private double scroll;
    /** The panel's corner and size, and the pointer from that corner. */
    private int left, top, w, h, mx, my;
    private List<Component> note = List.of();
    /** What is being dragged: the bar at the right, or a setting, whose value isn't told to anybody before it is let go. */
    private boolean pulling;
    @Nullable
    private Setting held;
    private String heldAt = "";

    /** One setting: how high it is, and its line, broken to fit. */
    private record Row(Setting s, int height, List<FormattedCharSequence> lines) {}

    SettingsScreen(@Nullable Screen back) {
        super(Txt.of("settings.title", "Clamorworks settings"));
        this.back = back;
    }

    @Override
    protected void init() {
        w = Mth.clamp(width - 16, 220, 360);
        h = Mth.clamp(height - 16, 160, 300);
        left = (width - w) / 2;
        top = (height - h) / 2;
        fill();
    }

    /** Called once for each time it opens, not when the window changes its size. */
    @Override
    public void added() {
        super.added();
        SettingsView.ask();
    }

    private void fill() {
        rows.clear();
        for (Setting s : AllSettings.of(side)) {
            List<FormattedCharSequence> lines = font.split(Words.line(s), fieldW() - CONTROL - 10);
            rows.add(new Row(s, Math.max(28, 16 + lines.size() * LINE), lines));
        }
        scroll = Mth.clamp(scroll, 0, most());
    }

    @Override
    public void onClose() {
        minecraft.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ where things are

    /** Under the presets, which only the world's settings have. */
    private int fieldY() {
        return TOP + (side == Side.WORLD ? 22 : 2);
    }

    private int fieldH() {
        return h - fieldY() - (SettingsView.may(side) ? 8 : 20);
    }

    private int fieldW() {
        return w - 24;
    }

    private int length() {
        int n = 0;
        for (Row r : rows) n += r.height;
        return n;
    }

    private double most() {
        return Math.max(0, length() - fieldH());
    }

    private int bar() {
        return Math.max(12, fieldH() * fieldH() / Math.max(1, length()));
    }

    /** The left edge of the controls. */
    private int controls() {
        return 8 + fieldW() - CONTROL;
    }

    private int presetW() {
        return (w - 16) / AllSettings.PRESETS.size();
    }

    /** The row at a place on the panel, or null; {@code y} of its top goes to {@code at}. */
    @Nullable
    private Row row(double x, double y, int[] at) {
        if (!Ui.in(x, y, 8, fieldY(), fieldW(), fieldH())) return null;
        int top = fieldY() - Mth.floor(scroll);
        for (Row r : rows) {
            if (y >= top && y < top + r.height) {
                at[0] = top;
                return r;
            }
            top += r.height;
        }
        return null;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (minecraft.level == null) renderPanorama(g, partial);
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, w, h);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        mx = mouseX - left;
        my = mouseY - top;
        note = List.of();
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.tab(g, 8, TAB_Y, 17, false);
        Ui.tabSign(g, Ui.BACK, 8, TAB_Y, 17);
        if (Ui.in(mx, my, 8, TAB_Y, 17, 15)) note = List.of(Txt.of("page.back", "Back"));
        Ui.clipped(g, title, 30, 7, w - 38 - 2 * sideW(), Theme.LABEL);
        for (Side s : Side.values()) {
            int x = sideX(s);
            Ui.tab(g, x, TAB_Y, sideW() - 1, s == side);
            middle(g, sideName(s), x, TAB_Y + 4, sideW() - 1, s == side ? Theme.WHITE : Theme.LABEL);
            if (Ui.in(mx, my, x, TAB_Y, sideW() - 1, 15)) note = List.of(sideName(s), s == Side.OWN ? Txt.of("settings.own_line", "Only for you, in every world")
                    : SettingsView.inWorld() ? Txt.of("settings.world_line", "For everybody here. The server decides") : Txt.of("settings.file_line", "For the worlds on this computer"));
        }
        if (side == Side.WORLD) presets(g);
        if (side == Side.WORLD && SettingsView.waiting()) {
            Ui.clipped(g, Txt.of("settings.waiting", "Asking the server..."), 10, fieldY() + 4, fieldW(), Theme.SOFT);
        } else {
            field(g);
        }
        if (!SettingsView.may(side) && !SettingsView.waiting()) Ui.clipped(g, Txt.of("settings.read_only", "Only operators can change these"), 10, h - 15, w - 20, Theme.ALERT);
        g.pose().popPose();
        Ui.note(g, note, mouseX, mouseY);
    }

    private static Component sideName(Side s) {
        return s == Side.WORLD ? Txt.of("settings.world", "World") : Txt.of("settings.own", "Yours");
    }

    private static int sideW() {
        return Math.max(Ui.font().width(sideName(Side.WORLD)), Ui.font().width(sideName(Side.OWN))) + 13;
    }

    private int sideX(Side s) {
        return w - 8 - sideW() * (s == Side.WORLD ? 2 : 1);
    }

    private static void middle(GuiGraphics g, Component text, int x, int y, int width, int color) {
        int is = Math.min(width - 4, Ui.font().width(text));
        Ui.clipped(g, text, x + (width - is) / 2, y, width - 4, color);
    }

    private void presets(GuiGraphics g) {
        Map<String, String> now = SettingsView.world();
        for (int i = 0; i < AllSettings.PRESETS.size(); i++) {
            AllSettings.Preset p = AllSettings.PRESETS.get(i);
            int x = 8 + i * presetW();
            boolean on = p.fits(now);
            Ui.tab(g, x, TOP + 2, presetW() - 1, on);
            middle(g, Words.name(p), x, TOP + 6, presetW() - 1, on ? Theme.WHITE : SettingsView.may(side) ? Theme.LABEL : Theme.PLATE_DARK);
            if (Ui.in(mx, my, x, TOP + 2, presetW() - 1, 15)) note = List.of(Words.name(p), Words.line(p));
        }
    }

    private void field(GuiGraphics g) {
        g.enableScissor(left + 8, top + fieldY(), left + 8 + fieldW(), top + fieldY() + fieldH());
        int y = fieldY() - Mth.floor(scroll);
        for (Row r : rows) {
            if (y + r.height > fieldY() && y < fieldY() + fieldH()) row(g, r, y);
            y += r.height;
        }
        g.disableScissor();
        if (most() <= 0) return;
        Ui.fill(g, w - 12, fieldY(), 4, fieldH(), Theme.STONE_DARK);
        Ui.raised(g, w - 12, fieldY() + (int) ((fieldH() - bar()) * scroll / most()), 4, bar(), Theme.PLATE, Theme.STONE_LIGHT, Theme.PLATE_DARK);
    }

    private void row(GuiGraphics g, Row r, int y) {
        Setting s = r.s;
        String v = s == held ? heldAt : SettingsView.value(s);
        boolean may = SettingsView.may(side) && v != null;
        Ui.groove(g, 8, y, fieldW());
        Ui.clipped(g, Words.name(s), 10, y + 5, fieldW() - CONTROL - 10, Theme.LABEL);
        for (int i = 0; i < r.lines.size(); i++) g.drawString(font, r.lines.get(i), 10, y + 15 + i * LINE, Theme.SOFT, false);
        if (v == null) return;
        int x = controls();
        if (s.kind == Setting.Kind.SWITCH || s.kind == Setting.Kind.CHOICE) {
            boolean on = s.kind == Setting.Kind.SWITCH && v.equals("true");
            Ui.tab(g, x, y + 6, CONTROL, on);
            middle(g, Words.value(s, v), x, y + 10, CONTROL, on ? Theme.WHITE : may ? Theme.LABEL : Theme.PLATE_DARK);
        } else {
            middle(g, Words.value(s, v), x, y + 4, CONTROL, Theme.LABEL);
            for (int i = 0; i < 2; i++) {
                int px = i == 0 ? x : x + CONTROL - PLATE;
                Ui.raised(g, px, y + 14, PLATE, 11, Theme.PLATE, Theme.PLATE_LIGHT, Theme.PLATE_DARK);
                Ui.fill(g, px + 3, y + 19, PLATE - 6, 1, may ? Theme.LABEL : Theme.PLATE_DARK);
                if (i == 1) Ui.fill(g, px + 5, y + 17, 1, 5, may ? Theme.LABEL : Theme.PLATE_DARK);
            }
            Ui.gauge(g, x + PLATE + 1, y + 15, CONTROL - 2 * PLATE - 2, 9, (float) ((s.toNumber(v) - s.least) / (s.most - s.least)), may ? Theme.COPPER : Theme.PLATE_DARK);
        }
        if (held != null || !Ui.in(mx, my, x, y + 4, CONTROL, 22) || !Ui.in(mx, my, 8, fieldY(), fieldW(), fieldH())) return;
        List<Component> say = new ArrayList<>(List.of(Words.name(s)));
        if (s.kind == Setting.Kind.CHOICE) for (Setting.Choice c : s.choices) say.add(Component.empty().append(Words.value(s, c.id())).append(": ").append(Txt.of("setting." + s.id + "." + c.id() + ".line", c.line())));
        say.add(Txt.of("settings.normally", "Normally: %s", Words.value(s, s.normal)));
        if (may && !v.equals(s.normal)) say.add(Txt.of("settings.reset", "Right click puts it back"));
        say.add(switch (s.holds) {
            case AT_ONCE -> Txt.of("settings.at_once", "A change takes hold at once");
            case NEW_LAND -> Txt.of("settings.new_land", "Matters only for land that nobody has seen yet");
            case RESTART -> Txt.of("settings.restart", "A change needs a restart");
        });
        note = say;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double x = mouseX - left, y = mouseY - top;
        if (button == 3 || button == 0 && Ui.in(x, y, 8, TAB_Y, 17, 15)) {
            Ui.click();
            onClose();
            return true;
        }
        if (button != 0 && button != 1) return super.mouseClicked(mouseX, mouseY, button);
        for (Side s : Side.values()) {
            if (button != 0 || s == side || !Ui.in(x, y, sideX(s), TAB_Y, sideW() - 1, 15)) continue;
            Ui.click();
            side = s;
            scroll = 0;
            fill();
            return true;
        }
        if (button == 0 && most() > 0 && Ui.in(x, y, w - 14, fieldY(), 8, fieldH())) {
            pulling = true;
            pull(y);
            return true;
        }
        if (!SettingsView.may(side)) return false;
        if (button == 0 && side == Side.WORLD && Ui.in(x, y, 8, TOP + 2, presetW() * AllSettings.PRESETS.size(), 15)) {
            Ui.click();
            SettingsView.change(Side.WORLD, AllSettings.PRESETS.get((int) (x - 8) / presetW()).values());
            return true;
        }
        int[] at = new int[1];
        Row r = row(x, y, at);
        if (r == null || !Ui.in(x, y, controls(), at[0] + 4, CONTROL, 22)) return false;
        String v = SettingsView.value(r.s);
        if (v == null) return false;
        if (button == 1) {
            Ui.click();
            set(r.s, r.s.normal);
            return true;
        }
        switch (r.s.kind) {
            case SWITCH -> {
                Ui.click();
                set(r.s, r.s.from(1 - r.s.toNumber(v)));
            }
            case CHOICE -> {
                Ui.click();
                set(r.s, r.s.choices.get(((int) r.s.toNumber(v) + 1) % r.s.choices.size()).id());
            }
            default -> {
                double in = x - controls();
                if (in < PLATE || in >= CONTROL - PLATE) {
                    Ui.click();
                    double by = hasShiftDown() ? 10 : 1;
                    set(r.s, r.s.from(r.s.toNumber(v) + (in < PLATE ? -by : by) * r.s.step));
                } else {
                    held = r.s;
                    drag(x);
                }
            }
        }
        return true;
    }

    private void set(Setting s, String to) {
        SettingsView.change(s.side, Map.of(s.id, to));
    }

    private void drag(double x) {
        double part = Mth.clamp((x - controls() - PLATE - 2) / (CONTROL - 2 * PLATE - 4), 0, 1);
        heldAt = held.from(Math.round((held.least + part * (held.most - held.least)) / held.step) * held.step);
    }

    private void pull(double y) {
        scroll = Mth.clamp((y - fieldY() - bar() / 2.0) / Math.max(1, fieldH() - bar()), 0, 1) * most();
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (pulling) pull(mouseY - top);
        else if (held != null) drag(mouseX - left);
        else return super.mouseDragged(mouseX, mouseY, button, dx, dy);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        pulling = false;
        if (held != null) {
            set(held, heldAt);
            held = null;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Mth.clamp(scroll - scrollY * 20, 0, most());
        return true;
    }
}
