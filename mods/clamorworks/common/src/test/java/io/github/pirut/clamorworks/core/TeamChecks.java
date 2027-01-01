package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.team.OwnerMap;
import io.github.pirut.clamorworks.core.team.Purse;
import io.github.pirut.clamorworks.core.team.TeamBook;
import io.github.pirut.clamorworks.core.team.TeamBook.Said;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Teams: who may do what, that everybody is in exactly one, and whose things are whose. */
final class TeamChecks {
    private static int[] people(TeamBook b, String... names) {
        int[] out = new int[names.length];
        for (int i = 0; i < names.length; i++) out[i] = b.player(new UUID(7, i), names[i]);
        return out;
    }

    static void teams() {
        TeamBook b = new TeamBook();
        int[] p = people(b, "Ada", "Bo", "Cy", "Dee");
        int ada = p[0], bo = p[1], cy = p[2], dee = p[3];
        Check.equal(ada, b.player(new UUID(7, 0), "Ada"), "the same player has the same number");
        Check.equal(TeamBook.EVERYONE, b.teamOf(ada), "everybody starts with Everyone");
        Check.equal(TeamBook.EVERYONE, b.teamOf(0), "nobody is with Everyone");
        Check.that(b.none(), "no teams at first");

        Check.equal(Said.BAD_NAME, b.found(ada, "  ", 3), "a team has a name");
        Check.equal(Said.BAD_NAME, b.found(ada, "everyone", 3), "and not that one");
        Check.equal(Said.BAD_NAME, b.found(ada, "x\u00a7cred", 3), "nor colours in it");
        Check.equal(Said.BAD_NAME, b.found(ada, "a name that goes on and on for ever", 3), "nor one that long");
        Check.equal(Said.OK, b.found(ada, " The  Cog Wheels ", 19), "founded");
        int cogs = b.teamOf(ada);
        Check.equal("The Cog Wheels", b.team(cogs).name(), "the name is tidied");
        Check.equal(3, b.team(cogs).color(), "sixteen colours");
        Check.equal(ada, b.team(cogs).leader(), "the founder leads");
        Check.equal(Said.IN_A_TEAM, b.found(ada, "Another", 1), "one team at a time");
        Check.equal(Said.NAME_TAKEN, b.found(bo, "the cog wheels", 1), "names are taken in any case");

        // Invited and let in
        Check.equal(Said.NOT_INVITED, b.join(bo, cogs), "not without an invitation");
        Check.equal(Said.IN_NO_TEAM, b.invite(bo, cy), "whoever is in no team can't invite");
        Check.equal(Said.NOT_YOURSELF, b.invite(ada, ada), "nor themselves");
        Check.equal(Said.OK, b.invite(ada, bo), "invited");
        Check.equal(Said.ALREADY, b.invite(ada, bo), "once is enough");
        Check.equal(Said.OK, b.join(bo, cogs), "joined");
        Check.equal(cogs, b.teamOf(bo), "in the team");
        Check.that(b.team(cogs).invited().isEmpty(), "the invitation is used up");
        Check.equal(Said.OK, b.ask(cy, cogs), "asked");
        Check.equal(Said.NOT_ASKED, b.admit(bo, dee), "only those who asked");
        Check.equal(Said.OK, b.admit(bo, cy), "any member lets people in");
        Check.equal(Said.OK, b.ask(dee, cogs), "asks");
        Check.equal(Said.OK, b.invite(bo, dee), "an invitation for somebody who asks");
        Check.equal(cogs, b.teamOf(dee), "is as good as letting them in");
        Check.equal(4, b.team(cogs).members().size(), "four of them");

        // Only the leader
        Check.equal(Said.ONLY_LEADER, b.rename(bo, "Bo's"), "Bo doesn't name it");
        Check.equal(Said.ONLY_LEADER, b.dismiss(bo, cy), "nor puts people out");
        Check.equal(Said.ONLY_LEADER, b.disband(bo), "nor ends it");
        Check.equal(Said.OK, b.dismiss(ada, dee), "Ada does");
        Check.equal(Said.NOT_A_MEMBER, b.handOver(ada, dee), "not to somebody outside");
        Check.equal(Said.OK, b.handOver(ada, cy), "handed over");
        Check.equal(Said.ONLY_LEADER, b.paint(ada, 2), "and no longer hers");
        Check.equal(Said.OK, b.paint(cy, 2), "but Cy's");
        Check.equal(Said.OK, b.leave(cy), "the leader leaves");
        Check.equal(ada, b.team(cogs).leader(), "whoever was there longest leads");

        // The end
        Check.equal(Said.OK, b.leave(ada), "one leaves");
        Check.equal(Said.OK, b.leave(bo), "and the last");
        Check.that(b.none() && b.team(cogs) == null, "then there is no team");
        Check.equal(Said.IN_NO_TEAM, b.leave(bo), "nothing left to leave");
        Check.equal(Said.NO_TEAM, b.ask(bo, cogs), "nor to join");
        Check.equal(Said.OK, b.found(bo, "The Cog Wheels", 5), "the name is free again");
        Check.that(b.teamOf(bo) != cogs, "but it is another team: research isn't inherited");

        // Operators
        TeamBook.Team made = b.open("Night Shift", 9);
        Check.equal(Said.OK, b.put(dee, made.id), "put in");
        Check.equal(dee, made.leader(), "the first leads");
        Check.equal(Said.OK, b.put(bo, made.id), "out of the old one, into the new");
        Check.equal(1, b.teams().size(), "the old one was Bo's alone");
        Check.equal(Said.OK, b.put(bo, TeamBook.EVERYONE), "and out");
        Check.equal(TeamBook.EVERYONE, b.teamOf(bo), "with Everyone");
        Check.equal(Said.NO_PLAYER, b.put(99, made.id), "nobody has that number");
        Check.equal(Said.OK, b.disband(made), "ended");
        Check.equal(TeamBook.EVERYONE, b.teamOf(dee), "all of them with Everyone");

        // A new name for somebody
        b.player(new UUID(7, 1), "Bodo");
        Check.equal(bo, b.named("bodo"), "found by the new name");
        Check.equal(0, b.named("Bo"), "not by the old");
    }

    /** Whatever anybody does: everybody is in one team that knows them, somebody leads each, and it all comes back from disk. */
    static void anything() {
        Random rnd = new Random(4);
        TeamBook b = new TeamBook();
        int n = 12;
        for (int i = 0; i < n; i++) b.player(new UUID(3, i), "Player " + i);
        for (int step = 0; step < 20_000; step++) {
            int a = 1 + rnd.nextInt(n), c = rnd.nextInt(n + 2);
            List<Integer> ids = new ArrayList<>(b.teams().stream().map(t -> t.id).toList());
            ids.add(0);
            int team = ids.get(rnd.nextInt(ids.size()));
            int was = b.version();
            List<String> before = step % 50 == 0 ? b.save() : null;
            Said s = switch (rnd.nextInt(13)) {
                case 0 -> b.found(a, "Team " + rnd.nextInt(8), rnd.nextInt(40));
                case 1, 2 -> b.invite(a, c);
                case 3 -> b.ask(a, team);
                case 4, 5 -> b.join(a, team);
                case 6, 7 -> b.admit(a, c);
                case 8 -> b.leave(a);
                case 9 -> b.dismiss(a, c);
                case 10 -> b.handOver(a, c);
                case 11 -> rnd.nextInt(10) == 0 ? b.disband(a) : b.decline(a, team);
                default -> rnd.nextInt(5) == 0 ? b.put(a, team) : b.refuse(a, c);
            };
            Check.equal(s == Said.OK, b.version() != was, "a change is counted, and nothing else is");
            if (before != null && s != Said.OK) Check.equal(before, b.save(), "what isn't done changes nothing");
            int in = 0;
            for (TeamBook.Team t : b.teams()) {
                Check.that(!t.members().isEmpty() && t.members().contains(t.leader()), "somebody in it leads " + t.name());
                for (int p : t.members()) Check.equal(t.id, b.teamOf(p), "both sides know it");
                for (int p : t.invited()) Check.that(!t.members().contains(p), "nobody in it is invited");
                for (int p : t.asking()) Check.that(b.teamOf(p) == 0, "whoever asks is in no team");
                in += t.members().size();
            }
            for (int p = 1; p <= n; p++) if (b.teamOf(p) != 0) in--;
            Check.equal(0, in, "everybody in one team");
            if (step % 500 == 0) {
                TeamBook again = TeamBook.load(b.save());
                Check.equal(b.save(), again.save(), "saved and loaded");
                for (int p = 1; p <= n; p++) Check.equal(b.teamOf(p), again.teamOf(p), "the same team after that");
                b = again;
            }
        }
        // Nonsense in the file
        TeamBook odd = TeamBook.load(List.of("next x", "p 1", "p " + new UUID(1, 1) + " Ann Other", "t 4 1 9 1,77 - 88 Odd", "t 4 1 1 1 - - Twice", "t", "t 5 1 1 1 - - Odd", "what"));
        Check.equal("Ann Other", odd.name(1), "the good lines count");
        Check.equal(4, odd.teamOf(1), "in the team");
        Check.equal(1, odd.team(4).leader(), "led by somebody who is there");
        Check.equal(1, odd.teams().size(), "no team twice");
    }

    static void owners() {
        Random rnd = new Random(9);
        OwnerMap m = new OwnerMap();
        Map<List<Integer>, Integer> want = new HashMap<>();
        for (int step = 0; step < 60_000; step++) {
            int x = rnd.nextInt(80) - 40, y = rnd.nextInt(600) - 200, z = rnd.nextInt(80) - 40, who = rnd.nextInt(4);
            if (step % 3 == 0 && !want.isEmpty()) {
                List<Integer> at = want.keySet().iterator().next();
                x = at.get(0);
                y = at.get(1);
                z = at.get(2);
            }
            Integer had = who == 0 ? want.remove(List.of(x, y, z)) : want.put(List.of(x, y, z), who);
            Check.equal((had == null ? 0 : had) != who, m.put(x, y, z, who), "something new or not");
            Check.equal(who, m.get(x, y, z), "what was put is there");
        }
        Check.equal(want.size(), m.size(), "as many as there are");
        want.forEach((at, who) -> Check.equal(who, m.get(at.get(0), at.get(1), at.get(2)), "at " + at));

        long[] chunks = m.chunks();
        OwnerMap again = new OwnerMap();
        again.load(chunks, m.save(chunks));
        Check.equal(m.size(), again.size(), "all of it saved");
        want.forEach((at, who) -> Check.equal(who, again.get(at.get(0), at.get(1), at.get(2)), "after loading, at " + at));

        // Most of a chunk, and the nearest with anything
        OwnerMap few = new OwnerMap();
        for (int i = 0; i < 5; i++) few.put(100 + i, 64, 100, 2);
        few.put(100, 65, 100, 1);
        Check.equal(2, few.most(6, 6), "whoever has most");
        Check.equal(0, few.most(7, 6), "nobody next door");
        Check.equal(2, few.near(8, 5, 2), "seen from two chunks off");
        Check.equal(0, few.near(9, 6, 2), "but not from three");
        few.put(200, 64, 100, 3);
        Check.equal(3, few.near(12, 6, 2), "the nearer one");
        Check.that(few.tidy(6, 6, p -> OwnerMap.y(p) == 64), "what is gone is forgotten");
        Check.equal(1, few.most(6, 6), "then the other has most");
        Check.equal(2, few.size(), "two things left");
        Check.that(few.tidy(6, 6, p -> OwnerMap.x(p) == 4 && OwnerMap.z(p) == 4) && few.most(6, 6) == 0, "and then none there");
    }

    /** So many in a row, then one at a time, whatever is tried in between. */
    static void purse() {
        Purse p = new Purse(3, 100);
        Check.that(p.full(0) && p.until(0) == 0, "all there at first");
        for (int i = 0; i < 3; i++) Check.that(p.take(10), "three in a row");
        Check.that(!p.take(10) && !p.take(109), "not a fourth");
        Check.equal(1L, p.until(109), "until there is one more");
        Check.that(p.take(110) && !p.take(111), "and that is one, not two");
        Check.that(!p.full(409) && p.full(410), "after a while it is as it was");
        for (int i = 0; i < 3; i++) Check.that(p.take(100_000), "three again, however long nothing was done");
        Check.that(!p.take(100_000), "but not more for having waited");
        // Somebody who never stops trying
        Purse q = new Purse(2, 6000);
        int did = 0;
        for (int t = 0; t < 72_000; t++) if (q.take(t)) did++;
        Check.equal(13, did, "two at once and one every five minutes: in an hour");
        Purse once = new Purse(1, 5);
        Check.that(once.take(-7) && !once.take(-3) && once.take(-2), "one at a time");
    }

    private TeamChecks() {}
}
