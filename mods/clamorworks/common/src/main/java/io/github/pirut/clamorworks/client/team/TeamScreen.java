package io.github.pirut.clamorworks.client.team;

import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.core.team.TeamBook;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.team.TeamNet;
import io.github.pirut.clamorworks.team.Teams;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;

/**
 * The research board's Team page. With Everyone: a name and a button to found a team, and a list of the others to join or ask. In a team: its name and colour,
 * who is in it, who asks, who is invited. What is in the list are lines with small plates at their right end to click.
 */
public final class TeamScreen extends Screen {
    private static final int W = 236, ROW = 13, LIST_X = 8, EDGE = 8, SWATCH = 12;
    /** What the server last said there is, kept so that the page isn't empty when it is opened again. */
    private static CompoundTag page = new CompoundTag();

    /** One small plate in a line. */
    private record Plate(Component text, Component tip, Runnable does) {}

    /** One line of the list; a heading has no plates and its own colour. {@code dot} is a square before it, 0 for none. */
    private record Line(Component text, int color, int dot, Component tip, List<Plate> plates) {}

    @Nullable
    private final Screen back;
    private int left, top, h, listY, listH, scroll;
    private final List<Line> lines = new ArrayList<>();
    private EditBox name, guest;
    private Button act, leave, invite;
    /** What came of the last thing done, and for how many more ticks that is shown. */
    private Component said = Component.empty();
    private int saidFor;
    /** Clicked once: leaving is asked about twice. */
    private boolean sure;
    private int ticks;
    /** What the widgets were made for: none, member, leader. */
    private int made = -1;

    public TeamScreen(@Nullable Screen back) {
        super(Txt.of("team.title", "Teams"));
        this.back = back;
    }

    /** At the client's start. */
    public static void listen() {
        TeamNet.onPage = t -> {
            page = t;
            if (net.minecraft.client.Minecraft.getInstance().screen instanceof TeamScreen s) s.fresh();
        };
        TeamNet.onSaid = text -> {
            if (!(net.minecraft.client.Minecraft.getInstance().screen instanceof TeamScreen s)) return;
            s.said = text;
            s.saidFor = 160;
        };
    }

    /** Another world: other teams. */
    public static void forget() {
        page = new CompoundTag();
    }

    @Nullable
    private static CompoundTag mine() {
        return page.contains("mine") ? page.getCompound("mine") : null;
    }

    private static int role() {
        CompoundTag m = mine();
        return m == null ? 0 : m.getBoolean("leads") ? 2 : 1;
    }

    @Override
    protected void init() {
        if (ticks == 0) TeamNet.ask();
        made = role();
        sure = false;
        h = Mth.clamp(height - 16, 150, 236);
        left = (width - W) / 2;
        top = (height - h) / 2;
        name = guest = null;
        act = leave = invite = null;
        listY = made == 2 ? 58 : made == 1 ? 32 : 42;
        listH = h - listY - (made == 0 ? 40 : 62);
        if (made != 1) {
            name = addRenderableWidget(new EditBox(font, left + EDGE, top + 20, W - 2 * EDGE - 62, 16, Txt.of("team.name", "Name of the team")));
            name.setHint(Txt.of("team.name", "Name of the team"));
            name.setMaxLength(TeamBook.LONGEST_NAME);
            if (made == 2) name.setValue(mine().getString("name"));
            act = addRenderableWidget(Button.builder(made == 2 ? Txt.of("team.rename", "Rename") : Txt.of("team.found", "Found"), b -> {
                if (made == 2) TeamNet.rename(name.getValue());
                else TeamNet.found(name.getValue());
            }).bounds(left + W - EDGE - 58, top + 19, 58, 18).build());
        }
        if (made != 0) {
            guest = addRenderableWidget(new EditBox(font, left + EDGE, top + h - 57, W - 2 * EDGE - 62, 16, Txt.of("team.player", "Name of a player")));
            guest.setHint(Txt.of("team.player", "Name of a player"));
            guest.setMaxLength(16);
            invite = addRenderableWidget(Button.builder(Txt.of("team.invite", "Invite"), b -> {
                TeamNet.invite(guest.getValue().trim());
                guest.setValue("");
            }).bounds(left + W - EDGE - 58, top + h - 58, 58, 18).build());
            leave = addRenderableWidget(Button.builder(Component.empty(), b -> {
                if (sure) TeamNet.leave();
                sure = !sure;
            }).bounds(left + EDGE, top + h - 25, 100, 18).build());
        }
        addRenderableWidget(Button.builder(Txt.of("team.back", "Back"), b -> onClose()).bounds(left + W - EDGE - 58, top + h - 25, 58, 18).build());
        fill();
        ready();
    }

    /** Something may be different. */
    private void fresh() {
        if (role() != made) rebuildWidgets();
        else fill();
    }

    private void ready() {
        if (act != null) act.active = !name.getValue().isBlank() && (made == 0 || !name.getValue().strip().equals(mine() == null ? "" : mine().getString("name")));
        if (invite != null) invite.active = !guest.getValue().isBlank();
        if (leave != null) {
            leave.setMessage(sure ? Txt.of("team.really", "Really leave?") : Txt.of("team.leave", "Leave the team"));
        }
    }

    // ------------------------------------------------------------------ the list

    private static List<Plate> plates(Plate... p) {
        return List.of(p);
    }

    private void head(Component text) {
        lines.add(new Line(text, Theme.COPPER_LIGHT, 0, null, List.of()));
    }

    private static int rgb(CompoundTag t) {
        return 0xFF000000 | Teams.color(t.getByte("color"));
    }

    private void fill() {
        lines.clear();
        CompoundTag m = mine();
        if (m != null) {
            ListTag asking = m.getList("asking", Tag.TAG_COMPOUND), members = m.getList("members", Tag.TAG_COMPOUND), invited = m.getList("invited", Tag.TAG_COMPOUND);
            if (!asking.isEmpty()) head(Txt.of("team.head_asking", "Would like to join"));
            for (int i = 0; i < asking.size(); i++) {
                String who = asking.getCompound(i).getString("name");
                lines.add(new Line(Component.literal(who), Theme.WHITE, 0, null, plates(new Plate(Txt.of("team.let_in", "Let in"), null, () -> TeamNet.admit(who)),
                        new Plate(Txt.of("team.no", "No"), null, () -> TeamNet.refuse(who)))));
            }
            head(Txt.of("team.head_members", "Members"));
            for (int i = 0; i < members.size(); i++) {
                CompoundTag p = members.getCompound(i);
                String who = p.getString("name");
                boolean leads = p.getBoolean("leads"), here = p.getBoolean("here");
                List<Plate> can = made != 2 || leads ? List.of() : plates(new Plate(Txt.of("team.make_leader", "Leads"), Txt.of("team.make_leader.tip", "Hand the team over"), () -> TeamNet.lead(who)),
                        new Plate(Txt.of("team.out", "Out"), Txt.of("team.out.tip", "What they have built goes with them"), () -> TeamNet.dismiss(who)));
                lines.add(new Line(leads ? Txt.of("team.the_leader", "%s, leads", who) : Component.literal(who), here ? Theme.WHITE : Theme.PLATE, here ? 0xFF6FB093 : Theme.DIM,
                        here ? Txt.of("team.here", "Here now") : Txt.of("team.away", "Away. Their machines work on"), can));
            }
            if (!invited.isEmpty()) head(Txt.of("team.head_invited", "Invited"));
            for (int i = 0; i < invited.size(); i++) {
                String who = invited.getCompound(i).getString("name");
                lines.add(new Line(Component.literal(who), Theme.PLATE, 0, null, plates(new Plate(Txt.of("team.take_back", "Take back"), null, () -> TeamNet.refuse(who)))));
            }
            ListTag free = m.getList("free", Tag.TAG_STRING);
            if (!free.isEmpty()) head(Txt.of("team.head_free", "Here, and in no team"));
            for (int i = 0; i < free.size(); i++) {
                String who = free.getString(i);
                lines.add(new Line(Component.literal(who), Theme.PLATE, 0, null, plates(new Plate(Txt.of("team.invite", "Invite"), null, () -> TeamNet.invite(who)))));
            }
        }
        ListTag teams = page.getList("teams", Tag.TAG_COMPOUND);
        List<Line> others = new ArrayList<>();
        for (int i = 0; i < teams.size(); i++) {
            CompoundTag t = teams.getCompound(i);
            if (t.getBoolean("mine")) continue;
            String who = t.getString("name");
            List<Plate> can = m != null ? List.of()
                    : t.getBoolean("invited") ? plates(new Plate(Txt.of("team.join", "Join"), Txt.of("team.join.tip", "You are invited. What you have built comes along"), () -> TeamNet.join(who)),
                            new Plate(Txt.of("team.no", "No"), null, () -> TeamNet.decline(who)))
                    : t.getBoolean("asked") ? plates(new Plate(Txt.of("team.asked", "Asked"), Txt.of("team.asked.tip", "Click to take it back"), () -> TeamNet.decline(who)))
                    : plates(new Plate(Txt.of("team.ask", "Ask"), Txt.of("team.ask.tip", "Ask to be let in"), () -> TeamNet.askIn(who)));
            others.add(new Line(Component.literal(who), Theme.WHITE, rgb(t), Txt.of("team.about", "Led by %s. Members: %s, research done: %s", t.getString("leader"), t.getInt("n"), t.getInt("done")), can));
        }
        if (m == null || !others.isEmpty()) head(m == null ? Txt.of("team.head_teams", "Teams") : Txt.of("team.head_others", "Other teams"));
        if (m == null && others.isEmpty()) lines.add(new Line(Txt.of("team.none", "There are no teams yet"), Theme.PLATE, 0, null, List.of()));
        lines.addAll(others);
        scroll = Mth.clamp(scroll, 0, most());
    }

    private int most() {
        return Math.max(0, lines.size() - (listH - 4) / ROW);
    }

    private int plateW(Plate p) {
        return font.width(p.text) + 8;
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) TeamNet.ask();
        if (saidFor > 0) saidFor--;
        ready();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, W, h);
        Ui.sunken(g, LIST_X, listY, W - 2 * LIST_X, listH, Theme.WELL);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        int mx = mouseX - left, my = mouseY - top;
        Component tip = null;
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        CompoundTag m = mine();
        Ui.text(g, title, EDGE, 7, Theme.LABEL);
        if (m == null) {
            Component with = Txt.of("team.now_everyone", "You work with everyone");
            Ui.right(g, with, W - EDGE, 7, Theme.SOFT);
        } else {
            Component with = Component.literal(m.getString("name"));
            int x = W - EDGE - font.width(with);
            Ui.fill(g, x - 11, 7, 8, 8, Theme.EDGE);
            Ui.fill(g, x - 10, 8, 6, 6, rgb(m));
            Ui.text(g, with, x, 7, Theme.LABEL);
        }
        if (made == 1) Ui.text(g, Txt.of("team.one_works", "One research, one ledger, for all of you"), EDGE, 20, Theme.SOFT);
        if (made == 2) {
            for (int c = 0; c < TeamBook.COLORS; c++) {
                int x = EDGE + c * (SWATCH + 1);
                boolean on = m != null && m.getByte("color") == c;
                Ui.fill(g, x, 41, SWATCH, SWATCH, on ? Theme.WHITE : Theme.EDGE);
                Ui.fill(g, x + 1, 42, SWATCH - 2, SWATCH - 2, 0xFF000000 | Teams.color(c));
                if (Ui.in(mx, my, x, 41, SWATCH, SWATCH)) tip = Component.translatable("color.minecraft." + DyeColor.byId(c).getName());
            }
        }
        for (int i = 0; i < (listH - 4) / ROW && i + scroll < lines.size(); i++) {
            Line l = lines.get(i + scroll);
            int y = listY + 3 + i * ROW, x = LIST_X + 4, end = W - LIST_X - 4;
            for (int k = l.plates.size() - 1; k >= 0; k--) {
                Plate p = l.plates.get(k);
                int w = plateW(p);
                end -= w;
                boolean on = Ui.in(mx, my, end, y, w, ROW - 1);
                Ui.raised(g, end, y, w, ROW - 1, on ? Theme.COPPER : Theme.PLATE, on ? Theme.COPPER_LIGHT : Theme.PLATE_LIGHT, on ? Theme.COPPER_DARK : Theme.PLATE_DARK);
                Ui.text(g, p.text, end + 4, y + 2, on ? Theme.WHITE : Theme.LABEL);
                if (on && p.tip != null) tip = p.tip;
                end -= 2;
            }
            if (l.dot != 0) {
                Ui.fill(g, x, y + 3, 6, 6, l.dot);
                x += 9;
            }
            Ui.clipped(g, l.text, x, y + 2, end - x, l.color);
            if (tip == null && l.tip != null && Ui.in(mx, my, LIST_X, y, end - LIST_X, ROW)) tip = l.tip;
        }
        if (most() > 0) {
            int tall = Math.max(8, listH * listH / (listH + most() * ROW)), at = (listH - 4 - tall) * scroll / most();
            Ui.fill(g, W - LIST_X - 3, listY + 2 + at, 2, tall, Theme.PLATE);
        }
        if (saidFor > 0) {
            // At the foot of the list, over as many rows as it takes
            List<FormattedCharSequence> rows = font.split(said, W - 2 * LIST_X - 12);
            int y = listY + listH - 3 - 10 * rows.size();
            Ui.fill(g, LIST_X + 1, y - 2, W - 2 * LIST_X - 2, 10 * rows.size() + 4, Theme.PLATE_LIGHT);
            for (int i = 0; i < rows.size(); i++) g.drawString(font, rows.get(i), LIST_X + 5, y + 10 * i + 1, Theme.LABEL, false);
        }
        g.pose().popPose();
        if (sure && leave != null && leave.isHovered()) {
            tip = m != null && m.getList("members", Tag.TAG_COMPOUND).size() == 1 ? Txt.of("team.last", "You are the last: the team and its research end") : Txt.of("team.leave.tip", "What you have built goes with you");
        }
        if (tip != null) Ui.note(g, List.of(tip), mouseX, mouseY);
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double mx = mouseX - left, my = mouseY - top;
        if (leave != null && !leave.isHovered()) sure = false;
        if (button == 0 && made == 2) {
            for (int c = 0; c < TeamBook.COLORS; c++) {
                if (!Ui.in(mx, my, EDGE + c * (SWATCH + 1), 41, SWATCH, SWATCH)) continue;
                TeamNet.paint(c);
                Ui.click();
                return true;
            }
        }
        int i = (int) Math.floor((my - listY - 3) / ROW);
        if (button == 0 && i >= 0 && i < (listH - 4) / ROW && i + scroll < lines.size()) {
            Line l = lines.get(i + scroll);
            int end = W - LIST_X - 4;
            for (int k = l.plates.size() - 1; k >= 0; k--) {
                int w = plateW(l.plates.get(k));
                end -= w;
                if (Ui.in(mx, my, end, listY + 3 + i * ROW, w, ROW - 1)) {
                    Ui.click();
                    l.plates.get(k).does.run();
                    return true;
                }
                end -= 2;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Mth.clamp(scroll - (int) Math.signum(scrollY) * 2, 0, most());
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(back);
    }
}
