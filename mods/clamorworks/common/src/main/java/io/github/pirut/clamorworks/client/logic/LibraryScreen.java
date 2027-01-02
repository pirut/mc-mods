package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.drone.PlanClient;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.clamorworks.core.plan.Shelf;
import io.github.pirut.clamorworks.logic.MapPlans;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.plan.PlanContent;
import io.github.pirut.clamorworks.plan.PlanRef;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The player's own plans, which go with them from world to world, and below them the plans they carry here: click one, then say what is to
 * be done with it. Looks like the plan book, whose elder sister it is.
 */
public final class LibraryScreen extends Screen {
    private static final int W = 184, H = 232, COLUMNS = 9, ROWS = 4, GRID_Y = 42, CARRIED_Y = 132, NAME_Y = 156;

    private static Shelf.Order order = Shelf.Order.NAME;

    @Nullable
    private final Screen back;
    private int left, top, row, shift;
    private List<Shelf.Book> books = List.of();
    private List<Shelf.Book> sortedFrom;
    private List<PlanRef> carried = List.of();
    /** What is picked: one of the two, or neither. */
    @Nullable
    private Shelf.Book book;
    @Nullable
    private PlanRef ref;
    /** A file that is to be picked as soon as it shows up. */
    @Nullable
    private String waiting;
    /** A plan on its way to the server, to be written onto a blank one there. */
    @Nullable
    private Chosen blank;
    private EditBox find, name;
    private String typed = "";
    private Button place, take, text, delete;
    private boolean sure;
    private Component answer = Component.empty();

    LibraryScreen(@Nullable Screen back) {
        super(Txt.of("library.title", "My Plans"));
        this.back = back;
    }

    /** From the plan in hand, or the page a book is open at. */
    public static Screen of(Screen back, @Nullable PlanRef plan) {
        LibraryScreen s = new LibraryScreen(back);
        s.ref = plan;
        return s;
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        find = new EditBox(font, left + 8, top + 20, 106, 16, Txt.of("library.find", "Search"));
        find.setHint(Txt.of("library.find", "Search"));
        find.setMaxLength(40);
        find.setValue(typed);
        find.setResponder(s -> {
            typed = s;
            row = 0;
            sort();
        });
        addRenderableWidget(find);
        button(118, 19, 58, by(), b -> {
            order = order.next();
            b.setMessage(by());
            sort();
        });
        String before = name == null ? null : name.getValue();
        name = new EditBox(font, left + 8, top + NAME_Y, 168, 16, Txt.of("plan.name", "Name"));
        name.setMaxLength(PlanRef.LONGEST_NAME);
        name.setHint(Txt.of("plan.name_hint", "Give it a name"));
        addRenderableWidget(name);
        place = button(8, 178, 54, Txt.of("library.place", "On the map"), b -> place());
        take = button(65, 178, 54, Txt.of("library.put", "Put in"), b -> {
            if (ref != null) putIn();
            else if (book != null) onto(book);
        });
        text = button(122, 178, 54, Txt.of("plan.copy_text", "As text"), b -> with(n -> {
            String s = PlanText.write(List.of(n));
            minecraft.keyboardHandler.setClipboard(s);
            answer = Txt.of("plan.text_copied", "Copied: %s letters", s.length());
        }));
        delete = button(8, 199, 54, Txt.of("library.delete", "Delete"), b -> {
            if (book == null) return;
            if (!sure) {
                sure = true;
                return;
            }
            Shelf.Book gone = book;
            // Whatever was typed meanwhile: it is not to be saved once more under another name
            name.setValue(gone.name());
            pick(null, null);
            name.setValue("");
            Library.delete(gone.file(), done -> answer = done ? Txt.of("library.deleted", "Deleted") : Txt.of("library.failed", "The disk didn't let me"));
        });
        button(65, 199, 54, Txt.of("book.read", "Read text"), b -> {
            try {
                put(PlanText.read(minecraft.keyboardHandler.getClipboard()));
            } catch (PlanText.Bad e) {
                answer = Txt.of("plan.text_none", "There is no plan in what you copied last");
            }
        });
        button(122, 199, 54, Txt.of("library.folder", "Folder"), b -> Library.show());
        // After a change of the window's size what was typed stays
        if (before != null) name.setValue(before);
        else if (ref != null) pick(null, ref);
        Library.refresh();
        sort();
        tick();
    }

    private static Component by() {
        return switch (order) {
            case NAME -> Txt.of("library.by_name", "By name");
            case NEWEST -> Txt.of("library.by_new", "Newest");
            case BIGGEST -> Txt.of("library.by_size", "Biggest");
        };
    }

    private Button button(int x, int y, int w, Component label, Button.OnPress press) {
        return addRenderableWidget(Button.builder(label, press).bounds(left + x, top + y, w, 18).build());
    }

    private void sort() {
        sortedFrom = Library.books();
        books = Shelf.sorted(sortedFrom, order, typed);
        row = Mth.clamp(row, 0, lastRow());
        // The same plan as before, as it is now; or the one that was just put in
        String want = waiting != null ? waiting : book == null ? null : book.file();
        if (want == null) return;
        for (Shelf.Book b : sortedFrom) {
            if (!b.file().equals(want)) continue;
            if (waiting != null) name.setValue(b.name());
            book = b;
            waiting = null;
            return;
        }
        if (waiting == null) pick(null, null);
    }

    private int lastRow() {
        return Math.max(0, Mth.positiveCeilDiv(books.size(), COLUMNS) - ROWS);
    }

    @Override
    public void tick() {
        if (sortedFrom != Library.books()) sort();
        List<PlanRef> found = new ArrayList<>();
        if (minecraft != null && minecraft.player != null) {
            Inventory in = minecraft.player.getInventory();
            for (int i = 0; i < in.getContainerSize(); i++) {
                ItemStack s = in.getItem(i);
                if (s.is(PlanContent.BOOK.get())) found.addAll(PlanRef.pages(s));
                else if (s.is(PlanContent.PLAN.get()) && PlanRef.of(s) != null) found.add(PlanRef.of(s));
            }
        }
        carried = found;
        shift = Mth.clamp(shift, 0, Math.max(0, carried.size() - COLUMNS));
        boolean here = ref != null && PlanClient.shape(ref.id()) != null;
        name.active = book != null;
        name.setEditable(book != null);
        place.active = book != null || ref != null;
        take.active = here || book != null && blank == null;
        take.setMessage(ref != null || book == null ? Txt.of("library.put", "Put in") : Txt.of("library.blank", "On a plan"));
        text.active = here || book != null;
        delete.active = book != null;
        delete.setMessage(sure ? Txt.of("plan.sure", "Sure?") : Txt.of("library.delete", "Delete"));
        if (blank == null) return;
        blank.tick();
        if (blank.trouble() != null) answer = blank.trouble();
        else if (blank.id() != 0) {
            CompoundTag t = new CompoundTag();
            t.putLong("plan", blank.id());
            t.putString("name", blank.name);
            t.putString("icon", blank.icon);
            MapPlans.ask("blank", t);
        } else return;
        blank = null;
    }

    /** From the server. */
    void said(Component what) {
        answer = what;
    }

    // ------------------------------------------------------------------ doing

    private void pick(@Nullable Shelf.Book b, @Nullable PlanRef r) {
        rename();
        book = b;
        ref = r;
        sure = false;
        answer = Component.empty();
        name.setValue(b != null ? b.name() : r != null ? r.name() : "");
    }

    /** Takes the name over that was typed, if it is another one. */
    private void rename() {
        if (book == null || name == null) return;
        String to = name.getValue().strip();
        if (to.isEmpty() || to.equals(book.name())) return;
        Shelf.Book was = book;
        // So that it isn't asked for twice
        book = new Shelf.Book(was.file(), to, was.icon(), was.blocks(), was.sx(), was.sy(), was.sz(), was.when());
        Library.rename(was.file(), to, file -> {
            if (file == null) answer = Txt.of("library.failed", "The disk didn't let me");
            else if (book != null && book.file().equals(was.file())) waiting = file;
        });
    }

    private interface Use {
        void with(PlanText.Named plan);
    }

    /** With what is picked, once it has been read. */
    private void with(Use use) {
        if (ref != null) {
            PlanShape s = PlanClient.shape(ref.id());
            if (s != null) use.with(new PlanText.Named(ref.name(), ref.icon(), s));
        } else if (book != null) {
            Shelf.Book b = book;
            Library.read(b.file(), n -> {
                // The one who asked may have closed the screen meanwhile
                if (minecraft == null || minecraft.screen != this) return;
                if (n == null) answer = Txt.of("library.gone", "That file is no plan any more");
                else use.with(new PlanText.Named(b.name(), n.icon(), n.shape()));
            });
        }
    }

    private void place() {
        if (ref != null) map(Chosen.of(ref));
        else with(n -> map(Chosen.of(n)));
    }

    private void map(Chosen plan) {
        rename();
        MapScreen map = back instanceof MapScreen m ? m : new MapScreen(null);
        map.place(plan);
        minecraft.setScreen(map);
    }

    private void onto(Shelf.Book b) {
        with(n -> {
            blank = Chosen.of(n);
            answer = Txt.of("library.sending", "Sending ...");
        });
    }

    private void putIn() {
        with(n -> put(List.of(n)));
    }

    private void put(List<PlanText.Named> plans) {
        Library.put(plans, got -> {
            if (got.failed() > 0) answer = Txt.of("library.failed", "The disk didn't let me");
            else if (got.added() == 0) answer = Txt.of("library.there", "It is in there already");
            else answer = got.added() == 1 ? Txt.of("library.added", "Put in") : Txt.of("library.added_many", "%s plans put in", got.added());
        });
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, W, H);
        Ui.text(g, title, 8, 7, Theme.LABEL);
        Component right = !answer.getString().isEmpty() ? answer : Txt.of("library.count", "%s plans", Library.books().size());
        Ui.right(g, Component.literal(font.plainSubstrByWidth(right.getString(), W - 24 - font.width(title))), W - 8, 7, Theme.SOFT);
        for (int i = 0; i < ROWS * COLUMNS; i++) {
            int x = 11 + i % COLUMNS * 18, y = GRID_Y + i / COLUMNS * 18, n = row * COLUMNS + i;
            if (n >= books.size()) Ui.slot(g, x, y);
            else plate(g, books.get(n).icon(), x, y, books.get(n) == book);
        }
        if (books.isEmpty()) {
            Component none = !Library.known() ? Txt.of("plan.loading", "Reading ...") : Library.books().isEmpty() ? Txt.of("library.empty", "Nothing here yet") : Txt.of("library.none", "No plan of that name");
            Ui.over(g, () -> g.drawString(font, none, (W - font.width(none)) / 2, GRID_Y + ROWS * 9 - 5, Theme.WHITE, true));
        }
        if (lastRow() > 0) {
            // How far down one is
            int high = ROWS * 18, bar = Math.max(8, high * ROWS / (lastRow() + ROWS));
            Ui.fill(g, W - 9, GRID_Y - 1, 3, high, Theme.SLOT_DARK);
            Ui.fill(g, W - 9, GRID_Y - 1 + (high - bar) * row / lastRow(), 3, bar, Theme.COPPER);
        }
        Ui.text(g, Txt.of("library.carried", "Plans you carry"), 8, CARRIED_Y - 12, Theme.SOFT);
        if (carried.size() > COLUMNS) Ui.right(g, Txt.of("library.wheel", "%s to %s of %s", shift + 1, shift + COLUMNS, carried.size()), W - 8, CARRIED_Y - 12, Theme.SOFT);
        for (int i = 0; i < COLUMNS; i++) {
            int x = 11 + i * 18, n = shift + i;
            if (n >= carried.size()) Ui.slot(g, x, CARRIED_Y);
            else plate(g, carried.get(n).icon(), x, CARRIED_Y, carried.get(n).equals(ref));
        }
        g.pose().popPose();
    }

    private static void plate(GuiGraphics g, String icon, int x, int y, boolean on) {
        Ui.raised(g, x - 1, y - 1, 18, 18, on ? Theme.COPPER : Theme.PLATE, on ? Theme.COPPER_LIGHT : Theme.PLATE_LIGHT, on ? Theme.COPPER_DARK : Theme.PLATE_DARK);
        ItemStack s = icon.isEmpty() ? ItemStack.EMPTY : ModItems.stack(icon, 1);
        // A picture from a mod that isn't here
        Ui.item(g, s.isEmpty() ? new ItemStack(PlanContent.PLAN.get()) : s, x, y);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        int i = cell(mouseX, mouseY, GRID_Y, ROWS), k = cell(mouseX, mouseY, CARRIED_Y, 1);
        if (i >= 0 && row * COLUMNS + i < books.size()) {
            Shelf.Book b = books.get(row * COLUMNS + i);
            Ui.note(g, List.of(Component.literal(b.name()), size(b.blocks(), b.sx(), b.sy(), b.sz())), mouseX, mouseY);
        } else if (k >= 0 && shift + k < carried.size()) {
            PlanRef r = carried.get(shift + k);
            Ui.note(g, List.of(r.name().isEmpty() ? Txt.of("book.unnamed", "Without a name") : Component.literal(r.name()), size(r.blocks(), r.sx(), r.sy(), r.sz())), mouseX, mouseY);
        }
    }

    private static Component size(int blocks, int sx, int sy, int sz) {
        return Txt.of("plan.size", "%s blocks, %s x %s, %s high", blocks, sx, sz, sy);
    }

    // ------------------------------------------------------------------ input

    private int cell(double mouseX, double mouseY, int y, int rows) {
        double x = mouseX - left - 10, dy = mouseY - top - y + 1;
        return x < 0 || dy < 0 || x >= COLUMNS * 18 || dy >= rows * 18 ? -1 : (int) dy / 18 * COLUMNS + (int) x / 18;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int i = cell(mouseX, mouseY, GRID_Y, ROWS), k = cell(mouseX, mouseY, CARRIED_Y, 1);
        if (i >= 0 && row * COLUMNS + i < books.size()) {
            Ui.click();
            pick(books.get(row * COLUMNS + i), null);
            tick();
            return true;
        }
        if (k >= 0 && shift + k < carried.size()) {
            Ui.click();
            pick(null, carried.get(shift + k));
            tick();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int by = -(int) Math.signum(scrollY);
        if (cell(mouseX, mouseY, CARRIED_Y, 1) >= 0) shift = Mth.clamp(shift + by, 0, Math.max(0, carried.size() - COLUMNS));
        else row = Mth.clamp(row + by, 0, lastRow());
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && name.isFocused()) {
            rename();
            setFocused(null);
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void onClose() {
        rename();
        minecraft.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
