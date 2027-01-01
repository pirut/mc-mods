package io.github.pirut.clamorworks.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.heat.Exchange;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.core.plate.Tuning;
import io.github.pirut.clamorworks.machine.Crafts;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.MachineLayout;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.MachineNet;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
    private static final String[] CARDS = {"brass_card", "verdigris_card", "iron_card", "tar_card", "volt_card", "star_card"};
    private static final int BUTTON_Y = 62;
    /** The still's choice of recipe, at the right of the title. */
    private static final int CUT_X = 99, CUT_Y = 4, CUT_W = 70, CUT_H = 14;

    private static final int PAGE_X = 116, PAGE_Y = 3;
    private static final ItemStack SEARCH_ICON = new ItemStack(Items.SPYGLASS), TABLE_ICON = new ItemStack(Items.CRAFTING_TABLE);

    /**
     * For the logic package, set at client start: a machine's condition in a few words (null if it has none and always
     * runs), and what a click on that line does. While {@code condition} itself is null the line isn't there.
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
    /** The reactor's drive. */
    private Button less, more;
    private static final int DRIVE_X = 111;

    public MachineScreen(MachineMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        spec = menu.spec;
        layout = MachineLayout.of(spec);
        imageWidth = MachineLayout.WIDTH;
        imageHeight = layout.height;
    }

    @Override
    protected void init() {
        super.init();
        search = null;
        if (spec.category() == Category.CRAFT) {
            search = addRenderableWidget(new EditBox(font, leftPos + 8, topPos + 4, 104, 14, Txt.of("screen.search", "Search")));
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
        ring = cut = less = more = null;
        switch (spec.category()) {
            case RESEARCH -> {
                button(Txt.of("screen.open_loom", "Open research"), 7, BUTTON_Y, 109, 16, () -> minecraft.setScreen(new LoomScreen(this, menu)));
                button(Txt.of("screen.din", "Noise"), 122, BUTTON_Y, 47, 16, () -> minecraft.setScreen(new DinScreen(this)));
            }
            case REACTOR -> {
                less = button(Component.literal("-"), DRIVE_X, 4, 14, 14, () -> MachineNet.turn(menu, menu.dial(0) - 1));
                more = button(Component.literal("+"), DRIVE_X + 44, 4, 14, 14, () -> MachineNet.turn(menu, menu.dial(0) + 1));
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
        if (less != null) less.active = menu.dial(0) > 0;
        if (more != null) more.active = menu.dial(0) < Reactor.DRIVES;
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
        if (!searching) Ui.clipped(g, title, 8, 7, search == null ? 160 : 106, Theme.LABEL);
        if (search != null) pages(g);
        side(g);
        if (layout.picker) tray(g);
        slots(g);
        arrow(g);
        for (MachineLayout.Block b : layout.blocks) block(g, b);
        switch (spec.category()) {
            case RESEARCH -> research(g);
            case BELL -> {
                if (menu.status() != Status.BELL_READY && Ui.in(mx, my, 7, BUTTON_Y, 162, 16)) note = List.of(menu.status().text(menu.statusArg()));
            }
            case CHEM -> {
                fluids(g);
                status(g);
            }
            case REFINE -> {
                Recipe r = menu.recipe();
                if (r != null && Ui.in(mx, my, CUT_X, CUT_Y, CUT_W, CUT_H)) note = Words.recipe(r, spec, true);
                status(g);
            }
            case REACTOR -> {
                int drive = menu.dial(0);
                Component of = of(drive, Reactor.DRIVES);
                Ui.text(g, of, DRIVE_X + 29 - font.width(of) / 2, 7, Theme.LABEL);
                if (Ui.in(mx, my, DRIVE_X, 3, 58, 16)) {
                    note = List.of(Txt.of("reactor.drive", "Drive: how hard it is pushed"), Txt.of("reactor.drive_heat", "%s heat a tick", (int) Reactor.heatAt(drive)),
                            Txt.of("reactor.drive_cost", "More drive is louder and wrings less out of a cell"));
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
            if (s.hasItem() || i >= spec.inputs()) continue;
            boolean hot = Ui.in(mx, my, s.x - 1, s.y - 1, 18, 18);
            if (layout.picker && r != null && i < r.in().size()) {
                int count = r.in().get(i).count();
                Ui.faint(g, Words.example(r, i), s.x, s.y, Theme.SLOT_VEIL);
                if (count > 1) Ui.count(g, String.valueOf(count), s.x, s.y, Theme.PLATE_LIGHT);
                if (hot) note = List.of(Words.ingredient(r, i));
            } else if (spec.category() == Category.RESEARCH) {
                ItemStack card = ModItems.stack(CARDS[i], 1);
                Ui.faint(g, card, s.x, s.y, Theme.SLOT_VEIL);
                if (hot) note = List.of(card.getHoverName());
            } else if (spec.category() == Category.REACTOR) {
                ItemStack want = ModItems.stack(i == 0 ? "ember_cell" : "frame", 1);
                Ui.faint(g, want, s.x, s.y, Theme.SLOT_VEIL);
                if (hot) note = List.of(want.getHoverName(), i == 0 ? Txt.of("reactor.cells", "Burnt one after the other") : Txt.of("reactor.frame", "Mends it, should it crack"));
            } else if (spec.category() == Category.BELL) {
                Ui.faint(g, ModItems.stack("bell_cast", 1), s.x, s.y, Theme.SLOT_VEIL);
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
            if (across == 0) return;
            x0 = 8 + 18 * across;
        }
        Ui.arrow(g, x0 + 1, l.y(), l.x1() - x0 - 3, menu.progress());
    }

    private void status(GuiGraphics g) {
        Status s = menu.status();
        boolean fine = s.moving() || s == Status.IDLE;
        Component text = s.text(menu.statusArg());
        Recipe r = menu.recipe();
        if (s == Status.WORKING && r != null) text = Txt.of("status.making", "%s in %s", Words.made(r), Words.seconds(r, spec));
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
                if (hot) note = List.of(Status.fluidTitle(f), of(have, spec.tank()));
            }
            case LOAD -> Ui.block(g, Txt.of("screen.load", "Load"), percent(menu.progress()), b.x(), b.y(), b.w(), menu.progress(), Theme.COPPER);
            case MADE -> {
                int now = Math.round(menu.progress() * (float) spec.powerMake());
                Ui.block(g, Txt.of("screen.power", "Power"), menu.wired() ? of(now, (int) spec.powerMake()) : Txt.of("screen.power_off", "Off"),
                        b.x(), b.y(), b.w(), menu.progress(), Theme.COPPER);
                if (hot) power();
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
            case HEAT -> {
                float top = spec.category() == Category.REACTOR ? (float) Reactor.CRACK : (float) Exchange.HIGH;
                int t = menu.count();
                boolean reactor = spec.category() == Category.REACTOR, tuned = t >= Reactor.SONG_LOW && t <= Reactor.SONG_HIGH;
                int color = !reactor ? Theme.FIRE : t >= Reactor.ALARM ? Theme.ALERT : tuned ? 0xFF6FB093 : Theme.FIRE;
                Ui.block(g, Txt.of("screen.heat", "Heat"), Txt.of("screen.degrees", "%s°", t), b.x(), b.y(), b.w(), t / top, color);
                if (reactor) {
                    // Where it sings
                    Ui.fill(g, b.x() + (int) (b.w() * Reactor.SONG_LOW / top), b.y() + 19, 1, 10, 0xFF6FB093);
                    Ui.fill(g, b.x() + (int) (b.w() * Reactor.SONG_HIGH / top), b.y() + 19, 1, 10, 0xFF6FB093);
                }
                if (hot) {
                    note = reactor ? List.of(Txt.of("reactor.band", "In tune from %s to %s degrees", (int) Reactor.SONG_LOW, (int) Reactor.SONG_HIGH),
                            Txt.of("reactor.crack", "Cracks at %s", (int) Reactor.CRACK)) : List.of(Txt.of("exchange.band", "Steam from %s degrees, full pace at %s", (int) Exchange.LOW, (int) Exchange.HIGH));
                }
            }
            case SONG -> {
                Ui.block(g, Txt.of("screen.song", "In tune"), percent(menu.dial(1) / 100f), b.x(), b.y(), b.w(), menu.dial(1) / 100f, 0xFF6FB093);
                if (hot) note = List.of(Txt.of("reactor.song", "Grows while it is kept warm and steady"), Txt.of("reactor.song_gives", "Cells last longer and come out glowing"));
            }
            case CELL -> Ui.block(g, Txt.of("screen.cell", "Cell"), percent(menu.progress()), b.x(), b.y(), b.w(), menu.progress(), Theme.FIRE);
            case GLOW -> Ui.block(g, Txt.of("screen.makes", "Makes"), number(menu.dial(2)), b.x(), b.y(), b.w(), menu.dial(2) / (float) Reactor.heatAt(Reactor.DRIVES), Theme.COPPER);
            case FLOW -> {
                int f = menu.dial(0) - 1;
                float fill = menu.dial(1) / (float) (20 * spec.speed() * Math.max(1, menu.pace()) / 100);
                Ui.block(g, f < 0 || f >= Fluid.values().length ? Txt.of("screen.nothing", "Nothing") : Status.fluidTitle(Fluid.values()[f]),
                        Txt.of("screen.a_second", "%s a second", menu.dial(1)), b.x(), b.y(), b.w(), fill, f < 0 || f >= Fluid.values().length ? Theme.PLATE : Fluid.values()[f].color());
            }
            case REACH -> {
                Ui.text(g, Txt.of("screen.tunes", "Machines tuned"), b.x(), b.y(), Theme.SOFT);
                Ui.text(g, number(menu.count()), b.x(), b.y() + 10, Theme.LABEL);
                if (hot) note = List.of(Txt.of("mast.reach", "Up to %s blocks away", Tuning.REACH), Txt.of("mast.share", "Its plates count %s%% there", Math.round(Tuning.SHARE * 100)));
            }
            case CASTS -> {
                boolean full = menu.count() >= MachineSpec.BELL_CASTS;
                // Once it is whole, the same block shows how far the tuning has come, which is what is happening
                if (full) Ui.block(g, Txt.of("screen.tuning", "Tuning"), percent(menu.progress()), b.x(), b.y(), b.w(), menu.progress(), Theme.COPPER);
                else Ui.block(g, Txt.of("screen.castings", "Castings"), of(menu.count(), MachineSpec.BELL_CASTS), b.x(), b.y(), b.w(), menu.progress(), Theme.COPPER);
            }
        }
    }

    /** What an empty tank is waiting for. */
    private Fluid meant(int tank) {
        return switch (spec.category()) {
            case PUMP -> Fluid.WATER;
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
            note = List.of(net, stored);
        }
    }

    /** The mixer's fluids: a short row for each one going in, and what comes out. */
    private void fluids(GuiGraphics g) {
        Recipe r = menu.recipe();
        if (r == null) return;
        for (int i = 0; i < r.fluidIn().size() && i < 2; i++) {
            FluidAmount f = r.fluidIn().get(i);
            int y = 108 + 10 * i;
            Ui.text(g, Status.fluidTitle(f.fluid()), 8, y, Theme.SOFT);
            Ui.gauge(g, 40, y, 40, 8, menu.amount(i) / (float) spec.tank(), f.fluid().color());
            if (Ui.in(mx, my, 8, y, 72, 9)) note = List.of(Status.fluidTitle(f.fluid()), of(menu.amount(i), spec.tank()));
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
        if (Ui.in(mx, my, 99, r.out().isEmpty() ? 88 : 108, 30, 20)) note = List.of(Status.fluidTitle(out.fluid()), of(have, spec.tank()));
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
        List<Recipe> page = Recipes.in(spec.category());
        if (minecraftPage && minecraft.level != null) page = Crafts.all(minecraft.level).stream().map(Crafts.Craft::recipe).toList();
        String want = searching ? sought.trim().toLowerCase(Locale.ROOT) : "";
        tray = want.isEmpty() ? page : page.stream().filter(r -> Words.made(r).getString().toLowerCase(Locale.ROOT).contains(want)).toList();
    }

    /** The small plates at the right of the title: search, our recipes, the crafting table's. */
    private void pages(GuiGraphics g) {
        for (int i = 0; i < 3; i++) {
            int x = PAGE_X + 18 * i;
            boolean on = i == 0 ? searching : minecraftPage == (i == 2), hot = Ui.in(mx, my, x, PAGE_Y, 17, 15);
            Ui.raised(g, x, PAGE_Y, 17, 15, on ? Theme.COPPER : Theme.PLATE, on ? Theme.COPPER_LIGHT : Theme.PLATE_LIGHT, on ? Theme.COPPER_DARK : Theme.PLATE_DARK);
            g.pose().pushPose();
            g.pose().translate(x + 2.5f, PAGE_Y + 1.5f, 0);
            g.pose().scale(0.75f, 0.75f, 0.75f);
            g.renderItem(i == 0 ? SEARCH_ICON : i == 1 ? ModItems.stack("cog", 1) : TABLE_ICON, 0, 0);
            g.pose().popPose();
            if (!hot) continue;
            note = List.of(i == 0 ? Txt.of("screen.search", "Search") : i == 1 ? Txt.of("screen.page_ours", "Factory recipes")
                    : Txt.of("screen.page_minecraft", "Minecraft recipes"));
        }
    }

    private boolean pageClicked() {
        if (search == null || !Ui.in(mx, my, PAGE_X, PAGE_Y, 54, 15)) return false;
        turned = true;
        int i = (mx - PAGE_X) / 18;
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
            if (r.icon() == null && r.fluidOut() != null) Ui.drop(g, x, y, r.fluidOut().fluid().color());
            else Ui.item(g, Words.icon(r), x, y);
            if (!open) Ui.over(g, () -> Ui.fill(g, x, y, 16, 16, Theme.DIM_VEIL));
            if (n != hovered) continue;
            renderSlotHighlight(g, x, y, 0);
            note = Words.recipe(r, spec, fits(r));
        }
        int rows = Mth.positiveCeilDiv(tray.size(), MachineLayout.PICK_COLUMNS);
        if (rows <= MachineLayout.PICK_ROWS) return;
        Ui.fill(g, 171, MachineLayout.PICK_Y - 1, 2, 54, Theme.STONE_DARK);
        Ui.fill(g, 171, MachineLayout.PICK_Y - 1 + 54 * firstRow / rows, 2, 54 * MachineLayout.PICK_ROWS / rows, Theme.STONE_LIGHT);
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
        if (pageClicked()) return true;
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
        int plates = plateRows();
        int line = condition == null ? 0 : 10 * conditionLines().size() + 3;
        return plates + line == 0 ? 0 : plates + line + 13;
    }

    private List<FormattedCharSequence> conditionLines() {
        Component text = condition.apply(menu);
        return font.split(text == null ? Txt.of("screen.always", "Always runs") : text, MachineLayout.SIDE_W - 14);
    }

    private int conditionY() {
        return MachineLayout.SIDE_Y + 8 + plateRows();
    }

    /** How high the plates are, with the bar under them. */
    private int plateRows() {
        int n = menu.plateCount();
        return n == 0 ? 0 : Mth.positiveCeilDiv(n, MachineLayout.PLATE_COLUMNS) * 18 + 10;
    }

    /** What the plates come to, and how close the next thing for nothing is. */
    private void plates(GuiGraphics g) {
        int n = menu.plateCount(), y = MachineLayout.SIDE_Y + 7 + plateRows() - 9;
        if (n == 0) return;
        Ui.gauge(g, MachineLayout.SIDE_X + 7, y, MachineLayout.SIDE_W - 14, 6, menu.bonus(), BONUS);
        boolean slot = false;
        for (int i = 0; i < n; i++) slot |= !menu.slots.get(menu.firstPlate() + i).hasItem() && Ui.in(mx, my, MachineLayout.plate(i)[0] - 1, MachineLayout.plate(i)[1] - 1, 18, 18);
        if (!slot && !Ui.in(mx, my, MachineLayout.SIDE_X + 6, y - 1, MachineLayout.SIDE_W - 12, 8)) return;
        List<Component> lines = new ArrayList<>();
        if (slot) lines.add(Txt.of("screen.plate_slot", "For a tuning plate"));
        if (spec.category() != Category.MAST) {
            lines.add(Txt.of("tuned.pace", "Speed %s%%", menu.pace()));
            if (spec.powerUse() > 0 || spec.fuel()) lines.add(spec.fuel() ? Txt.of("tuned.fuel", "Fuel %s%%", menu.use()) : Txt.of("tuned.power", "Power %s%%", menu.use()));
            lines.add(Txt.of("tuned.noise", "Noise %s%%", menu.noise()));
            lines.add(Txt.of("tuned.extra", "Extra output %s%%", menu.extra()));
            if (!slot && menu.extra() > 0) lines.add(Txt.of("tuned.next", "Next one for nothing: %s%%", Math.round(menu.bonus() * 100)));
        }
        note = lines;
    }

    private static final int BONUS = 0xFFF0C23C;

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
        if (condition == null) return;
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
