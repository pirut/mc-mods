package io.github.pirut.clamorworks.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.client.logic.LedgerScreen;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.core.works.Order;
import io.github.pirut.clamorworks.core.works.Plan;
import io.github.pirut.clamorworks.core.works.Planner;
import io.github.pirut.clamorworks.drone.DroneNet;
import io.github.pirut.clamorworks.logistics.ArmKind;
import io.github.pirut.clamorworks.logistics.BeltTier;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * The production planner: so many of something a minute, and what it takes, as a list of what to build or as a tree of what goes into what. A click
 * on any part of it opens how that is made, where another way, machine or plates can be picked. The sums are {@link Planner}'s.
 */
public final class PlannerScreen extends PageScreen {
    private static final int FIELD_Y = 44, ROW_Y = 23, NUMBER_W = 44;
    private static final ItemStack BOOK = new ItemStack(Items.BOOK);

    /** What was planned last. Kept while the game runs, so the screen opens where it was left. */
    @Nullable
    private static String item;
    private static double amount = 30;
    private static final Order ORDER = new Order();
    private static boolean tree;

    @Nullable
    private Plan plan;
    /** The state of research that was planned with. */
    private int tech = -1;
    /** The thing whose making is being looked at, or null for the whole plan. */
    @Nullable
    private String focus;
    private double was;
    private String sought = "";
    private EditBox search, number;
    /** Branches of the tree that are folded up. */
    private final Set<String> folded = new HashSet<>();
    /** When the drones were asked last, or 0. */
    private long asked;

    public PlannerScreen(@Nullable Screen back) {
        super(Txt.of("planner.title", "Planner"), back);
    }

    /** What to plan for. Before the screen opens, or while it is open. */
    public void pick(String id) {
        if (!id.equals(item)) folded.clear();
        // So much power is a lot of anything else
        if (item != null && id.equals(Planner.POWER) != item.equals(Planner.POWER)) amount = id.equals(Planner.POWER) ? 300 : 30;
        if (number != null) number.setValue(plain(amount));
        item = id;
        focus = null;
        sought = "";
        if (search != null) search.setValue("");
        scroll = 0;
        plan();
    }

    @Override
    int fieldY() {
        return FIELD_Y;
    }

    @Override
    int fieldH() {
        return h - FIELD_Y - 8;
    }

    @Override
    protected void init() {
        measure();
        search = searchBox(sought);
        search.setResponder(words -> {
            sought = words;
            scroll = 0;
            fill();
        });
        number = addRenderableWidget(new EditBox(font, left + numberX(), top + ROW_Y + 2, NUMBER_W, 14, Txt.of("planner.amount", "How many")));
        number.setFilter(s -> s.matches("[0-9]{0,6}([.][0-9]{0,2})?"));
        number.setMaxLength(9);
        number.setValue(plain(amount));
        number.setResponder(s -> {
            amount = s.isEmpty() || s.equals(".") ? 0 : Double.parseDouble(s);
            plan();
        });
        plan();
    }

    private static Component each() {
        return Planner.POWER.equals(item) ? Txt.of("planner.a_tick", "a tick") : Txt.of("planner.a_minute", "a minute");
    }

    private int numberX() {
        return w - 8 - font.width(Txt.of("planner.a_minute", "a minute")) - 18 - NUMBER_W;
    }

    // ------------------------------------------------------------------ the plan

    private void plan() {
        tech = ClientTech.version();
        plan = null;
        if (item != null && amount > 0) {
            ORDER.wants.clear();
            ORDER.wants.put(item, amount);
            ORDER.research = ClientTech.research();
            ORDER.more = GameWays::making;
            try {
                plan = Planner.plan(ORDER);
            } catch (RuntimeException e) {
                Clamorworks.LOG.error("No plan for {} {}", amount, item, e);
            }
        }
        if (font != null) fill();
    }

    /** Something about the order changed while it was looked at. */
    private void again() {
        double at = scroll;
        plan();
        scroll = Mth.clamp(at, 0, most());
    }

    private void focus(@Nullable String on) {
        if (focus == null) was = scroll;
        focus = on;
        sought = "";
        search.setValue("");
        fill();
        scroll = on == null ? Mth.clamp(was, 0, most()) : 0;
    }

    private void step(int way) {
        double by = amount < 10 || amount == 10 && way < 0 ? 1 : amount < 60 || amount == 60 && way < 0 ? 5 : amount < 600 || amount == 600 && way < 0 ? 30 : 300;
        number.setValue(plain(Mth.clamp(Math.round((amount + way * by) / by) * by, 1, 999_999)));
    }

    // ------------------------------------------------------------------ strips

    private void fill() {
        rows.clear();
        length = 0;
        if (item == null || !sought.isBlank()) {
            if (sought.isBlank()) words(Txt.of("planner.pick", "What do you want to make? Pick it here, or search for it."), Theme.SOFT, 0);
            entries(Txt.of("thing.power", "Power"), List.of(Planner.POWER), sought.trim().toLowerCase(Locale.ROOT));
            list(sought);
        } else if (focus != null) {
            made(focus);
        } else if (plan == null) {
            words(Txt.of("planner.none", "How many do you want?"), Theme.SOFT, 0);
        } else {
            missing();
            if (plan.empty()) words(Txt.of("planner.empty", "No machine makes that."), Theme.SOFT, 0);
            else if (tree) for (Plan.Node n : plan.trees()) branch(n, 0, "");
            else list(plan);
            settings();
        }
        row(4, (g, y) -> {});
    }

    private void missing() {
        List<Tech> all = plan.missing();
        if (all.isEmpty()) return;
        words(Txt.of("planner.missing", "Takes research you don't have yet, in this order:"), Theme.ALERT, 0);
        int across = Math.max(1, fieldW() / 20);
        for (int i = 0; i < all.size(); i += across) {
            List<Tech> some = all.subList(i, Math.min(all.size(), i + across));
            row(21, (g, y) -> {
                for (int k = 0; k < some.size(); k++) {
                    Tech t = some.get(k);
                    chosen(g, full(t.icon()), FIELD_X + 20 * k, y + 1, false, List.of(Component.literal(t.name()), Txt.of("page.to_board", "Click to see it on the research board")),
                            () -> minecraft.setScreen(new LoomScreen(this, Handbook.desk(), t)));
                }
            });
        }
    }

    private static String full(String id) {
        return id.indexOf(':') < 0 ? Clamorworks.MOD_ID + ":" + id : id;
    }

    private void list(Plan p) {
        Map<String, Integer> build = new LinkedHashMap<>(p.totals().machines());
        if (p.totals().arms() > 0) build.merge(full(p.arm().id), p.totals().arms(), Integer::sum);
        heading(Txt.of("planner.build", "To build"));
        row(17, (g, y) -> {
            boolean just = asked != 0 && Util.getMillis() - asked < 2000;
            toggle(g, FIELD_X, y + 1, just ? Txt.of("planner.asked", "Asked") : Txt.of("planner.ask", "Ask the drones for these"), just,
                    List.of(Txt.of("planner.ask", "Ask the drones for these"), Txt.of("planner.ask.tip", "Puts them on your Drone Radio's list, on top of what you carry")), () -> {
                        asked = Util.getMillis();
                        DroneNet.ask(build);
                    });
        });
        things(build);
        Plan.Totals t = p.totals();
        if (t.power() > 0) {
            words(Txt.of("planner.power", "Uses %s power, %s with everything at work", plain(Math.ceil(t.power())), plain(Math.ceil(t.most()))), Theme.LABEL, 0);
        }
        if (t.made() > 0) words(Txt.of("planner.makes", "Makes %s power", plain(Math.floor(t.made()))), Theme.LABEL, 0);
        words(Txt.of("planner.noise", "Noise %s", plain(t.noise())), Theme.LABEL, 0);

        if (!p.raw().isEmpty()) {
            heading(Txt.of("planner.raw", "To bring"));
            for (Plan.Flow f : p.raw()) flow(f.item(), f.perMinute(), belts(f));
        }
        if (!p.surplus().isEmpty()) {
            heading(Txt.of("planner.surplus", "Left over"));
            for (Plan.Surplus s : p.surplus()) {
                flow(s.item(), s.perMinute(), s.burns() ? Txt.of("planner.burns", "The still burns it off, loudly") : Txt.of("planner.piles", "Use it or store it, or the machine stops when it is full"));
            }
        }
        heading(Txt.of("planner.steps", "Machines at work"));
        for (Plan.Step s : p.steps()) step(s);
    }

    /** Pictures in rows, each with its number. */
    private void things(Map<String, Integer> all) {
        int across = Math.max(1, fieldW() / 20);
        List<Map.Entry<String, Integer>> list = new ArrayList<>(all.entrySet());
        for (int i = 0; i < list.size(); i += across) {
            List<Map.Entry<String, Integer>> some = list.subList(i, Math.min(list.size(), i + across));
            row(21, (g, y) -> {
                for (int k = 0; k < some.size(); k++) {
                    Map.Entry<String, Integer> e = some.get(k);
                    Component says = Component.literal(e.getValue() + " ").append(name(e.getKey()));
                    Ui.sunken(g, FIELD_X + 20 * k, y + 1, 18, 18, Theme.SLOT);
                    picture(g, e.getKey(), String.valueOf(e.getValue()), FIELD_X + 20 * k + 1, y + 2, says);
                }
            });
        }
    }

    private static Component perMinute(String id, double n) {
        return Planner.POWER.equals(id) ? Txt.of("planner.power_rate", "%s a tick", plain(n)) : Txt.of("planner.rate", "%s a minute", plain(n));
    }

    private Component belts(Plan.Flow f) {
        return f.belts() <= 0 ? Component.empty() : Txt.of("planner.belts", "%s of a %s", share(f.belts()), name(Clamorworks.MOD_ID + ":" + plan.belt().id + "_belt"));
    }

    /** "15%", or "2.3 times" over. */
    private static String share(double n) {
        return n < 0.995 ? Math.max(1, Math.round(n * 100)) + "%" : plain(n) + " x 100%";
    }

    private void flow(String id, double n, Component more) {
        row(20, (g, y) -> {
            slot(g, id, 0, FIELD_X, y, name(id));
            Component rate = perMinute(id, n);
            Ui.text(g, rate, FIELD_X + 23, y + 5, Theme.LABEL);
            int x = FIELD_X + 23 + Math.max(84, font.width(rate) + 8);
            Ui.clipped(g, more, x, y + 5, FIELD_X + fieldW() - x, Theme.SOFT);
            if (on(x, y, fieldW() - x, 18) && note.isEmpty() && !more.getString().isEmpty()) note = List.of(more);
        });
    }

    private void step(Plan.Step s) {
        row(21, (g, y) -> {
            boolean here = on(FIELD_X, y, fieldW(), 20);
            if (here) Ui.fill(g, FIELD_X, y, fieldW(), 20, 0x30FFFFFF);
            Ui.raised(g, FIELD_X, y + 1, 18, 18, Theme.PLATE, Theme.PLATE_LIGHT, Theme.PLATE_DARK);
            Ui.thing(g, s.machine(), FIELD_X + 1, y + 2);
            Ui.count(g, String.valueOf(s.whole()), FIELD_X + 1, y + 2, Theme.WHITE);
            Ui.arrow(g, FIELD_X + 21, y + 10, 14, (float) s.busy());
            Ui.sunken(g, FIELD_X + 39, y + 1, 18, 18, Theme.SLOT);
            Ui.thing(g, s.product(), FIELD_X + 40, y + 2);
            double n = 0;
            for (Plan.Flow f : s.out()) if (f.item().equals(s.product())) n = f.perMinute();
            Component rate = perMinute(s.product(), n), power = s.power() == 0 ? Component.empty() : s.power() > 0 ? Txt.of("planner.step_power", "%s power", plain(s.power()))
                    : Txt.of("planner.step_makes", "makes %s power", plain(-s.power()));
            int px = FIELD_X + fieldW() - font.width(power) - 3;
            Ui.clipped(g, rate, FIELD_X + 62, y + 6, px - FIELD_X - 66, s.missing() == null ? Theme.LABEL : Theme.ALERT);
            Ui.text(g, power, px, y + 6, Theme.SOFT);
            if (!here) return;
            note = about(s);
            act = () -> focus(s.product());
        });
    }

    private List<Component> about(Plan.Step s) {
        List<Component> out = new ArrayList<>();
        out.add(Component.literal(s.whole() + " ").append(name(s.machine())));
        out.add(Txt.of("planner.busy", "At work %s of the time", Math.round(100 * s.busy()) + "%"));
        for (Plan.Flow f : s.in()) out.add(Txt.of("planner.in", "In: %s, %s", name(f.item()), perMinute(f.item(), f.perMinute())));
        for (Plan.Flow f : s.out()) out.add(Txt.of("planner.out", "Out: %s, %s", name(f.item()), perMinute(f.item(), f.perMinute())));
        if (s.arms() > 0) out.add(Txt.of("planner.arms", "Arms at each: %s", s.arms()));
        if (s.noise() > 0) out.add(Txt.of("planner.noise", "Noise %s", plain(s.noise())));
        if (s.missing() != null) {
            Tech t = TechTree.byId(s.missing());
            out.add(Txt.of("page.tech", "Needs research: %s", t == null ? s.missing() : t.name()));
        }
        out.add(Txt.of("planner.change", "Click for other ways, machines and plates"));
        return out;
    }

    // ------------------------------------------------------------------ the tree

    private void branch(Plan.Node n, int depth, String above) {
        String path = above + "/" + n.item();
        boolean open = !folded.contains(path), parts = !n.in().isEmpty();
        int x = FIELD_X + 9 * Math.min(depth, 12);
        row(20, (g, y) -> {
            if (parts) {
                boolean at = on(x, y + 4, 9, 10);
                Ui.raised(g, x, y + 5, 9, 9, at ? Theme.COPPER : Theme.PLATE, Theme.PLATE_LIGHT, Theme.PLATE_DARK);
                Ui.fill(g, x + 2, y + 9, 5, 1, Theme.LABEL);
                if (!open) Ui.fill(g, x + 4, y + 7, 1, 5, Theme.LABEL);
                if (at) act = () -> {
                    if (!folded.remove(path)) folded.add(path);
                    double to = scroll;
                    fill();
                    scroll = Mth.clamp(to, 0, most());
                };
            }
            int at = x + 11;
            Ui.sunken(g, at, y, 18, 18, Theme.SLOT);
            Ui.thing(g, n.item(), at + 1, y + 1);
            Component rate = perMinute(n.item(), n.perMinute());
            Ui.text(g, rate, at + 22, y + 5, Theme.LABEL);
            int end = at + 22 + font.width(rate) + 8;
            Component how = switch (n.kind()) {
                case RAW -> Txt.of("planner.bring", "bring it");
                case LOOP -> Txt.of("planner.loop", "goes round");
                case BESIDE -> Txt.of("planner.beside", "comes along");
                case MADE -> Component.literal(plain(n.count()) + " x");
            };
            Ui.clipped(g, how, end, y + 5, FIELD_X + fieldW() - end - 20, n.kind() == Plan.Kind.RAW ? Theme.ALERT : Theme.SOFT);
            if (n.kind() == Plan.Kind.MADE && n.step() != null) {
                int mx = end + font.width(how) + 4;
                Ui.raised(g, mx, y, 18, 18, Theme.PLATE, Theme.PLATE_LIGHT, Theme.PLATE_DARK);
                Ui.thing(g, n.step().machine(), mx + 1, y + 1);
            }
            if (act != null || !on(at, y, FIELD_X + fieldW() - at, 19)) return;
            note = new ArrayList<>(List.of(name(n.item())));
            note.addAll(switch (n.kind()) {
                case RAW -> List.of(Txt.of("planner.raw.tip", "Nothing in this plan makes it"));
                case LOOP -> List.of(Txt.of("planner.loop.tip", "Comes out of a machine further up, and round it goes"));
                case BESIDE -> List.of(Txt.of("planner.beside.tip", "Comes along with something else that is made"));
                case MADE -> n.step() == null ? List.<Component>of() : about(n.step());
            });
            act = () -> focus(n.item());
        });
        if (open) for (Plan.Node in : n.in()) branch(in, depth + 1, path);
    }

    // ------------------------------------------------------------------ how one thing is made

    private void made(String id) {
        heading(Txt.of("planner.made", "How to get %s", name(id)));
        boolean given = ORDER.given.contains(id);
        if (!id.equals(item)) {
            row(18, (g, y) -> toggle(g, FIELD_X, y + 1, Txt.of("planner.given", "I have that already"), given, List.of(Txt.of("planner.given.tip", "Leaves out everything that would make it")), () -> {
                if (!ORDER.given.remove(id)) ORDER.given.add(id);
                again();
            }));
        }
        if (given) return;
        List<Planner.Choice> all = Planner.choices(id, ORDER);
        if (all.isEmpty()) {
            words(Txt.of("planner.empty", "No machine makes that."), Theme.SOFT, 0);
            return;
        }
        Plan.Step now = plan == null ? null : plan.step(id);
        // What the plan does; where it comes along with something else, what it would do
        String key = now != null ? Planner.key(now.way()) : all.get(0).key();
        Ways.Way taken = all.get(0).way();
        for (Planner.Choice c : all) if (c.key().equals(key)) taken = c.way();
        machine(id, taken, now);
        if (all.size() > 1) words(Txt.of("planner.ways", "Which way?"), Theme.SOFT, 0);
        for (Planner.Choice c : all) {
            boolean on = c.key().equals(key);
            if (all.size() > 1) {
                row(17, (g, y) -> toggle(g, FIELD_X, y + 1, on ? Txt.of("planner.taken", "This way") : Txt.of("planner.take", "Take this way"), on, List.of(), () -> {
                    ORDER.ways.put(id, c.key());
                    again();
                }));
            }
            way(c.way());
        }
    }

    /** Which machine does it, and the plates in those. */
    private void machine(String id, Ways.Way way, @Nullable Plan.Step now) {
        List<String> can = Planner.machines(way);
        String by = now != null ? now.machine() : ORDER.machineFor.getOrDefault(id, can.get(can.size() - 1));
        row(23, (g, y) -> {
            Ui.text(g, Txt.of("planner.machine", "Machine"), FIELD_X, y + 6, Theme.LABEL);
            for (int i = 0; i < can.size(); i++) {
                String m = can.get(i);
                int x = FIELD_X + 50 + 20 * i;
                chosen(g, m, x, y + 1, m.equals(by), List.of(name(m)), () -> {
                    ORDER.machineFor.put(id, m);
                    again();
                });
            }
        });
        MachineSpec spec = by.startsWith(Clamorworks.MOD_ID + ":") ? MachineSpec.byId(by.substring(Clamorworks.MOD_ID.length() + 1)) : null;
        if (spec == null || spec.plates() == 0) return;
        List<Plate> in = ORDER.plates.getOrDefault(by, List.of());
        row(23, (g, y) -> {
            Ui.text(g, Txt.of("planner.plates", "Plates"), FIELD_X, y + 6, Theme.LABEL);
            for (int i = 0; i < spec.plates(); i++) {
                int x = FIELD_X + 50 + 20 * i, at = i;
                Ui.sunken(g, x, y + 1, 18, 18, Theme.SLOT);
                boolean here = on(x, y + 1, 18, 18);
                if (i < in.size()) Ui.thing(g, plate(in.get(i)), x + 1, y + 2);
                if (!here) continue;
                note = i < in.size() ? List.of(name(plate(in.get(i))), Txt.of("planner.plate_out", "Click to take it out"))
                        : List.of(Txt.of("planner.plate_none", "Room for a tuning plate"), Txt.of("planner.plate_in", "Click one below. It goes into every %s", name(by)));
                if (i < in.size()) act = () -> {
                    List<Plate> left = new ArrayList<>(in);
                    left.remove(at);
                    ORDER.plates.put(by, left);
                    again();
                };
            }
        });
        int across = Math.max(1, (fieldW() - 50) / 20);
        Plate[] every = Plate.values();
        for (int i = 0; i < every.length; i += across) {
            int from = i;
            row(21, (g, y) -> {
                for (int k = 0; k < across && from + k < every.length; k++) {
                    Plate p = every[from + k];
                    List<Component> says = new ArrayList<>(about(plate(p)));
                    if (!ClientTech.has(techOf(plate(p)))) says.add(Txt.of("planner.unknown", "Not researched yet"));
                    chosen(g, plate(p), FIELD_X + 50 + 20 * k, y + 1, false, says, () -> {
                        if (in.size() >= spec.plates()) return;
                        List<Plate> more = new ArrayList<>(in);
                        more.add(p);
                        ORDER.plates.put(by, more);
                        again();
                    });
                }
            });
        }
    }

    private static String plate(Plate p) {
        return Clamorworks.MOD_ID + ":" + p.id();
    }

    @Nullable
    private static String techOf(String id) {
        for (Ways.Way w : Ways.making(id)) return w.tech();
        return null;
    }

    // ------------------------------------------------------------------ for all of it

    private void settings() {
        heading(Txt.of("planner.settings", "For the whole plan"));
        row(21, (g, y) -> {
            Ui.text(g, Txt.of("planner.belt", "Belts"), FIELD_X, y + 6, Theme.LABEL);
            int x = best(g, y, ORDER.belt == null, () -> ORDER.belt = null);
            for (BeltTier b : BeltTier.values()) {
                String id = Clamorworks.MOD_ID + ":" + b.id + "_belt";
                chosen(g, id, x, y + 1, plan != null && plan.belt() == b, List.of(name(id), Txt.of("planner.belt_rate", "%s a minute", plain(Planner.perMinute(b)))), () -> {
                    ORDER.belt = b;
                    again();
                });
                x += 20;
            }
        });
        row(21, (g, y) -> {
            Ui.text(g, Txt.of("planner.arm", "Arms"), FIELD_X, y + 6, Theme.LABEL);
            int x = best(g, y, ORDER.arm == null, () -> ORDER.arm = null);
            for (ArmKind a : ArmKind.values()) {
                String id = Clamorworks.MOD_ID + ":" + a.id;
                chosen(g, id, x, y + 1, plan != null && plan.arm() == a, List.of(name(id)), () -> {
                    ORDER.arm = a;
                    again();
                });
                x += 20;
            }
        });
        row(18, (g, y) -> {
            int x = toggle(g, FIELD_X, y + 1, Txt.of("planner.with_power", "Plan its power too"), ORDER.power, List.of(Txt.of("planner.with_power.tip", "Adds what makes the power all of this takes")), () -> {
                ORDER.power = !ORDER.power;
                again();
            });
            toggle(g, x, y + 1, Txt.of("planner.use_up", "Use up leftovers"), ORDER.useUp, List.of(Txt.of("planner.use_up.tip", "Finds a use for what comes along, even where that saves nothing")), () -> {
                ORDER.useUp = !ORDER.useUp;
                again();
            });
        });
        boolean echoes = false;
        for (Plan.Step s : plan.steps()) echoes |= s.spec() != null && s.spec().category() == Category.ECHO;
        if (echoes) {
            row(18, (g, y) -> {
                Ui.text(g, Txt.of("planner.echo", "Echo chambers run at"), FIELD_X, y + 5, Theme.LABEL);
                int x = FIELD_X + font.width(Txt.of("planner.echo", "Echo chambers run at")) + 6;
                for (double e : new double[] {0.25, 1, 2, 4}) {
                    x = toggle(g, x, y + 1, Component.literal(Math.round(100 * e) + "%"), ORDER.echo == e, List.of(Txt.of("planner.echo.tip", "25% in silence, 400% where it is very loud")), () -> {
                        ORDER.echo = e;
                        again();
                    });
                }
            });
        }
        if (!ORDER.given.isEmpty() || !ORDER.ways.isEmpty() || !ORDER.machineFor.isEmpty() || !ORDER.plates.isEmpty()) {
            row(18, (g, y) -> toggle(g, FIELD_X, y + 1, Txt.of("planner.reset", "Forget what I picked"), false, List.of(Txt.of("planner.reset.tip", "Ways, machines, plates and what you have already")), () -> {
                ORDER.given.clear();
                ORDER.ways.clear();
                ORDER.machineFor.clear();
                ORDER.plates.clear();
                again();
            }));
        }
    }

    /** The plate for "the best there is". Returns where the next one goes. */
    private int best(GuiGraphics g, int y, boolean on, Runnable set) {
        return toggle(g, FIELD_X + 34, y + 2, Txt.of("planner.best", "Best"), on, List.of(Txt.of("planner.best.tip", "The best that is researched")), () -> {
            set.run();
            again();
        });
    }

    /** A plate with words on it, copper while it is on. Returns where the next one goes. */
    private int toggle(GuiGraphics g, int x, int y, Component says, boolean on, List<Component> about, Runnable click) {
        int wide = font.width(says) + 9;
        boolean here = on(x, y, wide, 15);
        Ui.tab(g, x, y, wide, on);
        if (here && !on) Ui.fill(g, x + 1, y + 1, wide - 2, 13, 0x40FFFFFF);
        Ui.text(g, says, x + 5, y + 4, Theme.LABEL);
        if (here) {
            note = about;
            act = click;
        }
        return x + wide + 4;
    }

    /** A plate with a picture on it, copper if it is the one that was picked. */
    private void chosen(GuiGraphics g, String id, int x, int y, boolean on, List<Component> about, Runnable click) {
        boolean here = on(x, y, 18, 18);
        Ui.raised(g, x, y, 18, 18, on ? Theme.COPPER : Theme.PLATE, on ? Theme.COPPER_LIGHT : Theme.PLATE_LIGHT, on ? Theme.COPPER_DARK : Theme.PLATE_DARK);
        Ui.thing(g, id, x + 1, y + 1);
        if (!here) return;
        Ui.over(g, () -> Ui.fill(g, x + 1, y + 1, 16, 16, 0x50FFFFFF));
        note = about;
        act = click;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (tech != ClientTech.version()) again();
        super.render(g, mouseX, mouseY, partial);
        begin(mouseX, mouseY);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.clipped(g, title, 102, 7, w - 8 - SEARCH_W - 108, Theme.LABEL);
        Ui.tab(g, 8, TAB_Y, 17, false);
        Ui.tabSign(g, Ui.BACK, 8, TAB_Y, 17);
        Ui.tab(g, 26, TAB_Y, 17, false);
        Ui.tabIcon(g, BOOK, 26, TAB_Y, 17);
        Ui.tab(g, 44, TAB_Y, 17, false);
        Ui.tabIcon(g, ModItems.stack("ledger_board", 1), 44, TAB_Y, 17);
        Ui.tab(g, 62, TAB_Y, 17, !tree);
        Ui.tabSign(g, Ui.LINES, 62, TAB_Y, 17);
        Ui.tab(g, 80, TAB_Y, 17, tree);
        Ui.tabSign(g, Ui.PLAN, 80, TAB_Y, 17);
        want(g);
        field(g);
        switch (tab(mx, my)) {
            case 0 -> note = List.of(Txt.of("page.back", "Back"));
            case 1 -> note = List.of(Txt.of("page.title", "How it's made"));
            case 2 -> note = List.of(Txt.of("ledger.title", "Works Ledger"));
            case 3 -> note = List.of(Txt.of("planner.list", "What to build"));
            case 4 -> note = List.of(Txt.of("planner.tree", "What goes into what"));
            default -> {
            }
        }
        g.pose().popPose();
        Ui.note(g, note, mouseX, mouseY);
    }

    /** The second line: the thing, and how many of it. */
    private void want(GuiGraphics g) {
        Ui.sunken(g, 8, ROW_Y, 18, 18, Theme.SLOT);
        boolean here = Ui.in(mx, my, 8, ROW_Y, numberX() - 28, 18);
        if (item != null) Ui.thing(g, item, 9, ROW_Y + 1);
        Component says = item == null ? Txt.of("planner.what", "Pick something") : name(item);
        Ui.clipped(g, says, 31, ROW_Y + 5, numberX() - 50, here ? Theme.COPPER_DARK : Theme.LABEL);
        if (here) {
            note = List.of(says, Txt.of("planner.other", "Click to plan something else"));
            act = () -> {
                setFocused(search);
                sought = "";
                item = null;
                focus = null;
                plan();
            };
        }
        int x = numberX();
        sign(g, x - 16, false);
        sign(g, x + NUMBER_W + 3, true);
        Ui.text(g, each(), x + NUMBER_W + 19, ROW_Y + 5, Theme.SOFT);
    }

    private void sign(GuiGraphics g, int x, boolean plus) {
        boolean here = Ui.in(mx, my, x, ROW_Y + 2, 13, 14);
        Ui.raised(g, x, ROW_Y + 2, 13, 14, here ? Theme.COPPER : Theme.PLATE, here ? Theme.COPPER_LIGHT : Theme.PLATE_LIGHT, here ? Theme.COPPER_DARK : Theme.PLATE_DARK);
        Ui.fill(g, x + 3, ROW_Y + 8, 7, 1, Theme.LABEL);
        if (plus) Ui.fill(g, x + 6, ROW_Y + 5, 1, 7, Theme.LABEL);
        if (here) act = () -> step(plus ? 1 : -1);
    }

    private static int tab(double x, double y) {
        return Ui.in(x, y, 8, TAB_Y, 90, 15) ? (int) (x - 8) / 18 : -1;
    }

    // ------------------------------------------------------------------ input

    private void back() {
        if (!sought.isEmpty()) search.setValue("");
        else if (focus != null) focus(null);
        else onClose();
    }

    /** To the ledger; if that is where we came from, back to it. */
    private void ledger() {
        minecraft.setScreen(back instanceof LedgerScreen ? back : new LedgerScreen(this));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double x = mouseX - left, y = mouseY - top;
        if (button == 3) {
            back();
            return true;
        }
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int tab = tab(x, y);
        if (tab >= 0) {
            Ui.click();
            switch (tab) {
                case 0 -> back();
                case 1 -> Handbook.open(this, focus != null ? focus : Planner.POWER.equals(item) ? null : item);
                case 2 -> ledger();
                default -> {
                    tree = tab == 4;
                    focus = null;
                    scroll = 0;
                    fill();
                }
            }
            return true;
        }
        if (grabs(x, y)) return true;
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        setFocused(null);
        if (hot == null && hotTech == null && act == null) return false;
        Ui.click();
        if (act != null) act.run();
        else if (hotTech != null) minecraft.setScreen(new LoomScreen(this, Handbook.desk(), hotTech));
        else if (item == null || !sought.isBlank()) pick(hot);
        else focus(hot);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int x = numberX() - 16;
        if (scrollY != 0 && Ui.in(mouseX - left, mouseY - top, x, ROW_Y, NUMBER_W + 32, 18)) {
            step(scrollY > 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        for (EditBox box : List.of(search, number)) {
            if (!box.canConsumeInput() || key == InputConstants.KEY_ESCAPE) continue;
            box.keyPressed(key, scan, modifiers);
            return true;
        }
        if (scrolls(key)) return true;
        if (key == InputConstants.KEY_BACKSPACE) back();
        else if (minecraft.options.keyInventory.matches(key, scan)) onClose();
        else return super.keyPressed(key, scan, modifiers);
        return true;
    }
}
