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
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** The screen of every machine, laid out by {@link MachineLayout} and drawn with {@link Ui}'s flat parts. */
public final class MachineScreen extends AbstractContainerScreen<MachineMenu> {
    /** Cards the reckoner reads, slot by slot. */
    private static final String[] CARDS = {"brass_card", "verdigris_card", "iron_card", "tar_card", "volt_card", "star_card"};
    private static final int BUTTON_Y = 62;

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
    }

    @Override
    protected void containerTick() {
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

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {}

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        g.pose().pushPose();
        g.pose().translate(leftPos, topPos, 0);
        Ui.panel(g, imageWidth, imageHeight);
        Ui.text(g, title, 8, 7, Theme.INK);
        if (layout.picker) tray(g);
        cells(g);
        line(g);
        for (MachineLayout.Block b : layout.blocks) block(g, b);
        if (spec.category() == Category.CHEM) fluids(g);
        if (spec.category() == Category.REFINE) cut(g);
        switch (spec.category()) {
            case RESEARCH -> {
                research(g);
                Ui.button(g, Txt.of("screen.open_loom", "Open the loom"), 7, BUTTON_Y, 109, true, onLoom());
                Ui.button(g, Txt.of("screen.din", "Din"), 122, BUTTON_Y, 47, true, onDin());
            }
            case BELL -> {
                boolean on = menu.status() == Status.BELL_READY;
                Ui.button(g, Txt.of("screen.ring", "Ring"), 7, BUTTON_Y, 162, on, on && onRing());
                if (!on && onRing()) note = List.of(menu.status().text(menu.statusArg()));
            }
            default -> status(g);
        }
        g.pose().popPose();
    }

    /** Outlines for every slot in use, faint pictures of what belongs in the empty ones. */
    private void cells(GuiGraphics g) {
        Recipe r = menu.recipe();
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot s = menu.slots.get(i);
            if (!s.isActive()) continue;
            boolean result = layout.result && i == menu.firstOutput();
            if (result) Ui.outline(g, s.x - 5, s.y - 5, 27, 27, Theme.INK);
            else Ui.cell(g, s.x, s.y);
            if (Ui.in(mx, my, s.x - 1, s.y - 1, 18, 18)) Ui.fill(g, s.x, s.y, result ? 16 : 17, result ? 16 : 17, Theme.PALE);
            if (s.hasItem()) continue;
            if (i < spec.inputs()) {
                if (layout.picker && r != null && i < r.in().size()) {
                    Ing want = r.in().get(i);
                    Ui.faint(g, ModItems.stack(want.item(), 1), s.x, s.y, Theme.VEIL);
                    if (want.count() > 1) Ui.count(g, String.valueOf(want.count()), s.x, s.y, Theme.MID);
                    if (Ui.in(mx, my, s.x, s.y, 17, 17)) note = List.of(Words.item(want, true));
                } else if (spec.category() == Category.RESEARCH) {
                    ItemStack card = ModItems.stack(CARDS[i], 1);
                    Ui.faint(g, card, s.x, s.y, Theme.VEIL);
                    if (Ui.in(mx, my, s.x, s.y, 17, 17)) note = List.of(card.getHoverName());
                } else if (spec.category() == Category.BELL) {
                    Ui.faint(g, ModItems.stack("bell_cast", 1), s.x, s.y, Theme.VEIL);
                }
            }
        }
        if (layout.fuelBar && layout.fuel != null) Ui.bar(g, layout.fuel[0] - 1, layout.fuel[1] + 20, 19, 3, menu.burn(), Theme.INK);
    }

    private void line(GuiGraphics g) {
        MachineLayout.Line l = layout.line;
        if (l == null) return;
        int x0 = l.x0();
        if (layout.picker) {
            // It always touches the last ingredient there is
            Recipe r = menu.recipe();
            int across = r == null ? 0 : Math.min(3, r.in().size());
            if (across == 0) return;
            x0 = 8 + 18 * across;
        }
        Ui.fill(g, x0, l.y(), l.x1() - x0, 1, Theme.INK);
        Ui.fill(g, x0, l.y() - 5, Math.round((l.x1() - x0) * Mth.clamp(menu.progress(), 0, 1)), 5, Theme.SIGNAL);
    }

    private void status(GuiGraphics g) {
        Status s = menu.status();
        boolean fine = s.moving() || s == Status.IDLE;
        Component text = s.text(menu.statusArg());
        Recipe r = menu.recipe();
        if (s == Status.WORKING && r != null) text = Txt.of("status.making", "%s in %s", Words.made(r), Words.seconds(r, spec));
        Ui.clipped(g, text, 8, layout.statusY, 160, fine ? Theme.MID : Theme.INK);
    }

    private void block(GuiGraphics g, MachineLayout.Block b) {
        boolean wide = b.w() >= 60, hot = Ui.in(mx, my, b.x(), b.y(), b.w(), 28);
        switch (b.show()) {
            case POWER -> {
                Component value = menu.wired() ? percent(menu.power()) : Txt.of("screen.power_off", "Off");
                Ui.block(g, Txt.of("screen.power", "Power"), value, b.x(), b.y(), b.w(), menu.power(), Theme.INK);
                if (hot) power();
            }
            case FUEL -> Ui.block(g, Txt.of("screen.fuel", "Fuel"), percent(menu.burn()), b.x(), b.y(), b.w(), menu.burn(), Theme.INK);
            case ORE -> Ui.block(g, Txt.of("screen.ore", "Ore"), oreName, b.x(), b.y(), b.w(), oreLeft, Theme.INK);
            case TANK_0, TANK_1, TANK_2 -> {
                int t = b.show().ordinal() - MachineLayout.Show.TANK_0.ordinal();
                Fluid f = menu.fluid(t);
                if (f == null) f = meant(t);
                if (f == null) return;
                int have = menu.amount(t);
                Ui.block(g, Status.fluidTitle(f), wide ? of(have, spec.tank()) : number(have), b.x(), b.y(), b.w(), have / (float) spec.tank(), Theme.INK);
                if (hot) note = List.of(Status.fluidTitle(f), of(have, spec.tank()));
            }
            case LOAD -> Ui.block(g, Txt.of("screen.load", "Load"), percent(menu.progress()), b.x(), b.y(), b.w(), menu.progress(), Theme.INK);
            case MADE -> {
                int now = Math.round(menu.progress() * (float) spec.powerMake());
                Ui.block(g, Txt.of("screen.power", "Power"), menu.wired() ? of(now, (int) spec.powerMake()) : Txt.of("screen.power_off", "Off"),
                        b.x(), b.y(), b.w(), menu.progress(), Theme.INK);
                if (hot) power();
            }
            case SUN -> {
                boolean night = menu.progress() <= 0;
                int now = Math.round(menu.progress() * (float) spec.powerMake());
                Ui.block(g, Txt.of("screen.power", "Power"), night ? Txt.of("screen.night", "Night") : of(now, (int) spec.powerMake()), b.x(), b.y(), b.w(),
                        menu.progress(), Theme.INK);
                if (hot) power();
            }
            case STORED -> {
                Ui.block(g, Txt.of("screen.stored", "Stored"), of(menu.count(), (int) spec.store()), b.x(), b.y(), b.w(), menu.count() / (float) spec.store(), Theme.INK);
                if (hot) power();
            }
            case CASTS -> {
                boolean full = menu.count() >= MachineSpec.BELL_CASTS;
                // Once it is whole, the same block shows how far the tuning has come, which is what is happening
                if (full) Ui.block(g, Txt.of("screen.tuning", "Tuning"), percent(menu.progress()), b.x(), b.y(), b.w(), menu.progress(), Theme.SIGNAL);
                else Ui.block(g, Txt.of("screen.castings", "Castings"), of(menu.count(), MachineSpec.BELL_CASTS), b.x(), b.y(), b.w(), menu.progress(), Theme.SIGNAL);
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
            Ui.text(g, Status.fluidTitle(f.fluid()), 8, y, Theme.MID);
            Ui.bar(g, 38, y + 3, 24, 4, menu.amount(i) / (float) spec.tank(), Theme.INK);
            if (Ui.in(mx, my, 8, y, 54, 9)) note = List.of(Status.fluidTitle(f.fluid()), of(menu.amount(i), spec.tank()));
        }
        FluidAmount out = r.fluidOut();
        if (out == null) return;
        int have = menu.amount(2);
        float fill = have / (float) spec.tank();
        if (r.out().isEmpty()) {
            Ui.block(g, Status.fluidTitle(out.fluid()), number(have), 99, 88, 30, fill, Theme.INK);
        } else {
            Ui.text(g, Status.fluidTitle(out.fluid()), 99, 108, Theme.MID);
            Ui.bar(g, 99, 118, 30, 4, fill, Theme.INK);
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
        if (font.width(text) <= room) Ui.right(g, text, imageWidth - 8, 7, Theme.INK);
        if (Ui.in(mx, my, 138, 28, 31, 28)) return;
        if (Ui.in(mx, my, imageWidth - 8 - room, 5, room, 12) || onLoom()) note = List.of(menu.status().text(menu.statusArg()));
    }

    // ------------------------------------------------------------------ the recipe tray

    private int lastRow() {
        return Math.max(0, Mth.positiveCeilDiv(tray.size(), MachineLayout.PICK_COLUMNS) - MachineLayout.PICK_ROWS);
    }

    private boolean fits(Recipe r) {
        return r.in().size() <= spec.inputs() && r.out().size() <= spec.outputs();
    }

    private void tray(GuiGraphics g) {
        Recipe chosen = menu.recipe();
        int hovered = trayAt(mx, my);
        for (int i = 0; i < MachineLayout.PICK_COLUMNS * MachineLayout.PICK_ROWS; i++) {
            int n = firstRow * MachineLayout.PICK_COLUMNS + i;
            if (n >= tray.size()) break;
            Recipe r = tray.get(n);
            int x = MachineLayout.PICK_X + 18 * (i % MachineLayout.PICK_COLUMNS), y = MachineLayout.PICK_Y + 18 * (i / MachineLayout.PICK_COLUMNS);
            if (n == hovered) {
                Ui.fill(g, x, y, 17, 17, Theme.PALE);
                note = Words.recipe(r, spec, fits(r));
            }
            if (r == chosen) Ui.cell(g, x, y);
            if (r.icon() == null && r.fluidOut() != null) {
                Ui.fill(g, x + 3, y + 3, 10, 10, Theme.INK);
                Ui.fill(g, x + 4, y + 4, 8, 8, r.fluidOut().fluid().color());
            } else {
                Ui.item(g, Words.icon(r), x, y);
            }
            if (!ClientTech.unlocked(r) || !fits(r)) Ui.over(g, () -> Ui.fill(g, x, y, 16, 16, Theme.VEIL));
        }
        int rows = Mth.positiveCeilDiv(tray.size(), MachineLayout.PICK_COLUMNS);
        if (rows > MachineLayout.PICK_ROWS) {
            Ui.fill(g, 171, MachineLayout.PICK_Y + 54 * firstRow / rows, 2, 54 * MachineLayout.PICK_ROWS / rows, Theme.INK);
        }
        Ui.fill(g, 0, 78, imageWidth, 1, Theme.INK);
    }

    /** The recipe under the pointer, or -1. */
    private int trayAt(double x, double y) {
        if (!layout.picker || !Ui.in(x, y, MachineLayout.PICK_X - 1, MachineLayout.PICK_Y - 1, 18 * MachineLayout.PICK_COLUMNS, 18 * MachineLayout.PICK_ROWS)) return -1;
        int c = (int) (x - MachineLayout.PICK_X + 1) / 18, r = (int) (y - MachineLayout.PICK_Y + 1) / 18;
        int n = (firstRow + r) * MachineLayout.PICK_COLUMNS + c;
        return n < tray.size() ? n : -1;
    }

    /** The still has three ways to work and no tray: the name of the one it uses, a click for the next. */
    private void cut(GuiGraphics g) {
        Recipe r = menu.recipe();
        if (r == null) return;
        Component name = Words.made(r);
        int w = font.width(name);
        boolean hot = onCut();
        Ui.right(g, name, imageWidth - 8, 7, Theme.INK);
        Ui.fill(g, imageWidth - 8 - w, 16, w, 1, hot ? Theme.INK : Theme.GREY);
        if (!hot) return;
        List<Component> lines = new java.util.ArrayList<>(Words.recipe(r, spec, true));
        if (nextCut(r) != r) lines.add(Txt.of("screen.next_cut", "Click for the next cut"));
        note = lines;
    }

    private static Recipe nextCut(Recipe now) {
        List<Recipe> all = Recipes.in(Category.REFINE);
        int at = all.indexOf(now);
        for (int i = 1; i < all.size(); i++) {
            Recipe r = all.get((at + i) % all.size());
            if (ClientTech.unlocked(r)) return r;
        }
        return now;
    }

    private boolean onCut() {
        Recipe r = menu.recipe();
        if (spec.category() != Category.REFINE || r == null) return false;
        int w = font.width(Words.made(r));
        return Ui.in(mx, my, imageWidth - 8 - w, 5, w, 12);
    }

    private boolean onLoom() {
        return spec.category() == Category.RESEARCH && Ui.in(mx, my, 7, BUTTON_Y, 109, 16);
    }

    private boolean onDin() {
        return spec.category() == Category.RESEARCH && Ui.in(mx, my, 122, BUTTON_Y, 47, 16);
    }

    private boolean onRing() {
        return spec.category() == Category.BELL && Ui.in(mx, my, 7, BUTTON_Y, 162, 16);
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
        if (n >= 0) {
            Recipe r = tray.get(n);
            if (!ClientTech.unlocked(r) || !fits(r)) return false;
            MachineNet.pickRecipe(menu, r == menu.recipe() ? null : r.id());
            return true;
        }
        if (onCut()) {
            Recipe next = nextCut(menu.recipe());
            if (next == menu.recipe()) return false;
            MachineNet.pickRecipe(menu, next.id());
            return true;
        }
        if (onLoom()) {
            minecraft.setScreen(new LoomScreen(this, menu));
            return true;
        }
        if (onDin()) {
            minecraft.setScreen(new DinScreen(this));
            return true;
        }
        if (onRing() && menu.status() == Status.BELL_READY) {
            MachineNet.ringBell(menu);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (layout.picker && scrollY != 0 && Ui.in(mouseX - leftPos, mouseY - topPos, 0, 19, imageWidth, 59)) {
            firstRow = Mth.clamp(firstRow - (int) Math.signum(scrollY), 0, lastRow());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    // ------------------------------------------------------------------ items

    /** As vanilla draws a slot, but with black counts. While items are being dragged out over slots vanilla does it. */
    @Override
    protected void renderSlot(GuiGraphics g, Slot slot) {
        if (isQuickCrafting || minecraft.options.touchscreen().get()) {
            super.renderSlot(g, slot);
            return;
        }
        ItemStack s = slot.getItem();
        if (s.isEmpty()) return;
        g.renderItem(s, slot.x, slot.y, slot.x + slot.y * imageWidth);
        if (s.isBarVisible()) g.renderItemDecorations(font, s.copyWithCount(1), slot.x, slot.y);
        if (s.getCount() > 1) Ui.count(g, String.valueOf(s.getCount()), slot.x, slot.y, Theme.INK);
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
