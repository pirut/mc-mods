package io.github.pirut.clamorworks.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.works.Planner;
import io.github.pirut.clamorworks.machine.MachineContent;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * A panel with a page on it that scrolls: strips one under the other, a bar at the side, and the pointer, which finds out what it is on while the
 * strips are drawn. The handbook and the planner are two of them, and the words and rows both use are here.
 */
abstract class PageScreen extends Screen {
    static final int FIELD_X = 8, SEARCH_W = 86, TAB_Y = 3, LINE = 10, COLUMN = 130;

    interface Strip {
        void draw(GuiGraphics g, int y);
    }

    /** One strip of the page, as wide as the field. */
    record Row(int height, Strip strip) {}

    @Nullable
    final Screen back;
    final List<Row> rows = new ArrayList<>();
    int length;
    double scroll;
    /** The panel's corner and size, and the pointer from that corner. */
    int left, top, w, h, mx, my;
    /** What the pointer is on: a thing with a page, a tech, and what to say about it. */
    @Nullable
    String hot;
    @Nullable
    Tech hotTech;
    List<Component> note = List.of();
    /** What a click does, if the pointer is on something that does something. */
    @Nullable
    Runnable act;
    /** Dragging the bar at the right. */
    private boolean pulling;

    PageScreen(Component title, @Nullable Screen back) {
        super(title);
        this.back = back;
    }

    /** Where the page begins on the panel, and how much of it is seen. */
    abstract int fieldY();

    abstract int fieldH();

    /** The panel's size and place for this window. */
    void measure() {
        w = Mth.clamp(width - 16, 176, 380);
        h = Mth.clamp(height - 16, 200, 320);
        left = (width - w) / 2;
        top = (height - h) / 2;
    }

    EditBox searchBox(String value) {
        EditBox search = addRenderableWidget(new EditBox(font, left + w - 8 - SEARCH_W, top + 3, SEARCH_W, 14, Txt.of("screen.search", "Search")));
        search.setHint(Txt.of("screen.search", "Search"));
        search.setMaxLength(30);
        search.setValue(value);
        return search;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ strips

    int fieldW() {
        return w - 22;
    }

    double most() {
        return Math.max(0, length - fieldH());
    }

    void row(int height, Strip strip) {
        rows.add(new Row(height, strip));
        length += height;
    }

    /** Words over the width of the page. */
    void words(Component text, int color, int indent) {
        for (FormattedCharSequence s : font.split(text, fieldW() - indent)) row(LINE, (g, y) -> g.drawString(font, s, FIELD_X + indent, y + 1, color, false));
    }

    void heading(Component text) {
        row(18, (g, y) -> {
            Ui.text(g, text, FIELD_X, y + 6, Theme.LABEL);
            Ui.groove(g, FIELD_X, y + 15, fieldW());
        });
    }

    // ------------------------------------------------------------------ things

    void slot(GuiGraphics g, String id, int n, int x, int y, Component says) {
        Ui.sunken(g, x, y, 18, 18, Theme.SLOT);
        picture(g, id, n > 1 ? String.valueOf(n) : null, x + 1, y + 1, says);
    }

    /** A picture that leads to its page. */
    void picture(GuiGraphics g, String id, @Nullable String count, int x, int y, Component says) {
        Ui.thing(g, id, x, y);
        if (count != null) Ui.count(g, count, x, y, Theme.WHITE);
        if (!on(x - 1, y - 1, 18, 18)) return;
        hot = id;
        note = List.of(says);
        Ui.over(g, () -> Ui.fill(g, x, y, 16, 16, 0x60FFFFFF));
    }

    /** Whether the pointer is there, and that is in sight. */
    boolean on(int x, int y, int w, int h) {
        return my >= fieldY() && my < fieldY() + fieldH() && Ui.in(mx, my, x, y, w, h);
    }

    static Component name(String id) {
        if (id.equals(Planner.POWER)) return Txt.of("thing.power", "Power");
        if (id.equals(Planner.HEAT)) return Txt.of("thing.heat", "Heat");
        Fluid f = Ways.fluid(id);
        return f != null ? Status.fluidTitle(f) : ModItems.stack(id, 1).getHoverName();
    }

    static Component what(Fluid f) {
        return switch (f) {
            case WATER -> Txt.of("fluid.water.tip", "For boilers, mixers and heat exchangers. Pipes carry it.");
            case STEAM -> Txt.of("fluid.steam.tip", "Turns steam engines, and the still and the mixer want some.");
            case CRUDE -> Txt.of("fluid.crude.tip", "Oil as it comes out of the ground. An oil still makes something of it.");
            case VAPOR -> Txt.of("fluid.vapor.tip", "The lightest part of oil. Resin is made with it.");
            case ACID -> Txt.of("fluid.acid.tip", "Eats into metal and stone. For cells, and to get ember out of the ground.");
            case HEAVY -> Txt.of("fluid.heavy.tip", "The thick part of oil. Makes grease, or light oil with steam.");
            case LIGHT -> Txt.of("fluid.light.tip", "The thin part of oil. Makes fuel bricks, and burns best in a flame turret.");
            case GREASE -> Txt.of("fluid.grease.tip", "For motors and belts that take less metal.");
            case DRY_STEAM -> Txt.of("fluid.dry_steam.tip", "Steam hot enough for a turbine.");
            case HOT_WATER -> Txt.of("fluid.hot_water.tip", "What a turbine gives back. Led to a heat exchanger it takes less heat than cold water.");
            case LAVA -> Txt.of("fluid.lava.tip", "Pumped out of a lake of it, six times as fast in the Nether. Runs lava engines.");
        };
    }

    static String plain(double n) {
        if (n == Math.rint(n) || n >= 100) return String.valueOf(Math.round(n));
        String s = String.format(Locale.ROOT, n < 0.1 ? "%.2f" : "%.1f", n);
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }

    /** "0.55, loud": the number tells machines apart, the word says what to think of it. */
    static Component noise(double din) {
        Component how = din <= 0 ? Txt.of("noise.silent", "silent") : din < 0.2 ? Txt.of("noise.quiet", "quiet") : din < 0.6 ? Txt.of("noise.audible", "can be heard")
                : din < 1.2 ? Txt.of("noise.loud", "loud") : Txt.of("noise.very_loud", "very loud");
        return din <= 0 ? how : Txt.of("noise.is", "%s, %s", plain(din), how);
    }

    // ------------------------------------------------------------------ a way, and who uses something

    /** What can be done already comes first, what still needs research after it. */
    static List<Ways.Way> openFirst(List<Ways.Way> ways) {
        List<Ways.Way> out = new ArrayList<>(ways);
        out.sort((a, b) -> Boolean.compare(ClientTech.has(b.tech()), ClientTech.has(a.tech())));
        return out;
    }

    /** Who does it, what goes in, what comes out, and how long that takes; under it the research it needs. */
    void way(Ways.Way way) {
        Tech tech = way.tech() == null ? null : TechTree.byId(way.tech());
        Component more = more(way.note());
        int lines = (tech == null ? 0 : 1) + (more == null ? 0 : 1);
        row(22 + LINE * lines, (g, y) -> {
            int x = FIELD_X;
            double time = 0;
            List<Component> times = new ArrayList<>();
            for (Ways.Maker m : way.makers()) {
                if (time == 0) time = m.ticks();
                times.add(m.ticks() <= 0 ? name(m.item()) : Txt.of("page.maker", "%s: %s", name(m.item()), Words.seconds(m.ticks())));
            }
            for (int i = 0; i < way.makers().size(); i++) {
                Ui.raised(g, x, y + 1, 18, 18, Theme.PLATE, Theme.PLATE_LIGHT, Theme.PLATE_DARK);
                picture(g, way.makers().get(i).item(), null, x + 1, y + 2, times.get(i));
                x += 18;
            }
            x += 6;
            for (int i = 0; i < way.in().size(); i++) {
                Ing in = way.in().get(i);
                // The game's own recipes may leave a choice
                boolean open = way.recipe() != null && way.recipe().id().indexOf(':') >= 0;
                ItemStack show = open ? Words.example(way.recipe(), i) : null;
                Component says = in.count() == 0 ? name(in.item()) : open ? Words.ingredient(way.recipe(), i) : Words.item(in, true);
                slot(g, show == null || show.isEmpty() ? in.item() : ModItems.id(show), in.count(), x, y + 1, says);
                x += 18;
            }
            for (FluidAmount f : way.fluidIn()) {
                slot(g, Ways.id(f.fluid()), f.amount(), x, y + 1, Words.fluid(f));
                x += 18;
            }
            Ui.arrow(g, x + 2, y + 10, 14, 0);
            x += 19;
            for (Ing i : way.out()) {
                slot(g, i.item(), i.count(), x, y + 1, Words.item(i, true));
                x += 18;
            }
            if (way.fluidOut() != null) {
                slot(g, Ways.id(way.fluidOut().fluid()), way.fluidOut().amount(), x, y + 1, Words.fluid(way.fluidOut()));
                x += 18;
            }
            if (time > 0) {
                Component t = Component.literal(Words.seconds(time));
                int tx = FIELD_X + fieldW() - font.width(t);
                if (tx > x) Ui.text(g, t, tx, y + 6, Theme.SOFT);
                if (on(tx, y + 4, font.width(t), 12)) note = times;
            }
            int line = y + 21;
            if (more != null) {
                Ui.clipped(g, more, FIELD_X + 2, line, fieldW() - 2, Theme.SOFT);
                line += LINE;
            }
            if (tech != null) research(g, tech, line);
        });
    }

    void research(GuiGraphics g, Tech tech, int y) {
        boolean done = ClientTech.has(tech.id());
        Component says = done ? Txt.of("page.tech_done", "Research: %s, done", tech.name()) : Txt.of("page.tech", "Needs research: %s", tech.name());
        boolean here = on(FIELD_X + 2, y - 1, Math.min(fieldW(), font.width(says)), LINE);
        Ui.clipped(g, says, FIELD_X + 2, y, fieldW() - 2, here ? Theme.COPPER : done ? Theme.SOFT : Theme.ALERT);
        if (!here) return;
        hotTech = tech;
        note = List.of(Txt.of("page.to_board", "Click to see it on the research board"));
    }

    @Nullable
    static Component more(Ways.Note n) {
        return switch (n) {
            case NONE -> null;
            case ON_TOP -> Txt.of("way.on_top", "Place it on top");
            case AT_WATER -> Txt.of("way.at_water", "On or beside water");
            case AT_LAVA -> Txt.of("way.at_lava", "Beside a lake of lava. Six times as slow outside the Nether");
            case BURNS_FUEL -> Txt.of("way.burns", "Burns fuel, such as coal");
            case NEEDS_HEAT -> Txt.of("way.heat", "With heat pipes from a reactor");
            case IN_TUNE -> Txt.of("way.in_tune", "If the reactor was in tune most of the time");
            case OUT_OF_TUNE -> Txt.of("way.out_of_tune", "If the reactor was not in tune");
        };
    }

    /** "Fits into:" and a row of them. */
    void users(Component says, List<String> by) {
        words(says, Theme.SOFT, 0);
        int across = Math.max(1, fieldW() / 18);
        for (int i = 0; i < by.size(); i += across) {
            List<String> some = by.subList(i, Math.min(by.size(), i + across));
            row(20, (g, y) -> {
                for (int k = 0; k < some.size(); k++) slot(g, some.get(k), 0, FIELD_X + 18 * k, y, name(some.get(k)));
            });
        }
    }

    // ------------------------------------------------------------------ the list of everything

    /** The groups of {@link MachineContent#groups}, in that order, and then the fluids. */
    static List<Component> groups() {
        return List.of(Txt.of("group.belts", "Belts, arms, pipes and power poles"), Txt.of("group.machines", "Machines"), Txt.of("group.land", "The land, Skarn and turrets"),
                Txt.of("group.trains", "Trains"), Txt.of("group.drones", "Drones and plans"), Txt.of("group.logic", "Signals and numbers"),
                Txt.of("group.gear", "Weapons, armour plug-ins and vehicles"), Txt.of("group.heavy", "Heavy industry"), Txt.of("group.parts", "Tools, parts and punch cards"),
                Txt.of("group.fluids", "Fluids"));
    }

    void list(String sought) {
        String want = sought.trim().toLowerCase(Locale.ROOT);
        List<Component> names = groups();
        int k = 0;
        List<String> ours = new ArrayList<>();
        for (List<? extends Reg<? extends Item>> group : MachineContent.groups()) {
            List<String> ids = new ArrayList<>();
            for (Reg<? extends Item> r : group) ids.add(r.id.toString());
            ours.addAll(ids);
            entries(names.get(k++), ids, want);
        }
        List<String> fluids = new ArrayList<>();
        for (Fluid f : Fluid.values()) fluids.add(Ways.id(f));
        entries(names.get(k), fluids, want);
        if (want.isEmpty()) return;
        // The game's own that our recipes know are found by name, but not listed
        List<String> theirs = new ArrayList<>();
        for (String id : Ways.known()) if (!ours.contains(id) && Ways.fluid(id) == null) theirs.add(id);
        entries(Txt.of("group.minecraft", "Minecraft's own"), theirs, want);
        if (rows.isEmpty()) words(Txt.of("page.nothing", "Nothing is called that."), Theme.SOFT, 0);
    }

    /** Those of a group that match what is typed: by name, or by the words about them. */
    void entries(Component title, List<String> ids, String want) {
        List<String> hits = new ArrayList<>();
        for (String id : ids) if (want.isEmpty() || says(id).toLowerCase(Locale.ROOT).contains(want)) hits.add(id);
        if (hits.isEmpty()) return;
        heading(title);
        int columns = Math.max(1, fieldW() / COLUMN), wide = fieldW() / columns;
        for (int i = 0; i < hits.size(); i += columns) {
            List<String> some = hits.subList(i, Math.min(hits.size(), i + columns));
            row(20, (g, y) -> {
                for (int c = 0; c < some.size(); c++) {
                    String id = some.get(c);
                    int x = FIELD_X + c * wide;
                    boolean here = on(x, y, wide, 20);
                    slot(g, id, 0, x, y + 1, name(id));
                    Ui.clipped(g, name(id), x + 22, y + 6, wide - 24, here ? Theme.COPPER_DARK : Theme.LABEL);
                    if (!here) continue;
                    hot = id;
                    note = about(id);
                }
            });
        }
    }

    static String says(String id) {
        StringBuilder all = new StringBuilder();
        for (Component c : about(id)) all.append(c.getString()).append('\n');
        return all.toString();
    }

    /** The name and the plain lines. */
    static List<Component> about(String id) {
        List<Component> out = new ArrayList<>();
        out.add(name(id));
        Fluid f = Ways.fluid(id);
        if (id.equals(Planner.POWER)) out.add(Txt.of("thing.power.tip", "For everything that runs on it. In power a tick, as machines count it."));
        else if (f != null) out.add(what(f));
        else out.addAll(Txt.plain(ModItems.item(id).getDescriptionId()));
        return out;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, w, h);
        g.pose().popPose();
    }

    /** At the start of every frame: the pointer isn't on anything yet. */
    void begin(int mouseX, int mouseY) {
        mx = mouseX - left;
        my = mouseY - top;
        hot = null;
        hotTech = null;
        act = null;
        note = List.of();
        // The field may have become smaller
        scroll = Mth.clamp(scroll, 0, most());
    }

    /** The strips that are in sight, and the bar. In the panel's own coordinates. */
    void field(GuiGraphics g) {
        int from = fieldY(), high = fieldH();
        g.enableScissor(left + FIELD_X, top + from, left + w - 8, top + from + high);
        int y = from - Mth.floor(scroll);
        for (Row r : rows) {
            if (y + r.height > from && y < from + high) r.strip.draw(g, y);
            y += r.height;
        }
        g.disableScissor();
        if (most() <= 0) return;
        Ui.fill(g, w - 11, from, 4, high, Theme.STONE_DARK);
        int bar = bar();
        Ui.raised(g, w - 11, from + (int) ((high - bar) * scroll / most()), 4, bar, Theme.PLATE, Theme.STONE_LIGHT, Theme.PLATE_DARK);
    }

    int bar() {
        return Math.max(12, fieldH() * fieldH() / Math.max(1, length));
    }

    // ------------------------------------------------------------------ input

    /** A click on the bar at the side. */
    boolean grabs(double x, double y) {
        if (most() <= 0 || !Ui.in(x, y, w - 13, fieldY(), 8, fieldH())) return false;
        pulling = true;
        pull(y);
        return true;
    }

    void pull(double y) {
        int bar = bar();
        scroll = Mth.clamp((y - fieldY() - bar / 2.0) / Math.max(1, fieldH() - bar), 0, 1) * most();
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (!pulling) return super.mouseDragged(mouseX, mouseY, button, dx, dy);
        pull(mouseY - top);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        pulling = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Mth.clamp(scroll - scrollY * 30, 0, most());
        return true;
    }

    /** The keys that move a page. False if it was none of them. */
    boolean scrolls(int key) {
        int page = fieldH() - 20;
        double to = switch (key) {
            case InputConstants.KEY_DOWN -> scroll + 20;
            case InputConstants.KEY_UP -> scroll - 20;
            case InputConstants.KEY_PAGEDOWN -> scroll + page;
            case InputConstants.KEY_PAGEUP -> scroll - page;
            case InputConstants.KEY_HOME -> 0;
            case InputConstants.KEY_END -> most();
            default -> Double.NaN;
        };
        if (Double.isNaN(to)) return false;
        scroll = Mth.clamp(to, 0, most());
        return true;
    }
}
