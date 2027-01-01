package io.github.pirut.clamorworks.team;

import io.github.pirut.clamorworks.core.team.Purse;
import io.github.pirut.clamorworks.core.team.TeamBook;
import io.github.pirut.clamorworks.core.team.TeamBook.Said;
import io.github.pirut.clamorworks.core.team.TeamBook.Team;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** What a player does about teams, from the board or by command: done in the {@link TeamBook}, and told to all whom it concerns. Server thread only. */
final class TeamWork {
    /** All there is to do. {@code arg} is a name for a team or a person, a dye's number for PAINT. */
    enum Act { FOUND, RENAME, PAINT, INVITE, REFUSE, ADMIT, ASK, JOIN, DECLINE, LEAVE, DISMISS, LEAD, DISBAND }

    /** Those that others get a line about. */
    private static final Set<Act> TELLS = EnumSet.of(Act.FOUND, Act.RENAME, Act.INVITE, Act.REFUSE, Act.ADMIT, Act.ASK, Act.JOIN, Act.LEAVE, Act.DISMISS, Act.LEAD, Act.DISBAND);

    /** How often one player may do what. Kept when they leave, or that would be the way round it. */
    static final class Limits {
        private static final Map<UUID, Limits> ALL = new HashMap<>();

        /** Messages of their client: to do something, and to be shown the page. Nobody clicks that fast. */
        final Purse act = new Purse(12, 8), page = new Purse(4, 10);
        /** Things others are told: ten invitations in a row, then one every ten seconds. Teams founded, which everybody hears of: two, then one in five minutes. */
        final Purse tell = new Purse(10, 200), found = new Purse(2, 6000);

        static Limits of(ServerPlayer player) {
            return ALL.computeIfAbsent(player.getUUID(), id -> new Limits());
        }

        /** Forgets those that haven't done anything for long enough. */
        static void tidy(long now) {
            ALL.values().removeIf(l -> l.act.full(now) && l.page.full(now) && l.tell.full(now) && l.found.full(now));
        }

        static void clear() {
            ALL.clear();
        }
    }

    /** What came of it, for whoever did it. */
    record Answer(boolean ok, Component text) {}

    static Answer act(ServerPlayer player, Act act, String arg) {
        MinecraftServer server = player.server;
        TeamData data = TeamData.of(server);
        TeamBook book = data.book;
        data.meet(player);
        int me = book.player(player.getUUID(), player.getGameProfile().getName());
        Team mine = book.team(book.teamOf(me));
        boolean person = switch (act) {
            case INVITE, REFUSE, ADMIT, DISMISS, LEAD -> true;
            default -> false;
        };
        boolean other = act == Act.ASK || act == Act.JOIN || act == Act.DECLINE;
        int who = person ? book.named(arg) : 0;
        Team team = other ? book.byName(arg) : mine;
        if (person && who == 0) return no(server, Said.NO_PLAYER, arg, null);
        if (other && team == null) return no(server, Said.NO_TEAM, arg, null);
        // What others are told of can't be done without end, by the page or by command
        long now = server.getTickCount(), wait = Math.max(act == Act.FOUND ? Limits.of(player).found.until(now) : 0, TELLS.contains(act) ? Limits.of(player).tell.until(now) : 0);
        if (wait > 0) return new Answer(false, Txt.of("team.wait", "Not so fast. Again in %s seconds", (wait + 19) / 20));
        Said said = switch (act) {
            case FOUND -> book.found(me, arg, colour(book));
            case RENAME -> book.rename(me, arg);
            case PAINT -> book.paint(me, number(arg));
            case INVITE -> book.invite(me, who);
            case REFUSE -> book.refuse(me, who);
            case ADMIT -> book.admit(me, who);
            case ASK -> book.ask(me, team.id);
            case JOIN -> book.join(me, team.id);
            case DECLINE -> book.decline(me, team.id);
            case LEAVE -> book.leave(me);
            case DISMISS -> book.dismiss(me, who);
            case LEAD -> book.handOver(me, who);
            case DISBAND -> book.disband(me);
        };
        if (said != Said.OK) return no(server, said, arg, team);
        if (act == Act.FOUND) Limits.of(player).found.take(now);
        if (TELLS.contains(act)) Limits.of(player).tell.take(now);
        data.keep();
        Component my = Component.literal(book.name(me)), them = Component.literal(book.name(who)), name = Teams.name(act == Act.FOUND ? book.team(book.teamOf(me)) : team);
        return new Answer(true, switch (act) {
            case FOUND -> {
                everybody(server, Txt.of("team.founded", "%s has founded a team: %s", my, name));
                yield Txt.of("team.you_founded", "%s is yours. What you have built goes with you; research starts anew", name);
            }
            case RENAME -> {
                members(server, team, me, Txt.of("team.renamed", "The team is called %s now", name));
                yield Txt.of("team.renamed", "The team is called %s now", name);
            }
            case PAINT -> Txt.of("team.painted", "%s has a new colour", name);
            case INVITE -> {
                // Somebody who had asked already is in
                if (book.teamOf(who) == team.id) yield joined(server, team, who);
                tell(server, who, Txt.of("team.invited", "%s invites you to %s", my, name).append(" ").append(button(Txt.of("team.join", "Join"), "join " + team.name(), ChatFormatting.GREEN))
                        .append(" ").append(button(Txt.of("team.no", "No"), "decline " + team.name(), ChatFormatting.RED)));
                yield Txt.of("team.you_invited", "%s is invited", them);
            }
            case REFUSE -> {
                tell(server, who, Txt.of("team.refused", "%s: not now", name));
                yield Txt.of("team.you_refused", "%s is not let in", them);
            }
            case ADMIT -> joined(server, team, who);
            case ASK -> {
                if (book.teamOf(me) == team.id) yield joined(server, team, me);
                Component ask = Txt.of("team.asks", "%s asks to join %s", my, name).append(" ").append(button(Txt.of("team.let_in", "Let in"), "accept " + book.name(me), ChatFormatting.GREEN))
                        .append(" ").append(button(Txt.of("team.no", "No"), "refuse " + book.name(me), ChatFormatting.RED));
                members(server, team, me, ask);
                yield Txt.of("team.you_asked", "%s has been asked", name);
            }
            case JOIN -> joined(server, team, me);
            case DECLINE -> Txt.of("team.you_declined", "You are not joining %s", name);
            case LEAVE -> {
                if (!team.members().isEmpty()) members(server, team, 0, Txt.of("team.left", "%s has left the team", my));
                yield team.members().isEmpty() ? Txt.of("team.ended", "%s is no more", name) : Txt.of("team.you_left", "You have left %s, and taken along what you have built", name);
            }
            case DISMISS -> {
                tell(server, who, Txt.of("team.put_out", "You are no longer with %s", name));
                members(server, team, me, Txt.of("team.left", "%s has left the team", them));
                yield Txt.of("team.left", "%s has left the team", them);
            }
            case LEAD -> {
                members(server, team, me, Txt.of("team.leads", "%s leads %s now", them, name));
                yield Txt.of("team.leads", "%s leads %s now", them, name);
            }
            case DISBAND -> {
                for (int p : team.members()) if (p != me) tell(server, p, Txt.of("team.ended", "%s is no more", name));
                yield Txt.of("team.ended", "%s is no more", name);
            }
        });
    }

    private static Component joined(MinecraftServer server, Team team, int who) {
        Component said = Txt.of("team.joined", "%s is with %s now, and so is all they have built", Component.literal(TeamData.of(server).book.name(who)), Teams.name(team));
        members(server, team, 0, said);
        return said;
    }

    /** The first dye no team has yet, the bright ones first. */
    private static int colour(TeamBook book) {
        int[] order = {11, 14, 13, 4, 1, 9, 10, 2, 6, 5, 3, 12, 0, 8, 7, 15};
        for (int c : order) if (book.teams().stream().noneMatch(t -> t.color() == c)) return c;
        return order[0];
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static MutableComponent button(Component text, String does, ChatFormatting color) {
        return Component.literal("[").append(text).append("]").withStyle(s -> s.withColor(color).withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/clamorworks team " + does))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("/clamorworks team " + does))));
    }

    private static void tell(MinecraftServer server, int who, Component text) {
        UUID id = TeamData.of(server).book.id(who);
        ServerPlayer p = id == null ? null : server.getPlayerList().getPlayer(id);
        if (p != null) p.sendSystemMessage(text);
    }

    private static void members(MinecraftServer server, Team team, int but, Component text) {
        for (int p : team.members()) if (p != but) tell(server, p, text);
    }

    private static void everybody(MinecraftServer server, Component text) {
        List<ServerPlayer> all = server.getPlayerList().getPlayers();
        // Nobody else there to be told
        if (all.size() > 1) for (ServerPlayer p : all) p.sendSystemMessage(text);
    }

    private static Answer no(MinecraftServer server, Said said, String arg, @Nullable Team team) {
        return new Answer(false, why(said, arg, team));
    }

    /** Why nothing came of it. */
    static Component why(Said said, String arg, @Nullable Team team) {
        return switch (said) {
            case OK -> Component.empty();
            case NO_TEAM -> Txt.of("team.no_team", "There is no team called %s", arg);
            case NO_PLAYER -> Txt.of("team.no_player", "Nobody called %s has been here", arg);
            case BAD_NAME -> Txt.of("team.bad_name", "A name has 1 to %s letters, and \"Everyone\" is taken", TeamBook.LONGEST_NAME);
            case NAME_TAKEN -> Txt.of("team.name_taken", "There is a team called that already");
            case IN_A_TEAM -> Txt.of("team.in_a_team", "One team at a time: the old one has to be left first");
            case IN_NO_TEAM -> Txt.of("team.in_no_team", "You are in no team");
            case NOT_A_MEMBER -> Txt.of("team.not_a_member", "%s is not in the team", arg);
            case ONLY_LEADER -> Txt.of("team.only_leader", "Only whoever leads the team can do that");
            case NOT_INVITED -> Txt.of("team.not_invited", "%s has not invited you. Ask to be let in", Teams.name(team));
            case NOT_ASKED -> Txt.of("team.not_asked", "Nobody has asked");
            case ALREADY -> Txt.of("team.already", "That is so already");
            case NOT_YOURSELF -> Txt.of("team.not_yourself", "Not yourself");
        };
    }

    private TeamWork() {}
}
