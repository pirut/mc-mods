package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.team.TeamBook;
import io.github.pirut.clamorworks.logic.LogicContent;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.team.Owners;
import io.github.pirut.clamorworks.team.Teams;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

/**
 * Two teams side by side, each with a fabricator set to a recipe that only one of them has researched. Then whoever built the other machine joins that
 * team, and it starts. Nobody needs to be there: both builders are made up. What is founded here is ended again.
 */
public final class TeamPart extends Part {
    private static final UUID RED = UUID.fromString("c1a30000-0000-4000-8000-000000000001"), BLUE = UUID.fromString("c1a30000-0000-4000-8000-000000000002");
    private static final String TECH = "millstones", RECIPE = "sand", MAKES = "minecraft:sand", TAKES = "minecraft:stone";
    /** Ticks until the second joins, and until it is looked at. */
    private static final int JOINS = 300, ENDS = 600;

    private int age, red, blue;
    private boolean done, redMade, blueHeld, apart, blueMade, ledger, everyoneClean, forgotten;
    private long before;

    TeamPart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "teams";
    }

    @Override
    protected void build() {
        floor(-14, 9, -2, 14, 6);
        powerhouse("teams", -11, 3);
        pylon(-2, 9);
        pylon(3, 5);
        MinecraftServer server = level.getServer();
        red = team(server, RED, "DemoRed", "Demo Red", 14);
        blue = team(server, BLUE, "DemoBlue", "Demo Blue", 11);
        before = LogicContent.made(server, Teams.EVERYONE, MAKES);
        DemoTech.learn(Teams.research(server, red), TECH);
        fabricator("red", 1, RED);
        fabricator("blue", 6, BLUE);
    }

    private static int team(MinecraftServer server, UUID who, String name, String team, int color) {
        TeamBook book = Teams.book(server);
        int n = book.player(who, name);
        // From a run before this one
        if (book.teamOf(n) != Teams.EVERYONE) book.leave(n);
        TeamBook.Team old = book.byName(team);
        if (old != null) book.disband(old);
        if (book.found(n, team, color) != TeamBook.Said.OK) throw new IllegalStateException("no team " + team);
        return book.teamOf(n);
    }

    private void fabricator(String name, int x, UUID by) {
        MachineBlockEntity m = machine("stone_fabricator", name, x, 2, BACK);
        m.choose(RECIPE);
        fill(m, TAKES, 64);
        Owners.set(level, machines.get(name), by);
    }

    private int made(String name) {
        return count(machines.get(name), ModItems.item(MAKES));
    }

    @Override
    protected void watch() {
        age++;
        MinecraftServer server = level.getServer();
        TeamBook book = Teams.book(server);
        if (age == JOINS) {
            redMade = made("red") > 0;
            blueHeld = made("blue") == 0;
            apart = Teams.team(level, machines.get("red")) == red && Teams.team(level, machines.get("blue")) == blue && !Teams.research(server, blue).has(TECH);
            int b = book.number(BLUE);
            book.leave(b);
            book.ask(b, red);
            book.admit(book.number(RED), b);
        }
        if (age != ENDS) return;
        TechState own = Teams.research(level, machines.get("blue"));
        blueMade = own.team() == red && made("blue") > 0;
        // One batch may still be on its way from the machine to the book
        long counted = LogicContent.made(server, red, MAKES);
        ledger = counted > 0 && counted >= made("red") + made("blue") - 3;
        everyoneClean = LogicContent.made(server, Teams.EVERYONE, MAKES) == before;
        TeamBook.Team t = book.team(red);
        if (t != null) book.disband(t);
        // Nothing is kept of teams that are no more: whoever still asks for them gets Everyone's
        forgotten = Teams.research(server, red).team() == Teams.EVERYONE && Teams.research(server, blue).team() == Teams.EVERYONE && LogicContent.made(server, red, MAKES) == before;
        for (BlockPos p : machines.values()) Owners.set(level, p, null);
        done = true;
    }

    @Override
    protected void facts(Facts f) {
        usual(f);
        f.put("age", age).put("done", done).put("red_made", made("red")).put("blue_made", made("blue"))
                .need("done", done).need("red_works", redMade).need("blue_lacks_research", blueHeld).need("teams_apart", apart).need("joining_brings_machines", blueMade)
                .need("ledger_of_its_own", ledger).need("nothing_in_everyones_ledger", everyoneClean).need("ended_teams_forgotten", forgotten);
    }
}
