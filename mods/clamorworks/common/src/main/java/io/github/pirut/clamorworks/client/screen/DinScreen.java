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

/** The Din map: 17 x 17 chunks round the player, loudness as black squares that grow until they touch. */
public final class DinScreen extends Screen {
    private static final int W = 176, H = 200, CELLS = 17, HALF = CELLS / 2, CELL = 8, MAP_X = 8, MAP_Y = 26;
    private static final int[] KEY = {0, 1, 5, 15, 40};

    private final Screen back;
    private int left, top;

    /** @param back the screen to return to, or null */
    public DinScreen(Screen back) {
        super(Txt.of("screen.din", "Din"));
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
        Ui.text(g, title, 8, 7, Theme.INK);
        Ui.outline(g, MAP_X - 1, MAP_Y - 1, CELLS * CELL + 2, CELLS * CELL + 2, Theme.INK);
        for (int i = 0; i < KEY.length; i++) {
            Ui.fill(g, 149, 26 + 16 * i, 8, 8, i == 0 ? Theme.PALE : Theme.PAPER);
            mark(g, 149, 26 + 16 * i, KEY[i]);
            Ui.text(g, String.valueOf(KEY[i]), 160, 27 + 16 * i, Theme.MID);
        }
        DinMap map = SkarnClient.dinMap();
        if (map != null) map(g, map, player);
        g.pose().popPose();
    }

    private void map(GuiGraphics g, DinMap map, LocalPlayer player) {
        // The answer is about the chunk the player was in then: shift it if they have walked on
        int px = player.chunkPosition().x - map.centreX(), pz = player.chunkPosition().z - map.centreZ();
        for (int z = 0; z < CELLS; z++) {
            for (int x = 0; x < CELLS; x++) {
                int dx = x - HALF + px, dz = z - HALF + pz, sx = MAP_X + CELL * x, sy = MAP_Y + CELL * z;
                if (map.is(dx, dz, DinMap.WATER)) Ui.fill(g, sx, sy, CELL, CELL, Theme.GREY);
                else if (map.is(dx, dz, DinMap.SOFT)) Ui.fill(g, sx, sy, CELL, CELL, Theme.PALE);
                mark(g, sx, sy, map.at(dx, dz));
            }
        }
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

        g.pose().pushPose();
        g.pose().translate(8, 172, 0);
        g.pose().scale(2, 2, 1);
        Ui.text(g, String.valueOf(Mth.floor(map.at(px, pz))), 0, 0, Theme.INK);
        g.pose().popPose();
        if (map.hush() > 0) {
            Ui.right(g, Txt.of("din.hush", "The land rests"), 169, 172, Theme.INK);
        } else if (nearest != null) {
            int chunks = (int) Math.round(Math.sqrt(best) / 16);
            Component way = way(nearest.pos().getX() + 0.5 - player.getX(), nearest.pos().getZ() + 0.5 - player.getZ());
            Ui.right(g, Txt.of("din.nest", "%s nest %s %s", grade(nearest.grade()), chunks, way), 169, 172, Theme.INK);
            Ui.right(g, Txt.of("din.wakes", "wakes at %s", Mth.ceil(map.wakesAt())), 169, 182, Theme.MID);
        } else {
            Ui.right(g, Txt.of("din.no_nest", "No nest known"), 169, 172, Theme.MID);
        }
    }

    /** One square in the middle of an 8 x 8 cell. */
    private static void mark(GuiGraphics g, int x, int y, double din) {
        int size = din >= 40 ? 8 : din >= 15 ? 6 : din >= 5 ? 4 : din >= 1 ? 2 : 0;
        Ui.fill(g, x + 4 - size / 2, y + 4 - size / 2, size, size, Theme.INK);
    }

    private static void nest(GuiGraphics g, int cx, int cy, int grade) {
        Ui.fill(g, cx - 5, cy - 5, 11, 11, Theme.PAPER);
        Ui.outline(g, cx - 4, cy - 4, 9, 9, Theme.INK);
        int bars = Mth.clamp(grade, 0, 3) + 1;
        // 1, 3, 5 or 7 wide: bars with a gap of one between them
        for (int i = 0; i < bars; i++) Ui.fill(g, cx - bars + 1 + 2 * i, cy - 2, 1, 5, Theme.INK);
    }

    /** A 6 x 6 square with a stub on the side it faces. */
    private static void you(GuiGraphics g, int x, int y, Direction facing) {
        int sx = x + 2 + facing.getStepX() * 4, sy = y + 2 + facing.getStepZ() * 4;
        Ui.fill(g, x - 1, y - 1, 8, 8, Theme.PAPER);
        Ui.fill(g, sx - 1, sy - 1, 4, 4, Theme.PAPER);
        Ui.fill(g, x, y, 6, 6, Theme.SIGNAL);
        Ui.fill(g, sx, sy, 2, 2, Theme.SIGNAL);
    }

    public static Component grade(int grade) {
        return switch (grade) {
            case 0 -> Txt.of("grade.slate", "Slate");
            case 1 -> Txt.of("grade.clay", "Clay");
            case 2 -> Txt.of("grade.chalk", "Chalk");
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
