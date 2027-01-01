package io.github.pirut.clamorworks.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.client.heat.EchoLine;
import io.github.pirut.clamorworks.client.heat.HeatPanel;
import io.github.pirut.clamorworks.client.logic.LedgerScreen;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.machine.Crafts;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.MachineLayout;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.MachineNet;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

/** The screen of every machine, laid out by {@link MachineLayout} and drawn with {@link Ui}'s parts. */
public final class MachineScreen extends AbstractContainerScreen<MachineMenu> {
    /** Cards the reckoner reads, slot by slot. */
    private static final String[] CARDS = {"brass_card", "verdigris_card", "iron_card", "tar_card", "volt_card", "star_card", "echo_card"};
    private static final int BUTTON_Y = 62;
    /** The still's choice of recipe, at the right of the title. */
    private static final int CUT_X = 99, CUT_Y = 4, CUT_W = 70, CUT_H = 14;

    /** The plates at the right of the title: search, our recipes, the crafting table's (fabricators only), and the handbook's. */
    private static final int PAGE_X = 106, PAGE_Y = 3, PAGE_W = 15, PAGE_STEP = 16, ASK_X = PAGE_X + 3 * PAGE_STEP, CUT_ASK_X = CUT_X - 18;
    private static final ItemStack TABLE_ICON = new ItemStack(Items.CRAFTING_TABLE);

    /**
     * For the logic package, set at client start: a machine's condition in a few words (null if it has none and always
     * runs; empty if it can't have one), and what a click on that line does. While {@code condition} itself is null the line isn't there.
     */
    public static Function<MachineMenu, Component> condition;
    public static Consumer<MachineMenu> editCondition;

    private final MachineSpec spec;
    private final MachineLayout layout;
    /** The tray's two pages: our recipes, and the crafting table's. Only fabricators have the second. */
    private boolean minecraftPage;
    /** Whether the tray has been turned to the chosen recipe, or by the player. */
    private boolean turned;
    /** What the tray holds: the page's recipes, as far as they match the search. */
    private List<Recipe> tray = List.of();
    private int firstRow;
    /** Takes the title's place while it is open. Fabricators only. */
    private EditBox search;
    private boolean searching;
    private String sought = "";
    /** The pointer, from the panel's corner. */
    private int mx, my;
    /** What the pointer is on, if that has something to say. */
    private List<Component> note = List.of();

    // What is under a drill, looked up once a second
    private int oreIn;
    private Component oreName = Component.empty();
    private float oreLeft;
    private int oreUnits;

    /** The bell's, and the still's; null on other machines. */
    private Button ring, cut;
    /** What a reactor, a mast, a pump or an exchanger has inside; null on other machines. */
    private final HeatPanel heavy;

    public MachineScreen(MachineMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        spec = menu.spec;
        layout = MachineLayout.of(spec);
        heavy = HeatPanel.of(menu);
        imageWidth = MachineLayout.WIDTH;
        imageHeight = layout.height;
    }

    @Override
    protected void init() {
        super.init();
        search = null;
        if (spec.category() == Category.CRAFT) {
            search = addRenderableWidget(new EditBox(font, leftPos + 8, topPos + 4, 95, 14, Txt.of("screen.search", "Search")));
            search.setHint(Txt.of("screen.search", "Search"));
            search.setMaxLength(30);
            search.setValue(sought);
            search.setResponder(text -> {
                sought = text;
                fillTray();
            });
            search.visible = searching;
        }
        fillTray();
        ring = cut = null;
        if (heavy != null) heavy.init(this::button);
        switch (spec.category()) {
            case RESEARCH -> {
                button(Txt.of("screen.research", "Research"), 7, BUTTON_Y, 66, 16, () -> minecraft.setScreen(new LoomScreen(this, menu)));
                button(Txt.of("screen.ledger", "Ledger"), 76, BUTTON_Y, 45, 16, () -> minecraft.setScreen(new LedgerScreen(this)));
                button(Txt.of("screen.din", "Noise"), 124, BUTTON_Y, 45, 16, () -> minecraft.setScreen(new DinScreen(this)));
            }
            case BELL -> ring = button(Txt.of("screen.ring", "Ring"), 7, BUTTON_Y, 162, 16, () -> MachineNet.ringBell(menu));
            case REFINE -> cut = button(Component.empty(), CUT_X, CUT_Y, CUT_W, CUT_H, this::nextCut);
            default -> {
            }
        }
        refresh();
    }

    /** One of the game's own buttons, placed from the panel's corner. */
    private Button button(Component label, int x, int y, int w, int h, Runnable press) {
        return addRenderableWidget(Button.builder(label, b -> press.run()).bounds(leftPos + x, topPos + y, w, h).build());
    }

    /** Turns to the chosen recipe, once, as soon as the server has said which one that is. */
    private void turnToChosen() {
        Recipe r = menu.recipe();
        if (turned || r == null || !layout.picker) return;
        turned = true;
        minecraftPage = r.id().indexOf(':') >= 0;
        fillTray();
        for (int at = 0; at < tray.size(); at++) {
            if (tray.get(at).id().equals(r.id())) firstRow = Mth.clamp(at / MachineLayout.PICK_COLUMNS - 1, 0, lastRow());
        }
    }

    /** Keeps the buttons in step with the machine. */
    private void refresh() {
        turnToChosen();
        if (ring != null) ring.active = menu.status() == Status.BELL_READY;
        if (cut == null) return;
        Recipe r = menu.recipe();
        cut.visible = r != null;
        if (r == null) return;
        cut.setMessage(Words.made(r));
        cut.active = cutAfter(r) != r;
    }

    @Override
    protected void containerTick() {
        refresh();
        if (heavy != null) heavy.tick();
        if (--oreIn <= 0) {
            oreIn = 20;
            if (spec.category() == Category.DRILL) lookDown();
        }
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        mx = mouseX - leftPos;
        my = mouseY - topPos;
        note = List.of();
        super.render(g, mouseX, mouseY, partial);
        renderTooltip(g, mouseX, mouseY);
        if (menu.getCarried().isEmpty() && (hoveredSlot == null || !hoveredSlot.hasItem())) Ui.note(g, note, mouseX, mouseY);
    }

    /** After the slots, before the tooltip: the game's own mark on the slot under the pointer. */
    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        if (hoveredSlot != null && hoveredSlot.isActive() && !hoveredSlot.isHighlightable()) renderSlotHighlight(g, hoveredSlot.x, hoveredSlot.y, 0);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        g.pose().pushPose();
        g.pose().translate(leftPos, topPos, 0);
        Ui.panel(g, imageWidth, imageHeight);
        if (!searching) Ui.clipped(g, title, 8, 7, askX() > 0 ? (search == null ? askX() : PAGE_X) - 9 : 160, Theme.LABEL);
        if (!searching && Ui.in(mx, my, 8, 5, Math.min(font.width(title), 96), 12)) Pointed.note(g, "clamorworks:" + spec.id());
        if (search != null) pages(g);
        if (askX() > 0) {
            Ui.tab(g, askX(), PAGE_Y, PAGE_W, false);
            Ui.tabSign(g, Ui.ASK, askX(), PAGE_Y, PAGE_W);
            if (onAsk()) note = List.of(Txt.of("page.title", "How it's made"), Txt.of("page.about_recipe", "Every recipe, what goes in and what comes out"));
        }
        side(g);
        if (layout.picker) tray(g);
        slots(g);
        arrow(g);
        for (MachineLayout.Block b : layout.blocks) block(g, b);
        if (heavy != null) {
            List<Component> says = heavy.draw(g, mx, my);
            if (!says.isEmpty()) note = says;
        } else switch (spec.category()) {
            case RESEARCH -> research(g);
            case BELL -> {
                if (Ui.in(mx, my, 7, BUTTON_Y, 162, 16)) {
                    Component does = Txt.of("screen.ring_note", "Every Skarn sleeps for three days, you get star cards, and all machines run a little faster for good");
                    Component worlds = menu.dial(0) != 0 ? Txt.of("bell.both", "With its crystal it is heard in every world")
                            : Txt.of("bell.one", "It is heard in this world. With a crystal clapper in every one");
                    note = List.of(menu.status() == Status.BELL_READY ? Txt.of("screen.ring", "Ring") : menu.status().text(menu.statusArg()), does, worlds);
                }
            }
            case CHEM, DEEP -> {
                fluids(g);
                status(g);
            }
            case ECHO -> {
                fluids(g);
                List<Component> says = EchoLine.draw(g, menu, mx, my);
                if (!says.isEmpty()) note = says;
                status(g);
            }
            case REFINE -> {
                Recipe r = menu.recipe();
                if (r != null && Ui.in(mx, my, CUT_X, CUT_Y, CUT_W, CUT_H)) {
                    note = new ArrayList<>(Words.recipe(r, spec, true));
                    if (cutAfter(r) != r) note.add(Txt.of("still.next", "Click for another cut"));
                }
                status(g);
            }
            default -> status(g);
        }
        g.pose().popPose();
    }

    /** Every slot in use, with faint pictures of what belongs in the empty ones, and the flame by the fuel. */
    private void slots(GuiGraphics g) {
        Recipe r = menu.recipe();
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot s = menu.slots.get(i);
            if (!s.isActive()) continue;
            if (layout.result && i == menu.firstOutput()) Ui.bigSlot(g, s.x, s.y);
            else Ui.slot(g, s.x, s.y);
            boolean hot = Ui.in(mx, my, s.x - 1, s.y - 1, 18, 18);
            if (!s.hasItem() && hot && i == menu.firstOutput()) {
                if (spec.category() == Category.REACTOR) note = List.of(Txt.of("reactor.ash", "Burnt cells come out here"), Txt.of("reactor.ash_wash", "Wash them in a mixer. Glowing ones are worth the most"));
                if (spec.category() == Category.REFINE) note = List.of(Txt.of("still.tar", "Tar comes out here"), Txt.of("still.burns", "What there is no room for is burnt off. That is loud"));
            }
            if (spec.fuel() && i == spec.inputs() && !s.hasItem() && hot) note = List.of(Txt.of("screen.fuel_slot", "Put fuel in: coal, charcoal, wood, lava"));
            if (s.hasItem() || i >= spec.inputs()) continue;
            if (layout.picker && r != null && i < r.in().size()) {
                int count = r.in().get(i).count();
                Ui.faint(g, Words.example(r, i), s.x, s.y, Theme.SLOT_VEIL);
                if (count > 1) Ui.count(g, String.valueOf(count), s.x, s.y, Theme.PLATE_LIGHT);
                if (hot) note = List.of(Words.ingredient(r, i), Handbook.hint());
            } else if (spec.category() == Category.RESEARCH) {
                ItemStack card = ModItems.stack(CARDS[i], 1);
                Ui.faint(g, card, s.x, s.y, Theme.SLOT_VEIL);
                if (hot) note = List.of(card.getHoverName(), Handbook.hint());
            } else if (spec.category() == Category.SMELT) {
                if (hot) note = List.of(Txt.of("screen.smelt_slot", "Put in anything a furnace smelts"));
            } else if (spec.category() == Category.REACTOR) {
                ItemStack want = ModItems.stack(i == 0 ? "ember_cell" : "frame", 1);
                Ui.faint(g, want, s.x, s.y, Theme.SLOT_VEIL);
                if (hot) note = List.of(want.getHoverName(), i == 0 ? Txt.of("reactor.cells", "Burnt one after the other") : Txt.of("reactor.frame", "Mends it, should it crack"));
            } else if (spec.category() == Category.BELL) {
                ItemStack cast = ModItems.stack("bell_cast", 1);
                Ui.faint(g, cast, s.x, s.y, Theme.SLOT_VEIL);
                if (hot) note = List.of(cast.getHoverName(), Handbook.hint());
            }
        }
    }

    private void arrow(GuiGraphics g) {
        MachineLayout.Line l = layout.line;
        if (l == null) return;
        int x0 = l.x0();
        if (layout.picker) {
            // It starts at the last ingredient there is
            Recipe r = menu.recipe();
            int across = r == null ? 0 : Math.min(3, r.in().size());
            if (across == 0 && spec.category() != Category.DEEP || r == null) return;
            x0 = 8 + 18 * across;
        }
        Ui.arrow(g, x0 + 1, l.y(), l.x1() - x0 - 3, menu.progress());
    }

    private void status(GuiGraphics g) {
        Status s = menu.status();
        boolean fine = s.moving() || s == Status.IDLE;
        Component text = s.text(menu.statusArg());
        Recipe r = menu.recipe();
        boolean lava = spec.category() == Category.LAVA, engine = lava || spec.category() == Category.ENGINE || spec.category() == Category.TURBINE;
        if (s == Status.WORKING && engine) text = menu.statusArg() == 0 ? Txt.of("status.enough", "Makes all that is wanted") : lava ? Txt.of("status.more_lava", "More lava would make more") : Txt.of("status.more_steam", "More steam would make more");
        else if (s == Status.WORKING && spec.category() == Category.REFINE) text = Txt.of("status.round", "%s, %s a round", Words.made(r), Words.seconds(r, spec));
        else if (s == Status.WORKING && spec.category() == Category.ECHO && r != null && menu.dial(1) > 0) text = Txt.of("status.making", "%s in %s", Words.made(r), Words.seconds(r.ticks() / spec.speed() / (menu.dial(1) / 100.0)));
        else if (s == Status.WORKING && r != null) text = Txt.of("status.making", "%s in %s", Words.made(r), Words.seconds(r, spec));
        Ui.clipped(g, text, 8, layout.statusY, 160, fine ? Theme.LABEL : Theme.ALERT);
    }

    private void block(GuiGraphics g, MachineLayout.Block b) {
        boolean wide = b.w() >= 60, hot = Ui.in(mx, my, b.x(), b.y(), b.w(), 28);
        switch (b.show()) {
            case POWER -> {
                Component value = menu.wired() ? percent(menu.power()) : Txt.of("screen.power_off", "Off");
                Ui.block(g, Txt.of("screen.power", "Power"), value, b.x(), b.y(), b.w(), menu.power(), Theme.COPPER);
                if (hot) power();
            }
            case FUEL -> {
                Ui.clipped(g, Txt.of("screen.fuel", "Fuel"), b.x(), b.y(), b.w() + 2, Theme.SOFT);
                Ui.flame(g, b.x() + 3, b.y() + 11, menu.burn());
                if (hot) note = List.of(Txt.of("screen.fuel_left", "%s%% of this piece left", Math.round(menu.burn() * 100)));
            }
            case ORE -> {
                Ui.block(g, Txt.of("screen.ore", "Ore"), oreName, b.x(), b.y(), b.w(), oreLeft, Theme.PLATE);
                if (hot) note = List.of(oreName, Txt.of("screen.ore_left", "About %s left", oreUnits));
            }
            case TANK_0, TANK_1, TANK_2 -> {
                int t = b.show().ordinal() - MachineLayout.Show.TANK_0.ordinal();
                Fluid f = menu.fluid(t);
                if (f == null) f = meant(t);
                if (f == null) return;
                int have = menu.amount(t);
                Ui.block(g, Status.fluidTitle(f), wide ? of(have, spec.tank()) : number(have), b.x(), b.y(), b.w(), have / (float) spec.tank(), f.color());
                if (hot) fluidNote(g, f, have);
                // The still's own product: what to do when there is more of it than anybody needs
                Component spare = hot && spec.category() == Category.REFINE && t == 2 ? Words.spare(f) : null;
                if (spare != null) note = List.of(Status.fluidTitle(f), of(have, spec.tank()), spare, Txt.of("still.burns", "What there is no room for is burnt off. That is loud"), Handbook.hint());
            }
            case LOAD -> {
                Ui.block(g, Txt.of("screen.load", "Load"), percent(menu.progress()), b.x(), b.y(), b.w(), menu.progress(), Theme.COPPER);
                if (hot) note = List.of(Txt.of("screen.load", "Load"), spec.category() == Category.LAVA ? Txt.of("screen.load_note_lava", "How much of its power is wanted. It takes lava only for that")
                        : Txt.of("screen.load_note", "How much of its power is wanted. It burns steam only for that"));
            }
            case MADE -> {
                int now = Math.round(menu.progress() * (float) spec.powerMake());
                Component made = of(now, (int) spec.powerMake());
                if (font.width(made) > b.w() + 2) made = number(now);
                Ui.block(g, Txt.of("screen.power", "Power"), menu.wired() ? made : Txt.of("screen.power_off", "Off"),
                        b.x(), b.y(), b.w(), menu.progress(), Theme.COPPER);
                if (!hot) return;
                power();
                if (menu.wired()) {
                    note = new ArrayList<>(note);
                    note.add(0, Txt.of("power.makes", "Makes %s of %s", now, (int) spec.powerMake()));
                }
            }
            case SUN -> {
                boolean night = menu.progress() <= 0;
                float noon = menu.dial(0) / 10f;
                int now = Math.round(menu.progress() * noon);
                Ui.block(g, Txt.of("screen.power", "Power"), night ? Txt.of("screen.night", "Night") : of(now, Math.round(noon)), b.x(), b.y(), b.w(),
                        menu.progress(), Theme.COPPER);
                if (hot) power();
            }
            case STORED -> {
                Ui.block(g, Txt.of("screen.stored", "Stored"), of(menu.count(), menu.dial(0)), b.x(), b.y(), b.w(), menu.count() / Math.max(1f, menu.dial(0)), Theme.COPPER);
                if (hot) power();
            }
            case CASTS -> {
                boolean full = menu.count() >= MachineSpec.BELL_CASTS;
                // Once it is whole, the same block shows how far the tuning has come, which is what is happening
                if (full) Ui.block(g, Txt.of("screen.tuning", "Tuning"), percent(menu.progress()), b.x(), b.y(), b.w(), menu.progress(), Theme.COPPER);
                else Ui.block(g, Txt.of("screen.castings", "Castings"), of(menu.count(), MachineSpec.BELL_CASTS), b.x(), b.y(), b.w(), menu.progress(), Theme.COPPER);
                if (hot) note = full ? List.of(Txt.of("screen.tuning", "Tuning"), Txt.of("screen.tuning_note", "Takes a lot of power for half a minute. Then it can be rung"))
                        : List.of(Txt.of("screen.castings", "Castings"), Txt.of("screen.castings_note", "It is cast from %s bell castings", MachineSpec.BELL_CASTS));
            }
        }
    }

    /** What an empty tank is waiting for. */
    private Fluid meant(int tank) {
        return switch (spec.category()) {
            case PUMP -> menu.dial(0) == Fluid.LAVA.ordinal() ? Fluid.LAVA : Fluid.WATER;
            case LAVA -> Fluid.LAVA;
            case SEEP -> Fluid.CRUDE;
            case BOIL -> tank == 0 ? Fluid.WATER : Fluid.STEAM;
            case ENGINE -> Fluid.STEAM;
            case REFINE -> tank == 0 ? Fluid.CRUDE : tank == 1 ? Fluid.STEAM : Fluid.VAPOR;
            default -> null;
        };
    }

    /** The power note: what this machine gets, and how its network is doing. */
    private void power() {
        if (!menu.wired()) {
            note = List.of(Txt.of("power.none", "No wire reaches it"));
            return;
        }
        Component net = Txt.of("power.net", "Network: wants %s, makes %s", menu.networkDemand(), menu.networkSupply());
        Component stored = Txt.of("power.stored", "Stored: %s", menu.networkStored());
        if (spec.powerUse() > 0) {
            double wants = spec.powerUse() * menu.use() / 100;
            note = List.of(Txt.of("power.gets", "Gets %s of %s", Math.round(menu.power() * wants), Math.round(wants)), net, stored);
        } else {
            note = spec.powerMake() <= 0 ? List.of(net, stored)
                    : List.of(net, stored, Txt.of("power.order", "Turbines go first, then sun, lava and noise, then steam engines"));
        }
    }

    /** The mixer's fluids: a short row for each one going in, and what comes out. */
    private void fluids(GuiGraphics g) {
        Recipe r = menu.recipe();
        if (r == null) return;
        for (int i = 0; i < r.fluidIn().size() && i < 2; i++) {
            FluidAmount f = r.fluidIn().get(i);
            int y = 108 + 10 * i;
            Component name = Status.fluidTitle(f.fluid());
            int from = Math.max(40, 8 + font.width(name) + 3);
            Ui.text(g, name, 8, y, Theme.SOFT);
            Ui.gauge(g, from, y, 80 - from, 8, menu.amount(i) / (float) spec.tank(), f.fluid().color());
            if (Ui.in(mx, my, 8, y, 72, 9)) fluidNote(g, f.fluid(), menu.amount(i));
        }
        FluidAmount out = r.fluidOut();
        if (out == null) return;
        int have = menu.amount(2);
        float fill = have / (float) spec.tank();
        if (r.out().isEmpty()) {
            Ui.block(g, Status.fluidTitle(out.fluid()), number(have), 99, 88, 30, fill, out.fluid().color());
        } else {
            Ui.text(g, Status.fluidTitle(out.fluid()), 99, 107, Theme.SOFT);
            Ui.gauge(g, 99, 117, 30, 8, fill, out.fluid().color());
        }
        if (Ui.in(mx, my, 99, r.out().isEmpty() ? 88 : 108, 30, 20)) fluidNote(g, out.fluid(), have);
    }

    /** A tank under the pointer: what is in it, and the key to its page. */
    private void fluidNote(GuiGraphics g, Fluid f, int have) {
        note = List.of(Status.fluidTitle(f), of(have, spec.tank()), Handbook.hint());
        Pointed.note(g, Ways.id(f));
    }

    /** The reckoner: what it is working on, at the right of the title. */
    private void research(GuiGraphics g) {
        Research research = ClientTech.research();
        Tech now = research.current == null ? null : TechTree.byId(research.current);
        int room = imageWidth - 24 - font.width(title);
        Component text = now == null ? menu.status().text(menu.statusArg()) : Component.literal(now.name() + " " + Mth.floor(research.fraction() * 100) + "%");
        if (font.width(text) > room && now != null) text = percent((float) research.fraction());
        if (font.width(text) <= room) Ui.right(g, text, imageWidth - 8, 7, Theme.LABEL);
        if (Ui.in(mx, my, 138, 28, 31, 28)) return;
        if (Ui.in(mx, my, imageWidth - 8 - room, 5, room, 12)) note = List.of(menu.status().text(menu.statusArg()));
    }

    // ------------------------------------------------------------------ the recipe tray

    private void fillTray() {
        firstRow = 0;
        if (!layout.picker) return;
        if (twins.isEmpty()) findTwins();
        List<Recipe> page = Recipes.in(spec.category());
        if (minecraftPage && minecraft.level != null) page = Crafts.all(minecraft.level).stream().map(Crafts.Craft::recipe).toList();
        String want = searching ? sought.trim().toLowerCase(Locale.ROOT) : "";
        tray = want.isEmpty() ? page : page.stream().filter(r -> Words.made(r).getString().toLowerCase(Locale.ROOT).contains(want)).toList();
    }

    /** Where the plate is that opens the handbook; 0 on machines without recipes to choose from. */
    private int askX() {
        return switch (spec.category()) {
            case CRAFT, CHEM, ECHO, DEEP, TUNE -> ASK_X;
            case REFINE -> CUT_ASK_X;
            default -> 0;
        };
    }

    private boolean onAsk() {
        return askX() > 0 && Ui.in(mx, my, askX(), PAGE_Y, PAGE_W, 15);
    }

    /** The small plates at the right of the title: search, our recipes, the crafting table's. */
    private void pages(GuiGraphics g) {
        for (int i = 0; i < 3; i++) {
            int x = PAGE_X + PAGE_STEP * i;
            Ui.tab(g, x, PAGE_Y, PAGE_W, i == 0 ? searching : minecraftPage == (i == 2));
            if (i == 0) Ui.tabSign(g, Ui.LENS, x, PAGE_Y, PAGE_W);
            else Ui.tabIcon(g, i == 1 ? ModItems.stack("cog", 1) : TABLE_ICON, x, PAGE_Y, PAGE_W);
            if (!Ui.in(mx, my, x, PAGE_Y, PAGE_W, 15)) continue;
            note = List.of(i == 0 ? Txt.of("screen.search", "Search") : i == 1 ? Txt.of("screen.page_ours", "Factory recipes")
                    : Txt.of("screen.page_minecraft", "Minecraft recipes"));
        }
    }

    private boolean pageClicked() {
        if (onAsk()) {
            Recipe r = menu.recipe();
            Handbook.open(this, r == null ? null : product(r));
            return true;
        }
        if (search == null || !Ui.in(mx, my, PAGE_X, PAGE_Y, 3 * PAGE_STEP, 15)) return false;
        turned = true;
        int i = (mx - PAGE_X) / PAGE_STEP;
        if (i == 0) {
            searching = !searching;
            search.visible = searching;
            if (!searching) search.setValue("");
        } else if (minecraftPage == (i == 2)) {
            return false;
        } else {
            minecraftPage = i == 2;
        }
        fillTray();
        setFocused(searching ? search : null);
        return true;
    }

    private int lastRow() {
        return Math.max(0, Mth.positiveCeilDiv(tray.size(), MachineLayout.PICK_COLUMNS) - MachineLayout.PICK_ROWS);
    }

    private boolean fits(Recipe r) {
        return r.in().size() <= spec.inputs() && r.out().size() <= spec.outputs();
    }

    /** Recipes as small plates in a tray; the chosen one has a copper rim, those not to be had yet are dark. */
    private void tray(GuiGraphics g) {
        Recipe chosen = menu.recipe();
        int hovered = trayAt(mx, my);
        Ui.sunken(g, MachineLayout.PICK_X - 2, MachineLayout.PICK_Y - 2, 18 * MachineLayout.PICK_COLUMNS + 2, 18 * MachineLayout.PICK_ROWS + 2, Theme.SLOT);
        for (int i = 0; i < MachineLayout.PICK_COLUMNS * MachineLayout.PICK_ROWS; i++) {
            int n = firstRow * MachineLayout.PICK_COLUMNS + i;
            if (n >= tray.size()) break;
            Recipe r = tray.get(n);
            int x = MachineLayout.PICK_X + 18 * (i % MachineLayout.PICK_COLUMNS), y = MachineLayout.PICK_Y + 18 * (i / MachineLayout.PICK_COLUMNS);
            boolean open = ClientTech.unlocked(r) && fits(r);
            if (chosen != null && r.id().equals(chosen.id())) {
                Ui.raised(g, x - 1, y - 1, 18, 18, Theme.COPPER, Theme.COPPER_LIGHT, Theme.COPPER_DARK);
                Ui.fill(g, x + 1, y + 1, 14, 14, Theme.PLATE);
            } else if (open) {
                Ui.raised(g, x - 1, y - 1, 18, 18, Theme.PLATE, Theme.PLATE_LIGHT, Theme.PLATE_DARK);
            } else {
                Ui.raised(g, x - 1, y - 1, 18, 18, Theme.DIM, Theme.DIM_LIGHT, Theme.DIM_DARK);
            }
            if (r.icon() == null && r.fluidOut() != null) Ui.fluid(g, r.fluidOut().fluid(), x, y);
            else Ui.item(g, Words.icon(r), x, y);
            if (twins.contains(r.id())) twin(g, r, x, y);
            if (!open) Ui.over(g, () -> Ui.fill(g, x, y, 16, 16, Theme.DIM_VEIL));
            if (n != hovered) continue;
            renderSlotHighlight(g, x, y, 0);
            note = new ArrayList<>(Words.recipe(r, spec, fits(r)));
            note.add(Handbook.hint());
        }
        int rows = Mth.positiveCeilDiv(tray.size(), MachineLayout.PICK_COLUMNS);
        if (rows <= MachineLayout.PICK_ROWS) return;
        Ui.fill(g, 171, MachineLayout.PICK_Y - 1, 2, 54, Theme.STONE_DARK);
        Ui.fill(g, 171, MachineLayout.PICK_Y - 1 + 54 * firstRow / rows, 2, 54 * MachineLayout.PICK_ROWS / rows, Theme.STONE_LIGHT);
    }

    /** What a recipe makes, as a page of the handbook: its first item, or its fluid. */
    private static String product(Recipe r) {
        return r.icon() != null ? r.icon() : Ways.id(r.fluidOut().fluid());
    }

    /** Recipes that make the same as another one here, and would look alike. */
    private final Set<String> twins = new HashSet<>();

    private void findTwins() {
        Map<String, Recipe> first = new HashMap<>();
        for (Recipe r : Recipes.in(spec.category())) {
            Recipe other = first.putIfAbsent(product(r), r);
            if (other == null) continue;
            twins.add(other.id());
            twins.add(r.id());
        }
    }

    /** In the corner of a twin, small, what tells it apart: its first ingredient, or a fluid if it takes only those. */
    private static void twin(GuiGraphics g, Recipe r, int x, int y) {
        Ui.over(g, () -> {
            Ui.fill(g, x - 1, y - 1, 10, 10, Theme.SLOT_DARK);
            Ui.fill(g, x, y, 8, 8, Theme.SLOT);
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().scale(0.5f, 0.5f, 0.5f);
            if (!r.in().isEmpty()) g.renderItem(ModItems.stack(r.in().get(0).item(), 1), 0, 0);
            else if (!r.fluidIn().isEmpty()) Ui.drop(g, 0, 0, r.fluidIn().get(0).fluid().color());
            g.pose().popPose();
        });
    }

    /** The recipe under the pointer, or -1. */
    private int trayAt(double x, double y) {
        if (!layout.picker || !Ui.in(x, y, MachineLayout.PICK_X - 1, MachineLayout.PICK_Y - 1, 18 * MachineLayout.PICK_COLUMNS, 18 * MachineLayout.PICK_ROWS)) return -1;
        int c = (int) (x - MachineLayout.PICK_X + 1) / 18, r = (int) (y - MachineLayout.PICK_Y + 1) / 18;
        int n = (firstRow + r) * MachineLayout.PICK_COLUMNS + c;
        return n < tray.size() ? n : -1;
    }

    /** The still has three ways to work and no tray: its button goes through those that are known. */
    private void nextCut() {
        Recipe r = menu.recipe();
        if (r != null && cutAfter(r) != r) MachineNet.pickRecipe(menu, cutAfter(r).id());
    }

    private static Recipe cutAfter(Recipe now) {
        List<Recipe> all = Recipes.in(Category.REFINE);
        int at = all.indexOf(now);
        for (int i = 1; i < all.size(); i++) {
            Recipe r = all.get((at + i) % all.size());
            if (ClientTech.unlocked(r)) return r;
        }
        return now;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        mx = Mth.floor(mouseX) - leftPos;
        my = Mth.floor(mouseY) - topPos;
        if (button == 0 && menu.getCarried().isEmpty() && click()) {
            Ui.click();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean click() {
        if (pageClicked() || heavy != null && heavy.click(mx, my)) return true;
        if (onCondition()) {
            editCondition.accept(menu);
            return true;
        }
        int n = trayAt(mx, my);
        if (n < 0) return false;
        Recipe r = tray.get(n), chosen = menu.recipe();
        if (!ClientTech.unlocked(r) || !fits(r)) return false;
        MachineNet.pickRecipe(menu, chosen != null && chosen.id().equals(r.id()) ? null : r.id());
        // Done typing: the inventory key closes the screen again
        setFocused(null);
        return true;
    }

    /** While the search has the keyboard, letters are letters, and not the key that closes the inventory. */
    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key != InputConstants.KEY_ESCAPE && search != null && search.canConsumeInput()) {
            search.keyPressed(key, scan, modifiers);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    /** The side panel is part of the screen: a click there doesn't throw away what is on the pointer. */
    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int guiLeft, int guiTop, int button) {
        return super.hasClickedOutside(mouseX, mouseY, guiLeft, guiTop, button)
                && !(sideHeight() > 0 && Ui.in(mouseX - guiLeft, mouseY - guiTop, MachineLayout.SIDE_X, MachineLayout.SIDE_Y, MachineLayout.SIDE_W, sideHeight()));
    }

    // ------------------------------------------------------------------ the side panel

    /** How high the side panel is: as much as it holds, 0 if that is nothing. */
    private int sideHeight() {
        int plates = plateRows() + totalRows();
        int line = condition == null || conditionLines().isEmpty() ? 0 : 10 * conditionLines().size() + 3;
        return plates + line == 0 ? 0 : plates + line + 13;
    }

    /** Where that is on the screen, for lists of other mods that want to stand there: x, y, width, height. Null if there is none. */
    public int[] sidePanel() {
        int high = sideHeight();
        return high == 0 ? null : new int[] {leftPos + MachineLayout.SIDE_X, topPos + MachineLayout.SIDE_Y, MachineLayout.SIDE_W, high};
    }

    private List<FormattedCharSequence> conditionLines() {
        Component text = condition.apply(menu);
        return font.split(text == null ? Txt.of("screen.always", "Always runs") : text, MachineLayout.SIDE_W - 14);
    }

    private int conditionY() {
        return MachineLayout.SIDE_Y + 8 + plateRows() + totalRows();
    }

    private int plateSlots() {
        return layout.plates == null ? menu.plateCount() : 0;
    }

    /** How high the plates are, with the bar under them if they give something for nothing. */
    private int plateRows() {
        int n = plateSlots();
        return n == 0 ? 0 : Mth.positiveCeilDiv(n, MachineLayout.PLATE_COLUMNS) * 18 + (menu.extra() > 0 ? 10 : 2);
    }

    /** A line under the plates: what all of them, the masts nearby and research come to. */
    private record Total(Component name, String value, int color) {}

    private List<Total> totals() {
        if (plateSlots() == 0) return List.of();
        List<Total> out = new ArrayList<>(4);
        total(out, Txt.of("total.speed", "Speed"), menu.pace(), true);
        if (spec.powerUse() > 0 || spec.fuel()) total(out, spec.fuel() ? Txt.of("screen.fuel", "Fuel") : Txt.of("screen.power", "Power"), menu.use(), false);
        total(out, Txt.of("screen.din", "Noise"), menu.noise(), false);
        if (menu.extra() > 0) out.add(new Total(Txt.of("total.extra", "Extra"), menu.extra() + "%", GOOD));
        return out;
    }

    private static void total(List<Total> out, Component name, int percent, boolean moreIsGood) {
        if (percent != 100) out.add(new Total(name, percent + "%", percent > 100 == moreIsGood ? GOOD : Theme.ALERT));
    }

    private int totalRows() {
        int n = totals().size();
        return n == 0 ? 0 : 9 * n + 2;
    }

    /** The plates' bar (how close the next thing for nothing is) and what they come to, in numbers; more words when pointed at. */
    private void plates(GuiGraphics g) {
        int n = plateSlots(), y = MachineLayout.SIDE_Y + 8 + Mth.positiveCeilDiv(n, MachineLayout.PLATE_COLUMNS) * 18;
        if (n == 0) return;
        if (menu.extra() > 0) Ui.gauge(g, MachineLayout.SIDE_X + 7, y, MachineLayout.SIDE_W - 14, 6, menu.bonus(), BONUS);
        int row = MachineLayout.SIDE_Y + 8 + plateRows();
        for (Total t : totals()) {
            Ui.text(g, t.name, MachineLayout.SIDE_X + 5, row, Theme.SOFT);
            Ui.right(g, Component.literal(t.value), MachineLayout.SIDE_X + MachineLayout.SIDE_W - 4, row, t.color);
            row += 9;
        }
        boolean slot = false;
        for (int i = 0; i < n; i++) slot |= !menu.slots.get(menu.firstPlate() + i).hasItem() && Ui.in(mx, my, MachineLayout.plate(i)[0] - 1, MachineLayout.plate(i)[1] - 1, 18, 18);
        if (!slot && !Ui.in(mx, my, MachineLayout.SIDE_X + 6, y - 1, MachineLayout.SIDE_W - 12, row - y)) return;
        List<Component> lines = new ArrayList<>();
        if (slot) lines.add(Txt.of("screen.plate_slot", "For a tuning plate"));
        lines.add(Txt.of("tuned.pace", "Speed %s%%", menu.pace()));
        if (spec.powerUse() > 0 || spec.fuel()) lines.add(spec.fuel() ? Txt.of("tuned.fuel", "Fuel %s%%", menu.use()) : Txt.of("tuned.power", "Power %s%%", menu.use()));
        lines.add(Txt.of("tuned.noise", "Noise %s%%", menu.noise()));
        lines.add(Txt.of("tuned.extra", "Extra output %s%%", menu.extra()));
        double made = menu.pace() / 100.0 * (1 + menu.extra() / 100.0);
        if (!slot && made > 0) {
            lines.add(spec.powerUse() > 0 ? Txt.of("tuned.each", "Each thing it makes takes %s%% of the power and %s%% of the noise", Math.round(menu.use() / made), Math.round(menu.noise() / made))
                    : Txt.of("tuned.each_fuel", "Each thing it makes takes %s%% of the fuel and %s%% of the noise", Math.round(menu.use() / made), Math.round(menu.noise() / made)));
            lines.add(Txt.of("tuned.masts", "Tuning masts nearby are in this too"));
        }
        if (!slot && menu.extra() > 0) lines.add(Txt.of("tuned.next", "Next one for nothing: %s%%", Math.round(menu.bonus() * 100)));
        note = lines;
    }

    private static final int BONUS = 0xFFF0C23C;
    /** A number that is better than without plates. */
    private static final int GOOD = 0xFF2F6B4A;

    private boolean onCondition() {
        return condition != null && editCondition != null
                && Ui.in(mx, my, MachineLayout.SIDE_X + 5, conditionY() - 1, MachineLayout.SIDE_W - 10, 10 * conditionLines().size() + 1);
    }

    /** Tuning plates (their slots are drawn with the others) and, under them, when the machine may run. */
    private void side(GuiGraphics g) {
        int high = sideHeight();
        if (high == 0) return;
        g.pose().pushPose();
        g.pose().translate(MachineLayout.SIDE_X, MachineLayout.SIDE_Y, 0);
        Ui.panel(g, MachineLayout.SIDE_W, high);
        g.pose().popPose();
        plates(g);
        if (condition == null || conditionLines().isEmpty()) return;
        int y = conditionY();
        boolean hot = onCondition();
        for (FormattedCharSequence s : conditionLines()) {
            g.drawString(font, s, MachineLayout.SIDE_X + 7, y, hot ? Theme.COPPER_DARK : Theme.LABEL, false);
            y += 10;
        }
        if (hot) note = List.of(Txt.of("screen.condition", "Click to choose when it runs"));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (layout.picker && scrollY != 0 && Ui.in(mouseX - leftPos, mouseY - topPos, 0, 19, imageWidth, 59)) {
            firstRow = Mth.clamp(firstRow - (int) Math.signum(scrollY), 0, lastRow());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    // ------------------------------------------------------------------ small things

    private void lookDown() {
        if (minecraft == null || minecraft.level == null) return;
        Item kind = null;
        boolean mixed = false;
        oreUnits = 0;
        for (BlockPos p : MachineBlockEntity.lodesUnder(minecraft.level, menu.pos(), spec)) {
            BlockState s = minecraft.level.getBlockState(p);
            Item gives = LodeBlock.digs(s);
            mixed |= kind != null && kind != gives;
            kind = gives;
            oreUnits += LodeBlock.unitsLeft(s);
        }
        int across = spec.radius() * 2 + 3;
        oreLeft = (float) oreUnits / (across * across * (LodeBlock.MAX_RICHNESS + 1) * LodeBlock.UNITS_PER_STEP);
        oreName = kind == null ? Txt.of("ore.none", "None") : mixed ? Txt.of("ore.mixed", "Mixed")
                : switch (BuiltInRegistries.ITEM.getKey(kind).getPath()) {
                    case "raw_iron" -> Txt.of("ore.iron", "Iron");
                    case "raw_copper" -> Txt.of("ore.copper", "Copper");
                    case "raw_gold" -> Txt.of("ore.gold", "Gold");
                    case "redstone" -> Txt.of("ore.redstone", "Redstone");
                    case "lapis_lazuli" -> Txt.of("ore.lapis", "Lapis");
                    case "cobblestone" -> Txt.of("ore.stone", "Stone");
                    default -> kind.getDescription();
                };
    }

    private static Component percent(float f) {
        return Component.literal(Math.round(Mth.clamp(f, 0, 1) * 100) + "%");
    }

    private static Component number(int n) {
        return Component.literal(String.valueOf(n));
    }

    private static Component of(int n, int all) {
        return Txt.of("screen.of", "%s of %s", n, all);
    }
}
