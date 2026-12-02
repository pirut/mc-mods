package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.BloodFeud;
import io.github.pirut.bloodfeud.feud.Brute;
import io.github.pirut.bloodfeud.feud.DeathCause;
import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Lang;
import io.github.pirut.bloodfeud.feud.Memory;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.Rank;
import io.github.pirut.bloodfeud.feud.Relation;
import io.github.pirut.bloodfeud.feud.Scar;
import io.github.pirut.bloodfeud.feud.SettlementTier;
import io.github.pirut.bloodfeud.feud.Trait;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.WrittenBookContent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The Feud Ledger: a plain written book (so vanilla clients can read it) that rewrites itself every time it's opened,
 * with a page for each pack the player knows (its Boss, Brutes, grunts, rivals, its grudge with the player and its
 * history) and each Brute they've met (traits found out, scars, what it remembers). Names are links between pages.
 */
public final class Ledger {
    private static final String TAG = "bloodfeud_ledger";
    private static final int LINES = 14;
    private static final int WIDTH = 112; // the page is 114 pixels; a little room for error
    private static final int MAX_PAGES = 100;
    // Colors that read on the book's paper.
    private static final int INK = 0x2B1A12, FADED = 0x6B5A4A, BLOOD = 0x8E1020, BRUTE = 0x9A5A00, KING = 0x6A1E9A,
            GOOD = 0x1E6B1E, LINK = 0x1B3F8E;

    private Ledger() {
    }

    public static boolean is(ItemStack stack) {
        if (!stack.is(Items.WRITTEN_BOOK)) return false;
        CustomData d = stack.get(DataComponents.CUSTOM_DATA);
        return d != null && d.contains(TAG);
    }

    public static ItemStack make(Live live, ServerPlayer p) {
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        CompoundTag tag = new CompoundTag();
        tag.putBoolean(TAG, true);
        book.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        book.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        refresh(live, p, book);
        return book;
    }

    /** Rewrites the book for this player. Marked unresolved so vanilla sends the new pages when it opens. */
    public static void refresh(Live live, ServerPlayer p, ItemStack book) {
        Lang lang = Langs.of(p);
        List<Filterable<Component>> pages = new ArrayList<>();
        for (Component c : write(live, p, lang)) pages.add(Filterable.passThrough(c));
        book.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough(lang.t("ledger.book")),
                "Blood Feud", 0, pages, false));
    }

    /** Hands the player a ledger the first time a Brute finds them. */
    static void firstMeeting(Live live, ServerPlayer p) {
        if (!BloodFeud.config().giveLedger || !live.data().ledgerGiven.add(p.getUUID())) return;
        give(live, p);
        p.sendSystemMessage(Component.literal(Langs.of(p).t("ledger.found"))
                .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        live.data().changed();
    }

    /** Gives a ledger unless the player already carries one, which is brought up to date instead. */
    static boolean give(Live live, ServerPlayer p) {
        for (ItemStack s : p.getInventory().items) {
            if (is(s)) {
                refresh(live, p, s);
                return false;
            }
        }
        ItemStack book = make(live, p);
        if (!p.getInventory().add(book)) p.drop(book, false);
        return true;
    }

    // ---------------------------------------------------------------- writing

    static List<Component> write(Live live, ServerPlayer p) {
        return write(live, p, Langs.of(p));
    }

    static List<Component> write(Live live, ServerPlayer p, Lang lang) {
        // Twice: the first pass finds which page each pack and Brute starts on, the second writes links to them.
        Book first = new Book(Map.of());
        compose(first, live, p, lang);
        Book second = new Book(first.anchors);
        compose(second, live, p, lang);
        return second.pages();
    }

    private static void compose(Book b, Live live, ServerPlayer p, Lang lang) {
        Feud f = live.feud();
        UUID me = p.getUUID();
        String dim = Live.dim(p.level());
        List<Pack> packs = new ArrayList<>();
        for (Pack pk : f.packs.values()) if (pk.met.contains(me)) packs.add(pk);
        packs.sort(Comparator.comparingDouble(pk -> pk.dimension.equals(dim) ? pk.distanceTo(dim, p.getX(), p.getZ()) : 1e12));
        List<Brute> after = new ArrayList<>();
        List<Brute> lone = new ArrayList<>();
        List<Brute> known = new ArrayList<>();
        for (Brute br : f.brutes.values()) {
            Relation r = br.relations.get(me);
            if (r == null || !r.met) continue;
            known.add(br);
            if (br.alive && (r.nemesis || me.equals(br.hunting))) after.add(br);
            if (br.alive && f.packOf(br) == null) lone.add(br);
        }
        after.sort(Comparator.comparingInt((Brute x) -> -x.level));
        known.sort(Comparator.comparing((Brute x) -> x.name));

        // Cover and contents
        b.anchor("contents");
        b.line(text("☠ " + lang.t("ledger.book"), BLOOD).withStyle(ChatFormatting.BOLD));
        b.line(text(lang.t("ledger.date", day(live.now()), p.getName().getString()), FADED));
        b.gap();
        long kings = packs.stream().filter(pk -> pk.liege == null && !f.vassals(pk).isEmpty()).count();
        b.line(text(lang.t(packs.size() == 1 ? "ledger.packs.one" : "ledger.packs.many", packs.size()), INK));
        if (kings > 0) b.line(text(lang.t(kings == 1 ? "ledger.kings.one" : "ledger.kings.many", kings), KING));
        b.line(after.isEmpty() ? text(lang.t("ledger.after.none"), INK)
                : text(lang.t(after.size() == 1 ? "ledger.after.one" : "ledger.after.many", after.size()), BLOOD));
        b.line(text(lang.t("ledger.map"), GOOD).withStyle(Style.EMPTY.withColor(GOOD).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/bloodfeud map"))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.literal(lang.t("ledger.map.hover"))))));
        b.gap();
        if (packs.isEmpty() && known.isEmpty()) {
            b.para(text(lang.t("ledger.empty"), FADED));
        }
        if (!after.isEmpty()) b.line(link(b, "nemeses", "▸ " + lang.t("ledger.nemeses"), BLOOD));
        for (Pack pk : packs) b.line(link(b, "pack:" + pk.id, "▸ " + packName(pk, lang), LINK));
        if (!lone.isEmpty()) b.line(link(b, "lone", "▸ " + lang.t("ledger.lone"), LINK));

        if (!after.isEmpty()) {
            b.page();
            b.anchor("nemeses");
            b.line(text(lang.t("ledger.nemeses"), BLOOD).withStyle(ChatFormatting.BOLD));
            for (Brute br : after) {
                Relation r = br.relation(me);
                b.line(bruteLink(b, f, br, lang));
                String at = br.dimension.equals(dim) ? where(lang, p.getX(), p.getZ(), br.x, br.z) : lang.t("ledger.elsewhere");
                b.para(text(lang.t("ledger.nemesis.line", br.level, times(lang, r.killedPlayer), Feud.cap(at)), FADED));
            }
            b.line(back(b, lang));
        }

        for (Pack pk : packs) writePack(b, live, p, pk, lang);

        if (!lone.isEmpty()) {
            b.page();
            b.anchor("lone");
            b.line(text(lang.t("ledger.lone"), INK).withStyle(ChatFormatting.BOLD));
            b.para(text(lang.t("ledger.lone.text"), FADED));
            for (Brute br : lone) {
                b.line(bruteLink(b, f, br, lang));
                b.line(text(lang.t("ledger.lone.line", br.level, Feud.cap(lang.family(br.family))), FADED));
            }
            b.line(back(b, lang));
        }

        for (Brute br : known) writeBrute(b, live, p, br, lang);
    }

    private static void writePack(Book b, Live live, ServerPlayer p, Pack pk, Lang lang) {
        Feud f = live.feud();
        UUID me = p.getUUID();
        b.page();
        b.anchor("pack:" + pk.id);
        DyeColor dye = DyeColor.byId(pk.color);
        b.line(Component.literal("■ ").withStyle(s -> s.withColor(dye.getTextColor()))
                .append(text(packName(pk, lang), INK).withStyle(ChatFormatting.BOLD)));
        String tierTitle = settlementLabel(pk, BloodFeud.config().buildCamps, lang);
        String tierSuffix = tierTitle.isEmpty() ? "" : " · " + tierTitle;
        b.line(text(Feud.cap(lang.family(pk.family)) + tierSuffix, FADED));
        String dist = pk.dimension.equals(Live.dim(p.level())) ? where(lang, p.getX(), p.getZ(), pk.campX(), pk.campZ())
                : lang.t("ledger.elsewhere");
        b.para(text(lang.t("ledger.home", lang.placeName(pk.place), dist, pk.campX(), pk.campZ()), INK));
        b.line(text(lang.t("ledger.formed", day(pk.formedAt)), FADED));
        Pack top = f.top(pk);
        if (top != pk) {
            Brute king = f.brute(top.boss);
            b.para(king != null && known(king, me) ? text(lang.t("ledger.kneels") + " ", KING).append(bruteLink(b, f, king, lang))
                    : text(lang.t("ledger.kneels.pack", lang.clan(top)), KING));
        }
        List<Pack> vassals = f.vassals(pk);
        if (!vassals.isEmpty()) {
            b.para(text(lang.t(vassals.size() == 1 ? "ledger.rules.one" : "ledger.rules.many", vassals.size()), KING));
        }

        Brute boss = f.brute(pk.boss);
        b.gap();
        b.line(text(lang.t(vassals.isEmpty() ? "ledger.boss" : "ledger.king"), BLOOD).withStyle(ChatFormatting.BOLD));
        if (boss == null) b.line(text(lang.t("ledger.no_one"), FADED));
        else if (known(boss, me)) {
            b.line(bruteLink(b, f, boss, lang));
            Relation r = boss.relations.get(me);
            b.line(text(lang.t("ledger.lv", boss.level) + (boss.alive ? "" : g(lang, "ledger.dead_for_now", boss))
                    + (r != null && r.nemesis ? lang.t("ledger.boss_nemesis") : ""), r != null && r.nemesis ? BLOOD : FADED));
        } else b.line(text(lang.t("ledger.unmet"), FADED));

        List<Brute> members = f.members(pk);
        members.removeIf(x -> x.id.equals(pk.boss));
        b.gap();
        b.line(text(lang.t("ledger.brutes"), BLOOD).withStyle(ChatFormatting.BOLD));
        int unknown = 0;
        for (Brute m : members) {
            if (!known(m, me)) {
                unknown++;
                continue;
            }
            b.line(bruteLink(b, f, m, lang));
            String note = boss != null && boss.alive && m.level >= boss.level + 2 ? lang.t("ledger.wants_boss")
                    : m.relation(me).nemesis ? lang.t("ledger.your_nemesis") : "";
            b.line(text(lang.t("ledger.lv", m.level) + note, FADED));
        }
        if (members.isEmpty()) b.line(text(lang.t("ledger.none"), FADED));
        if (unknown > 0) b.line(text(lang.t("ledger.unknown", unknown), FADED));
        b.gap();
        String dyeName = lang.raw("ledger.dye." + dye.getName());
        if (dyeName == null) dyeName = dye.getName().replace('_', ' ');
        b.para(Component.empty().append(text(lang.t("ledger.grunts") + " ", BLOOD).withStyle(ChatFormatting.BOLD))
                .append(text(lang.t("ledger.grunts.line", pk.grunts, dyeName), INK)));

        // Rivals: packs close enough to raid, that don't kneel to the same King
        List<Pack> rivals = new ArrayList<>();
        int unmetRivals = 0;
        for (Pack q : f.packs.values()) {
            if (q == pk || f.top(q) == top || q.distanceTo(pk) > Feud.RIVAL_RANGE) continue;
            if (q.met.contains(me)) rivals.add(q);
            else unmetRivals++;
        }
        if (!rivals.isEmpty() || unmetRivals > 0) {
            b.gap();
            b.line(text(lang.t("ledger.rivals"), BLOOD).withStyle(ChatFormatting.BOLD));
            double mine = f.strength(pk);
            for (Pack q : rivals) {
                String how = q.family == pk.family
                        ? (mine >= f.strength(q) ? "ledger.rival.swallow" : "ledger.rival.swallowed")
                        : (mine >= f.strength(q) ? "ledger.rival.stronger" : "ledger.rival.weaker");
                b.para(link(b, "pack:" + q.id, packName(q, lang), LINK).append(text(lang.t(how), FADED)));
            }
            if (unmetRivals > 0) b.line(text(lang.t("ledger.rivals.unknown", unmetRivals), FADED));
        }

        // What it has in mind (the strategic layer): its mood, plan and why, stores, and feelings
        List<String> mind = io.github.pirut.bloodfeud.feud.strategy.Report.of(f, pk, me, lang);
        if (!mind.isEmpty()) {
            b.gap();
            b.line(text(lang.t("ledger.mind"), BLOOD).withStyle(ChatFormatting.BOLD));
            for (String line : mind) b.para(text(line, INK));
        }

        // The grudge between this pack and the player
        int theyKilled = 0, youKilled = 0;
        for (Brute m : f.brutes.values()) {
            if (!pk.id.equals(m.pack)) continue;
            Relation r = m.relations.get(me);
            if (r == null) continue;
            theyKilled += r.killedPlayer;
            youKilled += r.killedByPlayer;
        }
        b.gap();
        b.line(text(lang.t("ledger.grudge"), BLOOD).withStyle(ChatFormatting.BOLD));
        b.para(text(youKilled == 0 && theyKilled == 0 ? lang.t("ledger.grudge.none")
                : lang.t("ledger.grudge.line", times(lang, youKilled), times(lang, theyKilled)), INK));

        if (!pk.chronicle.isEmpty()) {
            b.gap();
            b.line(text(lang.t("ledger.story"), BLOOD).withStyle(ChatFormatting.BOLD));
            List<Pack.Event> events = new ArrayList<>(pk.chronicle);
            for (int i = Math.max(0, events.size() - 8); i < events.size(); i++) {
                Pack.Event e = events.get(i);
                b.para(text(lang.t("ledger.day", day(e.time())) + " ", BLOOD).append(text(e.text(lang), INK)));
            }
        }
        b.gap();
        b.line(back(b, lang));
    }

    private static void writeBrute(Book b, Live live, ServerPlayer p, Brute br, Lang lang) {
        Feud f = live.feud();
        UUID me = p.getUUID();
        Relation r = br.relation(me);
        Rank rank = f.rank(br);
        b.page();
        b.anchor("brute:" + br.id);
        b.line(text(br.name, rankInk(rank)).withStyle(ChatFormatting.BOLD));
        if (br.epithet != null && !br.epithet.isEmpty()) {
            b.line(text(lang.epithet(br.epithet, br.family == Family.WITCHES), rankInk(rank)));
        }
        b.para(text(lang.t("ledger.level", br.level, lang.rank(rank)), INK));
        Pack pk = f.packOf(br);
        if (pk != null) {
            MutableComponent of = text(lang.t(lang.packWord(pk.family).g() == 'f' ? "ledger.of.f" : "ledger.of") + " ", INK);
            b.para(pk.met.contains(me) ? of.append(link(b, "pack:" + pk.id, packName(pk, lang), LINK))
                    : of.append(text(packName(pk, lang), INK)));
        }
        String state = br.alive ? g(lang, "ledger.alive", br) : br.finalDeath ? g(lang, "ledger.dead_for_good", br)
                : g(lang, "ledger.dead", br);
        b.para(text(Feud.cap(lang.family(br.family)) + ". " + state
                + (br.timesReturned > 0 ? lang.t("ledger.back", times(lang, br.timesReturned)) : "") + ".", FADED));
        if (r.nemesis) b.line(text(lang.t("ledger.nemesis"), BLOOD).withStyle(ChatFormatting.BOLD));

        if (!br.scars.isEmpty()) {
            b.gap();
            b.line(text(lang.t("ledger.scars"), BLOOD).withStyle(ChatFormatting.BOLD));
            for (Scar s : br.scars) b.line(text("■ " + g(lang, "ledger.scar." + s.key(), br), INK));
        }
        traits(b, br, r, lang.t("ledger.strengths"), GOOD, Trait.Kind.IMMUNITY, Trait.Kind.STRENGTH, lang);
        traits(b, br, r, lang.t("ledger.weaknesses"), BLOOD, Trait.Kind.WEAKNESS, null, lang);
        traits(b, br, r, lang.t("ledger.fears"), KING, Trait.Kind.FEAR, null, lang);

        List<ItemStack> stolen = live.data().stolen.get(br.id);
        if (stolen != null && !stolen.isEmpty()) {
            b.gap();
            b.line(text(lang.t("ledger.carries"), BLOOD).withStyle(ChatFormatting.BOLD));
            for (ItemStack s : stolen) b.para(carried(lang, s));
        }
        if (!r.memories.isEmpty()) {
            b.gap();
            b.line(text(lang.t("ledger.remembers"), BLOOD).withStyle(ChatFormatting.BOLD));
            List<Memory> ms = new ArrayList<>(r.memories);
            for (int i = Math.max(0, ms.size() - 8); i < ms.size(); i++) {
                Memory m = ms.get(i);
                b.para(text(lang.t("ledger.day", day(m.time())) + " ", BLOOD).append(text(memory(lang, m, br), INK)));
            }
        }
        b.gap();
        if (pk != null && pk.met.contains(me)) b.line(link(b, "pack:" + pk.id, "◀ " + packName(pk, lang), LINK));
        b.line(back(b, lang));
    }

    private static void traits(Book b, Brute br, Relation r, String title, int color, Trait.Kind kind, Trait.Kind also,
                               Lang lang) {
        List<Trait> knownTraits = new ArrayList<>();
        int hidden = 0;
        for (Trait t : br.traits) {
            if (t.kind != kind && t.kind != also) continue;
            if (r.known.contains(t)) knownTraits.add(t);
            else hidden++;
        }
        if (knownTraits.isEmpty() && hidden == 0) return;
        b.gap();
        b.line(text(title, color).withStyle(ChatFormatting.BOLD));
        for (Trait t : knownTraits) {
            b.para(text(lang.trait(t), INK).withStyle(Style.EMPTY.withColor(INK)
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(lang.traitText(t)))))
                    .append(text(" (?)", FADED)));
        }
        for (int i = 0; i < hidden; i++) b.line(text(g(lang, "ledger.trait.hidden", br), FADED));
    }

    // ---------------------------------------------------------------- pieces

    private static MutableComponent bruteLink(Book b, Feud f, Brute br, Lang lang) {
        Rank rank = f.rank(br);
        String standing = f.standing(br, lang);
        MutableComponent hover = Component.literal(lang.name(br)).withStyle(Live.rankColor(rank))
                .append(Component.literal("\n" + lang.t("ledger.level", br.level, standing)).withStyle(ChatFormatting.GRAY))
                .append(Component.literal("\n" + lang.t("ledger.open")).withStyle(ChatFormatting.DARK_GRAY));
        return Component.literal(lang.name(br)).withStyle(Style.EMPTY.withColor(rankInk(rank)).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.CHANGE_PAGE, Integer.toString(b.pageOf("brute:" + br.id))))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover)));
    }

    private static MutableComponent link(Book b, String anchor, String label, int color) {
        return Component.literal(label).withStyle(Style.EMPTY.withColor(color)
                .withClickEvent(new ClickEvent(ClickEvent.Action.CHANGE_PAGE, Integer.toString(b.pageOf(anchor)))));
    }

    private static MutableComponent back(Book b, Lang lang) {
        return link(b, "contents", "◀ " + lang.t("ledger.contents"), LINK);
    }

    private static MutableComponent text(String s, int color) {
        return Component.literal(s).withStyle(Style.EMPTY.withColor(color));
    }

    private static int rankInk(Rank rank) {
        return switch (rank) {
            case KING -> KING;
            case BOSS -> BLOOD;
            case BRUTE -> BRUTE;
        };
    }

    private static boolean known(Brute br, UUID me) {
        Relation r = br.relations.get(me);
        return r != null && r.met;
    }

    /** A key's text, in its feminine form ({@code <key>.f}) for a Brute that is a she (the witches) when there is one. */
    private static String g(Lang lang, String key, Brute br, Object... args) {
        if (br.family == Family.WITCHES && lang.raw(key + ".f") != null) return lang.t(key + ".f", args);
        return lang.t(key, args);
    }

    /** "Mossy Ravine Pack", "Clã da Ravina Musgosa": a pack's name without its article, capitalized. */
    private static String packName(Pack pk, Lang lang) {
        return Feud.cap(lang.clan(pk).bare(lang));
    }

    /** "right here", "120 blocks northeast": how far and which way from the player. */
    private static String where(Lang lang, double fromX, double fromZ, int x, int z) {
        double dx = x - fromX, dz = z - fromZ;
        int d = (int) Math.round(Math.hypot(dx, dz));
        if (d < 24) return lang.t("ledger.where.here");
        String[] dirs = {"south", "southwest", "west", "northwest", "north", "northeast", "east", "southeast"};
        double angle = Math.toDegrees(Math.atan2(-dx, dz));
        int i = (int) Math.round(((angle % 360) + 360) % 360 / 45) % 8;
        return lang.t("ledger.where", d, lang.t("ledger.dir." + dirs[i]));
    }

    /** "Camp", "Stronghold, being built (40%)", "Ruined Camp": {@link Pack#settlementLabel} in this language. */
    private static String settlementLabel(Pack pk, boolean campsEnabled, Lang lang) {
        SettlementTier t = pk.displayTier(campsEnabled);
        if (t == SettlementTier.NONE) return "";
        boolean showRuined = campsEnabled ? pk.ruined : (pk.builtTier > 0 && (pk.builtRuined || pk.ruined));
        String title = showRuined ? lang.t("ledger.tier.ruined", lang.tier(t)) : lang.tier(t);
        if (!campsEnabled) return title;
        if (pk.works != null) {
            String what = lang.tier(SettlementTier.byLevel(pk.works.toTier));
            return lang.t(pk.works.repair ? "ledger.tier.rebuilding" : "ledger.tier.building", what, pk.works.percent());
        }
        if (pk.settling && !pk.siteSet) return lang.t("ledger.tier.moving", title);
        if (!pk.ruined && pk.builtTier < (pk.tier == null ? SettlementTier.CAMP : pk.tier).level) {
            return lang.t("ledger.tier.unbuilt", title);
        }
        return title;
    }

    /** What a Brute remembers of the player, one line. */
    private static String memory(Lang lang, Memory m, Brute br) {
        String d = m.detail();
        String cause = d.isEmpty() ? d : lang.raw("ledger.cause." + d) != null ? lang.t("ledger.cause." + d) : d;
        return switch (m.kind()) {
            case KILLED_PLAYER -> d.isEmpty() ? lang.t("ledger.memory.killed_player") : lang.t("ledger.memory.killed_player.how", cause);
            case ROSE -> lang.t("ledger.memory.rose");
            case SAW_KILLS -> lang.t("ledger.memory.saw_kills");
            case STOOD_GROUND -> lang.t("ledger.memory.stood_ground");
            case WAS_KILLED -> d.isEmpty() ? g(lang, "ledger.memory.was_killed", br) : g(lang, "ledger.memory.was_killed.how", br, cause);
            case RETURNED -> lang.t("ledger.memory.returned");
            case PLAYER_FLED -> g(lang, "ledger.memory.player_fled", br);
            case IT_FLED -> lang.t("ledger.memory.it_fled");
            case STOLE -> lang.t("ledger.memory.stole", d);
            case WRECKED_CAMP -> lang.t("ledger.memory.wrecked_camp");
            case ROBBED_WORKS -> lang.t("ledger.memory.robbed_works", new io.github.pirut.bloodfeud.feud.Msg.Term("site." + d));
            case WRECKED_WORKS -> lang.t("ledger.memory.wrecked_works", new io.github.pirut.bloodfeud.feud.Msg.Term("site." + d));
        };
    }

    /**
     * "Your iron sword": a stolen item. In English as it always read; in other languages the item's own name goes to
     * the client as it is, so the player's game names it in their language.
     */
    private static MutableComponent carried(Lang lang, ItemStack s) {
        if (!lang.portuguese()) return text(lang.t("ledger.carries.item", s.getHoverName().getString().toLowerCase(Locale.ROOT)), INK);
        return Langs.with(lang.t("ledger.carries.item", Langs.MARK), s.getHoverName()).withStyle(Style.EMPTY.withColor(INK));
    }

    private static long day(long time) {
        return time / Feud.DAY + 1;
    }

    private static String times(Lang lang, int n) {
        return n == 1 ? lang.t("ledger.times.one") : n == 2 ? lang.t("ledger.times.two") : lang.t("ledger.times.many", n);
    }

    /** Lays text out in book pages of 14 lines of 114 pixels, and remembers where each section starts. */
    static final class Book {
        final Map<String, Integer> anchors = new HashMap<>();
        private final Map<String, Integer> known;
        private final List<MutableComponent> pages = new ArrayList<>();
        private MutableComponent current;
        private int used;

        Book(Map<String, Integer> known) {
            this.known = known;
        }

        int pageOf(String anchor) {
            return known.getOrDefault(anchor, 1);
        }

        void anchor(String name) {
            if (current == null) page();
            anchors.put(name, pages.size());
        }

        void page() {
            if (pages.size() >= MAX_PAGES) return;
            if (current != null && used == 0) return; // already on a fresh page
            current = Component.empty();
            pages.add(current);
            used = 0;
        }

        /** A line (wrapped as the book wraps it, if long). */
        void line(MutableComponent c) {
            int lines = lines(c);
            if (current == null) page();
            if (used + lines > LINES) {
                if (pages.size() >= MAX_PAGES) return;
                current = Component.empty();
                pages.add(current);
                used = 0;
            }
            if (used > 0) current.append("\n");
            current.append(c);
            used += lines;
        }

        void para(MutableComponent c) {
            line(c);
        }

        /** How many rows the book needs for this text: word wrap over the page's 114 pixels, by the font's widths. */
        static int lines(Component c) {
            List<int[]> chars = new ArrayList<>();
            c.visit((style, str) -> {
                str.codePoints().forEach(cp -> chars.add(new int[]{cp, width(cp) + (style.isBold() ? 1 : 0)}));
                return java.util.Optional.empty();
            }, Style.EMPTY);
            int rows = 1, x = 0, i = 0;
            while (i < chars.size()) {
                // The next word, with the space before it
                int j = i, w = 0;
                if (chars.get(j)[0] == ' ') w += chars.get(j++)[1];
                while (j < chars.size() && chars.get(j)[0] != ' ') w += chars.get(j++)[1];
                if (x + w <= WIDTH) {
                    x += w;
                } else if (x == 0) {
                    x = w % WIDTH; // a word longer than a line breaks mid-word
                    rows += w / WIDTH;
                } else {
                    rows++;
                    x = w - (chars.get(i)[0] == ' ' ? chars.get(i)[1] : 0);
                }
                i = j;
            }
            return rows;
        }

        private static int width(int cp) {
            if (cp > 0x7F) return 9;
            if ("!',.:;i|".indexOf(cp) >= 0) return 2;
            if ("l`".indexOf(cp) >= 0) return 3;
            if (" It[]\"*{}".indexOf(cp) >= 0) return 4;
            if ("fk<>()".indexOf(cp) >= 0) return 5;
            if ("@~".indexOf(cp) >= 0) return 7;
            return 6;
        }

        void gap() {
            if (used > 0 && used < LINES - 1) line(Component.literal(""));
        }

        List<Component> pages() {
            return new ArrayList<>(pages);
        }
    }

    @SuppressWarnings("unused")
    private static Iterator<Brute> none() {
        return List.<Brute>of().iterator();
    }
}
