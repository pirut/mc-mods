package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.FluidAmount;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.MachineLayout;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.MachineNet;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** The screen of every machine, laid out by {@link MachineLayout} and drawn with {@link Ui}'s parts. */
public final class MachineScreen extends AbstractContainerScreen<MachineMenu> {
    /** Cards the reckoner reads, slot by slot. */
    private static final String[] CARDS = {"brass_card", "verdigris_card", "iron_card", "tar_card", "volt_card", "star_card"};
    private static final int BUTTON_Y = 62;
    /** The still's choice of recipe, at the right of the title. */
    private static final int CUT_X = 99, CUT_Y = 4, CUT_W = 70, CUT_H = 14;

    private final MachineSpec spec;
    private final MachineLayout layout;
    /** What the tray holds. */
    private final List<Recipe> tray;
    private int firstRow;
    /** The pointer, from the panel's corner. */
    private int mx, my;
    /** What the pointer is on, if that has something to say. */
    private List<Component> note = List.of();

    // What is under a drill, looked up once a second
    private int oreIn;
    private Component oreName = Component.empty();
    private float oreLeft;

    /** The bell's, and the still's; null on other machines. */
    private Button ring, cut;

    public MachineScreen(MachineMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        spec = menu.spec;
        layout = MachineLayout.of(spec);
        tray = layout.picker ? Recipes.in(spec.category()) : List.of();
        imageWidth = MachineLayout.WIDTH;
        imageHeight = layout.height;
    }

    @Override
    protected void init() {
        super.init();
        // Start with the chosen recipe in view
        Recipe r = menu.recipe();
        int at = r == null ? -1 : tray.indexOf(r);
        if (at >= 0) firstRow = Mth.clamp(at / MachineLayout.PICK_COLUMNS - 1, 0, lastRow());
        ring = cut = null;
        switch (spec.category()) {
            case RESEARCH -> {
                button(Txt.of("screen.open_loom", "Open research"), 7, BUTTON_Y, 109, 16, () -> minecraft.setScreen(new LoomScreen(this, menu)));
                button(Txt.of("screen.din", "Noise"), 122, BUTTON_Y, 47, 16, () -> minecraft.setScreen(new DinScreen(this)));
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

    /** Keeps the buttons in step with the machine. */
    private void refresh() {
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
        Ui.text(g, title, 8, 7, Theme.LABEL);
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
                Ing want = r.in().get(i);
                Ui.faint(g, ModItems.stack(want.item(), 1), s.x, s.y, Theme.SLOT_VEIL);
                if (want.count() > 1) Ui.count(g, String.valueOf(want.count()), s.x, s.y, Theme.PLATE_LIGHT);
                if (hot) note = List.of(Words.item(want, true));
            } else if (spec.category() == Category.RESEARCH) {
                ItemStack card = ModItems.stack(CARDS[i], 1);
                Ui.faint(g, card, s.x, s.y, Theme.SLOT_VEIL);
                if (hot) note = List.of(card.getHoverName());
            } else if (spec.category() == Category.BELL) {
                Ui.faint(g, ModItems.stack("bell_cast", 1), s.x, s.y, Theme.SLOT_VEIL);
            }
        }
        if (layout.fuelBar && layout.fuel != null) Ui.flame(g, layout.fuel[0] + 1, layout.fuel[1] - 16, menu.burn());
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
            case ORE -> Ui.block(g, Txt.of("screen.ore", "Ore"), oreName, b.x(), b.y(), b.w(), oreLeft, Theme.PLATE);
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
                int now = Math.round(menu.progress() * (float) spec.powerMake());
                Ui.block(g, Txt.of("screen.power", "Power"), night ? Txt.of("screen.night", "Night") : of(now, (int) spec.powerMake()), b.x(), b.y(), b.w(),
                        menu.progress(), Theme.COPPER);
                if (hot) power();
            }
            case STORED -> {
                Ui.block(g, Txt.of("screen.stored", "Stored"), of(menu.count(), (int) spec.store()), b.x(), b.y(), b.w(), menu.count() / (float) spec.store(), Theme.COPPER);
                if (hot) power();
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
            note = List.of(Txt.of("power.gets", "Gets %s of %s", Math.round(menu.power() * spec.powerUse()), (int) spec.powerUse()), net, stored);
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
            if (r == chosen) {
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
        int n = trayAt(mx, my);
        if (n < 0) return false;
        Recipe r = tray.get(n);
        if (!ClientTech.unlocked(r) || !fits(r)) return false;
        MachineNet.pickRecipe(menu, r == menu.recipe() ? null : r.id());
        return true;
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
        BlockPos at = menu.pos();
        if (minecraft == null || minecraft.level == null) return;
        LodeBlock kind = null;
        boolean mixed = false;
        float left = 0;
        List<BlockPos> lodes = MachineBlockEntity.lodesUnder(minecraft.level, at, spec);
        for (BlockPos p : lodes) {
            BlockState s = minecraft.level.getBlockState(p);
            if (!(s.getBlock() instanceof LodeBlock lode)) continue;
            mixed |= kind != null && kind != lode;
            kind = lode;
            left += (s.getValue(LodeBlock.RICHNESS) + 1f) / (LodeBlock.MAX_RICHNESS + 1);
        }
        int across = spec.radius() * 2 + 3;
        oreLeft = left / (across * across);
        oreName = kind == null ? Txt.of("ore.none", "None") : mixed ? Txt.of("ore.mixed", "Mixed")
                : switch (BuiltInRegistries.BLOCK.getKey(kind).getPath()) {
                    case "lode_iron" -> Txt.of("ore.iron", "Iron");
                    case "lode_copper" -> Txt.of("ore.copper", "Copper");
                    case "lode_coal" -> Txt.of("ore.coal", "Coal");
                    case "lode_stone" -> Txt.of("ore.stone", "Stone");
                    default -> kind.getName();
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
