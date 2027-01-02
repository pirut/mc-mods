package io.github.pirut.clamorworks.client.drone;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.logic.LibraryScreen;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.clamorworks.drone.ItemKey;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.plan.PlanNet;
import io.github.pirut.clamorworks.plan.PlanRef;
import io.github.pirut.clamorworks.plan.PlanShapes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** The plan in the player's hand: its name and picture, what it takes to build, and getting it out as text. A blank one can read such text. */
final class PlanScreen extends Screen {
    private static final int W = 196, H = 186, COLUMNS = 9, ROWS = 4, LIST_X = 17, LIST_Y = 62;

    @Nullable
    private final Screen back;
    @Nullable
    private PlanRef ref;
    private List<Map.Entry<ItemKey, Integer>> materials;
    private EditBox name;
    private String icon = "", typed;
    private boolean clear;
    private int left, top, row;
    private Component answer = Component.empty();

    PlanScreen(@Nullable Screen back) {
        super(Txt.of("plan.title", "Plan"));
        this.back = back;
    }

    private ItemStack hand() {
        return minecraft == null || minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getMainHandItem();
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        ref = PlanRef.of(hand());
        if (ref == null) {
            button(8, 84, 180, ground(), b -> {
                PlanNet.ground(!PlanRef.ground(hand()));
                b.setMessage(Txt.of("plan.ground", "Copy the ground too: %s", yes(!PlanRef.ground(hand()))));
            });
            button(8, 106, 180, Txt.of("plan.paste_text", "Read a plan from copied text"), b -> read());
            button(8, H - 26, 180, Txt.of("plan.done", "Done"), b -> onClose());
            return;
        }
        if (typed == null) {
            typed = ref.name();
            icon = ref.icon();
            clear = ref.clear();
        }
        name = new EditBox(font, left + 34, top + 20, 154, 16, Txt.of("plan.name", "Name"));
        name.setMaxLength(PlanRef.LONGEST_NAME);
        name.setHint(Txt.of("plan.name_hint", "Give it a name"));
        name.setValue(typed);
        name.setResponder(s -> typed = s);
        addRenderableWidget(name);
        button(8, 138, 43, Txt.of("plan.turn", "Turn"), b -> PlanClient.turn(PlanClient.turn().clockwise()));
        button(54, 138, 43, Txt.of("plan.flip", "Mirror"), b -> PlanClient.turn(PlanClient.turn().flipped(true)));
        button(99, 138, 43, Txt.of("plan.copy_text", "As text"), b -> write());
        button(145, 138, 43, Txt.of("library.button", "Library"), b -> library());
        button(8, 160, 119, way(), b -> {
            clear = !clear;
            b.setMessage(way());
        });
        button(130, 160, 58, Txt.of("plan.erase", "Erase"), b -> {
            // Asks once more on the button itself
            if (!b.getMessage().getString().equals(Txt.of("plan.sure", "Sure?").getString())) {
                b.setMessage(Txt.of("plan.sure", "Sure?"));
                return;
            }
            ref = null;
            PlanNet.plain("erase");
            onClose();
        });
    }

    private void button(int x, int y, int w, Component text, Button.OnPress press) {
        addRenderableWidget(Button.builder(text, press).bounds(left + x, top + y, w, 18).build());
    }

    private static Component yes(boolean b) {
        return b ? Txt.of("plan.yes", "yes") : Txt.of("plan.no", "no");
    }

    private Component ground() {
        return Txt.of("plan.ground", "Copy the ground too: %s", yes(PlanRef.ground(hand())));
    }

    private Component way() {
        return clear ? Txt.of("plan.way_clear", "In the way: take down") : Txt.of("plan.way_skip", "In the way: leave it");
    }

    /** To the player's own plans, with this one picked; under the name it has here, saved or not. */
    private void library() {
        PlanRef r = ref;
        if (r == null || minecraft == null) return;
        r = new PlanRef(r.id(), typed, icon, r.blocks(), r.sx(), r.sy(), r.sz(), clear);
        if (!r.equals(ref)) PlanNet.name(typed, icon, clear);
        minecraft.setScreen(LibraryScreen.of(this, r));
    }

    private void write() {
        String text = ref == null ? null : PlanClient.text(List.of(new PlanRef(ref.id(), typed, icon, ref.blocks(), ref.sx(), ref.sy(), ref.sz(), false)));
        if (text == null || minecraft == null) return;
        minecraft.keyboardHandler.setClipboard(text);
        answer = Txt.of("plan.text_copied", "Copied: %s letters", text.length());
    }

    private void read() {
        answer = paste(this);
        if (answer == null) onClose();
    }

    /** Sends the plans in the clipboard to the server. Null if that worked, else what to tell the player. */
    @Nullable
    static Component paste(Screen screen) {
        try {
            List<PlanText.Named> plans = PlanText.read(Minecraft.getInstance().keyboardHandler.getClipboard());
            return PlanNet.send(plans) ? null : Txt.of("plan.text_long", "That is too long to send");
        } catch (PlanText.Bad e) {
            return Txt.of("plan.text_none", "There is no plan in what you copied last");
        }
    }

    @Override
    public void onClose() {
        if (ref != null && (!typed.equals(ref.name()) || !icon.equals(ref.icon()) || clear != ref.clear())) PlanNet.name(typed, icon, clear);
        ref = null;
        if (minecraft != null) minecraft.setScreen(back);
    }

    @Override
    public void tick() {
        // The plan left the hand
        if (ref != null && (PlanRef.of(hand()) == null || PlanRef.of(hand()).id() != ref.id())) {
            ref = null;
            onClose();
        }
        if (ref == null || materials != null) return;
        PlanShape shape = PlanClient.shape(ref.id());
        if (shape != null) materials = PlanShapes.materials(shape);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, W, H);
        if (ref == null) blank(g);
        else filled(g, mouseX - left, mouseY - top);
        g.pose().popPose();
    }

    private void blank(GuiGraphics g) {
        Ui.text(g, title, 8, 7, Theme.LABEL);
        int y = 22;
        for (Component line : List.of(Txt.of("plan.blank_1", "Use it on two corners of what you"), Txt.of("plan.blank_2", "want to copy. Blocks are copied with"),
                Txt.of("plan.blank_3", "their facing, recipes and filters, but"), Txt.of("plan.blank_4", "without what is in them."))) {
            Ui.text(g, line, 8, y, Theme.SOFT);
            y += 11;
        }
        Ui.clipped(g, answer, 8, 130, 180, Theme.ALERT);
    }

    private void filled(GuiGraphics g, int mx, int my) {
        PlanRef r = ref;
        Ui.text(g, title, 8, 7, Theme.LABEL);
        Ui.right(g, answer.getString().isEmpty() ? Txt.of("plan.size_short", "%s blocks, %s x %s x %s", r.blocks(), r.sx(), r.sz(), r.sy()) : answer, W - 8, 7, Theme.SOFT);
        Ui.slot(g, 11, 20);
        Ui.item(g, icon.isEmpty() ? ItemStack.EMPTY : ModItems.stack(icon, 1), 11, 20);
        Ui.text(g, Txt.of("plan.materials", "What it takes"), 8, 48, Theme.SOFT);
        Ui.sunken(g, LIST_X - 2, LIST_Y - 2, COLUMNS * 18 + 2, ROWS * 18 + 2, Theme.SLOT);
        if (materials == null) {
            Ui.text(g, PlanClient.lost(r.id()) ? Txt.of("plan.faded", "This plan has faded") : Txt.of("plan.loading", "Reading ..."), LIST_X + 4, LIST_Y + 4, Theme.WHITE);
            return;
        }
        Map<Item, Integer> pockets = PlanClient.pockets();
        List<Component> note = new ArrayList<>();
        for (int i = 0; i < COLUMNS * ROWS; i++) {
            int n = row * COLUMNS + i;
            if (n >= materials.size()) break;
            Map.Entry<ItemKey, Integer> m = materials.get(n);
            int x = LIST_X + i % COLUMNS * 18, y = LIST_Y + i / COLUMNS * 18, have = pockets.getOrDefault(m.getKey().item(), 0);
            ItemStack s = m.getKey().stack(1);
            boolean mine = ModItems.id(s).equals(icon);
            Ui.raised(g, x - 1, y - 1, 18, 18, mine ? Theme.COPPER : Theme.PLATE, mine ? Theme.COPPER_LIGHT : Theme.PLATE_LIGHT, mine ? Theme.COPPER_DARK : Theme.PLATE_DARK);
            Ui.item(g, s, x, y);
            int want = m.getValue();
            Ui.count(g, want > 999 ? want / 1000 + "k" : String.valueOf(want), x, y, have >= want ? Theme.WHITE : 0xFFFFB0A0);
            if (Ui.in(mx, my, x - 1, y - 1, 18, 18)) {
                note.add(s.getHoverName());
                note.add(Txt.of("plan.have", "%s needed, you carry %s", want, have));
                note.add(Txt.of("plan.as_icon", "Click to make it the picture"));
            }
        }
        if (Ui.in(mx, my, 10, 19, 18, 18)) note.add(Txt.of("plan.icon", "The picture: click one of the things below"));
        // After the widgets, in the screen's own coordinates
        hover = note;
    }

    private List<Component> hover = List.of();

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        hover = List.of();
        super.render(g, mouseX, mouseY, partial);
        Ui.note(g, hover, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double x = mouseX - left, y = mouseY - top;
        if (ref != null && materials != null && Ui.in(x, y, LIST_X - 1, LIST_Y - 1, COLUMNS * 18, ROWS * 18)) {
            int n = (row + (int) (y - LIST_Y + 1) / 18) * COLUMNS + (int) (x - LIST_X + 1) / 18;
            if (n < materials.size()) {
                icon = ModItems.id(materials.get(n).getKey().item());
                Ui.click();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (materials == null || scrollY == 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        row = Mth.clamp(row - (int) Math.signum(scrollY), 0, Math.max(0, Mth.positiveCeilDiv(materials.size(), COLUMNS) - ROWS));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
