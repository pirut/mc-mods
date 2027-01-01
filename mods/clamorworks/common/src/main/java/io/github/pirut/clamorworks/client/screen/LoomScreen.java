package io.github.pirut.clamorworks.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.client.team.TeamScreen;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.book.DroneBook;
import io.github.pirut.clamorworks.core.book.NetherBook;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.MachineNet;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;

/**
 * Research: every tech as a small plate that turns to copper as it is worked out, tied to the ones it needs. The board can
 * be dragged and zoomed, shown one system at a time, and searched. Opened from a reckoner, whose menu stays open behind it.
 */
public final class LoomScreen extends Screen {
    /** The game's own deepslate tiles, darkened, behind the plates. */
    private static final ResourceLocation GROUND = ResourceLocation.withDefaultNamespace("textures/block/deepslate_tiles.png");
    private static final int GROUND_SHADE = 0x78000000, THREAD_EDGE = 0xFF17171A;
    /** The board's corner in the panel. */
    private static final int FIELD_X = 8, FIELD_Y = 19;
    private static final int CARD_W = 44, CARD_H = 28, STEP_X = 60, STEP_Y = 40, MARGIN = 12;
    /** From nearly all of it at once to the size at which everything can be read. */
    private static final double[] ZOOMS = {0.25, 0.35, 0.5, 0.7, 1};
    /** Below this a plate only shows its icon. */
    private static final double SMALL = 0.45;
    /** What is typed when nothing is called that. */
    private static final int NOTHING = 0xFF6060;
    private static final int TABS_X = 62, TAB_Y = 3, SEARCH_W = 86;

    /** A system has the rows {@code from} to {@code to} of the board to itself (docs/SPEC2.md). */
    private record Area(Component name, String icon, int from, int to) {
        boolean has(Tech t) {
            return t.y() >= from && t.y() <= to;
        }
    }

    private static final List<Area> SYSTEMS = List.of(
            new Area(Txt.of("system.all", "Everything"), "minecraft:book", 0, Integer.MAX_VALUE),
            new Area(Txt.of("system.factory", "Factory"), "clamorworks:cog", 0, 7),
            new Area(Txt.of("system.trains", "Trains"), "minecraft:rail", 8, 9),
            new Area(Txt.of("system.drones", "Drones"), "minecraft:feather", 10, 12),
            new Area(Txt.of("system.logic", "Logic"), "minecraft:comparator", 13, 14),
            new Area(Txt.of("system.gear", "Gear and defence"), "minecraft:crossbow", 15, 18),
            new Area(Txt.of("system.heavy", "Heavy industry"), "minecraft:blast_furnace", 19, 23),
            new Area(Txt.of("system.nether", "The Nether"), "clamorworks:echo_crystal", 24, Integer.MAX_VALUE));

    private final Screen back;
    /** The desk's; null if there is none near, and the board is only to be looked at. */
    private final MachineMenu menu;
    /** The panel's corner and size. */
    private int left, top, w, h;
    /** The systems that have any techs. */
    private final List<Area> tabs = new ArrayList<>();
    private Area system = SYSTEMS.get(0);
    /** What is on the board: the system's techs, and those of others that they hang on. */
    private final List<Tech> shown = new ArrayList<>();
    private final Set<String> shownIds = new HashSet<>();
    /** Where each row of techs is on the board: rows without any take no room. */
    private final Map<Integer, Integer> rows = new HashMap<>();
    private double zoom = 1;
    private EditBox search;
    private String sought = "";
    /** What the search found; empty while there is none. */
    private final List<Tech> found = new ArrayList<>();
    /** The board's point at the field's top left corner. */
    private double camX, camY;
    /** Where it is easing to, if it is. */
    private double goalX, goalY;
    private boolean easing, placed;
    private boolean dragging;
    private double dragged;
    private Tech picked;
    private Button start;
    private int ticks;

    LoomScreen(Screen back, MachineMenu menu) {
        this(back, menu, null);
    }

    /** Opens it at a tech, or with null at the one that is being worked on. */
    LoomScreen(Screen back, MachineMenu menu, Tech at) {
        super(Txt.of("screen.loom", "Research"));
        this.back = back;
        this.menu = menu;
        Research r = ClientTech.research();
        picked = at != null ? at : r.current == null ? null : TechTree.byId(r.current);
        if (picked == null) picked = first(system);
        for (Area s : SYSTEMS) if (TechTree.all().stream().anyMatch(s::has)) tabs.add(s);
        show(system);
    }

    /** Puts one system's techs on the board. */
    private void show(Area s) {
        system = s;
        shown.clear();
        shownIds.clear();
        for (Tech t : TechTree.all()) if (s.has(t)) shownIds.add(t.id());
        for (Tech t : TechTree.all()) if (s.has(t)) shownIds.addAll(t.needs());
        for (Tech t : TechTree.all()) if (shownIds.contains(t.id())) shown.add(t);
        rows.clear();
        shown.stream().map(Tech::y).distinct().sorted().forEach(y -> rows.put(y, rows.size()));
    }

    /** The tech to look at first on the board of a system: one that can be started, if there is any. */
    private static Tech first(Area s) {
        Tech first = null;
        for (Tech t : TechTree.all()) {
            if (!s.has(t)) continue;
            if (ClientTech.research().canStart(t.id())) return t;
            if (first == null) first = t;
        }
        return first;
    }

    /** Techs whose name, or anything they unlock, has the words in it. */
    private void find(String words) {
        sought = words;
        found.clear();
        String want = words.trim().toLowerCase(Locale.ROOT);
        search.setTextColor(Theme.WHITE & 0xFFFFFF);
        if (want.isEmpty()) return;
        if (system != SYSTEMS.get(0)) show(SYSTEMS.get(0));
        for (Tech t : TechTree.all()) {
            boolean hit = t.name().toLowerCase(Locale.ROOT).contains(want);
            for (Recipe r : Recipes.unlockedBy(t.id())) hit |= Words.made(r).getString().toLowerCase(Locale.ROOT).contains(want);
            if (hit) found.add(t);
        }
        if (found.isEmpty()) search.setTextColor(NOTHING);
        else if (!found.contains(picked)) centre(found.get(0));
    }

    /** From a page of the handbook that lies over it. Null: stays where it is. */
    void turnTo(Tech t) {
        if (t == null) return;
        show(SYSTEMS.get(0));
        picked = t;
        centre(t);
    }

    private void pick(Tech t) {
        picked = t;
        refresh();
        centre(t);
    }

    @Override
    protected void init() {
        w = Mth.clamp(width - 16, 176, 520);
        h = Mth.clamp(height - 16, 200, 340);
        left = (width - w) / 2;
        top = (height - h) / 2;
        start = addRenderableWidget(Button.builder(Component.empty(), b -> {
            if (ready(ClientTech.research())) MachineNet.startTech(menu, picked.id());
        }).bounds(left + w - 75, top + h - 25, 67, 18).build());
        search = addRenderableWidget(new EditBox(font, left + w - 8 - SEARCH_W, top + 3, SEARCH_W, 14, Txt.of("screen.search", "Search")));
        search.setHint(Txt.of("screen.search", "Search"));
        search.setMaxLength(30);
        search.setValue(sought);
        search.setResponder(this::find);
        refresh();
        if (!placed) {
            placed = true;
            centre(picked);
            camX = goalX;
            camY = goalY;
            easing = false;
        }
        hold();
    }

    /** Whether the picked tech can be started now. */
    private boolean ready(Research r) {
        return menu != null && r.canStart(picked.id()) && !picked.id().equals(r.current);
    }

    private void refresh() {
        Research r = ClientTech.research();
        start.active = ready(r);
        start.setMessage(picked.id().equals(r.current) ? Txt.of("loom.working", "Working") : start.active ? Txt.of("loom.start", "Start")
                : r.canStart(picked.id()) ? Txt.of("loom.at_desk", "At a desk") : r.has(picked.id()) ? Txt.of("loom.done", "Done")
                : TechTree.deed(picked.id()) != null ? Txt.of("loom.deed", "A deed") : Txt.of("loom.locked", "Locked"));
    }

    private int fieldW() {
        return w - 16;
    }

    private int fieldH() {
        return h - 90;
    }

    private static int cardX(Tech t) {
        return MARGIN + STEP_X * t.x();
    }

    private int cardY(Tech t) {
        return MARGIN + STEP_Y * rows.get(t.y());
    }

    /** How much of the board is in the field. */
    private double viewW() {
        return fieldW() / zoom;
    }

    private double viewH() {
        return fieldH() / zoom;
    }

    private void centre(Tech t) {
        goalX = cardX(t) + CARD_W / 2.0 - viewW() / 2;
        goalY = cardY(t) + CARD_H / 2.0 - viewH() / 2;
        easing = true;
    }

    /** Keeps the cards in reach. */
    private void hold() {
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = 0, y1 = 0;
        for (Tech t : shown) {
            x0 = Math.min(x0, cardX(t) - MARGIN);
            y0 = Math.min(y0, cardY(t) - MARGIN);
            x1 = Math.max(x1, cardX(t) + CARD_W + MARGIN);
            y1 = Math.max(y1, cardY(t) + CARD_H + MARGIN);
        }
        camX = held(camX, x0, x1, viewW());
        camY = held(camY, y0, y1, viewH());
    }

    /** What is smaller than the field sits in its middle. */
    private static double held(double cam, double from, double to, double view) {
        return to - from <= view ? (from + to - view) / 2 : Mth.clamp(cam, from, to - view);
    }

    /** Zooms by steps, keeping what is at a point of the field (in its pixels) where it is. */
    private void zoom(int steps, double atX, double atY) {
        int now = 0;
        while (now < ZOOMS.length - 1 && ZOOMS[now] < zoom - 1e-6) now++;
        double to = ZOOMS[Mth.clamp(now + steps, 0, ZOOMS.length - 1)];
        camX += atX / zoom - atX / to;
        camY += atY / zoom - atY / to;
        zoom = to;
        easing = false;
        hold();
    }

    @Override
    public void tick() {
        ticks++;
        refresh();
        if (!easing) return;
        double x = camX, y = camY;
        camX += (goalX - camX) * 0.25;
        camY += (goalY - camY) * 0.25;
        hold();
        if (Math.abs(camX - x) < 0.2 && Math.abs(camY - y) < 0.2) easing = false;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, w, h);
        Ui.sunken(g, FIELD_X - 1, FIELD_Y - 1, fieldW() + 2, fieldH() + 2, Theme.WELL);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        Research r = ClientTech.research();
        int mx = mouseX - left, my = mouseY - top;
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.text(g, title, 8, 7, Theme.LABEL);
        List<Component> note = footer(g, r, mx, my);
        for (int i = 0; i < tabs.size(); i++) if (tab(g, i, mx, my)) note = List.of(tabs.get(i).name);
        Ui.tab(g, askX(), TAB_Y, 17, false);
        Ui.tabSign(g, Ui.ASK, askX(), TAB_Y, 17);
        if (Ui.in(mx, my, askX(), TAB_Y, 17, 15)) note = List.of(Txt.of("page.title", "How it's made"));
        Ui.tab(g, teamX(), TAB_Y, 17, false);
        Ui.tabIcon(g, ModItems.stack("minecraft:" + DyeColor.byId(ClientTech.teamColor()).getName() + "_banner", 1), teamX(), TAB_Y, 17);
        if (Ui.in(mx, my, teamX(), TAB_Y, 17, 15)) note = List.of(ClientTech.teamName(), Txt.of("team.open", "Click: teams"));

        g.enableScissor(left + FIELD_X, top + FIELD_Y, left + FIELD_X + fieldW(), top + FIELD_Y + fieldH());
        // Whole pixels at full size, or the writing in the plates would swim
        double cx = zoom == 1 ? Math.floor(camX) : camX, cy = zoom == 1 ? Math.floor(camY) : camY;
        g.blit(GROUND, FIELD_X, FIELD_Y, (float) (cx * zoom), (float) (cy * zoom), fieldW(), fieldH(), 16, 16);
        Ui.fill(g, FIELD_X, FIELD_Y, fieldW(), fieldH(), GROUND_SHADE);
        g.pose().translate(FIELD_X, FIELD_Y, 0);
        g.pose().scale((float) zoom, (float) zoom, 1);
        g.pose().translate(-cx, -cy, 0);
        List<Tech> inView = new ArrayList<>();
        for (Tech t : shown) if (inView(t)) inView.add(t);
        // Thousands of little rectangles, so all in one go; then the icons, then the veils over them
        g.drawManaged(() -> {
            threads(g, r);
            for (Tech t : inView) card(g, r, t);
        });
        for (Tech t : inView) icon(g, r, t);
        g.drawManaged(() -> Ui.over(g, () -> {
            for (Tech t : inView) veil(g, r, t);
        }));
        g.disableScissor();
        g.pose().popPose();

        if (note != null) Ui.note(g, note, mouseX, mouseY);
        Tech hot = at(mouseX, mouseY);
        if (hot != null && !dragging) Ui.note(g, about(hot, r), mouseX, mouseY);
    }

    /** The plate that opens the handbook, left of the search. */
    private int askX() {
        return w - 8 - SEARCH_W - 20;
    }

    /** The plate that opens the Team page, left of that. */
    private int teamX() {
        return askX() - 18;
    }

    /** A tech in a few lines: how far it is, and what it brings. */
    private static List<Component> about(Tech t, Research r) {
        List<Component> out = new ArrayList<>();
        out.add(Component.literal(t.name()));
        List<Component> missing = missing(t, r);
        if (t.id().equals(r.current)) out.add(Txt.of("loom.about_working", "Working on it: %s%%", Mth.floor(r.fraction() * 100)));
        else if (r.canStart(t.id())) out.add(Txt.of("loom.about_ready", "Can be started"));
        else if (missing.isEmpty() && !r.has(t.id()) && TechTree.deed(t.id()) != null) out.add(Txt.of("deed." + t.id(), TechTree.deed(t.id())));
        else if (missing.isEmpty()) out.add(Txt.of("loom.done", "Done"));
        else out.addAll(missing);
        List<Component> brings = unlocks(t);
        int shown = brings.size() > 7 ? 6 : brings.size();
        for (int i = 0; i < shown; i++) out.add(Component.literal("- ").append(brings.get(i)));
        if (brings.size() > shown) out.add(Txt.of("loom.more", "and %s more", brings.size() - shown));
        return out;
    }

    /** From one of those plates to the next: closer together where the panel is too narrow for all of them. */
    private int tabStep() {
        return Math.min(18, (teamX() - TABS_X) / Math.max(1, tabs.size()));
    }

    /** One of the small plates that choose a system. True if the pointer is on it. */
    private boolean tab(GuiGraphics g, int i, int mx, int my) {
        int x = TABS_X + tabStep() * i, wide = tabStep() - 1;
        Ui.tab(g, x, TAB_Y, wide, tabs.get(i) == system);
        Ui.tabIcon(g, ModItems.stack(tabs.get(i).icon, 1), x, TAB_Y, wide);
        return Ui.in(mx, my, x, TAB_Y, wide, 15);
    }

    private boolean inView(Tech t) {
        int x = cardX(t), y = cardY(t);
        return x + CARD_W + 4 > camX && x - 4 < camX + viewW() && y + CARD_H + 4 > camY && y - 4 < camY + viewH();
    }

    /** The picked tech in words, and what the pointer should say about it (or null). */
    private List<Component> footer(GuiGraphics g, Research r, int mx, int my) {
        int round = r.level(picked.id()) + (picked.id().equals(r.current) ? 1 : 0);
        Ui.text(g, !TechTree.endless(picked.id()) || round == 0 ? Component.literal(picked.name()) : Txt.of("loom.round", "%s, round %s", picked.name(), round),
                8, h - 60, Theme.LABEL);
        Tech now = r.current == null ? null : TechTree.byId(r.current);
        if (now != null) Ui.right(g, Component.literal((now == picked ? "" : now.name() + " ") + Mth.floor(r.fraction() * 100) + "%"), w - 8, h - 60, Theme.ALERT);
        List<FormattedCharSequence> blurb = font.split(FormattedText.of(picked.blurb()), w - 16);
        for (int i = 0; i < Math.min(2, blurb.size()); i++) g.drawString(font, blurb.get(i), 8, h - 48 + 10 * i, Theme.SOFT, false);
        int x = 8;
        List<Component> note = null;
        for (Map.Entry<String, Integer> e : picked.cards().entrySet()) {
            ItemStack card = ModItems.stack(e.getKey(), 1);
            Ui.item(g, card, x, h - 24);
            if (e.getValue() > 1) Ui.count(g, String.valueOf(e.getValue()), x, h - 24, Theme.WHITE);
            if (Ui.in(mx, my, x, h - 24, 18, 18)) note = List.of(card.getHoverName());
            x += 18;
        }
        String deed = TechTree.deed(picked.id());
        if (deed != null) {
            // No cards will do: somebody has to go and do it
            Component what = Txt.of("deed." + picked.id(), deed);
            Ui.clipped(g, what, x, h - 20, w - 90, r.has(picked.id()) ? Theme.LABEL : Theme.ALERT);
            x += Math.min(w - 90, font.width(what)) + 8;
        } else {
            String times = "x " + r.units(picked);
            Ui.text(g, times, x + 4, h - 20, Theme.LABEL);
            if (Ui.in(mx, my, x + 2, h - 24, font.width(times) + 4, 18)) note = rounds(r);
            x += font.width(times) + 12;
        }
        // What comes of it: each leads to its page
        brought = null;
        List<String> brings = new ArrayList<>();
        for (Recipe made : Recipes.unlockedBy(picked.id())) {
            String id = made.icon() != null ? made.icon() : Ways.id(made.fluidOut().fluid());
            if (!brings.contains(id)) brings.add(id);
        }
        int room = (w - 80 - x - 20) / 18;
        if (!brings.isEmpty() && room > 0) {
            Ui.arrow(g, x, h - 16, 14, 0);
            x += 18;
            for (int i = 0; i < Math.min(room, brings.size()); i++, x += 18) {
                Ui.thing(g, brings.get(i), x, h - 24);
                if (!Ui.in(mx, my, x - 1, h - 25, 18, 18)) continue;
                brought = brings.get(i);
                Fluid f = Ways.fluid(brought);
                note = List.of(f != null ? Status.fluidTitle(f) : ModItems.stack(brought, 1).getHoverName(), Txt.of("page.click", "Click: how it's made"));
            }
            if (brings.size() > room && x + 8 < w - 78) Ui.text(g, "+" + (brings.size() - room), x + 1, h - 20, Theme.SOFT);
        }
        if (note == null && Ui.in(mx, my, 8, h - 62, w - 16, 36)) note = unlocks(picked);
        if (note == null && Ui.in(mx, my, w - 75, h - 25, 67, 18)) {
            if (menu == null && r.canStart(picked.id()) && !picked.id().equals(r.current)) note = List.of(Txt.of("loom.go_to_desk", "Open the board at a research desk to start it"));
            else if (!r.has(picked.id()) && !ready(r)) note = missing(picked, r);
        }
        return note == null || note.isEmpty() ? null : note;
    }

    /** An item or fluid the pointer is on, of those the picked tech brings. */
    private String brought;

    /** What "x 40" means: so many rounds, each of them one set of cards and some seconds of a desk. */
    private List<Component> rounds(Research r) {
        int n = r.units(picked);
        List<Component> out = new ArrayList<>();
        out.add(Txt.of("loom.rounds", "%s rounds, %s each at one desk", n, Words.seconds(picked.ticks())));
        for (Map.Entry<String, Integer> e : picked.cards().entrySet()) {
            out.add(Txt.of("loom.cards", "%s %s in all", n * e.getValue(), ModItems.stack(e.getKey(), 1).getHoverName()));
        }
        return out;
    }

    /** What a tech brings. */
    private static List<Component> unlocks(Tech picked) {
        List<Component> out = new ArrayList<>();
        for (Recipe r : Recipes.unlockedBy(picked.id())) out.add(Words.made(r));
        if (TechTree.endless(picked.id())) out.add(Txt.of("loom.endless", "Again and again, and dearer every time"));
        picked.bonus().forEach((key, by) -> {
            // These two count pieces
            if (key.equals(TechTree.ARM_LOAD)) {
                out.add(Txt.of("bonus.arm_load", "Arms carry 1 more, bulk arms 6 more"));
                return;
            }
            if (key.equals(DroneBook.DRONE_LOAD)) {
                out.add(Txt.of("bonus.drone_load", "Drones carry %s more", Math.round(by)));
                return;
            }
            // And these either are there or not
            if (key.equals(NetherBook.PORTAL_RAIL) || key.equals(NetherBook.SEAM_FINDER)) {
                out.add(key.equals(NetherBook.PORTAL_RAIL) ? Txt.of("bonus.portal_rail", "Trains go through nether portals") : Txt.of("bonus.seam_finder", "The map shows the nearest Mother Seam"));
                return;
            }
            Component what = switch (key) {
                case TechTree.ARM_SPEED -> Txt.of("bonus.arm_speed", "arm speed");
                case TechTree.BORE_YIELD -> Txt.of("bonus.bore_yield", "drill yield");
                case TechTree.TURRET_DAMAGE -> Txt.of("bonus.turret_damage", "turret damage");
                case TechTree.FELT -> Txt.of("bonus.felt", "noise soaked up by wool");
                case TechTree.WORK_SPEED -> Txt.of("bonus.work_speed", "machine speed");
                case TechTree.PLATES -> Txt.of("bonus.plates", "tuning plate effect");
                case TechTree.HUSH -> Txt.of("bonus.hush", "quiet");
                case TechTree.BATTERY -> Txt.of("bonus.battery", "battery size");
                case TechTree.SUN -> Txt.of("bonus.sun", "solar power");
                case NetherBook.BEAM -> Txt.of("bonus.beam_damage", "beam turret damage");
                case NetherBook.ECHO -> Txt.of("bonus.echo_speed", "echo chamber speed");
                case NetherBook.GATE_COST -> Txt.of("bonus.gate_cost", "way for the power through echo gates");
                case NetherBook.HOWL -> Txt.of("bonus.howl", "howler strength");
                case NetherBook.GUARD -> Txt.of("bonus.guard_health", "tuned Skarn health");
                default -> Component.translatableWithFallback("clamorworks.bonus." + key, key.replace('_', ' '));
            };
            MutableComponent line = Component.literal("+" + Math.round(by * 100) + "% ");
            out.add(line.append(what));
        });
        return out;
    }

    private static List<Component> missing(Tech picked, Research r) {
        List<Component> out = new ArrayList<>();
        for (String id : picked.needs()) {
            Tech t = TechTree.byId(id);
            if (t != null && !r.has(id)) out.add(Txt.of("recipe.needs_tech", "Needs %s", t.name()));
        }
        return out;
    }

    /**
     * Copper where both ends are done, light stone where only the needed one is, dark where neither. Uprights pass over
     * the level runs, and those of different rows keep to tracks of their own.
     */
    private void threads(GuiGraphics g, Research r) {
        for (int pass = 0; pass < 6; pass++) {
            int kind = pass % 3;
            boolean upright = pass >= 3;
            for (Tech t : shown) {
                for (String id : t.needs()) {
                    Tech from = TechTree.byId(id);
                    if (from == null || !shownIds.contains(id) || (r.has(t.id()) ? 2 : r.has(id) ? 1 : 0) != kind) continue;
                    int color = kind == 2 ? Theme.COPPER : kind == 1 ? Theme.PLATE_LIGHT : Theme.DIM_LIGHT;
                    int x0 = cardX(from) + CARD_W, y0 = cardY(from) + CARD_H / 2 - 1, x1 = cardX(t), y1 = cardY(t) + CARD_H / 2 - 1;
                    int mid = x1 - 5 - 3 * (t.y() % 4);
                    if (!upright) {
                        run(g, x0, y0, mid + 2 - x0, 2, color);
                        run(g, mid, y1, x1 - mid, 2, color);
                    } else if (y0 != y1) {
                        int high = Math.min(y0, y1), tall = Math.abs(y1 - y0) + 2;
                        run(g, mid, high, 2, tall, color);
                        // Open the corners the edge has closed
                        Ui.fill(g, mid - 1, y0, 1, 2, color);
                        Ui.fill(g, mid + 2, y1, 1, 2, color);
                    }
                }
            }
        }
    }

    /** A stretch of thread with a dark edge. */
    private static void run(GuiGraphics g, int x, int y, int w, int h, int color) {
        Ui.fill(g, x - 1, y - 1, w + 2, h + 2, THREAD_EDGE);
        Ui.fill(g, x, y, w, h, color);
    }

    private void card(GuiGraphics g, Research r, Tech t) {
        int x = cardX(t), y = cardY(t);
        boolean working = t.id().equals(r.current), done = r.has(t.id()) && !working, ready = !done && !working && r.canStart(t.id());
        boolean open = done || working || ready;
        Ui.outline(g, x - 1, y - 1, CARD_W + 2, CARD_H + 2, t == picked ? Theme.WHITE : THREAD_EDGE);
        if (t == picked) Ui.outline(g, x - 2, y - 2, CARD_W + 4, CARD_H + 4, Theme.WHITE);
        double progress = done ? 1 : working ? r.fraction() : 0;
        if (done) Ui.raised(g, x, y, CARD_W, CARD_H, Theme.COPPER, Theme.COPPER_LIGHT, Theme.COPPER_DARK);
        else if (open) Ui.raised(g, x, y, CARD_W, CARD_H, Theme.PLATE, Theme.PLATE_LIGHT, Theme.PLATE_DARK);
        else Ui.raised(g, x, y, CARD_W, CARD_H, Theme.DIM, Theme.DIM_LIGHT, Theme.DIM_DARK);
        if (working) {
            // Copper creeps over the plate from the left, its front glowing now and then
            int lit = Mth.clamp((int) Math.round(CARD_W * progress), 2, CARD_W - 2);
            Ui.raised(g, x, y, lit, CARD_H, Theme.COPPER, Theme.COPPER_LIGHT, Theme.COPPER_DARK);
            Ui.fill(g, x + lit - 1, y + 1, 1, CARD_H - 2, ticks / 10 % 2 == 0 ? Theme.FIRE_CORE : Theme.FIRE);
        }
        if (zoom < SMALL) return;
        Ui.sunken(g, x + 4, y + 5, 18, 18, open ? Theme.SLOT : Theme.DIM_DARK);
        if (!open) return;
        // The holes: each tech has its own pattern, punched column by column as the work goes on
        int pattern = t.id().hashCode() * 0x9E3779B1;
        for (int c = 0; c < 6; c++) {
            for (int row = 0; row < 5; row++) {
                if ((pattern >>> c * 5 + row & 1) == 0) continue;
                int hx = x + 25 + c * 3, hy = y + 5 + row * 4;
                if (progress >= (c + 1) / 6.0) Ui.fill(g, hx, hy, 2, 3, Theme.WELL);
                else Ui.fill(g, hx, hy + 1, 2, 1, Theme.PLATE_DARK);
            }
        }
    }

    private void icon(GuiGraphics g, Research r, Tech t) {
        ItemStack icon = ModItems.stack(t.icon(), 1);
        if (zoom >= SMALL) {
            Ui.item(g, icon, cardX(t) + 5, cardY(t) + 6);
            if (TechTree.endless(t.id()) && r.level(t.id()) > 0) Ui.count(g, String.valueOf(r.level(t.id())), cardX(t) + 5, cardY(t) + 6, Theme.WHITE);
            return;
        }
        // From afar the icon is all there is to see
        g.pose().pushPose();
        g.pose().translate(cardX(t) + CARD_W / 2f - 13, cardY(t) + CARD_H / 2f - 13, 0);
        g.pose().scale(1.625f, 1.625f, 1);
        Ui.item(g, icon, 0, 0);
        g.pose().popPose();
    }

    /** Over what can't be had yet, and over what the search didn't find. */
    private void veil(GuiGraphics g, Research r, Tech t) {
        int x = cardX(t), y = cardY(t);
        if (!found.isEmpty() && !found.contains(t)) Ui.fill(g, x, y, CARD_W, CARD_H, 0xB0202024);
        else if (!r.has(t.id()) && !t.id().equals(r.current) && !r.canStart(t.id())) {
            if (zoom < SMALL) Ui.fill(g, x, y, CARD_W, CARD_H, Theme.DIM_VEIL);
            else Ui.fill(g, x + 5, y + 6, 16, 16, Theme.DIM_VEIL);
        }
    }

    // ------------------------------------------------------------------ input

    private boolean inField(double mouseX, double mouseY) {
        return Ui.in(mouseX - left, mouseY - top, FIELD_X, FIELD_Y, fieldW(), fieldH());
    }

    /** The card at a point of the screen, or null. */
    private Tech at(double mouseX, double mouseY) {
        if (!inField(mouseX, mouseY)) return null;
        double x = (mouseX - left - FIELD_X) / zoom + camX, y = (mouseY - top - FIELD_Y) / zoom + camY;
        for (Tech t : shown) if (Ui.in(x, y, cardX(t) - 2, cardY(t) - 2, CARD_W + 4, CARD_H + 4)) return t;
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double mx = mouseX - left, my = mouseY - top;
        if (button == 0 && (brought != null || Ui.in(mx, my, askX(), TAB_Y, 17, 15))) {
            Ui.click();
            // A page that led here is turned to, rather than one more laid on top
            if (back instanceof HandbookScreen page) {
                minecraft.setScreen(page);
                page.go(brought);
            } else {
                Handbook.open(this, brought);
            }
            return true;
        }
        if (button == 0 && Ui.in(mx, my, teamX(), TAB_Y, 17, 15)) {
            Ui.click();
            minecraft.setScreen(new TeamScreen(this));
            return true;
        }
        if (button == 0 && Ui.in(mx, my, TABS_X, TAB_Y, tabStep() * tabs.size(), 15)) {
            show(tabs.get((int) (mx - TABS_X) / tabStep()));
            search.setValue("");
            if (!system.has(picked)) picked = first(system);
            centre(picked);
            refresh();
            Ui.click();
            return true;
        }
        if (button != 0 || !inField(mouseX, mouseY)) return super.mouseClicked(mouseX, mouseY, button);
        setFocused(null);
        dragging = true;
        dragged = 0;
        easing = false;
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (!dragging || button != 0) return super.mouseDragged(mouseX, mouseY, button, dx, dy);
        dragged += Math.abs(dx) + Math.abs(dy);
        camX -= dx / zoom;
        camY -= dy / zoom;
        hold();
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!dragging || button != 0) return super.mouseReleased(mouseX, mouseY, button);
        dragging = false;
        Tech t = dragged < 4 ? at(mouseX, mouseY) : null;
        if (t != null) {
            if (t != picked) Ui.click();
            pick(t);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!inField(mouseX, mouseY)) return false;
        if (hasShiftDown() || scrollX != 0) {
            easing = false;
            camX -= (scrollX + (hasShiftDown() ? scrollY : 0)) * 30 / zoom;
            hold();
        } else {
            zoom((int) Math.signum(scrollY), mouseX - left - FIELD_X, mouseY - top - FIELD_Y);
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        // Enter goes through what the search found; while it has the keyboard, letters are only letters
        if (search.canConsumeInput() && key != InputConstants.KEY_ESCAPE) {
            if ((key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) && !found.isEmpty()) {
                pick(found.get((found.indexOf(picked) + 1) % found.size()));
                return true;
            }
            search.keyPressed(key, scan, modifiers);
            return true;
        }
        if (minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
