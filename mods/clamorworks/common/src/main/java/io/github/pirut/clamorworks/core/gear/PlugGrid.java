package io.github.pirut.clamorworks.core.gear;

import java.util.ArrayList;
import java.util.List;

/** The cells inside one piece of armour and what is plugged into them. Immutable: every change gives a new one. */
public record PlugGrid(List<Spot> spots) {
    public static final PlugGrid EMPTY = new PlugGrid(List.of());

    /** A plug with its top left corner at x, y. */
    public record Spot(Plug plug, int x, int y, boolean on) {
        boolean covers(int cx, int cy) {
            return cx >= x && cy >= y && cx < x + plug.w && cy < y + plug.h;
        }

        boolean meets(Plug p, int px, int py) {
            return px < x + plug.w && x < px + p.w && py < y + plug.h && y < py + p.h;
        }
    }

    /** The four pieces, from the head down. */
    public enum Piece { HEAD, CHEST, LEGS, FEET }

    private static final int[][][] SIZES = {
            // light (leather, gold, chain)   iron    diamond  netherite
            {{2, 2}, {3, 2}, {4, 3}, {4, 4}},
            {{4, 2}, {5, 3}, {6, 4}, {7, 5}},
            {{3, 2}, {4, 3}, {5, 4}, {6, 5}},
            {{2, 2}, {3, 2}, {4, 3}, {4, 4}}};

    public PlugGrid {
        spots = List.copyOf(spots);
    }

    /** 0 light, 1 iron, 2 diamond, 3 netherite, by what the material's chestplate gives. Works for other mods' armour too. */
    public static int tier(int chestArmour, float toughness) {
        return toughness >= 3 ? 3 : toughness >= 1.5f || chestArmour >= 8 ? 2 : chestArmour >= 6 ? 1 : 0;
    }

    public static int width(Piece piece, int tier) {
        return SIZES[piece.ordinal()][Math.max(0, Math.min(3, tier))][0];
    }

    public static int height(Piece piece, int tier) {
        return SIZES[piece.ordinal()][Math.max(0, Math.min(3, tier))][1];
    }

    public boolean fits(Plug p, int x, int y, int w, int h) {
        if (x < 0 || y < 0 || x + p.w > w || y + p.h > h) return false;
        for (Spot s : spots) if (s.meets(p, x, y)) return false;
        return true;
    }

    /** With one more, or null if there is no room there. */
    public PlugGrid with(Plug p, int x, int y, int w, int h) {
        if (!fits(p, x, y, w, h)) return null;
        List<Spot> out = new ArrayList<>(spots);
        out.add(new Spot(p, x, y, true));
        return new PlugGrid(out);
    }

    /** The first free corner for a plug as {x, y}, or null. */
    public int[] room(Plug p, int w, int h) {
        for (int y = 0; y + p.h <= h; y++) for (int x = 0; x + p.w <= w; x++) if (fits(p, x, y, w, h)) return new int[]{x, y};
        return null;
    }

    /** Number of the spot that covers a cell, or -1. */
    public int at(int x, int y) {
        for (int i = 0; i < spots.size(); i++) if (spots.get(i).covers(x, y)) return i;
        return -1;
    }

    public PlugGrid without(int i) {
        List<Spot> out = new ArrayList<>(spots);
        out.remove(i);
        return new PlugGrid(out);
    }

    /** Switches one on or off. */
    public PlugGrid flip(int i) {
        Spot s = spots.get(i);
        if (!s.plug.hasSwitch()) return this;
        List<Spot> out = new ArrayList<>(spots);
        out.set(i, new Spot(s.plug, s.x, s.y, !s.on));
        return new PlugGrid(out);
    }

    public boolean isEmpty() {
        return spots.isEmpty();
    }

    /** "plug_cell:0:1:1 plug_sun:..." for saves. */
    public String write() {
        StringBuilder out = new StringBuilder();
        for (Spot s : spots) {
            if (out.length() > 0) out.append(' ');
            out.append(s.plug.id).append(':').append(s.x).append(':').append(s.y).append(':').append(s.on ? 1 : 0);
        }
        return out.toString();
    }

    /** What doesn't make sense is left out; so is what would overlap. */
    public static PlugGrid read(String text) {
        List<Spot> out = new ArrayList<>();
        for (String part : text.trim().split(" ")) {
            String[] f = part.split(":");
            Plug p = Plug.byId(f[0]);
            if (p == null || f.length != 4) continue;
            try {
                int x = Integer.parseInt(f[1]), y = Integer.parseInt(f[2]);
                boolean clear = x >= 0 && y >= 0 && x < 16 && y < 16;
                for (Spot s : out) clear &= !s.meets(p, x, y);
                if (clear) out.add(new Spot(p, x, y, !f[3].equals("0")));
            } catch (NumberFormatException e) {
                // Not ours: leave it
            }
        }
        return out.isEmpty() ? EMPTY : new PlugGrid(out);
    }
}
