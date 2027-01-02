package io.github.pirut.clamorworks.core.team;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Who works with whom. Players have a number here, counted from 1 in the order they were first seen, so that whatever belongs to somebody can keep a small
 * number instead of a name; 0 is nobody. Everybody is in one team: {@link #EVERYONE}, which has no leader and can't be left, or one that somebody founded.
 *
 * <p>Any member may invite people and let those in who ask; the leader alone names it, puts somebody out, hands it over and ends it. A team nobody is left
 * in ends by itself. All of these answer with what came of it and change nothing unless that is {@link Said#OK}.
 */
public final class TeamBook {
    public static final int EVERYONE = 0;
    public static final int LONGEST_NAME = 24, COLORS = 16;

    /** What came of it. */
    public enum Said {
        OK,
        /** No such team, or player. */
        NO_TEAM, NO_PLAYER,
        /** Empty, too long or with signs in it that don't belong there; or somebody else's already. */
        BAD_NAME, NAME_TAKEN,
        /** Has to leave the team they are in first; is in none; isn't in this one. */
        IN_A_TEAM, IN_NO_TEAM, NOT_A_MEMBER,
        ONLY_LEADER, NOT_INVITED, NOT_ASKED,
        /** Was so already. */
        ALREADY,
        NOT_YOURSELF
    }

    public static final class Team {
        public final int id;
        private String name;
        private int color, leader;
        /** The leader too; in the order in which they came. */
        private final Set<Integer> members = new LinkedHashSet<>(), invited = new LinkedHashSet<>(), asking = new LinkedHashSet<>();

        private Team(int id, String name, int color) {
            this.id = id;
            this.name = name;
            this.color = Math.floorMod(color, COLORS);
        }

        public String name() { return name; }
        /** One of the game's sixteen dyes, by number. */
        public int color() { return color; }
        public int leader() { return leader; }
        public Set<Integer> members() { return Collections.unmodifiableSet(members); }
        public Set<Integer> invited() { return Collections.unmodifiableSet(invited); }
        public Set<Integer> asking() { return Collections.unmodifiableSet(asking); }
    }

    private record Who(UUID id, String name) {}

    private final List<Who> players = new ArrayList<>();
    private final Map<UUID, Integer> numbers = new HashMap<>();
    /** By player's number. */
    private int[] teamOf = new int[16];
    private final Map<Integer, Team> teams = new LinkedHashMap<>();
    private int nextId = 1, version = 1;

    public TeamBook() {
        players.add(null);
    }

    /** Counts up with every change, names of players included. */
    public int version() {
        return version;
    }

    // ------------------------------------------------------------------ players

    /** The number of a player, who gets one if they have none yet. */
    public int player(UUID id, String name) {
        Integer had = numbers.get(id);
        if (had != null) {
            if (name != null && !name.isEmpty() && !name.equals(players.get(had).name)) {
                players.set(had, new Who(id, name));
                version++;
            }
            return had;
        }
        int n = players.size();
        players.add(new Who(id, name == null ? "" : name));
        numbers.put(id, n);
        if (n >= teamOf.length) teamOf = java.util.Arrays.copyOf(teamOf, n * 2);
        version++;
        return n;
    }

    /** 0 if nobody knows them. */
    public int number(UUID id) {
        return id == null ? 0 : numbers.getOrDefault(id, 0);
    }

    /** By the name they had last, in any case; 0 if nobody is called that. */
    public int named(String name) {
        for (int i = players.size() - 1; i > 0; i--) if (players.get(i).name.equalsIgnoreCase(name)) return i;
        return 0;
    }

    public UUID id(int player) {
        return player <= 0 || player >= players.size() ? null : players.get(player).id;
    }

    public String name(int player) {
        return player <= 0 || player >= players.size() ? "" : players.get(player).name;
    }

    public int players() {
        return players.size() - 1;
    }

    /** The team a player is in; Everyone for nobody. */
    public int teamOf(int player) {
        return player <= 0 || player >= players.size() ? EVERYONE : teamOf[player];
    }

    // ------------------------------------------------------------------ teams

    /** Those that were founded, the oldest first. */
    public Collection<Team> teams() {
        return Collections.unmodifiableCollection(teams.values());
    }

    /** True while there are none but Everyone: then nothing has to be looked up. */
    public boolean none() {
        return teams.isEmpty();
    }

    /** Null for Everyone, and for one that is no more. */
    public Team team(int id) {
        return teams.get(id);
    }

    /** In any case; null if there is none. */
    public Team byName(String name) {
        String want = tidy(name);
        for (Team t : teams.values()) if (t.name.equalsIgnoreCase(want)) return t;
        return null;
    }

    /** A name as it is kept: without blanks at its ends and two in a row. */
    public static String tidy(String name) {
        return name == null ? "" : name.strip().replaceAll("\\s+", " ");
    }

    private Said check(String name, Team self) {
        String n = tidy(name);
        if (n.isEmpty() || n.length() > LONGEST_NAME || n.equalsIgnoreCase("Everyone")) return Said.BAD_NAME;
        for (int i = 0; i < n.length(); i++) if (Character.isISOControl(n.charAt(i)) || n.charAt(i) == '\u00a7') return Said.BAD_NAME;
        Team had = byName(n);
        return had != null && had != self ? Said.NAME_TAKEN : Said.OK;
    }

    private Said did() {
        version++;
        return Said.OK;
    }

    private boolean nobody(int player) {
        return player <= 0 || player >= players.size();
    }

    /** What the founder has built comes along; what Everyone has researched doesn't. */
    public Said found(int player, String name, int color) {
        if (nobody(player)) return Said.NO_PLAYER;
        if (teamOf[player] != EVERYONE) return Said.IN_A_TEAM;
        Said ok = check(name, null);
        if (ok != Said.OK) return ok;
        Team t = new Team(nextId++, tidy(name), color);
        teams.put(t.id, t);
        t.leader = player;
        enter(player, t);
        return did();
    }

    private void enter(int player, Team t) {
        teamOf[player] = t.id;
        t.members.add(player);
        for (Team o : teams.values()) {
            o.asking.remove(player);
            o.invited.remove(player);
        }
    }

    /** OK if they lead a team, or why not. */
    private Said leads(int player) {
        if (nobody(player)) return Said.NO_PLAYER;
        Team t = teams.get(teamOf[player]);
        return t == null ? Said.IN_NO_TEAM : t.leader != player ? Said.ONLY_LEADER : Said.OK;
    }

    private Team of(int player) {
        return teams.get(teamOf[player]);
    }

    public Said rename(int by, String name) {
        Said ok = leads(by);
        return ok != Said.OK ? ok : rename(of(by), name);
    }

    /** As an operator does it, without asking who leads. */
    public Said rename(Team t, String name) {
        Said ok = check(name, t);
        if (ok != Said.OK) return ok;
        t.name = tidy(name);
        return did();
    }

    public Said paint(int by, int color) {
        Said ok = leads(by);
        return ok != Said.OK ? ok : paint(of(by), color);
    }

    public Said paint(Team t, int color) {
        t.color = Math.floorMod(color, COLORS);
        return did();
    }

    /** Somebody who has asked already is let in at once. */
    public Said invite(int by, int player) {
        if (nobody(by) || nobody(player)) return Said.NO_PLAYER;
        Team t = of(by);
        if (t == null) return Said.IN_NO_TEAM;
        if (by == player) return Said.NOT_YOURSELF;
        if (t.members.contains(player)) return Said.ALREADY;
        if (t.asking.contains(player)) return admit(by, player);
        return t.invited.add(player) ? did() : Said.ALREADY;
    }

    /** Takes an invitation back, or says no to somebody who asked. */
    public Said refuse(int by, int player) {
        if (nobody(by) || nobody(player)) return Said.NO_PLAYER;
        Team t = of(by);
        if (t == null) return Said.IN_NO_TEAM;
        return t.invited.remove(player) | t.asking.remove(player) ? did() : Said.NOT_ASKED;
    }

    /** Asks to be let in. Somebody who is invited is in at once. */
    public Said ask(int player, int team) {
        if (nobody(player)) return Said.NO_PLAYER;
        Team t = teams.get(team);
        if (t == null) return Said.NO_TEAM;
        if (t.members.contains(player)) return Said.ALREADY;
        if (t.invited.contains(player)) return join(player, team);
        if (teamOf[player] != EVERYONE) return Said.IN_A_TEAM;
        return t.asking.add(player) ? did() : Said.ALREADY;
    }

    /** Doesn't want to any more, or never did. */
    public Said decline(int player, int team) {
        if (nobody(player)) return Said.NO_PLAYER;
        Team t = teams.get(team);
        if (t == null) return Said.NO_TEAM;
        return t.invited.remove(player) | t.asking.remove(player) ? did() : Said.NOT_ASKED;
    }

    /** Lets somebody in who has asked. */
    public Said admit(int by, int player) {
        if (nobody(by) || nobody(player)) return Said.NO_PLAYER;
        Team t = of(by);
        if (t == null) return Said.IN_NO_TEAM;
        if (!t.asking.contains(player)) return Said.NOT_ASKED;
        if (teamOf[player] != EVERYONE) return Said.IN_A_TEAM;
        enter(player, t);
        return did();
    }

    /** Takes an invitation. */
    public Said join(int player, int team) {
        if (nobody(player)) return Said.NO_PLAYER;
        Team t = teams.get(team);
        if (t == null) return Said.NO_TEAM;
        if (t.members.contains(player)) return Said.ALREADY;
        if (!t.invited.contains(player)) return Said.NOT_INVITED;
        if (teamOf[player] != EVERYONE) return Said.IN_A_TEAM;
        enter(player, t);
        return did();
    }

    /** As an operator does it: out of wherever they are and into this one, or with {@link #EVERYONE} just out. */
    public Said put(int player, int team) {
        if (nobody(player)) return Said.NO_PLAYER;
        Team t = teams.get(team);
        if (t == null && team != EVERYONE) return Said.NO_TEAM;
        if (teamOf[player] == team) return Said.ALREADY;
        if (teamOf[player] != EVERYONE) out(player);
        if (t != null) {
            if (t.members.isEmpty()) t.leader = player;
            enter(player, t);
        }
        return did();
    }

    /** With everything they have built. If it was the leader, whoever has been there longest leads; if it was the last, that was the team. */
    public Said leave(int player) {
        if (nobody(player)) return Said.NO_PLAYER;
        if (teamOf[player] == EVERYONE) return Said.IN_NO_TEAM;
        out(player);
        return did();
    }

    private void out(int player) {
        Team t = of(player);
        teamOf[player] = EVERYONE;
        if (t == null) return;
        t.members.remove(player);
        if (t.members.isEmpty()) teams.remove(t.id);
        else if (t.leader == player) t.leader = t.members.iterator().next();
    }

    public Said dismiss(int by, int player) {
        Said ok = leads(by);
        if (ok != Said.OK) return ok;
        if (by == player) return Said.NOT_YOURSELF;
        if (!of(by).members.contains(player)) return Said.NOT_A_MEMBER;
        out(player);
        return did();
    }

    public Said handOver(int by, int player) {
        Said ok = leads(by);
        if (ok != Said.OK) return ok;
        return by == player ? Said.NOT_YOURSELF : lead(of(by), player);
    }

    public Said lead(Team t, int player) {
        if (!t.members.contains(player)) return Said.NOT_A_MEMBER;
        if (t.leader == player) return Said.ALREADY;
        t.leader = player;
        return did();
    }

    public Said disband(int by) {
        Said ok = leads(by);
        return ok != Said.OK ? ok : disband(of(by));
    }

    /** Everybody in it is with Everyone again. */
    public Said disband(Team t) {
        if (teams.remove(t.id) == null) return Said.NO_TEAM;
        for (int p : t.members) teamOf[p] = EVERYONE;
        return did();
    }

    /** As an operator does it: a team without anybody in it, to {@link #put} people into. Null if the name won't do. */
    public Team open(String name, int color) {
        if (check(name, null) != Said.OK) return null;
        Team t = new Team(nextId++, tidy(name), color);
        teams.put(t.id, t);
        version++;
        return t;
    }

    // ------------------------------------------------------------------ saving

    /** Everything, a line each. */
    public List<String> save() {
        List<String> out = new ArrayList<>();
        out.add("next " + nextId);
        for (int i = 1; i < players.size(); i++) out.add("p " + players.get(i).id + " " + players.get(i).name);
        for (Team t : teams.values()) {
            out.add("t " + t.id + " " + t.color + " " + t.leader + " " + list(t.members) + " " + list(t.invited) + " " + list(t.asking) + " " + t.name);
        }
        return out;
    }

    private static String list(Set<Integer> of) {
        return of.isEmpty() ? "-" : of.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    /** Lines that make no sense are left out: whoever was in such a team is with Everyone. */
    public static TeamBook load(List<String> lines) {
        TeamBook b = new TeamBook();
        for (String line : lines) {
            try {
                if (line.startsWith("next ")) b.nextId = Math.max(b.nextId, Integer.parseInt(line.substring(5).trim()));
                else if (line.startsWith("p ")) {
                    String[] x = line.split(" ", 3);
                    b.player(UUID.fromString(x[1]), x.length > 2 ? x[2] : "");
                } else if (line.startsWith("t ")) b.read(line.split(" ", 8));
            } catch (RuntimeException e) {
                // Not worth losing the rest for
            }
        }
        return b;
    }

    private void read(String[] x) {
        int id = Integer.parseInt(x[1]);
        if (id <= EVERYONE || teams.containsKey(id) || check(x[7], null) != Said.OK) return;
        Team t = new Team(id, tidy(x[7]), Integer.parseInt(x[2]));
        for (int p : numbers(x[4])) {
            if (nobody(p) || teamOf[p] != EVERYONE) continue;
            teamOf[p] = id;
            t.members.add(p);
        }
        for (int p : numbers(x[5])) if (!nobody(p)) t.invited.add(p);
        for (int p : numbers(x[6])) if (!nobody(p)) t.asking.add(p);
        int leader = Integer.parseInt(x[3]);
        t.leader = t.members.contains(leader) ? leader : t.members.isEmpty() ? 0 : t.members.iterator().next();
        teams.put(id, t);
        nextId = Math.max(nextId, id + 1);
    }

    private static int[] numbers(String list) {
        return list.equals("-") ? new int[0] : java.util.Arrays.stream(list.split(",")).mapToInt(Integer::parseInt).toArray();
    }
}
