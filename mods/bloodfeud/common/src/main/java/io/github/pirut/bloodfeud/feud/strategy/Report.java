package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A pack's mind in plain lines, for the Ledger, the map and {@code /bloodfeud mind}: its character, its plan and why,
 * what it has in store, and what it feels about its neighbours and about the player reading. Empty while the strategic
 * layer is off or the pack hasn't thought yet.
 */
public final class Report {
    private Report() {
    }

    public static List<String> of(Feud f, Pack p, UUID reader) {
        List<String> out = new ArrayList<>();
        if (f.strategist == null) return out;
        long night = Math.floorDiv(f.lastNight, Feud.DAY);
        out.add("Mood: " + f.profile(p).describe() + (p.fame >= 0.15 ? ", well known" : ""));
        if (p.plan != null && p.plan.active(night)) {
            Pack t = f.pack(p.plan.target());
            out.add("Plan: " + planWord(p.plan.action()) + (t == null ? "" : " " + t.title()));
        }
        if (!p.lastWhy.isEmpty()) out.add("Last: it " + p.lastWhy);
        out.add("Stores: " + stores(p));
        Resource digs = f.digFor(p);
        if (digs != null) out.add("Miners: dig " + digs.title + ", " + f.digWhy(p, digs));
        if (reader != null) {
            Tie you = p.playerTies.get(reader);
            if (you != null && !you.faded()) out.add("Toward you: " + feeling(you, night));
        }
        List<Map.Entry<UUID, Tie>> ties = new ArrayList<>(p.ties.entrySet());
        ties.removeIf(e -> f.pack(e.getKey()) == null || e.getValue().state(night).equals("neutral"));
        ties.sort(Comparator.comparingDouble((Map.Entry<UUID, Tie> e) -> -(e.getValue().grudge + e.getValue().trust + e.getValue().fear)));
        for (int i = 0; i < Math.min(3, ties.size()); i++) {
            Map.Entry<UUID, Tie> e = ties.get(i);
            out.add(cap(e.getValue().state(night)) + " with " + f.pack(e.getKey()).title());
        }
        return out;
    }

    static String planWord(Strategist.Action a) {
        return switch (a) {
            case RAID -> "raid";
            case PACT -> "keep the peace with";
            case SUBMIT -> "kneel to";
            case TRADE -> "trade with";
            default -> "rest";
        };
    }

    public static String stores(Pack p) {
        StringBuilder sb = new StringBuilder();
        for (Resource r : Resource.values()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(Math.round(p.stores[r.ordinal()])).append(' ').append(r.title);
        }
        return sb.toString();
    }

    /** "hostile (grudge 0.8, fear 0.2)". */
    public static String feeling(Tie t, long night) {
        return t.state(night) + String.format(java.util.Locale.ROOT, " (grudge %.1f, trust %.1f, fear %.1f)", t.grudge, t.trust, t.fear);
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
