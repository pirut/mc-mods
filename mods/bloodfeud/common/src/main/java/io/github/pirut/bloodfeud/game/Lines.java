package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.feud.Brute;
import io.github.pirut.bloodfeud.feud.DeathCause;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Memory;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.Rank;
import io.github.pirut.bloodfeud.feud.Relation;
import io.github.pirut.bloodfeud.feud.Scar;
import io.github.pirut.bloodfeud.feud.Talk;
import io.github.pirut.bloodfeud.feud.Lang;
import io.github.pirut.bloodfeud.feud.Msg;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What Brutes say: lines from {@code lines.txt}, picked by what the Brute remembers about this player and filled in
 * with the details (the place, the item, the days, the scar), never the same line twice in a row of 48.
 */
public final class Lines {
    private Lines() {
    }

    /** The first thing it says when it finds a player. */
    public static Component greet(Live live, ServerPlayer p, Brute b, Relation rel, Rank rank, boolean hunted) {
        Memory last = rel == null ? null : rel.last();
        List<String> sections = new ArrayList<>();
        if (hunted && rel != null && rel.nemesis) {
            sections.add("greet.hunted");
        } else if (last != null) {
            switch (last.kind()) {
                case RETURNED, WAS_KILLED -> {
                    sections.add("returned." + DeathCause.byKey(lastCause(rel)).key());
                    sections.add("returned.any");
                }
                case KILLED_PLAYER, ROSE -> sections.add(rel.killedPlayer >= 3 ? "greet.killed_you_often" : "greet.killed_you");
                case PLAYER_FLED -> sections.add("greet.fled");
                case IT_FLED -> sections.add("greet.it_fled");
                case STOLE -> sections.add("greet.stole");
                case SAW_KILLS -> sections.add("greet.saw_kills");
                case STOOD_GROUND -> sections.add("greet.stood_ground");
                case WRECKED_CAMP -> sections.add("greet.wrecked_camp");
                case ROBBED_WORKS -> sections.add("greet.robbed_works");
                case WRECKED_WORKS -> sections.add("greet.wrecked_works");
            }
        }
        if (sections.isEmpty()) {
            sections.add("greet." + rank.name().toLowerCase(Locale.ROOT));
            sections.add("greet." + b.family.name().toLowerCase(Locale.ROOT));
        } else if (live.random.nextInt(4) == 0) {
            // Now and then it talks like what it is instead of about what happened.
            sections.add(live.random.nextBoolean() ? "greet." + b.family.name().toLowerCase(Locale.ROOT)
                    : "greet." + rank.name().toLowerCase(Locale.ROOT));
        }
        return say(live, p, b, sections.toArray(String[]::new));
    }

    public static Component killedPlayer(Live live, ServerPlayer p, Brute b, int times) {
        return times >= 3 && live.random.nextInt(3) > 0 ? say(live, p, b, "killed_player.often")
                : say(live, p, b, "killed_player");
    }

    public static Component falling(Live live, ServerPlayer p, Brute b, boolean forGood) {
        return say(live, p, b, forGood ? "falling.final" : "falling");
    }

    public static Component rose(Live live, ServerPlayer p, Brute b, boolean killedYou) {
        return say(live, p, b, killedYou ? "rose.killed_you" : "rose.stood");
    }

    public static Component flee(Live live, ServerPlayer p, Brute b) {
        return say(live, p, b, "flee");
    }

    public static Component driveOff(Live live, ServerPlayer p, Brute b) {
        return say(live, p, b, "drive_off");
    }

    public static Component stole(Live live, ServerPlayer p, Brute b, ItemStack item) {
        Lang lang = Langs.of(p);
        Map<String, String> w = words(live, p, b, lang);
        w.put("item", itemWord(item, lang));
        return line(Talk.book(lang).line(live.random, b.id, w, "stole"), lang.t("line.fallback.stole"), p, item);
    }

    /** When it gets badly hurt. */
    public static Component hurt(Live live, ServerPlayer p, Brute b) {
        return say(live, p, b, "hurt");
    }

    /** When the player it's fighting is nearly dead. */
    public static Component winning(Live live, ServerPlayer p, Brute b) {
        return say(live, p, b, "winning");
    }

    private static Component say(Live live, ServerPlayer p, Brute b, String... sections) {
        Lang lang = Langs.of(p);
        return line(Talk.book(lang).line(live.random, b.id, words(live, p, b, lang), sections), "...", p,
                p == null ? ItemStack.EMPTY : p.getMainHandItem());
    }

    /**
     * Marks where an item's name goes in a Portuguese line: the server knows item names only in English, so the name
     * is sent as the game's own translatable name and the player's game shows it in Portuguese.
     */
    private static final String ITEM = "\u0007";

    private static String itemWord(ItemStack item, Lang lang) {
        if (item == null || item.isEmpty()) return null;
        String name = item.getHoverName().getString();
        if (item.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME)) return name;
        return lang.portuguese() ? ITEM : name.toLowerCase(Locale.ROOT);
    }

    /** A filled line as chat text, the item's name (if marked) as the player's game names it. */
    private static Component line(String line, String fallback, ServerPlayer p, ItemStack item) {
        String text = line == null ? fallback : line;
        if (!text.contains(ITEM)) return Component.literal(text);
        MutableComponent out = Component.empty();
        String[] parts = text.split(ITEM, -1);
        for (int i = 0; i < parts.length; i++) {
            if (!parts[i].isEmpty()) out.append(Component.literal(parts[i]));
            if (i < parts.length - 1) out.append(Component.translatable(item.getDescriptionId()));
        }
        return out;
    }

    /** Everything a line might bring up, for this Brute and this player. Blanks with nothing to say are left out. */
    static Map<String, String> words(Live live, ServerPlayer p, Brute b) {
        return words(live, p, b, Lang.english());
    }

    /**
     * In Portuguese a blank also comes joined to a preposition ({@code {pack_de}} "do Clã da Ravina Musgosa",
     * {@code {home_em}} "na Ravina Musgosa"), and kin, numbers, days and scars agree the Portuguese way.
     */
    static Map<String, String> words(Live live, ServerPlayer p, Brute b, Lang lang) {
        Map<String, String> w = new HashMap<>();
        w.put("name", b.name);
        Msg.Term kin = new Msg.Term("kin." + b.family.key());
        w.put("kin", kin.with(lang, null));
        if (lang.portuguese()) {
            w.put("kin_de", kin.with(lang, "de"));
            w.put("kin_a", kin.with(lang, "a"));
        }
        Feud f = live.data().feud;
        Pack pack = f.packOf(b);
        if (pack != null) {
            Lang.Noun clan = lang.clan(pack);
            Msg.Place home = new Msg.Place(pack.place);
            w.put("pack", clan.with(lang, null));
            w.put("home", home.with(lang, null));
            if (lang.portuguese()) {
                for (String prep : new String[]{"de", "a", "em", "por"}) {
                    w.put("pack_" + prep, clan.with(lang, prep));
                    w.put("home_" + prep, home.with(lang, prep));
                }
            }
            Pack top = f.top(pack);
            Brute king = top == pack ? null : f.brute(top.boss);
            if (king != null && king.alive) w.put("king", king.name);
        }
        if (!b.scars.isEmpty()) {
            String scar = lang.raw("scar.left." + b.scars.get(b.scars.size() - 1).key());
            if (scar != null) w.put("scar", scar.contains("|") ? scar.split("\\|")[b.family == io.github.pirut.bloodfeud.feud.Family.WITCHES ? 1 : 0] : scar);
        }
        if (p == null) return w;
        w.put("player", p.getName().getString());
        String weapon = itemWord(p.getMainHandItem(), lang);
        if (weapon != null) w.put("weapon", weapon);
        Relation rel = b.relations.get(p.getUUID());
        if (rel != null) {
            if (rel.killedPlayer > 0) w.put("times", lang.portuguese() ? countF(rel.killedPlayer) : Talk.count(rel.killedPlayer));
            Memory last = rel.last();
            if (last != null) {
                long d = (live.now() - last.time()) / Feud.DAY;
                String days = lang.portuguese() ? daysPt(d) : Talk.days(d);
                if (days != null) w.put("days", days);
            }
            // a stolen item's name was kept in English: in another language, lines that bring it up wait for a new theft
            if (!lang.portuguese()) {
                for (Iterator<Memory> it = rel.memories.descendingIterator(); it.hasNext(); ) {
                    Memory m = it.next();
                    if (m.kind() == Memory.Kind.STOLE && !m.detail().isEmpty()) {
                        w.put("item", m.detail());
                        break;
                    }
                }
            }
        }
        return w;
    }

    private static final String[] SMALL_F = {"nenhuma", "uma", "duas", "três", "quatro", "cinco", "seis", "sete", "oito",
            "nove", "dez", "onze", "doze"};
    private static final String[] SMALL_M = {"nenhum", "um", "dois", "três", "quatro", "cinco", "seis", "sete", "oito",
            "nove", "dez", "onze", "doze"};

    /** "duas", "três": for "vezes". */
    static String countF(int n) {
        return n >= 0 && n < SMALL_F.length ? SMALL_F[n] : Integer.toString(n);
    }

    /** "um dia", "três dias", "muito tempo". */
    static String daysPt(long days) {
        if (days <= 0) return null;
        if (days == 1) return "um dia";
        if (days > 60) return "muito tempo";
        return (days < SMALL_M.length ? SMALL_M[(int) days] : Long.toString(days)) + " dias";
    }

    private static String lastCause(Relation rel) {
        for (Iterator<Memory> it = rel.memories.descendingIterator(); it.hasNext(); ) {
            Memory m = it.next();
            if (m.kind() == Memory.Kind.WAS_KILLED) return m.detail();
        }
        return "";
    }
}
