package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.Fluid;
import io.github.pirut.clamorworks.core.logic.Sig;
import io.github.pirut.clamorworks.core.logic.Term;
import io.github.pirut.clamorworks.logic.Names;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/** Chooses a term: a signal (what is on the cable first, then everything there is, or a name of one's own), a number, or a total. */
final class PickScreen extends Screen {
    /** What may be chosen. */
    static final int SIGNAL = 1, NUMBER = 2, EACH = 4, ALL = 8, TOTALS = 16, NOTHING = 32, ITEMS = 64;
    private static final int W = 176, COLUMNS = 9, ROWS = 6, GRID_X = 8;

    final Screen back;
    private final int allow;
    @Nullable
    private final Term now;
    private final List<String> first;
    private final Consumer<Term> done;

    private int left, top, gridY, row;
    private EditBox search, number;
    private final List<Term> special = new ArrayList<>();
    private List<String> shown = List.of();
    /** Every item with its name in small letters. */
    private static List<String[]> items;

    /** @param first signals to list before all others */
    PickScreen(Screen back, Component title, int allow, @Nullable Term now, List<String> first, Consumer<Term> done) {
        super(title);
        this.back = back;
        this.allow = allow;
        this.now = now;
        this.first = first;
        this.done = done;
        if ((allow & EACH) != 0) special.add(Term.EACH);
        if ((allow & ALL) != 0) special.add(Term.ALL);
        if ((allow & TOTALS) != 0) special.addAll(List.of(Term.SUM, Term.KINDS_OF, Term.MOST, Term.LEAST));
    }

    private int height() {
        return gridY + ROWS * 18 + 26;
    }

    @Override
    protected void init() {
        boolean signals = (allow & (SIGNAL | ITEMS)) != 0, numbers = (allow & NUMBER) != 0;
        gridY = 20 + (numbers ? 20 : 0) + (special.isEmpty() ? 0 : 20) + (signals ? 19 : 0);
        left = (width - W) / 2;
        top = Math.max(2, (height - height()) / 2);
        int y = top + 19;
        String typed = search == null ? "" : search.getValue();
        number = null;
        if (numbers) {
            number = new EditBox(font, left + 60, y, 62, 16, Txt.of("pick.number", "Number"));
            number.setMaxLength(11);
            number.setFilter(s -> s.matches("-?[0-9]*"));
            number.setValue(now != null && now.is(Term.Kind.NUMBER) ? String.valueOf(now.number()) : "");
            addRenderableWidget(number);
            addRenderableWidget(Button.builder(Txt.of("pick.use", "Use"), b -> useNumber()).bounds(left + 126, y, 42, 16).build());
            y += 20;
        }
        if (!special.isEmpty()) y += 20;
        if (signals) {
            search = new EditBox(font, left + 8, y, W - 16, 15, Txt.of("pick.search", "Search"));
            search.setMaxLength(Sig.LONGEST);
            search.setHint((allow & ITEMS) != 0 ? Txt.of("pick.search_hint", "Search") : Txt.of("pick.search_name_hint", "Search, or type a name of your own"));
            search.setValue(typed);
            search.setResponder(s -> {
                row = 0;
                list();
            });
            addRenderableWidget(search);
        }
        if (numbers && now != null && now.is(Term.Kind.NUMBER)) setInitialFocus(number);
        int by = top + height() - 21;
        if ((allow & NOTHING) != 0) addRenderableWidget(Button.builder(Txt.of("pick.nothing", "None"), b -> choose(null)).bounds(left + 8, by, 78, 16).build());
        addRenderableWidget(Button.builder(Txt.of("pick.back", "Back"), b -> onClose()).bounds(left + 90, by, 78, 16).build());
        list();
    }

    private void useNumber() {
        try {
            choose(Term.of((int) Mth.clamp(Long.parseLong(number.getValue()), -2_000_000_000L, 2_000_000_000L)));
        } catch (NumberFormatException e) {
            setFocused(number);
        }
    }

    private void choose(@Nullable Term t) {
        done.accept(t);
        minecraft.setScreen(back);
    }

    private void list() {
        Set<String> out = new LinkedHashSet<>();
        String find = search == null ? "" : search.getValue().strip().toLowerCase(Locale.ROOT);
        boolean any = (allow & SIGNAL) != 0;
        if (items == null) {
            items = new ArrayList<>();
            for (Item i : BuiltInRegistries.ITEM) {
                if (i != Items.AIR) items.add(new String[] {BuiltInRegistries.ITEM.getKey(i).toString(), i.getDescription().getString().toLowerCase(Locale.ROOT)});
            }
        }
        if (any && !find.isEmpty()) {
            String own = Sig.NAME + search.getValue().strip();
            if (find.length() == 1 && Sig.valid(Sig.LETTER + find)) out.add(Sig.LETTER + find);
            if (find.length() > 1 && Sig.valid(own)) out.add(own);
        }
        List<String> more = new ArrayList<>();
        for (String s : first) if (any || !Sig.named(s)) more.add(s);
        if (any) {
            for (int i = 0; i < Sig.LETTERS.length(); i++) if (find.isEmpty()) more.add(Sig.LETTER + Sig.LETTERS.charAt(i));
            for (String c : Sig.COLORS) more.add(Sig.COLOR + c);
            for (Fluid f : Fluid.values()) more.add(Sig.fluid(f.name()));
            more.addAll(Sig.STATS);
        }
        for (String s : more) if (find.isEmpty() || Names.of(s).getString().toLowerCase(Locale.ROOT).contains(find)) out.add(s);
        for (String[] i : items) if (i[1].contains(find) || i[0].contains(find)) out.add(i[0]);
        shown = List.copyOf(out);
        row = Mth.clamp(row, 0, lastRow());
    }

    private int lastRow() {
        return Math.max(0, Mth.positiveCeilDiv(shown.size(), COLUMNS) - ROWS);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, W, height());
        Ui.clipped(g, title, 8, 7, W - 16, Theme.LABEL);
        if (number != null) Ui.text(g, Txt.of("pick.a_number", "A number"), 8, 23, Theme.SOFT);
        int sy = specialY();
        for (int i = 0; i < special.size(); i++) {
            plate(g, 9 + i * 20, sy, special.get(i).equals(now));
            SignalIcon.draw(g, special.get(i), 9 + i * 20, sy);
        }
        if (search != null) {
            Ui.sunken(g, GRID_X - 1, gridY - 1, COLUMNS * 18 + 2, ROWS * 18 + 2, Theme.SLOT);
            for (int i = 0; i < COLUMNS * ROWS && row * COLUMNS + i < shown.size(); i++) {
                String s = shown.get(row * COLUMNS + i);
                int x = GRID_X + 1 + i % COLUMNS * 18, y = gridY + 1 + i / COLUMNS * 18;
                if (now != null && s.equals(now.signal())) plate(g, x, y, true);
                SignalIcon.draw(g, s, x, y);
            }
            int rows = Mth.positiveCeilDiv(shown.size(), COLUMNS);
            if (rows > ROWS) {
                int all = ROWS * 18, size = Math.max(8, all * ROWS / rows);
                Ui.fill(g, 171, gridY, 2, all, Theme.STONE_DARK);
                Ui.fill(g, 171, gridY + (all - size) * row / lastRow(), 2, size, Theme.STONE_LIGHT);
            }
        }
        g.pose().popPose();
    }

    private int specialY() {
        return number == null ? 20 : 40;
    }

    private static void plate(GuiGraphics g, int x, int y, boolean on) {
        Ui.raised(g, x - 1, y - 1, 18, 18, on ? Theme.COPPER : Theme.PLATE, on ? Theme.COPPER_LIGHT : Theme.PLATE_LIGHT, on ? Theme.COPPER_DARK : Theme.PLATE_DARK);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        Term t = at(mouseX - left, mouseY - top);
        if (t == null) return;
        Component more = explain(t);
        Ui.note(g, more == null ? List.of(Names.of(t)) : List.of(Names.of(t), more), mouseX, mouseY);
    }

    /** What the signs for more than one signal mean. */
    @Nullable
    private Component explain(Term t) {
        return switch (t.kind()) {
            case EACH -> (allow & ALL) != 0 ? Txt.of("term.each_is", "It is enough if one of them is") : Txt.of("term.each_sum_is", "Does the sum for each signal by itself");
            case ALL -> Txt.of("term.all_is", "Every one of them has to be");
            case SUM -> Txt.of("term.sum_is", "All numbers on the cable added up");
            case KINDS -> Txt.of("term.kinds_is", "How many different things there are on the cable");
            case MOST, LEAST -> Txt.of("term.most_is", "Of all numbers on the cable");
            default -> null;
        };
    }

    @Nullable
    private Term at(double x, double y) {
        for (int i = 0; i < special.size(); i++) if (Ui.in(x, y, 8 + i * 20, specialY() - 1, 18, 18)) return special.get(i);
        if (search == null || !Ui.in(x, y, GRID_X, gridY, COLUMNS * 18, ROWS * 18)) return null;
        int i = (row + ((int) y - gridY) / 18) * COLUMNS + ((int) x - GRID_X) / 18;
        return i < shown.size() ? Term.of(shown.get(i)) : null;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        Term t = at(x - left, y - top);
        if (t == null || button != 0) return super.mouseClicked(x, y, button);
        Ui.click();
        choose(t);
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy == 0) return super.mouseScrolled(x, y, dx, dy);
        row = Mth.clamp(row - (int) Math.signum(dy), 0, lastRow());
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (number != null && number.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            useNumber();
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
