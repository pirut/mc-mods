package io.github.pirut.clamorworks.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.logistics.ArmBlock;
import io.github.pirut.clamorworks.logistics.ArmKind;
import io.github.pirut.clamorworks.machine.Crafts;
import io.github.pirut.clamorworks.machine.Fuel;
import io.github.pirut.clamorworks.machine.MachineContent;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import org.jetbrains.annotations.Nullable;

/**
 * The handbook. A page for every item and fluid: what it is, how to get it, what it is for; and the list of everything in the mod, to
 * look through or search. Every picture on a page leads to its own page. What is on them comes from {@link Ways}, and from the game's
 * own recipes for its own items. It opens over whatever screen was there and goes back to it. See {@link Handbook}.
 */
public final class HandbookScreen extends Screen {
    private static final int FIELD_X = 8, FIELD_Y = 21, SEARCH_W = 86, TAB_Y = 3, LINE = 10, COLUMN = 130;
    private static final ItemStack LIST = new ItemStack(Items.BOOK);

    /** What was looked at before: a page or (null) the list, how far down, and what was typed. */
    private record View(@Nullable String id, double scroll, String sought) {}

    private interface Strip {
        void draw(GuiGraphics g, int y);
    }

    /** One strip of the page, as wide as the field. */
    private record Row(int height, Strip strip) {}

    @Nullable
    private final Screen back;
    private final Deque<View> history = new ArrayDeque<>();
    /** What the page is about; null for the list. */
    @Nullable
    private String id;
    private final List<Row> rows = new ArrayList<>();
    private int length;
    private double scroll;
    private String sought = "";
    private EditBox search;

    /** The panel's corner and size, and the pointer from that corner. */
    private int left, top, w, h, mx, my;
    /** What the pointer is on: a thing with a page, a tech, and what to say about it. */
    @Nullable
    private String hot;
    @Nullable
    private Tech hotTech;
    private List<Component> note = List.of();
    /** Dragging the bar at the right. */
    private boolean pulling;

    HandbookScreen(@Nullable Screen back, @Nullable String id) {
        super(Txt.of("page.title", "How it's made"));
        this.back = back;
        this.id = id;
    }

    @Override
    protected void init() {
        w = Mth.clamp(width - 16, 176, 380);
        h = Mth.clamp(height - 16, 200, 320);
        left = (width - w) / 2;
        top = (height - h) / 2;
        search = addRenderableWidget(new EditBox(font, left + w - 8 - SEARCH_W, top + 3, SEARCH_W, 14, Txt.of("screen.search", "Search")));
        search.setHint(Txt.of("screen.search", "Search"));
        search.setMaxLength(30);
        search.setValue(sought);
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

    @Override
    public void onClose() {
        minecraft.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ what is on the page

    private int fieldW() {
        return w - 22;
    }

    private int fieldH() {
        return h - FIELD_Y - 8;
    }

    private double most() {
        return Math.max(0, length - fieldH());
    }

    private void row(int height, Strip strip) {
        rows.add(new Row(height, strip));
        length += height;
    }

    private void fill() {
        rows.clear();
        length = 0;
        scroll = 0;
        if (id == null) list();
        else page(id);
        row(4, (g, y) -> {});
    }

    /** Words over the width of the page. */
    private void words(Component text, int color, int indent) {
        for (FormattedCharSequence s : font.split(text, fieldW() - indent)) row(LINE, (g, y) -> g.drawString(font, s, FIELD_X + indent, y + 1, color, false));
    }

    private void heading(Component text) {
        row(18, (g, y) -> {
            Ui.text(g, text, FIELD_X, y + 6, Theme.LABEL);
            Ui.groove(g, FIELD_X, y + 15, fieldW());
        });
    }

    private void page(String id) {
        Fluid fluid = Ways.fluid(id);
        ItemStack stack = fluid == null ? ModItems.stack(id, 1) : ItemStack.EMPTY;
        header(id, fluid, stack);
        MachineSpec spec = id.startsWith(Clamorworks.MOD_ID + ":") ? MachineSpec.byId(id.substring(Clamorworks.MOD_ID.length() + 1)) : null;
        if (spec != null) facts(facts(spec));
        else if (stack.getItem() instanceof BlockItem b && b.getBlock() instanceof ArmBlock arm) facts(facts(arm.kind));

        heading(Txt.of("page.get", "How to get it"));
        int before = rows.size();
        Ways.Source source = Ways.source(id);
        if (source != null) words(found(source), Theme.SOFT, 0);
        for (Ways.Way way : openFirst(Ways.making(id))) way(way);
        for (Ways.Way way : ofTheGame(id, stack, true)) way(way);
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
        List<Ways.Way> theirs = ofTheGame(id, stack, false);
        if (rows.size() == before && theirs.isEmpty()) {
            words(spec != null || !id.startsWith("minecraft:") && stack.getItem() instanceof BlockItem ? Txt.of("page.place", "To be placed and used. No recipe asks for it.")
                    : Txt.of("page.no_use", "No recipe asks for it."), Theme.SOFT, 0);
        }
        if (theirs.isEmpty()) return;
        heading(Txt.of("page.use_minecraft", "In Minecraft's own recipes"));
        for (Ways.Way way : theirs) way(way);
    }

    /** What can be done already comes first, what still needs research after it. */
    private static List<Ways.Way> openFirst(List<Ways.Way> ways) {
        List<Ways.Way> out = new ArrayList<>(ways);
        out.sort((a, b) -> Boolean.compare(ClientTech.has(b.tech()), ClientTech.has(a.tech())));
        return out;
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
            case CRAFT, CHEM, REFINE, SMELT -> Component.literal(Math.round(s.speed() * 100) + "%");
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

    /** "0.55, loud": the number tells machines apart, the word says what to think of it. */
    private static Component noise(double din) {
        Component how = din <= 0 ? Txt.of("noise.silent", "silent") : din < 0.2 ? Txt.of("noise.quiet", "quiet") : din < 0.6 ? Txt.of("noise.audible", "can be heard")
                : din < 1.2 ? Txt.of("noise.loud", "loud") : Txt.of("noise.very_loud", "very loud");
        return din <= 0 ? how : Txt.of("noise.is", "%s, %s", plain(din), how);
    }

    private static String plain(double n) {
        return n == Math.rint(n) ? String.valueOf((long) n) : String.format(Locale.ROOT, n < 0.1 ? "%.2f" : "%.1f", n);
    }

    private static Component found(Ways.Source s) {
        return switch (s) {
            case GROUND -> Txt.of("found.ground", "Lies in patches at the surface. Put a drill on it: it can't be made or carried.");
            case FAR_GROUND -> Txt.of("found.far_ground", "Lies at the surface far from where the world begins. Only an ore drill with acid gets anything out of it.");
            case WELL -> Txt.of("found.well", "Wells up at the surface here and there. It never runs dry.");
            case NEST -> Txt.of("found.nest", "Skarn grow it, away from where the world begins. Break it for shards.");
            case SKARN -> Txt.of("found.skarn", "Skarn leave it behind when they fall, and broken nests give a lot.");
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
        };
    }

    private static Component what(Fluid f) {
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
        };
    }

    private static Component name(String id) {
        Fluid f = Ways.fluid(id);
        return f != null ? Status.fluidTitle(f) : ModItems.stack(id, 1).getHoverName();
    }

    // ------------------------------------------------------------------ the game's own recipes

    /** What the crafting table and the furnace do with an item, beyond what {@link Ways} knows: the ways to it, or those it goes into. */
    private List<Ways.Way> ofTheGame(String id, ItemStack stack, boolean to) {
        List<Ways.Way> out = new ArrayList<>();
        if (stack.isEmpty() || minecraft.level == null) return out;
        for (Crafts.Craft c : Crafts.all(minecraft.level)) {
            Recipe r = c.recipe();
            boolean hit = to && r.out().get(0).item().equals(id);
            for (int i = 0; !to && !hit && i < r.in().size(); i++) hit = c.takes(i, stack);
            if (hit) out.add(new Ways.Way(Ways.table(r), r.in(), List.of(), r.out(), null, null, r, Ways.Note.NONE));
        }
        for (RecipeHolder<SmeltingRecipe> h : minecraft.level.getRecipeManager().getAllRecipesFor(RecipeType.SMELTING)) {
            if (h.id().getNamespace().equals(Clamorworks.MOD_ID) || h.value().getIngredients().isEmpty()) continue;
            Ingredient in = h.value().getIngredients().get(0);
            ItemStack made = h.value().getResultItem(minecraft.level.registryAccess());
            if (in.getItems().length == 0 || made.isEmpty() || !(to ? made.is(stack.getItem()) : in.test(stack))) continue;
            String from = to ? ModItems.id(in.getItems()[0]) : id, result = ModItems.id(made);
            if (Ways.making(result).stream().anyMatch(w -> w.in().size() == 1 && w.in().get(0).item().equals(from))) continue;
            int ticks = h.value().getCookingTime();
            // The arc kiln takes half a furnace's time, and then its own pace
            List<Ways.Maker> makers = List.of(new Ways.Maker("minecraft:furnace", ticks), new Ways.Maker("clamorworks:arc_kiln", ticks * 0.5 / MachineSpec.ARC_KILN.speed()));
            out.add(new Ways.Way(makers, List.of(new Ing(from, 1)), List.of(), List.of(new Ing(result, made.getCount())), null, null, null, Ways.Note.NONE));
        }
        return out;
    }

    // ------------------------------------------------------------------ a way, and who uses something

    /** Who does it, what goes in, what comes out, and how long that takes; under it the research it needs. */
    private void way(Ways.Way way) {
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

    private void research(GuiGraphics g, Tech tech, int y) {
        boolean done = ClientTech.has(tech.id());
        Component says = done ? Txt.of("page.tech_done", "Research: %s, done", tech.name()) : Txt.of("page.tech", "Needs research: %s", tech.name());
        boolean here = on(FIELD_X + 2, y - 1, Math.min(fieldW(), font.width(says)), LINE);
        Ui.clipped(g, says, FIELD_X + 2, y, fieldW() - 2, here ? Theme.COPPER : done ? Theme.SOFT : Theme.ALERT);
        if (!here) return;
        hotTech = tech;
        note = List.of(Txt.of("page.to_board", "Click to see it on the research board"));
    }

    @Nullable
    private static Component more(Ways.Note n) {
        return switch (n) {
            case NONE -> null;
            case ON_TOP -> Txt.of("way.on_top", "Place it on top");
            case AT_WATER -> Txt.of("way.at_water", "On or beside water");
            case BURNS_FUEL -> Txt.of("way.burns", "Burns fuel, such as coal");
            case NEEDS_HEAT -> Txt.of("way.heat", "With heat pipes from a reactor");
            case IN_TUNE -> Txt.of("way.in_tune", "If the reactor was in tune most of the time");
            case OUT_OF_TUNE -> Txt.of("way.out_of_tune", "If the reactor was not in tune");
        };
    }

    /** "Fits into:" and a row of them. */
    private void users(Component says, List<String> by) {
        words(says, Theme.SOFT, 0);
        int across = Math.max(1, fieldW() / 18);
        for (int i = 0; i < by.size(); i += across) {
            List<String> some = by.subList(i, Math.min(by.size(), i + across));
            row(20, (g, y) -> {
                for (int k = 0; k < some.size(); k++) slot(g, some.get(k), 0, FIELD_X + 18 * k, y, name(some.get(k)));
            });
        }
    }

    private void slot(GuiGraphics g, String id, int n, int x, int y, Component says) {
        Ui.sunken(g, x, y, 18, 18, Theme.SLOT);
        picture(g, id, n > 1 ? String.valueOf(n) : null, x + 1, y + 1, says);
    }

    /** A picture that leads to its page. */
    private void picture(GuiGraphics g, String id, @Nullable String count, int x, int y, Component says) {
        Ui.thing(g, id, x, y);
        if (count != null) Ui.count(g, count, x, y, Theme.WHITE);
        if (!on(x - 1, y - 1, 18, 18)) return;
        hot = id;
        note = List.of(says);
        Ui.over(g, () -> Ui.fill(g, x, y, 16, 16, 0x60FFFFFF));
    }

    /** Whether the pointer is there, and that is in sight. */
    private boolean on(int x, int y, int w, int h) {
        return my >= FIELD_Y && my < FIELD_Y + fieldH() && Ui.in(mx, my, x, y, w, h);
    }

    // ------------------------------------------------------------------ the list

    /** The groups of {@link MachineContent#groups}, in that order, and then the fluids. */
    private static List<Component> groups() {
        return List.of(Txt.of("group.belts", "Belts, arms, pipes and power poles"), Txt.of("group.machines", "Machines"), Txt.of("group.land", "The land, Skarn and turrets"),
                Txt.of("group.trains", "Trains"), Txt.of("group.drones", "Drones and plans"), Txt.of("group.logic", "Signals and numbers"),
                Txt.of("group.gear", "Weapons, armour plug-ins and vehicles"), Txt.of("group.heavy", "Heavy industry"), Txt.of("group.parts", "Tools, parts and punch cards"),
                Txt.of("group.fluids", "Fluids"));
    }

    private void list() {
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
    private void entries(Component title, List<String> ids, String want) {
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

    private static String says(String id) {
        StringBuilder all = new StringBuilder();
        for (Component c : about(id)) all.append(c.getString()).append('\n');
        return all.toString();
    }

    /** The name and the plain lines. */
    private static List<Component> about(String id) {
        List<Component> out = new ArrayList<>();
        out.add(name(id));
        Fluid f = Ways.fluid(id);
        if (f != null) out.add(what(f));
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

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        mx = mouseX - left;
        my = mouseY - top;
        hot = null;
        hotTech = null;
        note = List.of();
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.clipped(g, title, 66, 7, w - 8 - SEARCH_W - 72, Theme.LABEL);
        Ui.tab(g, 8, TAB_Y, 17, false);
        Ui.tabSign(g, Ui.BACK, 8, TAB_Y, 17);
        Ui.tab(g, 26, TAB_Y, 17, id == null);
        Ui.tabIcon(g, LIST, 26, TAB_Y, 17);
        Ui.tab(g, 44, TAB_Y, 17, false);
        Ui.tabIcon(g, ModItems.stack("reckoner", 1), 44, TAB_Y, 17);
        switch (tab(mx, my)) {
            case 0 -> note = List.of(Txt.of("page.back", "Back"));
            case 1 -> note = List.of(Txt.of("page.list", "Everything in the mod"));
            case 2 -> note = List.of(Txt.of("page.board", "Research board"));
            default -> {
            }
        }
        g.enableScissor(left + FIELD_X, top + FIELD_Y, left + w - 8, top + FIELD_Y + fieldH());
        int y = FIELD_Y - Mth.floor(scroll);
        for (Row r : rows) {
            if (y + r.height > FIELD_Y && y < FIELD_Y + fieldH()) r.strip.draw(g, y);
            y += r.height;
        }
        g.disableScissor();
        if (most() > 0) {
            Ui.fill(g, w - 11, FIELD_Y, 4, fieldH(), Theme.STONE_DARK);
            int bar = bar();
            Ui.raised(g, w - 11, FIELD_Y + (int) ((fieldH() - bar) * scroll / most()), 4, bar, Theme.PLATE, Theme.STONE_LIGHT, Theme.PLATE_DARK);
        }
        g.pose().popPose();
        Ui.note(g, note, mouseX, mouseY);
    }

    private int bar() {
        return Math.max(12, fieldH() * fieldH() / Math.max(1, length));
    }

    /** Which of the three plates at the top left: 0..2, or -1. */
    private static int tab(double x, double y) {
        return Ui.in(x, y, 8, TAB_Y, 54, 15) ? (int) (x - 8) / 18 : -1;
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
            else board(null);
            return true;
        }
        if (most() > 0 && Ui.in(x, y, w - 13, FIELD_Y, 8, fieldH())) {
            pulling = true;
            pull(y);
            return true;
        }
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        setFocused(null);
        if (hot == null && hotTech == null) return false;
        Ui.click();
        if (hotTech != null) board(hotTech);
        else go(hot);
        return true;
    }

    private void pull(double y) {
        int bar = bar();
        scroll = Mth.clamp((y - FIELD_Y - bar / 2.0) / Math.max(1, fieldH() - bar), 0, 1) * most();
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

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        // While the search has the keyboard, letters are only letters
        if (search.canConsumeInput() && key != InputConstants.KEY_ESCAPE) {
            search.keyPressed(key, scan, modifiers);
            return true;
        }
        int page = fieldH() - 20;
        switch (key) {
            case InputConstants.KEY_BACKSPACE -> back();
            case InputConstants.KEY_DOWN -> scroll = Mth.clamp(scroll + 20, 0, most());
            case InputConstants.KEY_UP -> scroll = Mth.clamp(scroll - 20, 0, most());
            case InputConstants.KEY_PAGEDOWN -> scroll = Mth.clamp(scroll + page, 0, most());
            case InputConstants.KEY_PAGEUP -> scroll = Mth.clamp(scroll - page, 0, most());
            case InputConstants.KEY_HOME -> scroll = 0;
            case InputConstants.KEY_END -> scroll = most();
            default -> {
                if (!minecraft.options.keyInventory.matches(key, scan)) return super.keyPressed(key, scan, modifiers);
                onClose();
            }
        }
        return true;
    }
}
