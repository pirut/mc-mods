package io.github.pirut.bloodfeud.game;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.pirut.bloodfeud.BloodFeud;
import io.github.pirut.bloodfeud.feud.Brute;
import io.github.pirut.bloodfeud.feud.SettlementTier;
import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Lang;
import io.github.pirut.bloodfeud.feud.Memory;
import io.github.pirut.bloodfeud.feud.Msg;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.Rank;
import io.github.pirut.bloodfeud.feud.Relation;
import io.github.pirut.bloodfeud.feud.Scar;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * {@code /bloodfeud}: the packs around you, a Brute's page, your Nemeses. Operators also get commands to make Brutes,
 * play out a night and wipe the slate. Every reply is in the language of whoever typed the command
 * ({@code cmd.} keys in {@code <code>.commands.lang}); the words typed stay English.
 */
public final class FeudCommand {
    private static final int LIST_RANGE = 3000;

    private FeudCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("bloodfeud")
                .executes(c -> packs(c.getSource()))
                .then(Commands.literal("packs").executes(c -> packs(c.getSource())))
                .then(Commands.literal("nemesis").executes(c -> nemesis(c.getSource())))
                .then(Commands.literal("ledger").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    if (Screens.open(Live.get(c.getSource().getServer()), p, "ledger", "")) return 1;
                    boolean fresh = Ledger.give(Live.get(c.getSource().getServer()), p);
                    Lang lang = Langs.of(c.getSource());
                    c.getSource().sendSuccess(() -> Component.literal(lang.t(fresh ? "cmd.ledger.given"
                            : "cmd.ledger.current")).withStyle(ChatFormatting.GRAY), false);
                    return 1;
                }))
                .then(Commands.literal("book").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    Ledger.give(Live.get(c.getSource().getServer()), p);
                    return 1;
                }))
                .then(Commands.literal("mapitem").executes(c -> {
                    FeudMap.give(Live.get(c.getSource().getServer()), c.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("map").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    if (Screens.open(Live.get(c.getSource().getServer()), p, "map", "")) return 1;
                    FeudMap.give(Live.get(c.getSource().getServer()), p);
                    Lang lang = Langs.of(c.getSource());
                    c.getSource().sendSuccess(() -> Component.literal(lang.t("cmd.map.given")).withStyle(ChatFormatting.GRAY), false);
                    return 1;
                }))
                .then(Commands.literal("brute").then(Commands.argument("name", StringArgumentType.greedyString())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(knownNames(c), b))
                        .executes(c -> page(c.getSource(), StringArgumentType.getString(c, "name")))))
                .then(Commands.literal("rise").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("family", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        java.util.Arrays.stream(Family.values()).map(Family::key), b))
                                .executes(FeudCommand::rise)))
                .then(Commands.literal("scar").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("scar", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        java.util.Arrays.stream(io.github.pirut.bloodfeud.feud.Scar.values()).map(io.github.pirut.bloodfeud.feud.Scar::key), b))
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(knownNames(c), b))
                                        .executes(FeudCommand::scar))))
                .then(Commands.literal("night").requires(s -> s.hasPermission(2)).executes(c -> {
                    Live.get(c.getSource().getServer()).runNight();
                    Lang lang = Langs.of(c.getSource());
                    c.getSource().sendSuccess(() -> Component.literal(lang.t("cmd.night")), true);
                    return 1;
                }))
                .then(Commands.literal("camp").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("upgrade").executes(FeudCommand::campUpgrade))
                        .then(Commands.literal("ruin").executes(FeudCommand::campRuin))
                        .then(Commands.argument("family", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        java.util.Arrays.stream(Family.values()).map(Family::key), b))
                                .executes(c -> campSpawn(c, SettlementTier.CAMP, false))
                                .then(Commands.argument("tier", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                                List.of("camp", "outpost", "stronghold", "town"), b))
                                        .executes(c -> campSpawn(c, null, false))
                                        .then(Commands.literal("ruined")
                                                .executes(c -> campSpawn(c, null, true))))))
                .then(Commands.literal("camps").requires(s -> s.hasPermission(2))
                        .executes(c -> campsStatus(c.getSource()))
                        .then(Commands.literal("on").executes(c -> campsToggle(c.getSource(), true)))
                        .then(Commands.literal("off").executes(c -> campsToggle(c.getSource(), false))))
                .then(Commands.literal("all").requires(s -> s.hasPermission(2)).executes(c -> all(c.getSource())))
                .then(Commands.literal("mind").executes(c -> mind(c.getSource())))
                .then(Commands.literal("strategy").requires(s -> s.hasPermission(2))
                        .executes(c -> strategyStatus(c.getSource()))
                        .then(Commands.literal("on").executes(c -> strategyToggle(c.getSource(), true)))
                        .then(Commands.literal("off").executes(c -> strategyToggle(c.getSource(), false))))
                .then(Commands.literal("forget").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("everything").executes(c -> {
                            Live.get(c.getSource().getServer()).forgetAll();
                            Lang lang = Langs.of(c.getSource());
                            c.getSource().sendSuccess(() -> Component.literal(lang.t("cmd.forget")), true);
                            return 1;
                        }))));
    }

    private static List<String> knownNames(CommandContext<CommandSourceStack> c) {
        List<String> out = new ArrayList<>();
        Live live = Live.get(c.getSource().getServer());
        ServerPlayer p = c.getSource().getPlayer();
        for (Brute b : live.feud().brutes.values()) {
            if (p == null || c.getSource().hasPermission(2) || met(b, p.getUUID())) out.add(b.name);
        }
        return out;
    }

    private static boolean met(Brute b, UUID player) {
        Relation r = b.relations.get(player);
        return r != null && r.met;
    }

    private static int packs(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer p = source.getPlayerOrException();
        Lang lang = Langs.of(p);
        Live live = Live.get(source.getServer());
        Feud f = live.feud();
        String dim = Live.dim(p.level());
        List<Pack> near = new ArrayList<>();
        int unmet = 0;
        for (Pack pk : f.packs.values()) {
            if (pk.distanceTo(dim, p.getX(), p.getZ()) > LIST_RANGE) continue;
            if (pk.met.contains(p.getUUID()) || source.hasPermission(2)) near.add(pk);
            else unmet++;
        }
        near.sort(Comparator.comparingDouble(pk -> pk.distanceTo(dim, p.getX(), p.getZ())));
        p.sendSystemMessage(Component.literal(lang.t("cmd.packs.header")).withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
        if (near.isEmpty()) {
            p.sendSystemMessage(Component.literal(lang.t(unmet == 0 ? "cmd.packs.none" : "cmd.packs.none_met"))
                    .withStyle(ChatFormatting.GRAY));
        }
        for (Pack pk : near) {
            Brute boss = f.brute(pk.boss);
            Pack top = f.top(pk);
            String tierTitle = settlement(pk, BloodFeud.config().buildCamps, lang);
            String tierNote = tierTitle.isEmpty() ? "" : " — " + tierTitle;
            MutableComponent line = Component.literal("■ ").withStyle(s -> s.withColor(DyeColor.byId(pk.color).getTextColor()))
                    .append(Component.literal(Feud.cap(lang.title(pk))).withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD))
                    .append(Component.literal(" (" + lang.family(pk.family) + tierNote + ")").withStyle(ChatFormatting.GRAY));
            p.sendSystemMessage(line);
            String leader = boss == null ? lang.t("cmd.packs.leader.none")
                    : lang.t(boss.alive ? "cmd.packs.leader" : "cmd.packs.leader.dead", lang.name(boss), boss.level);
            int brutes = f.members(pk).size() - (boss != null && boss.alive ? 1 : 0);
            int vassals = f.vassals(pk).size();
            String kneel = top != pk ? lang.t("cmd.packs.kneels", lang.clan(top)) : vassals == 0 ? ""
                    : lang.t(vassals == 1 ? "cmd.packs.rules.one" : "cmd.packs.rules.many", vassals);
            p.sendSystemMessage(Component.literal("   " + lang.t("cmd.packs.members",
                            lang.rank(vassals == 0 ? Rank.BOSS : Rank.KING), leader,
                            lang.t(brutes == 1 ? "cmd.brutes.one" : "cmd.brutes.many", brutes),
                            lang.t(pk.grunts == 1 ? "cmd.grunts.one" : "cmd.grunts.many", pk.grunts), kneel))
                    .withStyle(ChatFormatting.GRAY));
            p.sendSystemMessage(Component.literal("   " + lang.t("cmd.packs.home",
                    where(p.getX(), p.getZ(), pk.campX(), pk.campZ(), lang), pk.campX(), pk.campZ())).withStyle(ChatFormatting.DARK_GRAY));
        }
        if (unmet > 0 && !near.isEmpty()) {
            p.sendSystemMessage(Component.literal(lang.t(unmet == 1 ? "cmd.packs.unmet.one" : "cmd.packs.unmet.many", unmet))
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
        long lone = f.brutes.values().stream().filter(b -> b.alive && b.pack == null && met(b, p.getUUID())
                && b.dimension.equals(dim) && Math.hypot(b.x - p.getX(), b.z - p.getZ()) <= LIST_RANGE).count();
        if (lone > 0) p.sendSystemMessage(Component.literal(lang.t(lone == 1 ? "cmd.packs.lone.one" : "cmd.packs.lone.many", lone))
                .withStyle(ChatFormatting.DARK_GRAY));
        return near.size();
    }

    private static int nemesis(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer p = source.getPlayerOrException();
        Lang lang = Langs.of(p);
        Feud f = Live.get(source.getServer()).feud();
        List<Brute> list = new ArrayList<>();
        for (Brute b : f.brutes.values()) {
            Relation r = b.relations.get(p.getUUID());
            if (b.alive && r != null && (r.nemesis || p.getUUID().equals(b.hunting))) list.add(b);
        }
        list.sort(Comparator.comparingInt((Brute b) -> -b.level));
        p.sendSystemMessage(Component.literal(lang.t("cmd.nemesis.header")).withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD));
        if (list.isEmpty()) p.sendSystemMessage(Component.literal(lang.t("cmd.nemesis.none")).withStyle(ChatFormatting.GRAY));
        for (Brute b : list) {
            Relation r = b.relation(p.getUUID());
            String dist = b.dimension.equals(Live.dim(p.level())) ? where(p.getX(), p.getZ(), b.x, b.z, lang)
                    : lang.t("cmd.where.elsewhere");
            p.sendSystemMessage(Component.literal(lang.name(b)).withStyle(Live.rankColor(f.rank(b)))
                    .append(Component.literal(lang.t("cmd.nemesis.line", b.level, f.standing(b, lang),
                            times(r.killedPlayer, lang), dist)).withStyle(ChatFormatting.GRAY)));
        }
        return list.size();
    }

    private static int page(CommandSourceStack source, String name) {
        Live live = Live.get(source.getServer());
        Lang lang = Langs.of(source);
        Feud f = live.feud();
        Brute b = f.byName(name);
        ServerPlayer p = source.getPlayer();
        if (b == null || (p != null && !source.hasPermission(2) && !met(b, p.getUUID()))) {
            source.sendFailure(Component.literal(lang.t("cmd.page.unknown", name)));
            return 0;
        }
        Relation r = p == null ? null : b.relations.get(p.getUUID());
        Rank rank = f.rank(b);
        source.sendSystemMessage(Component.literal(lang.name(b)).withStyle(Live.rankColor(rank), ChatFormatting.BOLD));
        String state = lang.t(b.alive ? "cmd.page.alive" : b.finalDeath ? "cmd.page.dead_for_good" : "cmd.page.dead");
        String back = b.timesReturned > 0 ? lang.t("cmd.page.came_back", times(b.timesReturned, lang)) : "";
        source.sendSystemMessage(Component.literal(lang.t("cmd.page.line", b.level, f.standing(b, lang),
                        lang.family(b.family), typeName(b.entityType), state + back))
                .withStyle(ChatFormatting.GRAY));
        source.sendSystemMessage(Live.knownLine(b, source.hasPermission(2) && r == null ? allKnown(b) : r, lang));
        if (r != null) {
            String s = lang.t("cmd.page.kills", times(r.killedPlayer, lang), times(r.killedByPlayer, lang));
            if (r.nemesis) s = lang.t("cmd.page.nemesis", s);
            source.sendSystemMessage(Component.literal(s).withStyle(r.nemesis ? ChatFormatting.RED : ChatFormatting.GRAY));
            int shown = 0;
            for (Iterator<Memory> it = r.memories.descendingIterator(); it.hasNext() && shown < 4; shown++) {
                source.sendSystemMessage(Component.literal("  - " + memory(it.next(), lang)).withStyle(ChatFormatting.DARK_GRAY));
            }
        }
        return 1;
    }

    /** "1 time", "3 times"; "1 vez", "3 vezes". */
    private static String times(int n, Lang lang) {
        return lang.t(n == 1 ? "cmd.times.one" : "cmd.times.many", n);
    }

    private static Relation allKnown(Brute b) {
        Relation r = new Relation();
        r.known.addAll(b.traits);
        return r;
    }

    /** A memory in English, as it always read. */
    static String memory(Memory m) {
        return memory(m, Lang.english());
    }

    /** "It killed you (arrow).", "Matou-te (flecha).": one thing a Brute remembers about you. */
    static String memory(Memory m, Lang lang) {
        String d = m.detail();
        return switch (m.kind()) {
            case KILLED_PLAYER -> d.isEmpty() ? lang.t("cmd.memory.killed_player") : lang.t("cmd.memory.killed_player.how", cause(d, lang));
            case ROSE -> lang.t("cmd.memory.rose");
            case SAW_KILLS -> lang.t("cmd.memory.saw_kills");
            case STOOD_GROUND -> lang.t("cmd.memory.stood_ground");
            case WAS_KILLED -> d.isEmpty() ? lang.t("cmd.memory.was_killed") : lang.t("cmd.memory.was_killed.how", cause(d, lang));
            case RETURNED -> lang.t("cmd.memory.returned");
            case PLAYER_FLED -> lang.t("cmd.memory.player_fled");
            case IT_FLED -> lang.t("cmd.memory.it_fled");
            case STOLE -> lang.t("cmd.memory.stole", d);
            case WRECKED_CAMP -> lang.t("cmd.memory.wrecked_camp");
            case ROBBED_WORKS -> lang.t("cmd.memory.robbed_works", new io.github.pirut.bloodfeud.feud.Msg.Term("site." + d));
            case WRECKED_WORKS -> lang.t("cmd.memory.wrecked_works", new io.github.pirut.bloodfeud.feud.Msg.Term("site." + d));
        };
    }

    /** A death cause's key ("arrow") in this language; anything else stays as it was saved. */
    private static String cause(String key, Lang lang) {
        String t = lang.raw("cmd.cause." + key);
        return t != null ? t : key;
    }

    private static String families(Lang lang) {
        return lang.t("cmd.families", String.join(", ", java.util.Arrays.stream(Family.values()).map(Family::key).toList()));
    }

    private static int rise(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Lang lang = Langs.of(c.getSource());
        Family family = Family.byKey(StringArgumentType.getString(c, "family"));
        if (family == null) {
            c.getSource().sendFailure(Component.literal(families(lang)));
            return 0;
        }
        Brute b = Live.get(c.getSource().getServer()).makeBrute(p, family);
        c.getSource().sendSuccess(() -> Component.literal(lang.t("cmd.rise", lang.name(b))), true);
        return 1;
    }

    /** Ops only: gives a Brute a scar, as if it had come back from that death. */
    private static int scar(CommandContext<CommandSourceStack> c) {
        Lang lang = Langs.of(c.getSource());
        io.github.pirut.bloodfeud.feud.Scar scar = io.github.pirut.bloodfeud.feud.Scar.byKey(StringArgumentType.getString(c, "scar"));
        Live live = Live.get(c.getSource().getServer());
        Brute b = live.feud().byName(StringArgumentType.getString(c, "name"));
        if (scar == null || b == null) {
            c.getSource().sendFailure(Component.literal(scar == null ? lang.t("cmd.scars", String.join(", ",
                    java.util.Arrays.stream(io.github.pirut.bloodfeud.feud.Scar.values()).map(io.github.pirut.bloodfeud.feud.Scar::key).toList()))
                    : lang.t("cmd.scar.no_brute")));
            return 0;
        }
        live.scar(b, scar);
        c.getSource().sendSuccess(() -> Component.literal(lang.t("cmd.scar.done", lang.name(b), scar.key())), true);
        return 1;
    }

    private static int campSpawn(CommandContext<CommandSourceStack> c, SettlementTier fixedTier, boolean ruined) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Lang lang = Langs.of(c.getSource());
        Family family = Family.byKey(StringArgumentType.getString(c, "family"));
        if (family == null) {
            c.getSource().sendFailure(Component.literal(families(lang)));
            return 0;
        }
        SettlementTier tier = fixedTier;
        if (tier == null) {
            tier = SettlementTier.byKey(StringArgumentType.getString(c, "tier"));
            if (tier == null || tier == SettlementTier.NONE) {
                c.getSource().sendFailure(Component.literal(lang.t("cmd.tiers")));
                return 0;
            }
        }
        SettlementTier chosen = tier;
        String label = tierTitle(chosen, ruined, lang);
        UUID playerId = p.getUUID();
        net.minecraft.server.MinecraftServer srv = c.getSource().getServer();
        Pack pack = Live.get(srv).spawnCommandCamp(p, family, chosen, ruined, built -> {
            ServerPlayer online = srv.getPlayerList().getPlayer(playerId);
            if (online != null) {
                Lang l = Langs.of(online);
                online.sendSystemMessage(Component.literal(l.t("cmd.camp.ready", l.clan(built), tierTitle(chosen, ruined, l),
                        built.campX(), built.siteY, built.campZ())).withStyle(ChatFormatting.GOLD));
            }
        });
        if (pack == null) {
            c.getSource().sendFailure(Component.literal(lang.t("cmd.camp.no_ground", withArticle(chosen, ruined, lang))));
            return 0;
        }
        c.getSource().sendSuccess(() -> Component.literal(lang.t("cmd.camp.building", lang.clan(pack), label,
                lang.family(family), pack.campX(), pack.siteY, pack.campZ())), true);
        campsOffNote(c.getSource(), lang);
        return 1;
    }

    private static void campsOffNote(CommandSourceStack source, Lang lang) {
        if (!BloodFeud.config().buildCamps) {
            source.sendSystemMessage(Component.literal(lang.t("cmd.camps.off_note")).withStyle(ChatFormatting.GRAY));
        }
    }

    private static int campUpgrade(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Lang lang = Langs.of(c.getSource());
        UUID playerId = p.getUUID();
        net.minecraft.server.MinecraftServer srv = c.getSource().getServer();
        Live.UpgradeResult res = Live.get(srv).upgradeNearestCamp(p, built -> {
            ServerPlayer online = srv.getPlayerList().getPlayer(playerId);
            if (online != null) {
                Lang l = Langs.of(online);
                online.sendSystemMessage(Component.literal(l.t("cmd.camp.upgraded", l.clan(built),
                        withArticle(built.tier, false, l))).withStyle(ChatFormatting.GOLD));
            }
        });
        if (!res.ok()) {
            c.getSource().sendFailure(Component.literal(res.error()));
            return 0;
        }
        c.getSource().sendSuccess(() -> Component.literal(lang.t("cmd.camp.upgrading", lang.clan(res.pack()),
                withArticle(res.target(), false, lang), res.pack().campX(), res.pack().siteY, res.pack().campZ())), true);
        boolean zones = !res.skippedZones().isEmpty(), columns = res.skippedRingColumns() > 0;
        if (zones || columns) {
            String list = String.join(", ", res.skippedZones());
            String note = zones && columns ? lang.t("cmd.camp.skipped.both", list, res.skippedRingColumns())
                    : zones ? lang.t("cmd.camp.skipped.zones", list) : lang.t("cmd.camp.skipped.columns", res.skippedRingColumns());
            c.getSource().sendSystemMessage(Component.literal(note).withStyle(ChatFormatting.YELLOW));
        }
        campsOffNote(c.getSource(), lang);
        return 1;
    }

    private static int campRuin(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Lang lang = Langs.of(c.getSource());
        UUID playerId = p.getUUID();
        net.minecraft.server.MinecraftServer srv = c.getSource().getServer();
        Live.UpgradeResult res = Live.get(srv).ruinNearestCamp(p, built -> {
            ServerPlayer online = srv.getPlayerList().getPlayer(playerId);
            if (online != null) {
                Lang l = Langs.of(online);
                online.sendSystemMessage(Component.literal(l.t("cmd.camp.ruined", l.clan(built),
                        new Msg.Term("tier." + resLabel(built)))).withStyle(ChatFormatting.GRAY));
            }
        });
        if (!res.ok()) {
            c.getSource().sendFailure(Component.literal(res.error()));
            return 0;
        }
        c.getSource().sendSuccess(() -> Component.literal(lang.t("cmd.camp.ruining", lang.clan(res.pack()),
                tierTitle(res.target(), true, lang), res.pack().campX(), res.pack().siteY, res.pack().campZ())), true);
        campsOffNote(c.getSource(), lang);
        return 1;
    }

    private static String resLabel(Pack pack) {
        SettlementTier t = pack.builtTier > 0 ? SettlementTier.byLevel(pack.builtTier)
                : (pack.tier == null ? SettlementTier.CAMP : pack.tier);
        return t.key;
    }

    /** The nearest pack you know: what it is thinking, and why (the strategic layer's explanation). */
    private static int mind(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer p = source.getPlayerOrException();
        Lang lang = Langs.of(p);
        Feud f = Live.get(source.getServer()).feud();
        if (f.strategist == null) {
            source.sendFailure(Component.literal(lang.t("cmd.mind.off")));
            return 0;
        }
        String dim = Live.dim(p.level());
        Pack best = null;
        for (Pack pk : f.packs.values()) {
            if (pk.distanceTo(dim, p.getX(), p.getZ()) > LIST_RANGE) continue;
            if (!pk.met.contains(p.getUUID()) && !source.hasPermission(2)) continue;
            if (best == null || pk.distanceTo(dim, p.getX(), p.getZ()) < best.distanceTo(dim, p.getX(), p.getZ())) best = pk;
        }
        if (best == null) {
            source.sendFailure(Component.literal(lang.t("cmd.mind.none")));
            return 0;
        }
        int color = DyeColor.byId(best.color).getTextColor();
        p.sendSystemMessage(Component.literal("☠ " + Feud.cap(lang.title(best))).withStyle(s -> s.withColor(color).withBold(true)));
        for (String line : io.github.pirut.bloodfeud.feud.strategy.Report.of(f, best, p.getUUID(), lang)) {
            p.sendSystemMessage(Component.literal("   " + line).withStyle(ChatFormatting.GRAY));
        }
        if (source.hasPermission(2)) {
            for (io.github.pirut.bloodfeud.feud.strategy.Strategist.Decision d : f.lastDecisions) {
                if (d.pack().equals(best.id)) p.sendSystemMessage(Component.literal("   [" + d.action() + "] " + d.factors()).withStyle(ChatFormatting.DARK_GRAY));
            }
        }
        return 1;
    }

    private static int strategyStatus(CommandSourceStack source) {
        Lang lang = Langs.of(source);
        Feud f = Live.get(source.getServer()).feud();
        boolean on = BloodFeud.config().strategy;
        String key = on && BloodFeud.config().strategyAsync ? "cmd.strategy.status.async" : "cmd.strategy.status";
        source.sendSuccess(() -> Component.literal(lang.t(key, lang.t(on ? "cmd.strategy.on" : "cmd.strategy.off"),
                f.strategyStats, f.staleDecisions, f.splits.size(), on ? "off" : "on")), false);
        return on ? 1 : 0;
    }

    private static int strategyToggle(CommandSourceStack source, boolean enabled) {
        BloodFeud.setStrategy(enabled);
        Lang lang = Langs.of(source);
        source.sendSuccess(() -> Component.literal(lang.t("cmd.strategy.now",
                lang.t(enabled ? "cmd.strategy.on" : "cmd.strategy.off"))), true);
        return 1;
    }

    private static int campsStatus(CommandSourceStack source) {
        Lang lang = Langs.of(source);
        boolean on = BloodFeud.config().buildCamps;
        source.sendSuccess(() -> Component.literal(lang.t("cmd.camps.status",
                lang.t(on ? "cmd.camps.enabled" : "cmd.camps.disabled"), on, on ? "off" : "on")), false);
        return on ? 1 : 0;
    }

    private static int campsToggle(CommandSourceStack source, boolean enabled) {
        BloodFeud.setBuildCamps(enabled);
        Lang lang = Langs.of(source);
        source.sendSuccess(() -> Component.literal(lang.t(enabled ? "cmd.camps.now" : "cmd.camps.now.cancelled",
                lang.t(enabled ? "cmd.camps.enabled" : "cmd.camps.disabled"))), true);
        return 1;
    }

    private static int all(CommandSourceStack source) {
        Lang lang = Langs.of(source);
        Feud f = Live.get(source.getServer()).feud();
        boolean campsOn = BloodFeud.config().buildCamps;
        source.sendSystemMessage(Component.literal(lang.t("cmd.all.header", f.packs.size(), f.brutes.size(),
                f.brutes.values().stream().filter(b -> b.alive).count())).withStyle(ChatFormatting.GOLD));
        for (Pack pk : f.packs.values()) {
            Brute boss = f.brute(pk.boss);
            String tierTitle = settlement(pk, campsOn, lang);
            String tierPart = tierTitle.isEmpty() ? "" : " " + lang.t(pk.builtTier > 0 ? "cmd.all.tier.built" : "cmd.all.tier", tierTitle);
            source.sendSystemMessage(Component.literal(lang.t("cmd.all.pack", lang.clan(pk), pk.family.key(), tierPart,
                            pk.dimension, pk.campX(), pk.campZ(), boss == null ? "?" : lang.t("cmd.all.boss", lang.name(boss), boss.level),
                            f.members(pk).size(), pk.grunts, pk.liege != null ? lang.t("cmd.all.vassal") : ""))
                    .withStyle(ChatFormatting.GRAY));
        }
        return f.packs.size();
    }

    /** Where something is from you, in English, as it always read. */
    static String where(double fromX, double fromZ, int x, int z) {
        return where(fromX, fromZ, x, z, Lang.english());
    }

    /** "right here", "120 blocks southwest"; "mesmo aqui", "a 120 blocos a sudoeste". */
    static String where(double fromX, double fromZ, int x, int z, Lang lang) {
        double dx = x - fromX, dz = z - fromZ;
        int d = (int) Math.round(Math.hypot(dx, dz));
        if (d < 24) return lang.t("cmd.where.here");
        String[] dirs = {"south", "southwest", "west", "northwest", "north", "northeast", "east", "southeast"};
        double angle = Math.toDegrees(Math.atan2(-dx, dz));
        int i = (int) Math.round(((angle % 360) + 360) % 360 / 45) % 8;
        return lang.t("cmd.where.away", d, lang.t("cmd.dir." + dirs[i]));
    }

    private static String typeName(String type) {
        String t = type.contains(":") ? type.substring(type.indexOf(':') + 1) : type;
        return t.replace('_', ' ');
    }

    /** "Camp", "Ruined Camp"; "Acampamento", "Acampamento em Ruínas". */
    private static String tierTitle(SettlementTier t, boolean ruined, Lang lang) {
        if (t == SettlementTier.NONE || !ruined) return lang.tier(t);
        return lang.t("cmd.tier.ruined", lang.tier(t));
    }

    /** "a Camp", "an Outpost"; "um Acampamento", "uma Fortaleza". */
    private static String withArticle(SettlementTier t, boolean ruined, Lang lang) {
        String word = tierTitle(t, ruined, lang);
        if (word.isEmpty()) return "";
        if (lang.portuguese()) {
            boolean feminine = new Msg.Term("tier." + t.key).gender(lang) == 'f';
            return (feminine ? "uma " : "um ") + word;
        }
        char c = Character.toLowerCase(word.charAt(0));
        return ("aeiou".indexOf(c) >= 0 ? "an " : "a ") + word;
    }

    /**
     * The settlement as a player would find it ("Stronghold, being built (40%)"): {@link Pack#settlementLabel} in this
     * language.
     */
    private static String settlement(Pack pk, boolean campsOn, Lang lang) {
        if (!lang.portuguese()) return pk.settlementLabel(campsOn);
        SettlementTier t = pk.displayTier(campsOn);
        if (t == SettlementTier.NONE) return "";
        boolean showRuined = campsOn ? pk.ruined : (pk.builtTier > 0 && (pk.builtRuined || pk.ruined));
        String title = tierTitle(t, showRuined, lang);
        if (!campsOn) return title;
        if (pk.works != null) {
            return lang.t(pk.works.repair ? "cmd.settlement.rebuilding" : "cmd.settlement.building",
                    tierTitle(SettlementTier.byLevel(pk.works.toTier), false, lang), pk.works.percent());
        }
        if (pk.settling && !pk.siteSet) return lang.t("cmd.settlement.moving", title);
        if (!pk.ruined && pk.builtTier < (pk.tier == null ? SettlementTier.CAMP : pk.tier).level) {
            return lang.t("cmd.settlement.unbuilt", title);
        }
        return title;
    }
}
