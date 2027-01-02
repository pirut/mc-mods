package io.github.pirut.clamorworks.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.ClientHands;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.craft.Bench;
import io.github.pirut.clamorworks.core.craft.Handiwork;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.logistics.ArmBlock;
import io.github.pirut.clamorworks.logistics.ArmKind;
import io.github.pirut.clamorworks.machine.Fuel;
import io.github.pirut.clamorworks.machine.Hands;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * The handbook. A page for every item and fluid: what it is, how to get it, what it is for; and the list of everything in the mod, to
 * look through or search. Every picture on a page leads to its own page. What is on them comes from {@link Ways}, and from the game's
 * own recipes for its own items. It opens over whatever screen was there and goes back to it. See {@link Handbook}.
 */
public final class HandbookScreen extends PageScreen {
    private static final int FIELD_Y = 21;
    private static final ItemStack LIST = new ItemStack(Items.BOOK);

    /** What was looked at before: a page or (null) the list, how far down, and what was typed. */
    private record View(@Nullable String id, double scroll, String sought) {}

    private final Deque<View> history = new ArrayDeque<>();
    /** What the page is about; null for the list. */
    @Nullable
    private String id;
    private String sought = "";
    private EditBox search;

    /** Making the thing of this page by hand, and which of the choices is pointed at. */
    @Nullable
    private ByHand hand;
    private int choice;
    /** The state of research the page was laid out for. */
    private int tech;

    HandbookScreen(@Nullable Screen back, @Nullable String id) {
        super(Txt.of("page.title", "How it's made"), back);
        this.id = id;
    }

    @Override
    protected void init() {
        measure();
        search = searchBox(sought);
        search.setResponder(this::find);
        // Again after a look at the research board, or in a window of another size
        double was = scroll;
        fill();
        scroll = Mth.clamp(was, 0, most());
    }

    // ------------------------------------------------------------------ going about

    /** Turns to a page, or with null to the list. */
    void go(@Nullable String to) {
        if (to == null && id == null) search.setValue("");
        if (to == null ? id == null : to.equals(id)) return;
        history.push(new View(id, scroll, sought));
        turn(new View(to, 0, ""));
    }

    private void turn(View v) {
        id = v.id;
        sought = v.sought;
        search.setResponder(text -> {});
        search.setValue(sought);
        search.setResponder(this::find);
        setFocused(null);
        fill();
        scroll = Mth.clamp(v.scroll, 0, most());
    }

    private void back() {
        if (history.isEmpty()) onClose();
        else turn(history.pop());
    }

    /** Typing searches the list, from wherever one is. */
    private void find(String words) {
        if (id != null) {
            history.push(new View(id, scroll, ""));
            id = null;
        }
        sought = words;
        fill();
    }

    void openPointed() {
        if (hot != null) go(hot);
    }

    /** To the research board, at a tech. If that is where we came from, back to it. */
    private void board(@Nullable Tech at) {
        if (back instanceof LoomScreen loom) {
            loom.turnTo(at);
            minecraft.setScreen(loom);
        } else {
            minecraft.setScreen(new LoomScreen(this, Handbook.desk(), at));
        }
    }

    /** To the planner, for the thing of this page; if that is where we came from, back to it. */
    private void plan() {
        PlannerScreen to = back instanceof PlannerScreen p ? p : new PlannerScreen(this);
        if (id != null) to.pick(id);
        minecraft.setScreen(to);
    }

    // ------------------------------------------------------------------ what is on the page

    @Override
    int fieldY() {
        return FIELD_Y;
    }

    @Override
    int fieldH() {
        return h - FIELD_Y - (ClientHands.lines().isEmpty() ? 8 : 30);
    }

    private void fill() {
        rows.clear();
        length = 0;
        scroll = 0;
        hand = null;
        tech = ClientTech.version();
        if (id == null) list(sought);
        else page(id);
        row(4, (g, y) -> {});
    }

    private void page(String id) {
        Fluid fluid = Ways.fluid(id);
        ItemStack stack = fluid == null ? ModItems.stack(id, 1) : ItemStack.EMPTY;
        header(id, fluid, stack);
        MachineSpec spec = id.startsWith(Clamorworks.MOD_ID + ":") ? MachineSpec.byId(id.substring(Clamorworks.MOD_ID.length() + 1)) : null;
        if (spec != null) facts(facts(spec));
        else if (stack.getItem() instanceof BlockItem b && b.getBlock() instanceof ArmBlock arm) facts(facts(arm.kind));

        heading(Txt.of("page.get", "How to get it"));
        if (!stack.isEmpty()) byHand(id);
        int before = rows.size();
        Ways.Source source = Ways.source(id);
        if (source != null) words(found(source), Theme.SOFT, 0);
        for (Ways.Way way : openFirst(Ways.making(id))) way(way);
        for (Ways.Way way : GameWays.making(id)) way(way);
        if (rows.size() == before) {
            words(id.startsWith("minecraft:") ? Txt.of("page.vanilla", "Minecraft's own. Found in the world, or made by its own recipes.")
                    : Txt.of("page.unknown", "Nothing in the factory makes it."), Theme.SOFT, 0);
        }

        heading(Txt.of("page.use", "What it is for"));
        before = rows.size();
        int burns = Fuel.ticks(stack);
        if (burns > 0) users(Txt.of("page.fuel", "Fuel: burns for %s in", Words.seconds(burns)), Ways.burners());
        for (Ways.Use use : Ways.uses(id)) users(says(use.role()), use.by());
        for (Ways.Way way : openFirst(Ways.using(id))) way(way);
        List<Ways.Way> theirs = GameWays.using(id);
        if (rows.size() == before && theirs.isEmpty()) {
            words(spec != null || !id.startsWith("minecraft:") && stack.getItem() instanceof BlockItem ? Txt.of("page.place", "To be placed and used. No recipe asks for it.")
                    : Txt.of("page.no_use", "No recipe asks for it."), Theme.SOFT, 0);
        }
        if (theirs.isEmpty()) return;
        heading(Txt.of("page.use_minecraft", "In Minecraft's own recipes"));
        for (Ways.Way way : theirs) way(way);
    }

    private static final int HAND_X = 64;

    /** Three plates, for one, five and all; under them what is made on the way, or what is missing. */
    private void byHand(String id) {
        ByHand h = new ByHand(id);
        if (!h.any()) {
            Component why = ByHand.why(id);
            if (why != null) words(why, Theme.SOFT, 0);
            return;
        }
        hand = h;
        choice = 0;
        Tech needs = h.needs();
        // What research it takes is said with its recipe, right below
        row(needs == null ? 40 : 21, (g, y) -> {
            Ui.text(g, Txt.of("hands.by_hand", "By hand"), FIELD_X, y + 5, Theme.LABEL);
            int x = FIELD_X + HAND_X;
            for (int i = 0; i < ByHand.CHOICES; i++) {
                Component says = i == 2 ? h.count(i) > 0 ? Txt.of("hands.all", "All: %s", h.count(i)) : Txt.of("hands.all_none", "All") : Component.literal(String.valueOf(h.count(i)));
                int wide = Math.max(18, font.width(says) + 9);
                boolean can = h.plan(i) != null && h.plan(i).possible(), here = on(x, y + 1, wide, 15);
                Ui.raised(g, x, y + 1, wide, 15, can ? here ? Theme.COPPER : Theme.PLATE : Theme.DIM, can ? here ? Theme.COPPER_LIGHT : Theme.PLATE_LIGHT : Theme.DIM_LIGHT,
                        can ? here ? Theme.COPPER_DARK : Theme.PLATE_DARK : Theme.DIM_DARK);
                Ui.text(g, says, x + (wide - font.width(says)) / 2 + 1, y + 5, can ? Theme.LABEL : Theme.PLATE);
                if (here) {
                    int at = i;
                    choice = i;
                    note = says(h, i, needs);
                    if (can) act = () -> h.make(at);
                }
                x += wide + 3;
            }
            Handiwork.Plan p = h.plan(choice);
            if (p == null) return;
            if (p.possible()) {
                Component t = Component.literal(Words.seconds(p.ticks()));
                Ui.text(g, t, FIELD_X + fieldW() - font.width(t), y + 5, Theme.SOFT);
            }
            if (needs != null) return;
            Map<String, Integer> shown = p.possible() ? p.parts() : p.missing();
            Ui.text(g, p.possible() ? shown.isEmpty() ? Txt.of("hands.ready", "You have all it takes") : Txt.of("hands.parts", "Makes first") : Txt.of("hands.lacks", "Missing"),
                    FIELD_X, y + 24, p.possible() ? Theme.SOFT : Theme.ALERT);
            x = FIELD_X + HAND_X;
            for (Map.Entry<String, Integer> e : shown.entrySet()) {
                if (x + 18 > FIELD_X + fieldW()) break;
                slot(g, e.getKey(), e.getValue(), x, y + 19, Words.item(new Ing(e.getKey(), e.getValue()), true));
                x += 18;
            }
        });
    }

    /** What one of the plates means. */
    private static List<Component> says(ByHand h, int i, @Nullable Tech needs) {
        Handiwork.Plan p = h.plan(i);
        List<Component> out = new ArrayList<>();
        if (needs != null) return List.of(Txt.of("page.tech", "Needs research: %s", needs.name()));
        if (p == null || !p.possible()) {
            out.add(h.count(i) > 0 ? Txt.of("hands.not_enough", "Not enough for %s", h.count(i)) : Txt.of("hands.none", "Not enough for any"));
            if (p != null && !p.missing().isEmpty()) out.add(Txt.of("hands.missing", "Missing: %s", Hands.names(p.missing())));
            return out;
        }
        out.add(Txt.of("hands.make", "Make %s, %s", p.made(), Words.seconds(p.ticks())));
        if (!p.takes().isEmpty()) out.add(Txt.of("hands.takes", "Takes %s", Hands.names(p.takes())));
        if (!p.parts().isEmpty()) out.add(Txt.of("hands.makes_first", "Makes %s on the way", Hands.names(p.parts())));
        return out;
    }

    // ------------------------------------------------------------------ the queue of hand work

    /** Along the bottom edge: a plate for every line, with what is in the making showing how far it is. */
    private void queue(GuiGraphics g) {
        List<ClientHands.Line> lines = ClientHands.lines();
        if (lines.isEmpty()) return;
        int y = h - 27, x = FIELD_X;
        Ui.groove(g, FIELD_X, y - 2, w - 16);
        ClientHands.Line first = null;
        for (int i = 0; i < lines.size() && x + 20 <= w - 8; i++) {
            ClientHands.Line l = lines.get(i);
            Component trouble = HandsHud.trouble(l);
            boolean busy = l.state == Bench.State.BUSY, here = Ui.in(mx, my, x, y + 1, 20, 20);
            if (first == null || busy) first = l;
            Ui.raised(g, x, y + 1, 20, 20, here ? Theme.PLATE_LIGHT : Theme.PLATE, Theme.PLATE_LIGHT, Theme.PLATE_DARK);
            Ui.item(g, ModItems.stack(l.item, 1), x + 2, y + 2);
            if (l.left > 1) Ui.count(g, String.valueOf(l.left), x + 2, y + 1, Theme.WHITE);
            float done = l.done();
            Ui.fill(g, x + 2, y + 18, 16, 2, trouble != null ? Theme.ALERT : Theme.WELL);
            Ui.fill(g, x + 2, y + 18, Math.round(16 * done), 2, Theme.COPPER_LIGHT);
            if (here) {
                int at = i;
                note = new ArrayList<>(List.of(Txt.of("hands.line", "%s %s, %s", l.left, name(l.item), Words.seconds(l.rest()))));
                if (l.making != null && !l.making.item().equals(l.item)) note.add(Txt.of("hands.now", "Making %s for it", Words.item(l.making, true)));
                if (trouble != null) note.add(trouble);
                note.add(Txt.of("hands.take_back", "Click to take it back"));
                act = () -> Hands.takeBack(at, l.item);
            }
            x += 21;
        }
        if (first == null) return;
        Component says = HandsHud.trouble(first);
        if (says == null && first.making != null) says = Txt.of("hands.making", "Making %s", Words.item(first.making, true));
        if (says != null) Ui.clipped(g, says, x + 4, y + 7, w - 12 - x, first.state == Bench.State.BUSY ? Theme.SOFT : Theme.ALERT);
    }

    /** A picture twice the size, the name, and what it is in plain words. */
    private void header(String id, @Nullable Fluid fluid, ItemStack stack) {
        List<FormattedCharSequence> lines = new ArrayList<>();
        int room = fieldW() - 44;
        if (fluid != null) lines.addAll(font.split(what(fluid), room));
        else for (Component c : Txt.plain(stack.getDescriptionId())) lines.addAll(font.split(c, room));
        Component name = name(id);
        row(Math.max(40, 14 + LINE * lines.size()), (g, y) -> {
            Ui.sunken(g, FIELD_X, y, 36, 36, Theme.SLOT);
            g.pose().pushPose();
            g.pose().translate(FIELD_X + 2, y + 2, 0);
            g.pose().scale(2, 2, 2);
            Ui.thing(g, id, 0, 0);
            g.pose().popPose();
            Ui.clipped(g, name, FIELD_X + 42, y + 2, room, Theme.LABEL);
            for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), FIELD_X + 42, y + 14 + LINE * i, Theme.SOFT, false);
        });
    }

    /** Names and values, two to a line. */
    private void facts(List<Component[]> facts) {
        int column = fieldW() / 2;
        for (int i = 0; i < facts.size(); i += 2) {
            List<Component[]> pair = facts.subList(i, Math.min(facts.size(), i + 2));
            row(LINE, (g, y) -> {
                for (int k = 0; k < pair.size(); k++) {
                    int x = FIELD_X + k * column;
                    Ui.text(g, pair.get(k)[0], x, y + 1, Theme.SOFT);
                    int at = font.width(pair.get(k)[0]) + 5;
                    Ui.clipped(g, pair.get(k)[1], x + at, y + 1, column - at - 4, Theme.LABEL);
                }
            });
        }
    }

    private static Component[] fact(Component name, Component value) {
        return new Component[] {name, value};
    }

    private static List<Component[]> facts(MachineSpec s) {
        List<Component[]> out = new ArrayList<>();
        Component power = Txt.of("screen.power", "Power"), pace = Txt.of("page.pace", "Speed");
        if (s.powerUse() > 0) out.add(fact(power, Txt.of("page.uses", "uses %s", plain(s.powerUse()))));
        else if (s.powerMake() > 0) out.add(fact(power, Txt.of("page.makes", "makes %s", plain(s.powerMake()))));
        else if (s.store() > 0) out.add(fact(power, Txt.of("page.stores", "stores %s", plain(s.store()))));
        else out.add(fact(power, s.fuel() ? Txt.of("page.burns", "none, burns fuel") : Txt.of("page.no_power", "needs none")));
        out.add(fact(Txt.of("screen.din", "Noise"), s.category() == Category.REACTOR
                ? Txt.of("page.reactor_noise", "up to %s, by its drive", plain(Reactor.loudest())) : noise(s.din())));
        Component speed = switch (s.category()) {
            case DRILL -> Txt.of("page.dig_pace", "one piece in %s", Words.seconds(MachineSpec.DRILL_TICKS / s.speed()));
            case CRAFT, CHEM, REFINE, SMELT, TUNE -> Component.literal(Math.round(s.speed() * 100) + "%");
            case ECHO -> Txt.of("page.echo_pace", "25% to 400%, by noise");
            case LAVA -> Txt.of("page.lava_pace", "%s lava a second", plain(s.speed() * 20));
            case HUSH -> Txt.of("page.hush_pace", "swallows up to %s noise a second", plain(s.speed()));
            case PUMP, SEEP, BOIL, MOVE, EXCHANGE -> Txt.of("page.flow_pace", "%s a second", plain(s.speed() * 20));
            case ENGINE, TURBINE -> Txt.of("page.steam_pace", "%s steam a second", plain(s.speed() * 20));
            default -> null;
        };
        if (speed != null) out.add(fact(pace, speed));
        int across = s.radius() * 2 + 1;
        out.add(fact(Txt.of("page.size", "Size"), Txt.of("page.size_is", "%s x %s, %s high", across, across, s.height())));
        if (s.tank() > 0) out.add(fact(Txt.of("page.tank", "Holds"), Txt.of("page.tank_is", "%s of each fluid", s.tank())));
        if (s.plates() > 0) out.add(fact(Txt.of("page.plates", "Tuning plates"), Component.literal(String.valueOf(s.plates()))));
        return out;
    }

    private static List<Component[]> facts(ArmKind k) {
        List<Component[]> out = new ArrayList<>();
        out.add(fact(Txt.of("screen.power", "Power"), k.burns() ? Txt.of("page.burns", "none, burns fuel") : Txt.of("page.uses", "uses %s", plain(k.power))));
        out.add(fact(Txt.of("screen.din", "Noise"), noise(k.din / k.cycle)));
        out.add(fact(Txt.of("page.pace", "Speed"), Txt.of("page.arm_pace", "one swing in %s", Words.seconds(k.cycle))));
        int hand = k.hand(ClientTech.research().bonus(TechTree.ARM_LOAD));
        out.add(fact(Txt.of("page.hand", "Takes"), Txt.of("page.hand_is", "%s at a swing", hand)));
        out.add(fact(Txt.of("page.reach", "Reaches"), k.reach == 1 ? Txt.of("page.reach_one", "1 block") : Txt.of("page.reach_more", "%s blocks", k.reach)));
        return out;
    }

    private static Component found(Ways.Source s) {
        return switch (s) {
            case GROUND -> Txt.of("found.ground", "Lies in patches at the surface. Put a drill on it: it can't be made or carried.");
            case FAR_GROUND -> Txt.of("found.far_ground", "Lies at the surface far from where the world begins. Only an ore drill with acid gets anything out of it.");
            case NETHER_GROUND -> Txt.of("found.nether_ground", "Lies in patches in the Nether. Put a drill on it: it can't be made or carried.");
            case NETHER_DEEP -> Txt.of("found.nether_deep", "Lies deep in the Nether, in small patches, and Skarn sleep near it. A drill takes its time with it.");
            case WELL -> Txt.of("found.well", "Wells up at the surface here and there. It never runs dry.");
            case NEST -> Txt.of("found.nest", "Skarn grow it, away from where the world begins. Break it for shards.");
            case SKARN -> Txt.of("found.skarn", "Skarn leave it behind when they fall, and broken nests give a lot.");
            case SEAM -> Txt.of("found.seam", "Lies far apart in the Nether. A Colossus gets up when it is hurt.");
            case COLOSSUS -> Txt.of("found.colossus", "Bring down the Colossus of a Mother Seam, in the Nether.");
            case BELL -> Txt.of("found.bell", "Ringing the Great Bell also gives some.");
            case CREATIVE -> Txt.of("found.creative", "For creative mode only.");
        };
    }

    private static Component says(Ways.Role r) {
        return switch (r) {
            case AMMO -> Txt.of("role.ammo", "Ammunition for");
            case RESEARCH -> Txt.of("role.research", "Research: eaten by");
            case CASTING -> Txt.of("role.casting", "60 of them go into");
            case PLATE -> Txt.of("role.plate", "Fits into");
            case PLUG -> Txt.of("role.plug", "Fits into armour (the plug-in key opens it)");
            case MENDS -> Txt.of("role.mends", "Mends");
            case HOME -> Txt.of("role.home", "Lives in");
            case FEEDS -> Txt.of("role.feeds", "Used up by");
            case PART -> Txt.of("role.part", "Goes into");
        };
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        begin(mouseX, mouseY);
        if (hand != null) hand.look();
        if (tech != ClientTech.version()) {
            // Something was found out meanwhile
            double was = scroll;
            fill();
            scroll = was;
        }
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.clipped(g, title, 84, 7, w - 8 - SEARCH_W - 90, Theme.LABEL);
        Ui.tab(g, 8, TAB_Y, 17, false);
        Ui.tabSign(g, Ui.BACK, 8, TAB_Y, 17);
        Ui.tab(g, 26, TAB_Y, 17, id == null);
        Ui.tabIcon(g, LIST, 26, TAB_Y, 17);
        Ui.tab(g, 44, TAB_Y, 17, false);
        Ui.tabIcon(g, ModItems.stack("reckoner", 1), 44, TAB_Y, 17);
        Ui.tab(g, 62, TAB_Y, 17, false);
        Ui.tabSign(g, Ui.PLAN, 62, TAB_Y, 17);
        switch (tab(mx, my)) {
            case 0 -> note = List.of(Txt.of("page.back", "Back"));
            case 1 -> note = List.of(Txt.of("page.list", "Everything in the mod"));
            case 2 -> note = List.of(Txt.of("page.board", "Research board"));
            case 3 -> note = List.of(Txt.of("page.planner", "Production planner"), Txt.of("page.planner.tip", "How many machines it takes to make so many a minute"));
            default -> {
            }
        }
        field(g);
        queue(g);
        g.pose().popPose();
        Ui.note(g, note, mouseX, mouseY);
    }

    /** Which of the four plates at the top left: 0..3, or -1. */
    private static int tab(double x, double y) {
        return Ui.in(x, y, 8, TAB_Y, 72, 15) ? (int) (x - 8) / 18 : -1;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double x = mouseX - left, y = mouseY - top;
        // The side button of a mouse goes back, as it does elsewhere
        if (button == 3) {
            back();
            return true;
        }
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int tab = tab(x, y);
        if (tab >= 0) {
            Ui.click();
            if (tab == 0) back();
            else if (tab == 1) go(null);
            else if (tab == 2) board(null);
            else plan();
            return true;
        }
        if (grabs(x, y)) return true;
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        setFocused(null);
        if (hot == null && hotTech == null && act == null) return false;
        Ui.click();
        if (act != null) act.run();
        else if (hotTech != null) board(hotTech);
        else go(hot);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        // While the search has the keyboard, letters are only letters
        if (search.canConsumeInput() && key != InputConstants.KEY_ESCAPE) {
            search.keyPressed(key, scan, modifiers);
            return true;
        }
        if (scrolls(key)) return true;
        if (key == InputConstants.KEY_BACKSPACE) back();
        else if (minecraft.options.keyInventory.matches(key, scan)) onClose();
        else return super.keyPressed(key, scan, modifiers);
        return true;
    }
}
