package io.github.pirut.clamorworks.client.screen;

import io.github.pirut.clamorworks.client.SkarnClient;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.DinMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** The Din map: 17 x 17 chunks round the player, loudness as blocks that grow until they touch, on ground as a map shows it. */
public final class DinScreen extends Screen {
    private static final int W = 176, H = 200, CELLS = 17, HALF = CELLS / 2, CELL = 8, MAP_X = 8, MAP_Y = 26;
    private static final int[] KEY = {0, 1, 5, 15, 40};
    /** Ground: its main tone and two for the speckles. */
    private static final int[] LAND = {0xFF7F9650, 0xFF758B49, 0xFF8AA25A}, SOFT = {0xFF55753D, 0xFF4B6936, 0xFF618347}, WATER = {0xFF4B6CA8, 0xFF43629B, 0xFF587AB6};
    /** Each grade's stone and its eyes. */
    private static final int[][] GRADES = {{0xFF5F6B7A, 0xFFFFB347}, {0xFF8E4F3C, 0xFFFFFFFF}, {0xFFD8D3C2, 0xFFC4283C}, {0xFF232128, 0xFF7DFFA8}, {0xFF2B2228, 0xFFFF7A1E}};

    private final Screen back;
    private int left, top;

    /** @param back the screen to return to, or null */
    public DinScreen(Screen back) {
        super(Txt.of("screen.din", "Noise"));
        this.back = back;
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        SkarnClient.askDinMap();
    }

    @Override
    public void tick() {
        SkarnClient.askDinMap();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderTransparentBackground(g);
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.panel(g, W, H);
        g.pose().popPose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        LocalPlayer player = minecraft.player;
        if (player == null) return;
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        Ui.text(g, title, 8, 7, Theme.LABEL);
        Ui.sunken(g, MAP_X - 1, MAP_Y - 1, CELLS * CELL + 2, CELLS * CELL + 2, LAND[0]);
        DinMap map = SkarnClient.dinMap();
        float wakes = map == null ? 40 : map.wakesAt();
        for (int i = 0; i < KEY.length; i++) {
            Ui.sunken(g, 148, 25 + 16 * i, 10, 10, LAND[0]);
            mark(g, 149, 26 + 16 * i, KEY[i], wakes);
            Ui.text(g, String.valueOf(KEY[i]), 160, 27 + 16 * i, Theme.LABEL);
        }
        if (map != null) map(g, map, player);
        g.pose().popPose();
    }

    private void map(GuiGraphics g, DinMap map, LocalPlayer player) {
        // The answer is about the chunk the player was in then: shift it if they have walked on
        int px = player.chunkPosition().x - map.centreX(), pz = player.chunkPosition().z - map.centreZ();
        // All in one go: this is well over a thousand little rectangles
        g.drawManaged(() -> {
            for (int z = 0; z < CELLS; z++) {
                for (int x = 0; x < CELLS; x++) {
                    int dx = x - HALF + px, dz = z - HALF + pz, sx = MAP_X + CELL * x, sy = MAP_Y + CELL * z;
                    ground(g, sx, sy, map.is(dx, dz, DinMap.WATER) ? WATER : map.is(dx, dz, DinMap.SOFT) ? SOFT : LAND, map.centreX() + dx, map.centreZ() + dz);
                    mark(g, sx, sy, map.at(dx, dz), map.wakesAt());
                }
            }
        });
        DinMap.Nest nearest = null;
        double best = Double.MAX_VALUE;
        g.enableScissor(left + MAP_X, top + MAP_Y, left + MAP_X + CELLS * CELL, top + MAP_Y + CELLS * CELL);
        for (DinMap.Nest n : map.geodes()) {
            double d = n.pos().distToCenterSqr(player.getX(), n.pos().getY() + 0.5, player.getZ());
            if (d < best) {
                best = d;
                nearest = n;
            }
            int x = (n.pos().getX() >> 4) - map.centreX() - px + HALF, z = (n.pos().getZ() >> 4) - map.centreZ() - pz + HALF;
            if (x >= 0 && x < CELLS && z >= 0 && z < CELLS) nest(g, MAP_X + CELL * x + 4, MAP_Y + CELL * z + 4, n.grade());
        }
        g.disableScissor();
        you(g, MAP_X + CELL * HALF + 1, MAP_Y + CELL * HALF + 1, player.getDirection());

        float here = map.at(px, pz);
        g.pose().pushPose();
        g.pose().translate(8, 172, 0);
        g.pose().scale(2, 2, 1);
        Ui.text(g, String.valueOf(Mth.floor(here)), 0, 0, here >= map.wakesAt() ? Theme.ALERT : Theme.LABEL);
        g.pose().popPose();
        if (map.hush() > 0) {
            Ui.right(g, Txt.of("din.hush", "The land rests"), 168, 172, Theme.LABEL);
        } else if (nearest != null) {
            int chunks = (int) Math.round(Math.sqrt(best) / 16);
            Component way = way(nearest.pos().getX() + 0.5 - player.getX(), nearest.pos().getZ() + 0.5 - player.getZ());
            Ui.right(g, Txt.of("din.nest", "%s nest %s %s", grade(nearest.grade()), chunks, way), 168, 172, Theme.LABEL);
            Ui.right(g, Txt.of("din.wakes", "wakes at %s", Mth.ceil(map.wakesAt())), 168, 182, Theme.SOFT);
        } else {
            Ui.right(g, Txt.of("din.no_nest", "No nest known"), 168, 172, Theme.SOFT);
        }
    }

    /** One chunk of ground, speckled the same way every time. */
    private static void ground(GuiGraphics g, int x, int y, int[] tones, int chunkX, int chunkZ) {
        Ui.fill(g, x, y, CELL, CELL, tones[0]);
        int h = (chunkX * 73428767 ^ chunkZ * 912931) * 0x9E3779B1;
        for (int i = 0; i < 3; i++) {
            int sx = h >>> i * 6 & 3, sy = h >>> i * 6 + 2 & 3;
            Ui.fill(g, x + sx * 2, y + sy * 2, i == 0 ? Math.min(4, CELL - sx * 2) : 2, 2, tones[1 + i % 2]);
        }
    }

    /** One block in the middle of an 8 x 8 cell, hot where the Skarn wake. */
    private static void mark(GuiGraphics g, int x, int y, double din, double wakes) {
        int size = din >= 40 ? 8 : din >= 15 ? 6 : din >= 5 ? 4 : din >= 1 ? 2 : 0, in = 4 - size / 2;
        boolean hot = din >= wakes;
        if (size == 2) Ui.fill(g, x + in, y + in, 2, 2, hot ? Theme.FIRE : Theme.COPPER_DARK);
        else if (size > 2) {
            Ui.raised(g, x + in, y + in, size, size, hot ? Theme.FIRE : Theme.COPPER, hot ? Theme.FIRE_CORE : Theme.COPPER_LIGHT,
                    hot ? Theme.FIRE_RIM : Theme.COPPER_DARK);
        }
    }

    /** A stone with two eyes, in the grade's colours. */
    private static void nest(GuiGraphics g, int cx, int cy, int grade) {
        int[] c = GRADES[Mth.clamp(grade, 0, GRADES.length - 1)];
        Ui.fill(g, cx - 5, cy - 5, 11, 11, Theme.EDGE);
        Ui.raised(g, cx - 4, cy - 4, 9, 9, c[0], Theme.shade(c[0], 0.3f), Theme.shade(c[0], -0.4f));
        Ui.fill(g, cx - 2, cy - 1, 2, 2, c[1]);
        Ui.fill(g, cx + 1, cy - 1, 2, 2, c[1]);
    }

    /** A 6 x 6 square with a stub on the side it faces, white as on the game's maps. */
    private static void you(GuiGraphics g, int x, int y, Direction facing) {
        int sx = x + 2 + facing.getStepX() * 4, sy = y + 2 + facing.getStepZ() * 4;
        Ui.fill(g, x - 1, y - 1, 8, 8, Theme.EDGE);
        Ui.fill(g, sx - 1, sy - 1, 4, 4, Theme.EDGE);
        Ui.raised(g, x, y, 6, 6, Theme.WHITE, Theme.WHITE, Theme.PLATE);
        Ui.fill(g, sx, sy, 2, 2, Theme.WHITE);
    }

    public static Component grade(int grade) {
        return switch (grade) {
            case 0 -> Txt.of("grade.slate", "Slate");
            case 1 -> Txt.of("grade.clay", "Clay");
            case 2 -> Txt.of("grade.chalk", "Chalk");
            case 4 -> Txt.of("grade.cinder", "Cinder");
            default -> Txt.of("grade.obsidian", "Obsidian");
        };
    }

    private static Component way(double dx, double dz) {
        return switch (Math.floorMod(Math.round((float) (Math.toDegrees(Math.atan2(-dx, dz)) / 45)), 8)) {
            case 0 -> Txt.of("way.s", "S");
            case 1 -> Txt.of("way.sw", "SW");
            case 2 -> Txt.of("way.w", "W");
            case 3 -> Txt.of("way.nw", "NW");
            case 4 -> Txt.of("way.n", "N");
            case 5 -> Txt.of("way.ne", "NE");
            case 6 -> Txt.of("way.e", "E");
            default -> Txt.of("way.se", "SE");
        };
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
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
