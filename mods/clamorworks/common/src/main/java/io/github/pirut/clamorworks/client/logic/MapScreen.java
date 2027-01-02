package io.github.pirut.clamorworks.client.logic;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.screen.Theme;
import io.github.pirut.clamorworks.client.screen.Ui;
import io.github.pirut.clamorworks.gear.GearNet;
import io.github.pirut.clamorworks.logic.Finds;
import io.github.pirut.clamorworks.logic.LogicNet;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.SkarnSpire;
import io.github.pirut.clamorworks.world.Works;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;

/**
 * The Works Map: the land as the game's own maps show it, and on it what the works are about. Drag to move, turn the wheel to zoom. Each
 * world has a sheet of its own, and {@link MapBuild} plans on it.
 */
public final class MapScreen extends Screen {
    private static final double[] ZOOMS = {0.25, 0.5, 1, 2, 4};
    private static final int EDGE = 6, MAP_X = 7, MAP_Y = 20, NARROW = 26, FOOT = 18;
    /** From this width on the layers have their names beside them. */
    private static final int ROOMY = 480;
    private static final int UNKNOWN = 0xFF3A342B, UNKNOWN_2 = 0xFF40392F;
    private static final int[] ORE = {0xFFD8AF93, 0xFFC56F4E, 0xFF2B2B31, 0xFF9A9A9A, 0xFFF09A32, 0xFF17131C, 0xFFEDE4DC, 0xFFFFD873, 0xFF6B4A3E};
    private static final int ASK_EVERY = 5;

    /** A layer with a button. */
    private record Layer(String id, Component name, String icon) {}

    /** Kept while the game runs. */
    private static final Set<String> OFF = new HashSet<>(Set.of("noise", "power"));
    private static int zoom = 2;

    @Nullable
    private final Screen back;
    private final List<Layer> layers = new ArrayList<>();
    private double viewX, viewZ;
    private int w, h, age, side = NARROW;
    private boolean placed, dragging;
    private List<Component> note = List.of();
    /** The open list of orders: its corner on the screen and the place on the map it is about. */
    private boolean ordering;
    private int orderX, orderY, orderW, placeX, placeZ;
    private final MapBuild build = new MapBuild(this);
    /** Pixels the mouse went with a button down. */
    private double moved;
    private double mouseX, mouseY;
    private List<Component> panelNote = List.of();

    public MapScreen(@Nullable Screen back) {
        super(Txt.of("map.title", "Works Map"));
        this.back = back;
        layers.add(new Layer("belts", Txt.of("map.belts", "Belts"), "stone_belt"));
        layers.add(new Layer("power", Txt.of("map.power", "Power reach"), "line_post"));
        layers.add(new Layer("turrets", Txt.of("map.turrets", "Turrets"), "bolt_turret"));
        layers.add(new Layer("noise", Txt.of("map.noise", "Noise"), "minecraft:bell"));
        layers.add(new Layer("nests", Txt.of("map.nests", "Skarn nests"), "geode"));
        layers.add(new Layer("lodes", Txt.of("map.lodes", "Lodes and oil"), "minecraft:raw_iron"));
        layers.add(new Layer("plans", Txt.of("map.plans", "Planned blocks"), "plan"));
        layers.add(new Layer("teams", Txt.of("map.teams", "Whose works"), "minecraft:white_banner"));
        for (Works.Layer l : Works.mapLayers().values()) layers.add(new Layer(l.id(), l.name(), l.icon()));
    }

    /** Switches a layer on, for a screen that leads here. */
    static void show(String layer) {
        OFF.remove(layer);
    }

    private static boolean on(String layer) {
        return !OFF.contains(layer);
    }

    double scale() {
        return ZOOMS[zoom];
    }

    int mapX() {
        return EDGE + MAP_X;
    }

    int mapY() {
        return EDGE + MAP_Y;
    }

    /** A plan to be placed, from a screen that leads here. */
    void place(Chosen plan) {
        show("plans");
        build.choose(plan);
    }

    // ------------------------------------------------------------------ asking

    private void ask() {
        MapStore.here();
        CompoundTag t = new CompoundTag();
        t.putString("world", MapStore.wanted);
        t.putInt("x", Mth.floor(viewX) >> 4);
        t.putInt("z", Mth.floor(viewZ) >> 4);
        t.putInt("w", Mth.ceil(w / scale() / 32) + 1);
        t.putInt("h", Mth.ceil(h / scale() / 32) + 1);
        if (MapStore.fresh) t.putBoolean("fresh", true);
        MapStore.fresh = false;
        ListTag want = new ListTag();
        for (Layer l : layers) if (on(l.id)) want.add(StringTag.valueOf(l.id));
        t.put("layers", want);
        LogicNet.askMap(t);
    }

    @Override
    public void tick() {
        if (++age % ASK_EVERY == 0) ask();
        build.tick(mouseX, mouseY);
    }

    /** Turns to another world's sheet, to the place there that belongs to the one that is seen now. */
    private void turnTo(CompoundTag world) {
        double from = 1, to = Math.max(0.001, world.getDouble("scale"));
        for (Tag t : MapStore.marks.getList("worlds", Tag.TAG_COMPOUND)) if (t instanceof CompoundTag c && c.getString("id").equals(MapStore.shown)) from = c.getDouble("scale");
        viewX *= from / to;
        viewZ *= from / to;
        MapStore.pick(world.getString("id"));
        ask();
    }

    // ------------------------------------------------------------------ widgets

    @Override
    protected void init() {
        side = NARROW;
        if (width >= ROOMY) for (Layer l : layers) side = Math.max(side, Math.min(110, NARROW + 3 + font.width(l.name)));
        w = width - 2 * EDGE - MAP_X - side - 7;
        h = height - 2 * EDGE - MAP_Y - FOOT - 6;
        if (!placed && minecraft.player != null) {
            placed = true;
            // Before the plan in hand is taken: the first look at a new world forgets what was chosen in the last one
            MapStore.here();
            MapStore.pick("");
            viewX = minecraft.player.getX();
            viewZ = minecraft.player.getZ();
            if (back == null && !build.open()) build.hand(minecraft.player.getMainHandItem());
        }
        int y = height - EDGE - FOOT - 2;
        addRenderableWidget(Button.builder(Txt.of("map.here", "To me"), b -> {
            if (minecraft.player == null) return;
            MapStore.pick("");
            viewX = minecraft.player.getX();
            viewZ = minecraft.player.getZ();
            ask();
        }).bounds(EDGE + MAP_X, y, 50, 16).build());
        addRenderableWidget(Button.builder(Component.literal("-"), b -> zoom(-1, EDGE + MAP_X + w / 2.0, EDGE + MAP_Y + h / 2.0)).bounds(EDGE + MAP_X + 54, y, 16, 16).build());
        addRenderableWidget(Button.builder(Component.literal("+"), b -> zoom(1, EDGE + MAP_X + w / 2.0, EDGE + MAP_Y + h / 2.0)).bounds(EDGE + MAP_X + 72, y, 16, 16).build());
        addRenderableWidget(Button.builder(Txt.of("map.build", "Build"), b -> {
            show("plans");
            build.toggle();
        }).bounds(EDGE + MAP_X + 92, y, 42, 16).build());
        if (!(back instanceof LedgerScreen)) {
            addRenderableWidget(Button.builder(Txt.of("map.ledger", "Ledger"), b -> minecraft.setScreen(new LedgerScreen(this))).bounds(width - EDGE - 57, y, 50, 16).build());
        }
        ask();
    }

    /** Steps in or out so that what is under a place on the screen stays there. */
    private void zoom(int by, double sx, double sy) {
        int to = Mth.clamp(zoom + by, 0, ZOOMS.length - 1);
        if (to == zoom) return;
        double bx = blockX(sx), bz = blockZ(sy);
        zoom = to;
        viewX += bx - blockX(sx);
        viewZ += bz - blockZ(sy);
        ask();
    }

    double blockX(double sx) {
        return viewX + (sx - EDGE - MAP_X - w / 2.0) / scale();
    }

    double blockZ(double sy) {
        return viewZ + (sy - EDGE - MAP_Y - h / 2.0) / scale();
    }

    /** On the screen. */
    double screenX(double x) {
        return EDGE + MAP_X + w / 2.0 + (x - viewX) * scale();
    }

    double screenY(double z) {
        return EDGE + MAP_Y + h / 2.0 + (z - viewZ) * scale();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        MapStore.here();
        note = new ArrayList<>();
        g.pose().pushPose();
        g.pose().translate(EDGE, EDGE, 0);
        Ui.panel(g, width - 2 * EDGE, height - 2 * EDGE);
        Ui.text(g, title, 8, 7, Theme.LABEL);
        Ui.sunken(g, MAP_X - 1, MAP_Y - 1, w + 2, h + 2, UNKNOWN);
        g.pose().popPose();
        boolean over = onMap(mouseX, mouseY);
        g.enableScissor(EDGE + MAP_X, EDGE + MAP_Y, EDGE + MAP_X + w, EDGE + MAP_Y + h);
        unknown(g);
        ground(g);
        Component whose = on("teams") ? teams(g, over, mouseX, mouseY) : null;
        if (on("plans")) works(g, over, mouseX, mouseY);
        if (on("power")) power(g);
        if (on("noise")) noise(g);
        if (on("lodes")) lodes(g, over, mouseX, mouseY);
        if (on("turrets")) turrets(g, over, mouseX, mouseY);
        if (on("nests")) nests(g, over, mouseX, mouseY);
        more(g, over, mouseX, mouseY);
        players(g, over, mouseX, mouseY, partial);
        alerts(g, over, mouseX, mouseY);
        if (whose != null && note.isEmpty()) note.add(whose);
        build.draw(g, mouseX, mouseY);
        g.disableScissor();
        worlds(g, mouseX, mouseY);
        buttons(g, mouseX, mouseY);
        if (over) {
            Component at = Component.literal(Mth.floor(blockX(mouseX)) + ", " + Mth.floor(blockZ(mouseY)));
            Ui.text(g, at, EDGE + MAP_X + 138, height - EDGE - FOOT + 2, Theme.SOFT);
            int x = EDGE + MAP_X + 148 + Math.max(80, Ui.font().width(at)), room = width - EDGE - 62 - x;
            if (room > 60 && MapStore.home() && !build.open() && !Works.mapOrders().isEmpty()) Ui.clipped(g, Txt.of("map.order", "Right-click: give an order"), x, height - EDGE - FOOT + 2, room, Theme.SOFT);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        super.render(g, mouseX, mouseY, partial);
        if (build.open()) {
            g.enableScissor(EDGE + MAP_X, EDGE + MAP_Y, EDGE + MAP_X + w, EDGE + MAP_Y + h);
            Ui.over(g, () -> panelNote = build.panel(g, mouseX, mouseY));
            g.disableScissor();
            if (build.covers(mouseX, mouseY)) note = panelNote;
        }
        if (ordering) Ui.over(g, () -> orders(g, mouseX, mouseY));
        else if (!dragging) Ui.over(g, () -> Ui.note(g, note, mouseX, mouseY));
    }

    // ------------------------------------------------------------------ worlds

    private static final int TAB_H = 13;

    /** The worlds that have a sheet, beside the title; only if there is more than one. */
    private void worlds(GuiGraphics g, int mx, int my) {
        ListTag all = MapStore.marks.getList("worlds", Tag.TAG_COMPOUND);
        if (all.size() < 2) return;
        int x = EDGE + 8 + font.width(title) + 10, y = EDGE + 4;
        for (int i = 0; i < all.size(); i++) {
            Component name = MapBuild.read(all.getCompound(i), "name");
            int wide = font.width(name) + 8;
            if (x + wide > width - EDGE - 6) return;
            boolean on = all.getCompound(i).getString("id").equals(MapStore.shown) || Ui.in(mx, my, x, y, wide, TAB_H);
            Ui.raised(g, x, y, wide, TAB_H, on ? Theme.COPPER : Theme.DIM, on ? Theme.COPPER_LIGHT : Theme.DIM_LIGHT, on ? Theme.COPPER_DARK : Theme.DIM_DARK);
            Ui.text(g, name, x + 4, y + 3, Theme.WHITE);
            x += wide + 2;
        }
    }

    private boolean clickWorlds(double mx, double my) {
        ListTag all = MapStore.marks.getList("worlds", Tag.TAG_COMPOUND);
        if (all.size() < 2) return false;
        int x = EDGE + 8 + font.width(title) + 10;
        for (int i = 0; i < all.size(); i++) {
            int wide = font.width(MapBuild.read(all.getCompound(i), "name")) + 8;
            if (x + wide > width - EDGE - 6) return false;
            if (Ui.in(mx, my, x, EDGE + 4, wide, TAB_H)) {
                Ui.click();
                if (!all.getCompound(i).getString("id").equals(MapStore.shown)) turnTo(all.getCompound(i));
                return true;
            }
            x += wide + 2;
        }
        return false;
    }

    // ------------------------------------------------------------------ plans

    private static final int[] PLANNED = {0xFF8FC8FF, 0xFFD0563A, 0xFF6FB093};

    /** What was ordered: a frame around each, with how far it is. */
    private void works(GuiGraphics g, boolean over, int mx, int my) {
        ListTag all = MapStore.marks.getList("works", Tag.TAG_COMPOUND);
        for (int i = 0; i < all.size(); i++) {
            CompoundTag t = all.getCompound(i);
            int[] b = t.getIntArray("box");
            if (b.length != 4) continue;
            int x0 = Mth.floor(screenX(b[0])) - 1, y0 = Mth.floor(screenY(b[1])) - 1, wide = Math.max(7, Mth.ceil(screenX(b[2] + 1)) + 1 - x0), high = Math.max(7, Mth.ceil(screenY(b[3] + 1)) + 1 - y0);
            if (x0 > EDGE + MAP_X + w || y0 > EDGE + MAP_Y + h || x0 + wide < EDGE + MAP_X || y0 + high < EDGE + MAP_Y) continue;
            int look = Mth.clamp(t.getInt("look"), 0, 2), total = t.getInt("total"), left = t.getInt("left"), done = Math.max(0, total - left);
            boolean going = t.getBoolean("going");
            // Built right now: it glows a little
            int color = left == 0 ? 0xFF9BE08A : going && age / 10 % 2 == 0 ? Theme.shade(PLANNED[look], 0.5f) : PLANNED[look];
            Ui.outline(g, x0 - 1, y0 - 1, wide + 2, high + 2, Theme.EDGE);
            Ui.outline(g, x0, y0, wide, high, color);
            if (left > 0 && total > 0) {
                Ui.fill(g, x0, y0 + high + 1, wide, 3, Theme.EDGE);
                Ui.fill(g, x0 + 1, y0 + high + 2, Math.round((wide - 2) * Mth.clamp(done / (float) total, 0, 1)), 1, color);
            }
            if (!over || note.size() > 8 || !Ui.in(mx, my, x0, y0, wide, high)) continue;
            String name = t.getString("name");
            note.add(!name.isEmpty() ? Component.literal(name) : look == 0 ? Txt.of("map.work_build", "To be built") : look == 1 ? Txt.of("map.work_down", "To be taken down") : Txt.of("map.work_change", "To be changed"));
            note.add(left == 0 ? Txt.of("map.work_done", "Done") : going ? Txt.of("map.work_going", "%s of %s done", done, total) : Txt.of("map.work_waits", "%s of %s done, nobody is at it", done, total));
            if (!t.getString("by").isEmpty()) note.add(Txt.of("map.work_by", "Planned by %s", t.getString("by")));
        }
    }

    // ------------------------------------------------------------------ orders

    private static final int ROW = 18;

    /** What can be ordered for the place that was clicked: see {@link Works#mapOrder}. */
    private void orders(GuiGraphics g, int mx, int my) {
        List<Works.MapOrder> all = List.copyOf(Works.mapOrders().values());
        Ui.fill(g, orderX - 1, orderY - 1, orderW + 2, all.size() * ROW + 2, Theme.EDGE);
        for (int i = 0; i < all.size(); i++) {
            int y = orderY + i * ROW;
            boolean here = Ui.in(mx, my, orderX, y, orderW, ROW);
            Ui.raised(g, orderX, y, orderW, ROW, here ? Theme.COPPER : Theme.DIM, here ? Theme.COPPER_LIGHT : Theme.DIM_LIGHT, here ? Theme.COPPER_DARK : Theme.DIM_DARK);
            Ui.item(g, ModItems.stack(all.get(i).icon(), 1), orderX + 2, y + 1);
            Ui.text(g, all.get(i).name(), orderX + 21, y + 5, Theme.WHITE);
        }
    }

    private void openOrders(double x, double y) {
        orderW = 0;
        for (Works.MapOrder o : Works.mapOrders().values()) orderW = Math.max(orderW, Ui.font().width(o.name()) + 27);
        ordering = orderW > 0;
        placeX = Mth.floor(blockX(x));
        placeZ = Mth.floor(blockZ(y));
        orderX = Mth.clamp((int) x, 2, Math.max(2, width - orderW - 2));
        orderY = Mth.clamp((int) y, 2, Math.max(2, height - Works.mapOrders().size() * ROW - 2));
    }

    /** True if the click was for the list, or only closed it. */
    private boolean clickOrders(double x, double y) {
        if (!ordering) return false;
        ordering = false;
        int i = 0;
        for (Works.MapOrder o : Works.mapOrders().values()) {
            if (Ui.in(x, y, orderX, orderY + ROW * i++, orderW, ROW)) {
                Ui.click();
                GearNet.orderFromMap(o.id(), placeX, placeZ);
            }
        }
        return true;
    }

    boolean onMap(double x, double y) {
        return Ui.in(x, y, EDGE + MAP_X, EDGE + MAP_Y, w, h);
    }

    /** Parchment where nobody has been: squares of four chunks, so that one sees it move. */
    private void unknown(GuiGraphics g) {
        double size = 64 * scale();
        int x0 = Mth.floor(blockX(EDGE + MAP_X) / 64), x1 = Mth.floor(blockX(EDGE + MAP_X + w) / 64), z0 = Mth.floor(blockZ(EDGE + MAP_Y) / 64), z1 = Mth.floor(blockZ(EDGE + MAP_Y + h) / 64);
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                if ((x + z & 1) == 0) continue;
                int sx = Mth.floor(screenX(x * 64.0)), sy = Mth.floor(screenY(z * 64.0));
                Ui.fill(g, sx, sy, Mth.ceil(size), Mth.ceil(size), UNKNOWN_2);
            }
        }
    }

    private void ground(GuiGraphics g) {
        int x0 = Mth.floor(blockX(EDGE + MAP_X)) >> 7, x1 = Mth.floor(blockX(EDGE + MAP_X + w)) >> 7, z0 = Mth.floor(blockZ(EDGE + MAP_Y)) >> 7, z1 = Mth.floor(blockZ(EDGE + MAP_Y + h)) >> 7;
        boolean belts = on("belts"), plans = on("plans");
        float s = (float) scale();
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        for (int pass = 0; pass < 3; pass++) {
            if (pass == 1 && !belts || pass == 2 && !plans) continue;
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    MapStore.Sheet sheet = MapStore.SHEETS.get(ChunkPos.asLong(x, z));
                    if (sheet == null) continue;
                    sheet.ready();
                    ResourceLocation picture = pass == 0 ? sheet.ground : pass == 1 ? sheet.belts : sheet.planned();
                    if (picture == null) continue;
                    g.pose().pushPose();
                    g.pose().translate(screenX(x * 128.0), screenY(z * 128.0), 0);
                    g.pose().scale(s, s, 1);
                    g.blit(picture, 0, 0, 0, 0, MapStore.SHEET, MapStore.SHEET, MapStore.SHEET, MapStore.SHEET);
                    g.pose().popPose();
                }
            }
        }
        RenderSystem.disableBlend();
    }

    private void power(GuiGraphics g) {
        int[] p = MapStore.marks.getIntArray("power");
        g.drawManaged(() -> {
            for (int i = 0; i + 3 < p.length; i += 4) {
                int r = p[i + 2], color = p[i + 3] < 0 ? 0x28FFFFFF : p[i + 3] >= 99 ? 0x3040A0FF : 0x48FF5030;
                int x0 = Mth.floor(screenX(p[i] - r)), x1 = Mth.ceil(screenX(p[i] + r + 1)), y0 = Mth.floor(screenY(p[i + 1] - r)), y1 = Mth.ceil(screenY(p[i + 1] + r + 1));
                Ui.fill(g, x0, y0, x1 - x0, y1 - y0, color);
            }
        });
    }

    /**
     * A tint in its team's colour over each chunk with works, and a line where another's begin. Only if there are teams at all. Returns whose
     * the land under the pointer is, or null.
     */
    @Nullable
    private Component teams(GuiGraphics g, boolean over, int mx, int my) {
        int[] n = MapStore.marks.getIntArray("whose");
        ListTag teams = MapStore.marks.getList("teams", Tag.TAG_COMPOUND);
        if (n.length == 0) return null;
        Long2IntOpenHashMap whose = new Long2IntOpenHashMap();
        whose.defaultReturnValue(-1);
        for (int i = 0; i + 2 < n.length; i += 3) whose.put(ChunkPos.asLong(n[i], n[i + 1]), n[i + 2]);
        int[] colors = new int[teams.size()];
        for (int i = 0; i < colors.length; i++) colors[i] = teams.getCompound(i).getInt("color") & 0xFFFFFF;
        g.drawManaged(() -> {
            for (int i = 0; i + 2 < n.length; i += 3) {
                int x = n[i], z = n[i + 1], t = n[i + 2];
                if (t < 0 || t >= colors.length) continue;
                int x0 = Mth.floor(screenX(x * 16.0)), x1 = Mth.floor(screenX(x * 16.0 + 16)), y0 = Mth.floor(screenY(z * 16.0)), y1 = Mth.floor(screenY(z * 16.0 + 16)), line = colors[t] | 0xD0000000;
                Ui.fill(g, x0, y0, x1 - x0, y1 - y0, colors[t] | 0x38000000);
                if (whose.get(ChunkPos.asLong(x, z - 1)) != t) Ui.fill(g, x0, y0, x1 - x0, 1, line);
                if (whose.get(ChunkPos.asLong(x, z + 1)) != t) Ui.fill(g, x0, y1 - 1, x1 - x0, 1, line);
                if (whose.get(ChunkPos.asLong(x - 1, z)) != t) Ui.fill(g, x0, y0, 1, y1 - y0, line);
                if (whose.get(ChunkPos.asLong(x + 1, z)) != t) Ui.fill(g, x1 - 1, y0, 1, y1 - y0, line);
            }
        });
        int here = over ? whose.get(ChunkPos.asLong(Mth.floor(blockX(mx)) >> 4, Mth.floor(blockZ(my)) >> 4)) : -1;
        return here >= 0 && here < colors.length ? Txt.of("map.whose", "Works of %s", MapBuild.read(teams.getCompound(here), "name")) : null;
    }

    private void noise(GuiGraphics g) {
        int[] n = MapStore.marks.getIntArray("noise");
        g.drawManaged(() -> {
            for (int i = 0; i + 2 < n.length; i += 3) {
                // Twice as loud is one step: 1, 2, 4 .. 256 and more
                float much = Math.min(1, (float) (Math.log(n[i + 2] + 1) / Math.log(256)));
                int alpha = 24 + (int) (much * 130), green = 210 - (int) (much * 170);
                int x0 = Mth.floor(screenX(n[i] * 16.0)), x1 = Mth.floor(screenX(n[i] * 16.0 + 16)), y0 = Mth.floor(screenY(n[i + 1] * 16.0)), y1 = Mth.floor(screenY(n[i + 1] * 16.0 + 16));
                Ui.fill(g, x0, y0, x1 - x0, y1 - y0, alpha << 24 | 0xF0 << 16 | green << 8 | 0x30);
            }
        });
    }

    private void lodes(GuiGraphics g, boolean over, int mx, int my) {
        for (var e : MapStore.ORES.long2ByteEntrySet()) {
            int ore = e.getByteValue();
            if (ore <= 0 || ore > ORE.length) continue;
            double x = screenX(ChunkPos.getX(e.getLongKey()) * 16 + 8), y = screenY(ChunkPos.getZ(e.getLongKey()) * 16 + 8);
            if (!onMap(x, y)) continue;
            int sx = Mth.floor(x) - 2, sy = Mth.floor(y) - 2;
            Ui.fill(g, sx - 1, sy - 1, 7, 7, Theme.EDGE);
            Ui.raised(g, sx, sy, 5, 5, ORE[ore - 1], Theme.shade(ORE[ore - 1], 0.4f), Theme.shade(ORE[ore - 1], -0.35f));
            if (over && Ui.in(mx, my, sx - 1, sy - 1, 7, 7)) {
                note.add(Finds.name(ore - 1));
            }
        }
    }

    private void turrets(GuiGraphics g, boolean over, int mx, int my) {
        for (var e : MapStore.TURRETS.long2ObjectEntrySet()) {
            int cx = ChunkPos.getX(e.getLongKey()) * 16, cz = ChunkPos.getZ(e.getLongKey()) * 16;
            for (byte b : e.getValue()) {
                double x = screenX(cx + (b & 15) + 0.5), y = screenY(cz + (b >> 4 & 15) + 0.5);
                if (!onMap(x, y)) continue;
                int sx = Mth.floor(x), sy = Mth.floor(y);
                Ui.fill(g, sx - 2, sy - 2, 5, 5, Theme.EDGE);
                Ui.fill(g, sx - 1, sy - 1, 3, 3, 0xFF5DE0D3);
                if (over && Math.abs(mx - sx) <= 2 && Math.abs(my - sy) <= 2) note.add(Txt.of("map.turret", "Turret"));
            }
        }
    }

    private static final int[][] GRADES = {{0xFF5F6B7A, 0xFFFFB347}, {0xFF8E4F3C, 0xFFFFFFFF}, {0xFFD8D3C2, 0xFFC4283C}, {0xFF232128, 0xFF7DFFA8}, {0xFF2B2228, 0xFFFF7A1E}};

    private void nests(GuiGraphics g, boolean over, int mx, int my) {
        int[] n = MapStore.marks.getIntArray("nests");
        int[] c = GRADES[Mth.clamp(MapStore.marks.getInt("grade"), 0, GRADES.length - 1)];
        for (int i = 0; i + 2 < n.length; i += 3) {
            double x = screenX(n[i] + 0.5), y = screenY(n[i + 1] + 0.5);
            if (!onMap(x, y)) continue;
            int sx = Mth.floor(x), sy = Mth.floor(y);
            Ui.fill(g, sx - 3, sy - 3, 7, 6, Theme.EDGE);
            Ui.fill(g, sx - 2, sy - 2, 5, 4, c[0]);
            Ui.fill(g, sx - 1, sy - 1, 1, 1, c[1]);
            Ui.fill(g, sx + 1, sy - 1, 1, 1, c[1]);
            if (over && note.isEmpty() && Math.abs(mx - sx) <= 3 && Math.abs(my - sy) <= 3) note.add(Txt.of("map.nest", "Skarn nest, %s%% awake", n[i + 2]));
        }
        // Spires stand over the nests: tall, with one eye
        int[] s = MapStore.marks.getIntArray("spires");
        for (int i = 0; i + 1 < s.length; i += 2) {
            double x = screenX(s[i] + 0.5), y = screenY(s[i + 1] + 0.5);
            if (!onMap(x, y)) continue;
            int sx = Mth.floor(x), sy = Mth.floor(y);
            Ui.fill(g, sx - 2, sy - 6, 5, 9, Theme.EDGE);
            Ui.fill(g, sx - 1, sy - 5, 3, 7, c[0]);
            Ui.fill(g, sx, sy - 4, 1, 1, c[1]);
            if (over && note.isEmpty() && Math.abs(mx - sx) <= 2 && my >= sy - 6 && my <= sy + 2) note.add(Txt.of("map.spire", "Skarn Spire. Throws %s blocks far", SkarnSpire.RANGE));
        }
    }

    /** Trains, drones and whatever else another system shows. */
    private void more(GuiGraphics g, boolean over, int mx, int my) {
        ListTag all = MapStore.marks.getList("more", Tag.TAG_COMPOUND);
        for (int i = 0; i < all.size(); i++) {
            CompoundTag l = all.getCompound(i);
            if (!on(l.getString("id"))) continue;
            int[] lines = l.getIntArray("lines");
            for (int k = 0; k + 4 < lines.length; k += 5) line(g, screenX(lines[k] + 0.5), screenY(lines[k + 1] + 0.5), screenX(lines[k + 2] + 0.5), screenY(lines[k + 3] + 0.5), lines[k + 4]);
            ListTag marks = l.getList("marks", Tag.TAG_COMPOUND);
            for (int k = 0; k < marks.size(); k++) {
                CompoundTag m = marks.getCompound(k);
                double x = screenX(m.getDouble("x")), y = screenY(m.getDouble("z"));
                if (!onMap(x, y)) continue;
                int sx = Mth.floor(x), sy = Mth.floor(y), color = m.getInt("color") | 0xFF000000;
                if (m.contains("yaw")) pointer(g, sx, sy, AlertView.way(m.getFloat("yaw")), color);
                else {
                    Ui.fill(g, sx - 2, sy - 2, 5, 5, Theme.EDGE);
                    Ui.fill(g, sx - 1, sy - 1, 3, 3, color);
                }
                if (!over || !m.contains("name") || Math.abs(mx - sx) > 4 || Math.abs(my - sy) > 4 || note.size() > 8) continue;
                Component name = Component.Serializer.fromJson(m.getString("name"), RegistryAccess.EMPTY);
                if (name != null) note.add(name);
            }
        }
    }

    private void line(GuiGraphics g, double x0, double y0, double x1, double y1, int color) {
        double dx = x1 - x0, dy = y1 - y0, left = EDGE + MAP_X, top = EDGE + MAP_Y;
        // Only the part that is on the map: a track may run for thousands of blocks
        double[] part = {0, 1};
        if (!cut(part, x0, dx, left, left + w) || !cut(part, y0, dy, top, top + h)) return;
        double ax = x0 + dx * part[0], ay = y0 + dy * part[0], bx = x0 + dx * part[1], by = y0 + dy * part[1];
        int sx = Mth.floor(Math.min(ax, bx)), sy = Mth.floor(Math.min(ay, by)), c = color | 0xFF000000;
        int wide = Mth.floor(Math.max(ax, bx)) - sx, high = Mth.floor(Math.max(ay, by)) - sy;
        if (wide == 0 || high == 0) {
            Ui.fill(g, sx, sy, wide + 1, high + 1, c);
            return;
        }
        int n = Math.max(wide, high);
        g.drawManaged(() -> {
            for (int i = 0; i <= n; i++) Ui.fill(g, Mth.floor(ax + (bx - ax) * i / n), Mth.floor(ay + (by - ay) * i / n), 1, 1, c);
        });
    }

    /** Shortens the part of a line (as shares of its length) to what lies between two bounds along one axis. False if nothing is left. */
    private static boolean cut(double[] part, double from, double d, double low, double high) {
        if (d == 0) return from >= low && from <= high;
        double a = (low - from) / d, b = (high - from) / d;
        part[0] = Math.max(part[0], Math.min(a, b));
        part[1] = Math.min(part[1], Math.max(a, b));
        return part[0] <= part[1];
    }

    private static void pointer(GuiGraphics g, int x, int y, int way, int color) {
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) AlertView.arrow(g, x + d[0], y + d[1], way, Theme.EDGE);
        AlertView.arrow(g, x, y, way, color);
    }

    private void players(GuiGraphics g, boolean over, int mx, int my, float partial) {
        LocalPlayer me = minecraft.player;
        ListTag list = MapStore.marks.getList("players", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag p = list.getCompound(i);
            if (me != null && p.hasUUID("id") && p.getUUID("id").equals(me.getUUID())) continue;
            int x = Mth.floor(screenX(p.getDouble("x"))), y = Mth.floor(screenY(p.getDouble("z")));
            pointer(g, x, y, AlertView.way(p.getFloat("yaw")), p.contains("color") ? p.getInt("color") | 0xFF000000 : 0xFF79A6F0);
            if (over && Math.abs(mx - x) <= 4 && Math.abs(my - y) <= 4) note.add(Component.literal(p.getString("name")));
        }
        if (me != null && MapStore.home()) pointer(g, Mth.floor(screenX(me.getX())), Mth.floor(screenY(me.getZ())), AlertView.way(me.getViewYRot(partial)), Theme.WHITE);
    }

    private void alerts(GuiGraphics g, boolean over, int mx, int my) {
        ListTag list = MapStore.marks.getList("alerts", Tag.TAG_COMPOUND);
        Works.Alert[] kinds = Works.Alert.values();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag a = list.getCompound(i);
            int k = a.getInt("kind");
            if (k < 0 || k >= kinds.length) continue;
            double x = screenX(a.getInt("x") + 0.5), y = screenY(a.getInt("z") + 0.5);
            // Off the map: at its edge, in that direction
            int sx = Mth.clamp(Mth.floor(x), EDGE + MAP_X + 5, EDGE + MAP_X + w - 6), sy = Mth.clamp(Mth.floor(y), EDGE + MAP_Y + 5, EDGE + MAP_Y + h - 6);
            int color = age / 5 % 2 == 0 ? AlertView.color(kinds[k]) : Theme.WHITE;
            Ui.fill(g, sx - 4, sy - 4, 9, 9, Theme.EDGE);
            Ui.fill(g, sx - 3, sy - 3, 7, 7, color);
            Ui.fill(g, sx, sy - 2, 1, 3, Theme.EDGE);
            Ui.fill(g, sx, sy + 2, 1, 1, Theme.EDGE);
            if (over && Math.abs(mx - sx) <= 4 && Math.abs(my - sy) <= 4) note.add(Component.empty().append(AlertView.name(kinds[k])).append(": " + a.getString("what")));
        }
    }

    /** The layers, one under the other at the right. */
    private void buttons(GuiGraphics g, int mx, int my) {
        for (int i = 0; i < layers.size(); i++) {
            Layer l = layers.get(i);
            int x = buttonX(), y = buttonY(i);
            boolean on = on(l.id);
            Ui.raised(g, x - 1, y - 1, 18, 18, on ? Theme.COPPER : Theme.DIM, on ? Theme.COPPER_LIGHT : Theme.DIM_LIGHT, on ? Theme.COPPER_DARK : Theme.DIM_DARK);
            Ui.item(g, ModItems.stack(l.icon, 1), x, y);
            if (!on) Ui.over(g, () -> Ui.fill(g, x, y, 16, 16, Theme.DIM_VEIL));
            if (side > NARROW) Ui.clipped(g, l.name, x + 20, y + 4, side - NARROW - 1, on ? Theme.LABEL : Theme.PLATE_DARK);
            if (Ui.in(mx, my, x - 1, y - 1, side - 6, 18)) note = List.of(l.name, on ? Txt.of("map.shown", "Shown. Click to hide") : Txt.of("map.hidden", "Hidden. Click to show"));
        }
    }

    private int buttonX() {
        return width - EDGE - side + 2;
    }

    private int buttonY(int i) {
        // Closer together where the window is low
        return EDGE + MAP_Y + 1 + Math.max(16, Math.min(19, h / Math.max(1, layers.size()))) * i;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (clickOrders(x, y) || clickWorlds(x, y)) return true;
        moved = 0;
        if (build.pressed(x, y, button)) return true;
        for (int i = 0; i < layers.size(); i++) {
            if (!Ui.in(x, y, buttonX() - 1, buttonY(i) - 1, side - 6, 18)) continue;
            Ui.click();
            if (!OFF.remove(layers.get(i).id)) OFF.add(layers.get(i).id);
            ask();
            return true;
        }
        if (onMap(x, y) && button == 0) {
            dragging = true;
            return true;
        }
        if (onMap(x, y) && button == 1) {
            // With a tool it drags too, for the left button may be drawing a box; a mere click puts the tool away
            if (build.open()) dragging = true;
            else if (MapStore.home()) openOrders(x, y);
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        moved += Math.abs(dx) + Math.abs(dy);
        if (build.dragged(x, y)) return true;
        if (!dragging) return super.mouseDragged(x, y, button, dx, dy);
        viewX -= dx / scale();
        viewZ -= dy / scale();
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (dragging) ask();
        dragging = false;
        if (build.released(x, y, button, moved < 3)) return true;
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        ordering = false;
        if (dy != 0 && build.scrolled(x, y, dy)) return true;
        if (dy == 0 || !onMap(x, y)) return super.mouseScrolled(x, y, dx, dy);
        zoom((int) Math.signum(dy), x, y);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (build.key(key, scan) || super.keyPressed(key, scan, modifiers)) return true;
        if (!minecraft.options.keyInventory.matches(key, scan) && !AlertView.MAP.matches(key, scan)) return false;
        onClose();
        return true;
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
