package io.github.pirut.clamorworks.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** Runs every check without JUnit: java -cp ... io.github.pirut.clamorworks.core.CoreChecks */
public final class CoreChecks {
    static final Map<String, Runnable> ALL = new LinkedHashMap<>();

    static {
        ALL.put("belt throughput", BeltChecks::throughput);
        ALL.put("belt links", BeltChecks::links);
        ALL.put("belt interpolation", BeltChecks::interpolation);
        ALL.put("belt take and insert", BeltChecks::midBelt);
        ALL.put("belt side-loading", BeltChecks::sideLoad);
        ALL.put("belt dives", BeltChecks::dives);
        ALL.put("belt dividers", BeltChecks::dividers);
        ALL.put("belt divider rules", BeltChecks::dividerRules);
        ALL.put("belt loops", BeltChecks::loops);
        ALL.put("belt pinwheel", BeltChecks::pinwheel);
        ALL.put("belt fuzz", BeltChecks::fuzz);
        ALL.put("belt order and sleep", BeltChecks::orderAndSleep);
        ALL.put("belt path", BeltChecks::path);
        ALL.put("settings table", SettingsChecks::table);
        ALL.put("settings presets", SettingsChecks::presets);
        ALL.put("settings files", () -> {
            try {
                SettingsChecks.files();
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        });
        ALL.put("pipes at once", AccessChecks::atOnce);
        ALL.put("pipes that promise", AccessChecks::promises);
        ALL.put("two pipes at one tank", AccessChecks::twoPipes);
        ALL.put("cables at a pole", AccessChecks::cables);
        ALL.put("pages of recipe lists", AccessChecks::pages);
        ALL.put("places beside a battery", AccessChecks::beside);
        ALL.put("sound files", SoundChecks::files);
        ALL.put("who is heard", SoundChecks::chorus);
        ALL.put("books", DataChecks::books);
        ALL.put("machines", DataChecks::machines);
        ALL.put("recipes", DataChecks::recipes);
        ALL.put("hand recipes", DataChecks::hand);
        ALL.put("tech tree", DataChecks::techs);
        ALL.put("costs", DataChecks::costs);
        ALL.put("research", DataChecks::research);
        ALL.put("pace of a whole game", PaceChecks::game);
        ALL.put("trips and dead ends", PaceChecks::trips);
        ALL.put("ways", WaysChecks::ways);
        ALL.put("teams", TeamChecks::teams);
        ALL.put("teams, whatever happens", TeamChecks::anything);
        ALL.put("whose is what", TeamChecks::owners);
        ALL.put("not too often", TeamChecks::purse);
        ALL.put("planner sums", WorksChecks::sums);
        ALL.put("planner on paper", WorksChecks::paper);
        ALL.put("planner in circles", WorksChecks::circles);
        ALL.put("planner built and run", WorksChecks::built);
        ALL.put("planner belts and arms", WorksChecks::carriers);
        ALL.put("hand plans", HandChecks::plans);
        ALL.put("hand queue", HandChecks::queue);
        ALL.put("power", NetChecks::power);
        ALL.put("fluids", NetChecks::fluids);
        ALL.put("pole wires", PoleChecks::string);
        ALL.put("pole switches", PoleChecks::switches);
        ALL.put("pole areas", PoleChecks::covers);
        ALL.put("pole wires by hand", PoleChecks::byHand);
        ALL.put("arm hands", PoleChecks::hands);
        ALL.put("gate prices", GateChecks::prices);
        ALL.put("gate passing", GateChecks::through);
        ALL.put("gate coming out", GateChecks::comingOut);
        ALL.put("gate foresight", GateChecks::foresight);
        ALL.put("din", NetChecks::din);
        ALL.put("waking", NetChecks::waking);
        ALL.put("how attacks grow", GrowthChecks::growth);
        ALL.put("how attacks grow in the Nether", GrowthChecks::below);
        ALL.put("tall worlds: positions", TallChecks::spots);
        ALL.put("tall worlds: ore near the start", TallChecks::ore);
        ALL.put("tall worlds: chunks that are done", TallChecks::marks);
        ALL.put("tall worlds: nobody asks a chunk", TallChecks::sources);
        ALL.put("tall worlds: what Chunks3 offers", TallChecks::engine);
        ALL.put("caves: storeys", CaveChecks::storeys);
        ALL.put("caves: cliffs", CaveChecks::cliffs);
        ALL.put("caves: holes", CaveChecks::holes);
        ALL.put("caves: lava", CaveChecks::lava);
        ALL.put("caves: a made-up nether", CaveChecks::nether);
        ALL.put("choir: howler", ChoirChecks::howler);
        ALL.put("choir: how long the Colossus stands", ChoirChecks::fight);
        ALL.put("choir: what the Colossus does", ChoirChecks::giant);
        ALL.put("choir: where Mother Seams lie", ChoirChecks::seams);
        ALL.put("choir: how their halls are dug", ChoirChecks::dig);
        ALL.put("choir: what Stone Guards do", ChoirChecks::guards);
        ALL.put("signal names", LogicChecks::names);
        ALL.put("signal terms", LogicChecks::terms);
        ALL.put("settings kept", LogicChecks::settings);
        ALL.put("signal rations", LogicChecks::rations);
        ALL.put("signal together", LogicChecks::together);
        ALL.put("signal conditions", LogicChecks::sure);
        ALL.put("plans from above", MapChecks::topView);
        ALL.put("plan library", MapChecks::shelf);
        ALL.put("plans from strangers", MapChecks::named);
        ALL.put("room for plans", MapChecks::hoard);
        ALL.put("positions with their height", LogicChecks::positions);
        ALL.put("signal circuits", LogicChecks::circuits);
        ALL.put("signal fuzz", LogicChecks::fuzz);
        ALL.put("ledger series", LedgerChecks::series);
        ALL.put("ledger", LedgerChecks::ledger);
        ALL.put("alerts", LedgerChecks::alerts);
        ALL.put("plates", HeatChecks::plates);
        ALL.put("heat network", HeatChecks::network);
        ALL.put("ember reactor", HeatChecks::reactor);
        ALL.put("ember plant", HeatChecks::plant);
        ALL.put("sharing out", HeatChecks::sharing);
        ALL.put("demo plant", HeatChecks::demo);
        ALL.put("refinery", HeatChecks::refinery);
        ALL.put("ember loop", HeatChecks::loop);
        ALL.put("endless research", HeatChecks::endless);
        ALL.put("echo chambers", NetherChecks::echo);
        ALL.put("nether din", NetherChecks::din);
        ALL.put("din dynamo", NetherChecks::dynamo);
        ALL.put("lava", NetherChecks::lava);
        ALL.put("hush posts", NetherChecks::hush);
        ALL.put("deep drill", NetherChecks::deep);
        ALL.put("way to the colossus", NetherChecks::way);
        ALL.put("flow field", SwarmChecks::flow);
        ALL.put("flow field changes", SwarmChecks::flowChanges);
        ALL.put("crowd", SwarmChecks::crowd);
        ALL.put("columns", SwarmChecks::columns);
        ALL.put("broad fronts", SwarmChecks::front);
        ALL.put("lodes near home", LandChecks::homeLodes);
        ALL.put("lodes near home on opened land", LandChecks::openedLand);
        ALL.put("guns", GearChecks::guns);
        ALL.put("walkers and leashes", GearChecks::ground);
        ALL.put("echo plug-in", GearChecks::ear);
        ALL.put("blasts", GearChecks::blasts);
        ALL.put("armour plugs", GearChecks::plugs);
        ALL.put("shield and charge", GearChecks::suit);
        ALL.put("driving", GearChecks::driving);
        ALL.put("flying", GearChecks::flying);
        ALL.put("flying between things", GearChecks::hull);
        ALL.put("walker legs", GearChecks::legs);
        ALL.put("radar blips", GearChecks::blips);
        ALL.put("drones", DroneChecks::simple);
        ALL.put("drone nets", DroneChecks::nets);
        ALL.put("drone charging", DroneChecks::charging);
        ALL.put("drone cost", DroneChecks::cost);
        ALL.put("drone teams", DroneChecks::teams);
        ALL.put("drone lands", DroneChecks::lands);
        ALL.put("drone vigil", DroneChecks::vigil);
        ALL.put("drone far work", DroneChecks::farWork);
        ALL.put("drone little power", DroneChecks::littlePower);
        ALL.put("drone old charges", DroneChecks::oldCharges);
        ALL.put("drone leftovers", DroneChecks::leftovers);
        ALL.put("drone builders", DroneChecks::builders);
        ALL.put("drone stuck sites", DroneChecks::stuckSites);
        ALL.put("drone walkers", DroneChecks::walkers);
        ALL.put("drone reload", DroneChecks::reload);
        ALL.put("drone fuzz", DroneChecks::fuzz);
        ALL.put("drone determinism", DroneChecks::sameEveryTime);
        ALL.put("drones meet requests", DroneChecks::allMet);
        ALL.put("drone flights", DroneChecks::flights);
        ALL.put("plan turns", PlanChecks::turns);
        ALL.put("plan text", PlanChecks::text);
        ALL.put("plan bad text", PlanChecks::badText);
        ALL.put("plan deep settings", PlanChecks::deepSettings);
        ALL.put("plan limits", PlanChecks::limits);
        ALL.put("plan tiers", PlanChecks::tiers);
        ALL.put("rail curve", RailChecks::curve);
        ALL.put("rail track", RailChecks::track);
        ALL.put("rail edits", RailChecks::edits);
        ALL.put("rail one train", RailChecks::oneTrain);
        ALL.put("rail braking", RailChecks::braking);
        ALL.put("rail leave rules", RailChecks::leaveRules);
        ALL.put("rail coupling", RailChecks::coupling);
        ALL.put("rail by hand", RailChecks::byHand);
        ALL.put("rail loop", RailChecks::loop);
        ALL.put("rail passing places", RailChecks::passing);
        ALL.put("rail crossing", RailChecks::crossing);
        ALL.put("rail grid", RailChecks::grid);
        ALL.put("rail tangles", RailChecks::tangles);
        ALL.put("rail determinism", RailChecks::sameAgain);
        ALL.put("rail roadworks", RailChecks::roadworks);
        ALL.put("rail saving", RailChecks::saving);
        ALL.put("rail shunting", RailChecks::shunting);
        ALL.put("rail speeds", RailChecks::speeds);
        ALL.put("rail fast and slow", RailChecks::fastAndSlow);
        ALL.put("rail red ahead", RailChecks::redAhead);
        ALL.put("rail by time", RailChecks::byTime);
        ALL.put("rail now and then", RailChecks::nowAndThen);
        ALL.put("rail fast city", RailChecks::fastCity);
        ALL.put("rail what is ahead", RailChecks::ahead);
        ALL.put("rail torn track", RailChecks::tornTrack);
        ALL.put("rail portal pairs", RailChecks::portalPairs);
        ALL.put("rail portals", RailChecks::portals);
        ALL.put("rail portal city", RailChecks::portalCity);
        ALL.put("rail merging", RailChecks::merging);
        ALL.put("rail riders", RailChecks::riders);
        ALL.put("rail land", RailChecks::squares);
    }

    public static void main(String[] args) {
        int failed = 0;
        String only = args.length > 1 ? args[1] : "";
        for (Map.Entry<String, Runnable> e : ALL.entrySet()) {
            if (!e.getKey().contains(only)) continue;
            long before = Check.count, start = System.nanoTime();
            try {
                e.getValue().run();
                System.out.printf("ok    %-24s %,11d checks %6d ms%n", e.getKey(), Check.count - before, (System.nanoTime() - start) / 1_000_000);
            } catch (Throwable t) {
                failed++;
                System.out.println("FAIL  " + e.getKey());
                t.printStackTrace(System.out);
            }
        }
        System.out.printf("%d groups, %d failed, %,d checks%n", ALL.size(), failed, Check.count);
        if (args.length == 0 || !args[0].equals("quick")) {
            BeltChecks.benchmark();
            RailChecks.benchmark();
            HeatChecks.benchmark();
            SwarmChecks.benchmark();
            DroneChecks.benchmark();
            LogicChecks.benchmark();
            LedgerChecks.benchmark();
        }
        if (failed > 0) System.exit(1);
    }

    private CoreChecks() {}
}
