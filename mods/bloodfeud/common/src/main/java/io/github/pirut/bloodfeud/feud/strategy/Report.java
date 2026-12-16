package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Lang;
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

    /** In English. */
    public static List<String> of(Feud f, Pack p, UUID reader) {
        return of(f, p, reader, Lang.english());
    }

    public static List<String> of(Feud f, Pack p, UUID reader, Lang lang) {
        List<String> out = new ArrayList<>();
        if (f.strategist == null) return out;
        long night = Math.floorDiv(f.lastNight, Feud.DAY);
        out.add(lang.t(p.fame >= 0.15 ? "report.mood.famous" : "report.mood", mood(f.profile(p), lang)));
        if (p.plan != null && p.plan.active(night)) {
            Pack t = f.pack(p.plan.target());
            out.add(t == null ? lang.t("report.plan.none", planWord(p.plan.action(), lang))
                    : lang.t("report.plan." + p.plan.action().name().toLowerCase(java.util.Locale.ROOT), lang.clan(t)));
        }
        if (!p.lastWhy.isEmpty()) out.add(lang.t("report.last", lang.why(p.lastWhy)));
        out.add(lang.t("report.stores", stores(p, lang)));
        Resource digs = f.digFor(p);
        if (digs != null) out.add(lang.t("report.miners", lang.resource(digs), f.digWhy(p, digs, lang)));
        io.github.pirut.bloodfeud.feud.Caravan cv = f.caravanOf(p);
        if (cv != null) {
            Pack seller = f.pack(cv.seller);
            out.add(lang.t("report.caravan", Math.max(1, Math.round(cv.takeAmount)), lang.resource(Resource.values()[cv.take]),
                    Math.max(1, Math.round(cv.giveAmount)), lang.resource(Resource.values()[cv.give]),
                    seller == null ? "?" : io.github.pirut.bloodfeud.feud.Msg.Clan.of(seller), Math.round(100 * Math.min(1, cv.progress / Math.max(1, cv.length))),
                    lang.t(cv.back ? "report.caravan.back" : "report.caravan.out")));
        }
        if (!p.worksites.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (io.github.pirut.bloodfeud.feud.Worksite w : p.worksites) {
                if (sb.length() > 0) sb.append(", ");
                String name = lang.t("site.name." + w.kind.key());
                if (!w.whole()) sb.append(lang.t("report.site.building", name, Math.round(100 * w.built)));
                else if (w.condition < 1) sb.append(lang.t("report.site.damaged", name, Math.round(100 * w.condition)));
                else sb.append(name);
            }
            out.add(lang.t("report.sites", sb.toString()));
            if (p.armed > 0 || p.armoured > 0) out.add(lang.t("report.kit", p.armed, p.armoured, p.plated, p.grunts));
            for (io.github.pirut.bloodfeud.feud.Worksite w : p.worksites) {
                if (w.whole()) continue;
                out.add(lang.t("report.site.why", lang.t("site.name." + w.kind.key()), f.workWhy(p, w.kind, lang)));
                break;
            }
        }
        if (reader != null) {
            Tie you = p.playerTies.get(reader);
            if (you != null && !you.faded()) out.add(lang.t("report.toward_you", feeling(you, night, lang)));
        }
        List<Map.Entry<UUID, Tie>> ties = new ArrayList<>(p.ties.entrySet());
        ties.removeIf(e -> f.pack(e.getKey()) == null || e.getValue().state(night).equals("neutral"));
        ties.sort(Comparator.comparingDouble((Map.Entry<UUID, Tie> e) -> -(e.getValue().grudge + e.getValue().trust + e.getValue().fear)));
        for (int i = 0; i < Math.min(3, ties.size()); i++) {
            Map.Entry<UUID, Tie> e = ties.get(i);
            out.add(lang.t("report.tie", lang.t("state." + e.getValue().state(night)), lang.clan(f.pack(e.getKey()))));
        }
        return out;
    }

    /** "bold, greedy" in a language. */
    static String mood(Profile p, Lang lang) {
        String[] two = p.describe().split(", ");
        return lang.t("mood." + two[0]) + ", " + lang.t("mood." + two[1]);
    }

    static String planWord(Strategist.Action a) {
        return planWord(a, Lang.english());
    }

    static String planWord(Strategist.Action a, Lang lang) {
        return lang.t("plan.word." + switch (a) {
            case RAID, PACT, SUBMIT, TRADE -> a.name().toLowerCase(java.util.Locale.ROOT);
            default -> "idle";
        });
    }

    public static String stores(Pack p) {
        return stores(p, Lang.english());
    }

    public static String stores(Pack p, Lang lang) {
        StringBuilder sb = new StringBuilder();
        for (Resource r : Resource.values()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(Math.round(p.stores[r.ordinal()])).append(' ').append(lang.resource(r));
        }
        return sb.toString();
    }

    /** "hostile (grudge 0.8, fear 0.2)". */
    public static String feeling(Tie t, long night) {
        return feeling(t, night, Lang.english());
    }

    public static String feeling(Tie t, long night, Lang lang) {
        return lang.t("report.feeling", lang.t("state." + t.state(night)), lang.num(t.grudge), lang.num(t.trust), lang.num(t.fear));
    }
}
