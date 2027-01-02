package io.github.pirut.clamorworksshots;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.DemoCommand;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.client.Takes;
import io.github.pirut.clamorworks.client.jei.Jei;
import io.github.pirut.clamorworks.client.screen.Handbook;
import io.github.pirut.clamorworks.client.screen.HandbookScreen;
import io.github.pirut.clamorworks.client.screen.PlannerScreen;
import io.github.pirut.clamorworks.client.settings.SettingsScreen;
import io.github.pirut.clamorworks.client.team.TeamScreen;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.core.access.Pages;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.core.settings.Setting;
import io.github.pirut.clamorworks.core.team.TeamBook;
import io.github.pirut.clamorworks.demo.DemoGear;
import io.github.pirut.clamorworks.demo.Demos;
import io.github.pirut.clamorworks.demo.Part;
import io.github.pirut.clamorworks.demo.Site;
import io.github.pirut.clamorworks.demo.Zoo;
import io.github.pirut.clamorworks.gear.Vehicle;
import io.github.pirut.clamorworks.logic.LogicNet;
import io.github.pirut.clamorworks.logic.Stamp;
import io.github.pirut.clamorworks.logistics.BeltWorld;
import io.github.pirut.clamorworks.machine.Hands;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.MachineFill;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.MachineNet;
import io.github.pirut.clamorworks.plan.Ghosts;
import io.github.pirut.clamorworks.plan.PlanNet;
import io.github.pirut.clamorworks.rail.CarEntity;
import io.github.pirut.clamorworks.rail.RailWorld;
import io.github.pirut.clamorworks.rail.TrainView;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.skarn.Swarm;
import io.github.pirut.clamorworks.team.TeamNet;
import io.github.pirut.clamorworks.team.Teams;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * What the driver does, in order. Runs on its own thread and hands work to the client and the server. Places are in the
 * demo's own axes ({@link Site#point}): x to the right, z away, y up. A step that fails is noted and the rest
 * still runs, so one broken screen doesn't cost the other pictures.
 */
final class Script implements Runnable {
    private static final int MORNING = 700, NIGHT = 17000;
    /** Field of view for parts of the works, and for what needs more room. */
    private static final int NEAR = 48, WIDE = 70;
    /** Where the wave of the attack comes from. */
    private static final int WAVE_X = 80, WAVE_Z = 34;

    /** The pictures of a short run, besides those of screens: one or two of everything there is. */
    private static final Set<String> FEW = Set.of("06-curve-and-slope", "08-belt-iron-straight", "08-belt-iron-slope", "09-divider", "10-arms", "13-fabricators", "20-defence",
            "21-great-bell", "80-logic", "81-logic-desks", "85-heat", "86-reactor", "89-pump-and-tunnel", "91-nether", "91-echo-chamber", "91-echo-gate",
            "98-trains", "98-signals", "95-drone-tower", "96-tagged-chest",
            "99-express", "99-high-speed-rail-corner", "99-high-speed-rail-slope", "99-gun-car", "101-vehicles", "102-turrets", "104-long-gun");

    private final Shots mod;
    private final Map<String, String> facts = new LinkedHashMap<>();
    private final List<String> failures = new ArrayList<>();
    /** The part of the demo the camera is at: places are on its axes. */
    private Site site;
    private Part factory;
    /** Where the player stood at first: every part's place follows from it. */
    private BlockPos start;

    Script(Shots mod) {
        this.mod = mod;
    }

    private interface Step {
        void run() throws Exception;
    }

    @Override
    public void run() {
        try {
            Files.createDirectories(mod.out.resolve("screenshots"));
            world();
            script();
        } catch (Throwable t) {
            Shots.LOG.error("[shots] stopped", t);
            failures.add("stopped: " + t);
        }
        try {
            writeFacts();
            Files.writeString(mod.out.resolve("done"), failures.isEmpty() ? "ok" : "failed: " + String.join("; ", failures));
            client(() -> {
                mc().stop();
                return null;
            });
        } catch (Exception e) {
            Runtime.getRuntime().halt(0);
        }
    }

    // ------------------------------------------------------------------ the script

    private void script() throws Exception {
        server(p -> {
            ServerLevel level = p.serverLevel();
            MinecraftServer server = p.server;
            GameRules rules = level.getGameRules();
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
            rules.getRule(GameRules.RULE_ANNOUNCE_ADVANCEMENTS).set(false, server);
            level.setDayTime(MORNING);
            level.setWeatherParameters(1000000, 0, false, false);
            p.getInventory().clearContent();
            start = p.blockPosition();
        });
        if (mod.list) {
            recipeList();
            return;
        }
        if (Jei.check != null) failures.add("another mod's recipe list is in a run that is to be without");
        long built = System.currentTimeMillis();
        if (mod.few) buildAll();
        factory = part(Demos.FACTORY);
        if (factory == null) throw new IllegalStateException("no factory");
        at(factory);
        // These take a while to get going, so they start now. The others begin when the camera is there
        Part logic = part("logic"), heat = part("heat"), trains = part("trains"), nether = part("nether"), gates = part("gates");

        step("items", this::items);
        world("01-loops", 0, 17, -12, 0, 0, 10);

        step("running", () -> {
            waitFor("the demo to work", 480_000, () -> "true".equals(ask(p -> Demos.check(factory)).all().get("works")));
            facts.put("seconds_until_works", String.valueOf((System.currentTimeMillis() - built) / 1000));
        });
        step("facts", this::checkFacts);

        step("overview", () -> {
            // The whole platform has to be drawn once; after that the camera only needs a moment
            look(52, 44, -24, 2, 0, 34);
            Thread.sleep(6000);
            mod.shot("02-overview", false);
        });
        world("03-overview-front", 1, 42, -32, 1, 0, 32);
        fov(NEAR);
        step("belts", () -> {
            look(0, 4.5, 1.5, 0, 0, 8);
            long a = beltTick();
            mod.shot("04-belts-a", false);
            Thread.sleep(200);
            long b = beltTick();
            mod.shot("05-belts-b", false);
            facts.put("belt_ticks_between_frames", String.valueOf(b - a));
        });
        world("06-curve-and-slope", 31, 4, 16, 24, 0, 10);
        world("07-dive", -25, 2.6, 2, -20, 0, 6.5);
        String[] tiers = {"stone", "iron", "diamond"};
        for (int i = 0; i < 3; i++) {
            // From where a player stands: the left end of the loop, its corner, its bridge, its side road
            int x = -28 + 21 * i;
            world("08-belt-" + tiers[i] + "-straight", x + 1, 1.7, 4.2, x + 1, 0.2, 6);
            world("08-belt-" + tiers[i] + "-curve", x + 15.6, 1.9, 4.2, x + 13.7, 0.2, 6.3);
            world("08-belt-" + tiers[i] + "-slope", x + 8, 1.9, 8.4, x + 10, 0.6, 11);
            world("08-belt-" + tiers[i] + "-side", x + 10.4, 1.9, 14, x + 12, 0.2, 11.3);
        }
        world("09-merge", -8, 6, 24, -2, 0, 31);
        world("09-divider", 27.5, 5, 35, 33, 0, 31);
        world("10-arms", 1.5, 3.2, 27.5, 6, 0.8, 33);

        world("11-bores", -41, 8, 13, -32, 1, 23);
        world("12-kilns", -21, 6, 16, -11, 1, 26);
        world("13-fabricators", 1, 7, 24, 14, 1, 34);
        world("14-reckoner", 23, 5, 21, 28, 1.5, 28.5);
        world("15-power", -38, 12, 51, -17, 1, 64);
        world("16-flywheel-and-sunplates", 10, 8, 54, 9, 0.5, 64);
        world("17-crude", 28, 8, 49, 35, 1.5, 63);
        world("18-by-hand", -33, 3.5, 47, -32, 0.7, 52);
        world("19-diamond-fabricator", 34, 4.5, 1, 38, 1, 8);
        world("20-defence", 35, 7, 12, 44, 0.5, 32);
        world("21-great-bell", -32, 5, -5, -38, 3, 8);

        for (String name : new String[] {"burner_drill", "bore_copper_1", "arc_kiln_copper_1", "fabricator_cards", "fabricator_clips",
                "diamond_fabricator", "mixer", "still", "boiler_1", "steam_engine_1", "flywheel", "great_bell"}) {
            step("screen " + name, () -> {
                open(factory, name);
                mod.shot("30-screen-" + name.replace('_', '-'), true);
                close();
            });
        }
        step("research", this::research);
        screen("noise", () -> {
            client(() -> {
                MachineNet.openDinMap.run();
                return null;
            });
            Thread.sleep(2000);
        });
        step("fork", () -> {
            server(p -> {
                p.getInventory().setItem(0, ModItems.stack("tuning_fork", 1));
                p.getInventory().selected = 0;
            });
            client(() -> mc().player.getInventory().selected = 0);
            Thread.sleep(3000);
            mod.shot("43-tuning-fork", true);
            server(p -> {
                p.getInventory().clearContent();
            });
        });

        handbook();
        step("by hand", this::byHand);
        step("planner", this::planner);
        step("teams", this::teams);
        step("settings", this::settings);
        step("settings copied", this::copied);
        step("pipes by hand", this::pipes);

        if (logic != null) logic(logic);
        if (heat != null) heat(heat);
        if (nether != null) nether(nether);
        if (gates != null) gates(gates);
        if (trains != null) trains(trains);
        express();
        drones();
        Part gear = gear();
        step("works map", this::worksMap);
        if (gear != null) step("swarm by day", () -> horde(gear));

        at(factory);
        fov(WIDE);
        step("bell", this::bell);
        step("bell in the bag", this::bellInTheBag);
        step("contents and all", this::contentsAndAll);
        step("advancements", this::advancements);
        if (mod.few) return;
        step("zoo", this::zoo);
        choir();
        step("attack", this::attack);
        step("swarm by night", () -> swarm("night", NIGHT, 33, 0, 31, 30, 9, 16, 54, 0, 34));
    }

    // ------------------------------------------------------------------ with another mod's list of recipes

    /** Everything we give to JEI: pages that are full, places to drag to, areas to click on, and the plus. */
    private void recipeList() throws Exception {
        factory = build(Demos.FACTORY);
        if (factory == null) throw new IllegalStateException("no factory");
        at(factory);
        step("recipe list", () -> {
            waitFor("JEI to be ready", 180_000, () -> client(() -> Jei.check != null));
            String says = client(() -> Jei.check.get());
            note("jei", says);
            if (!says.contains("works=true")) throw new IllegalStateException(says);
        });
        for (String page : Pages.all().keySet()) step("page " + page, () -> {
            client(() -> {
                Jei.open.accept(page);
                return null;
            });
            waitFor("the page " + page, 20_000, () -> client(() -> mc().screen != null));
            aside();
            Thread.sleep(700);
            mod.shot("31-jei-" + page.replace('_', '-'), true);
            close();
        });
        for (String name : new String[] {"fabricator_clips", "still", "mixer", "boiler_1"}) step("beside " + name, () -> {
            open(factory, name);
            Thread.sleep(700);
            String says = client(() -> Jei.look.get());
            note("jei_" + name, says);
            if (!says.contains("beside=true") || says.contains("click_on=0")) throw new IllegalStateException(says);
            mod.shot("30-beside-" + name.replace('_', '-'), true);
            close();
        });
        step("the plus", this::plus);
        Part logic = build("logic");
        if (logic == null) return;
        at(logic);
        step("drag into the constant board", () -> {
            look(-2.5, 2, -3, -4, 0, 0);
            Thread.sleep(2000);
            edit(-4, 0, 0);
            waitFor("the board", 20_000, () -> client(() -> mc().screen instanceof Takes));
            String says = client(() -> Jei.look.get());
            note("jei_board", says);
            if (!says.contains("beside=true") || says.contains("drag_to=0")) throw new IllegalStateException(says);
            client(() -> {
                List<Takes.Place> places = ((Takes) mc().screen).places("minecraft:coal");
                places.get(places.size() - 1).put().run();
                return null;
            });
            Thread.sleep(700);
            mod.shot("31-screen-coal-dragged", true);
            close();
        });
    }

    /** Words like "a=1 b=2" as facts of their own. */
    private void note(String name, String says) {
        for (String w : says.split(" ")) if (w.indexOf('=') > 0) facts.put(name + "." + w.substring(0, w.indexOf('=')), w.substring(w.indexOf('=') + 1));
    }

    /** Sets a fabricator to another recipe, with what that takes for two rounds in the pockets: it has to take the half. */
    private void plus() throws Exception {
        open(factory, "fabricator_clips");
        BlockPos at = factory.machines.get("fabricator_clips");
        String now = ask(p -> ((MachineBlockEntity) p.serverLevel().getBlockEntity(at)).recipe().id());
        Recipe to = Recipes.in(Category.CRAFT).stream().filter(r -> !r.id().equals(now) && r.tech() == null && r.in().size() == 2).findFirst().orElseThrow();
        server(p -> {
            p.getInventory().clearContent();
            for (Ing i : to.in()) p.getInventory().add(stack(i.item(), 2 * i.count()));
        });
        Thread.sleep(500);
        client(() -> {
            MachineFill.ask((MachineMenu) mc().player.containerMenu, to.id(), false);
            return null;
        });
        Thread.sleep(1000);
        server(p -> {
            if (!(p.serverLevel().getBlockEntity(at) instanceof MachineBlockEntity m) || m.recipe() == null || !m.recipe().id().equals(to.id())) {
                throw new IllegalStateException("the plus did not set the recipe " + to.id());
            }
            for (Ing i : to.in()) {
                int left = p.getInventory().countItem(ModItems.item(i.item()));
                if (left != i.count()) throw new IllegalStateException("the plus left " + left + " " + i.item() + " instead of " + i.count());
            }
        });
        mod.shot("30-screen-after-the-plus", true);
        close();
        empty();
    }

    /** The screen of settings by its command, and a preset and back: what is changed has to hold at once. */
    private void settings() throws Exception {
        String before = ask(p -> AllSettings.now(Setting.Side.WORLD).toString());
        client(() -> {
            mc().player.connection.sendCommand("clamorworks settings");
            return null;
        });
        waitFor("the settings", 20_000, () -> client(() -> mc().screen instanceof SettingsScreen));
        aside();
        Thread.sleep(900);
        mod.shot("31-screen-settings", true);
        close();
        for (String preset : List.of("calm", "normal")) {
            client(() -> {
                mc().player.connection.sendCommand("clamorworks settings preset " + preset);
                return null;
            });
            waitFor("the preset " + preset, 20_000, () -> ask(p -> AllSettings.preset(preset).fits(AllSettings.now(Setting.Side.WORLD))));
        }
        String after = ask(p -> AllSettings.now(Setting.Side.WORLD).toString());
        if (!after.equals(before)) throw new IllegalStateException("the settings were " + before + " and are " + after);
    }

    // ------------------------------------------------------------------ the other parts

    /** All of them at once, by the command, as a player would. */
    private void buildAll() throws Exception {
        look(Vec3.atBottomCenterOf(start).add(0, 1.62, 0), Vec3.atBottomCenterOf(start).add(0, 1.62, -10));
        client(() -> {
            mc().player.connection.sendCommand("clamorworks demo all");
            return null;
        });
        waitFor("demo all", 180_000, () -> ask(p -> Demos.standing("gear") != null));
    }

    /** A part of the demo: the one that stands, or a new one. */
    private Part part(String id) throws Exception {
        if (!mod.few) return build(id);
        Part p = ask(q -> Demos.standing(id));
        if (p == null) failures.add(id + " does not stand after demo all");
        return p;
    }

    /** Builds a part in its place. A part that can't be built is a failure, and the rest goes on. */
    private Part build(String id) throws Exception {
        Demos.Built b = ask(p -> Demos.buildBeside(id, p.serverLevel(), start, Direction.NORTH));
        if (b.part() == null) failures.add(id + " was not built: " + b.trouble());
        return b.part();
    }

    private void at(Part p) {
        site = p.site;
    }

    /** Waits for a part to do all it should, and notes its facts whether it does or not. */
    private void works(Part p, int seconds) {
        step(p.id(), () -> {
            long since = System.currentTimeMillis();
            try {
                waitFor(p.id() + " to work", seconds * 1000L, () -> ask(x -> Demos.check(p)).works());
                facts.put(p.id() + ".seconds_until_works", String.valueOf((System.currentTimeMillis() - since) / 1000));
            } finally {
                ask(x -> Demos.check(p)).all().forEach((k, v) -> facts.put(p.id() + "." + k, v));
                writeFacts();
            }
        });
    }

    private void screen(String name, Step open) {
        screen(name, open, Script::aside);
    }

    /** {@code then}: what is done once it is open, like putting the pointer somewhere. */
    private void screen(String name, Step open, Step then) {
        step("screen " + name, () -> {
            open.run();
            waitFor("the screen of " + name, 20_000, () -> client(() -> mc().screen != null));
            Thread.sleep(300);
            then.run();
            Thread.sleep(900);
            mod.shot("31-screen-" + name, true);
            close();
        });
    }

    private void logic(Part p) throws Exception {
        at(p);
        fov(WIDE);
        look(2, 4, -5, 1, 0.5, 3);
        works(p, 180);
        world("80-logic", 3, 4.5, -5, 1, 0.3, 3);
        fov(NEAR);
        world("81-logic-desks", 0.5, 2.2, -4.5, 0.5, 0.5, 0);
        world("82-logic-sign", 0, 1.5, -2.4, 0, 0.7, 0);
        world("83-sensor-and-cable", 4.5, 2.6, 0.8, 2, 1.2, 4);
        world("84-divider", 7, 2.4, 6.5, 4, 0.3, 9);
        screen("condition", () -> edit(5, 1, 0));
        screen("comparer", () -> edit(2, 0, 0));
        screen("calculator", () -> edit(-2, 0, 0));
        screen("constant-board", () -> edit(-4, 0, 0));
        screen("sensor", () -> edit(2, 1, 4));
        screen("divider", () -> use(site.at(4, 0, 9), Direction.UP, 3, 2.2, 7));
        screen("ledger", () -> key(GLFW.GLFW_KEY_O));
    }

    /** Presses a key once, as if at the keyboard. */
    private static void key(int key) throws Exception {
        client(() -> {
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(key));
            return null;
        });
    }

    /** Asks for the signal settings of a block, from near by. */
    private void edit(int x, int y, int z) throws Exception {
        look(x + 1.5, y + 2, z - 3, x, y, z);
        BlockPos pos = site.at(x, y, z);
        client(() -> {
            LogicNet.edit(pos);
            return null;
        });
    }

    /** A click with an empty hand on the middle of a block's side, from a place near by. */
    private void use(BlockPos pos, Direction side, double x, double y, double z) throws Exception {
        look(site.point(x, y, z), Vec3.atCenterOf(pos));
        Vec3 on = Vec3.atCenterOf(pos).add(side.getStepX() * 0.5, side.getStepY() * 0.5, side.getStepZ() * 0.5);
        client(() -> {
            mc().gameMode.useItemOn(mc().player, InteractionHand.MAIN_HAND, new BlockHitResult(on, side, pos, false));
            return null;
        });
    }

    private void heat(Part p) throws Exception {
        at(p);
        fov(WIDE);
        look(10, 9, -7, 9, 0, 12);
        works(p, 300);
        world("85-heat", 12, 13, -9, 11, 0, 13);
        fov(NEAR);
        world("86-reactor", -4, 4.2, 2, 1, 1.2, 8);
        world("87-exchanger-and-turbines", 15, 5.5, 1, 9, 0.8, 9);
        world("88-masts", 2, 6, 13, 0, 1, 25);
        world("89-pump-and-tunnel", 28, 3.2, 4, 31, 0.5, 9);
        world("90-stills", 32, 6.5, 24, 25, 1.2, 14);
        for (String name : new String[] {"reactor", "exchanger", "turbine_1", "mast_2", "bore_plates", "pump", "still_light"}) {
            step("screen " + name, () -> {
                open(p, name);
                mod.shot("31-screen-" + name.replace('_', '-'), true);
                close();
            });
        }
    }

    /** Lava, sound and the floor of the world, on land that only counts as nether. */
    private void nether(Part p) throws Exception {
        at(p);
        fov(WIDE);
        look(3, 14, -9, 3, 0, 12);
        works(p, 420);
        world("91-nether", 3, 15, -10, 3, 0, 13);
        fov(NEAR);
        world("91-lava-engines", -14, 4.5, -1, -12, 0.8, 6);
        world("91-echo-chamber", 0, 5, 3, 0, 1, 11);
        for (String name : new String[] {"echo_chamber", "deep_drill", "lava_engine_1", "din_dynamo", "hush_post"}) {
            step("screen " + name, () -> {
                open(p, name);
                mod.shot("31-screen-" + name.replace('_', '-'), true);
                close();
            });
        }
    }

    /** Two Echo Gates with a ring of fast belt between them. The veil is only up while somebody is within nine blocks. */
    private void gates(Part p) throws Exception {
        at(p);
        fov(WIDE);
        look(0, 11, -6, 0, 0, 14);
        works(p, 300);
        world("91-gates", 0, 12, -7, 0, 0, 14);
        fov(NEAR);
        step("echo gate", () -> {
            look(-19.5, 2.2, 7.5, -22, 1.6, 14);
            Thread.sleep(3000);
            mod.shot("91-echo-gate", false);
        });
        screen("echo-gate", () -> use(site.at(-22, 0, 14), Direction.SOUTH, -21.5, 1.8, 8.5));
    }

    private void trains(Part p) throws Exception {
        at(p);
        fov(WIDE);
        look(0, 12, -8, 0, 0, 20);
        // The gun wagon has to meet Skarn on its way, which may take it some rounds
        works(p, 420);
        world("98-trains", 0, 22, -10, 0, 0, 22);
        fov(NEAR);
        step("train being loaded", () -> {
            look(0.5, 2.8, 17.5, 3.6, 0.7, 22);
            standing(6, 22);
            mod.shot("98-train-loading", false);
        });
        step("train at the crossing", () -> {
            look(-16, 3, 17.5, -10, 0.5, 22);
            passing(-10, 22);
            mod.shot("98-train-at-the-crossing", false);
        });
        world("98-signals", -14.5, 2.2, 19, -12, 0.8, 21);
        step("oil at the tanks", () -> {
            look(17, 3.4, 15.5, 21, 0.6, 11);
            standing(22, 12);
            mod.shot("98-oil-at-the-tanks", false);
        });
        screen("station", () -> use(site.at(6, 0, 21), Direction.WEST, 3.5, 2, 19.5));
        screen("train-route", () -> {
            standing(6, 22);
            look(5.5, 2.6, 25.5, 5.5, 0.8, 22);
            server(q -> {
                // Sneaking and using any car shows the route; without sneaking an engine is a seat and a cargo car a chest
                CarEntity engine = car(q, CarKind.ENGINE);
                q.setShiftKeyDown(true);
                try {
                    engine.interact(q, InteractionHand.MAIN_HAND);
                } finally {
                    q.setShiftKeyDown(false);
                }
            });
        });
        screen("cargo-car", () -> {
            look(3.5, 2.6, 19.5, 3.5, 0.8, 22);
            // One that has just come in: the box shuts when the train goes
            waitFor("the yard to be empty", 60_000, () -> !ask(q -> front(q, site.at(6, 0, 22), 1, true)));
            standing(6, 22);
            server(q -> {
                car(q, CarKind.CARGO).interact(q, InteractionHand.MAIN_HAND);
            });
        });
        step("riding the train", () -> ride("98-riding-the-train", 8, () -> waitFor("it to go", 90_000, () -> ask(q -> own(q) > 0.6))));
        step("gun wagon against Skarn", () -> {
            look(25, 6, 13, 37, 0.5, 27);
            // They come up on their own floor at the right while the train is on the far side, a second or two before it gets here. Asked for while
            // it stands at the near side, so that it can't be past that already
            standing(10, -1);
            server(q -> p.again());
            caught("98-wagon-against-skarn", 33, 0, 30);
        });
    }

    /**
     * In the seat of the nearest engine, seen from behind. {@code when}: waits until it is about time for the picture, which is then the first
     * frame in which the train goes so fast, in blocks a second as the rider reads it.
     */
    private void ride(String name, double speed, Step when) throws Exception {
        server(q -> {
            if (!q.startRiding(car(q, CarKind.ENGINE), true)) throw new IllegalStateException("nobody gets into the engine");
        });
        try {
            waitFor("the seat", 20_000, () -> client(() -> mc().player.getVehicle() instanceof CarEntity));
            client(() -> {
                mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
                return null;
            });
            when.run();
            mod.shot(name, true, () -> riding() >= speed);
        } finally {
            client(() -> {
                mc().options.setCameraType(CameraType.FIRST_PERSON);
                return null;
            });
            server(q -> {
                q.stopRiding();
            });
        }
    }

    /** High-speed rail with a train on it, the bulk arms that load it, a gun car and a pole with a switch. */
    private void express() throws Exception {
        look(factory.site.point(-69, 12, 138), factory.site.point(-69, 0, 162));
        Part p = part("express");
        if (p == null) return;
        at(p);
        fov(WIDE);
        look(0, 16, -8, 0, 0, 16);
        works(p, 300);
        world("99-express", 0, 24, -12, 0, 0, 16);
        fov(NEAR);
        world("99-high-speed-rail-straight", 22, 1.8, 24.5, 30, 0.1, 28);
        world("99-high-speed-rail-corner", 36, 3, 23.5, 39.5, 0, 27.5);
        world("99-high-speed-rail-slope", -35.5, 2.6, 7, -40, 0.9, 12);
        world("99-gun-car", -13, 3.4, 19.5, -17, 1.2, 24);
        step("bulk arm loading the train", () -> {
            look(-38.4, 3, 24.6, -35.8, 0.8, 28.8);
            standing(-34, 28);
            Thread.sleep(600);
            mod.shot("99-bulk-arm-a", false);
            mod.shot("99-bulk-arm-b", false);
        });
        step("train at high speed", () -> {
            look(0, 4, 19, 2, 0.5, 28);
            caught("99-train-at-high-speed", 5, 0, 28);
        });
        step("cars on the corner", () -> {
            look(36, 3, 23.5, 39.5, 0, 27.5);
            caught("99-cars-on-the-corner", 40, 0, 23);
        });
        step("cars on the slope", () -> {
            look(-35.5, 2.6, 7, -40, 0.9, 12);
            caught("99-cars-on-the-slope", -40, 2, 16);
        });
        step("pole switched off", () -> {
            fov(WIDE);
            look(6.5, 4.6, 12.5, 5, 2, 20.5);
            mod.shot("99-pole-on", false);
            BlockPos lever = site.at(3, 0, 20);
            server(q -> {
                q.serverLevel().setBlockAndUpdate(lever, Blocks.REDSTONE_BLOCK.defaultBlockState());
            });
            try {
                Thread.sleep(2000);
                mod.shot("99-pole-off", false);
            } finally {
                server(q -> {
                    q.serverLevel().removeBlock(lever, false);
                });
            }
        });
        step("riding at high speed", () -> {
            // The engine of the gun car is further from here
            look(-33, 5, 21, -34, 0.5, 28);
            standing(-34, 28);
            ride("99-riding-at-high-speed", 30, () -> {
                waitFor("high speed", 90_000, () -> ask(q -> own(q) > 1.3));
                facts.put("rider_speed", String.format(Locale.ROOT, "%.1f", ask(Script::own) * 20));
            });
        });
        step("pole in hand", this::poleInHand);
    }

    /** Client: blocks a second of the train the player sits on, as the readout has it. */
    private static double riding() {
        TrainView train = mc().player.getVehicle() instanceof CarEntity car ? TrainView.of(car.trainId()) : null;
        return train == null ? 0 : train.perSecond();
    }

    /** What a pole would reach: on the plain floor, beside two machines of which it reaches one, and in a yard with poles of its own. */
    private void poleInHand() throws Exception {
        fov(WIDE);
        hold("line_post");
        look(24, 6, 8, 20, 0, 18);
        Thread.sleep(1800);
        mod.shot("99-pole-in-hand-floor", true);
        List<BlockPos> kilns = List.of(site.at(23, 0, 20), site.at(27, 0, 23));
        Block kiln = BuiltInRegistries.BLOCK.get(Clamorworks.id("arc_kiln"));
        server(q -> kilns.forEach(k -> q.serverLevel().setBlockAndUpdate(k, kiln.defaultBlockState())));
        try {
            Thread.sleep(2000);
            mod.shot("99-pole-in-hand-machines", true);
        } finally {
            server(q -> kilns.forEach(k -> q.serverLevel().removeBlock(k, false)));
        }
        hold("pylon");
        look(-36, 5.5, 14, -27, 0, 22);
        Thread.sleep(1800);
        mod.shot("99-pole-in-hand-yard", true);
        empty();
    }

    /** Blocks a tick of the train the player rides on. */
    private static double own(ServerPlayer p) {
        Train t = p.getVehicle() instanceof CarEntity c ? RailWorld.of(p.serverLevel()).net.train(c.trainId()) : null;
        return t == null ? 0 : t.speed();
    }

    /**
     * A picture of a train that is gone before one could take it: holds the game still when its front is near a rail. What the client shows is two or
     * three blocks behind that at high speed.
     */
    private void caught(String name, int x, int y, int z) throws Exception {
        BlockPos at = site.at(x, y, z);
        long end = System.currentTimeMillis() + 120_000;
        while (!ask(q -> {
            if (!front(q, at, 2.6, false)) return false;
            q.server.tickRateManager().setFrozen(true);
            return true;
        })) {
            if (System.currentTimeMillis() > end) throw new IllegalStateException("timed out waiting for a train at " + x + " " + z);
            Thread.sleep(15);
        }
        try {
            Thread.sleep(300);
            mod.shot(name, false);
        } finally {
            server(q -> {
                q.server.tickRateManager().setFrozen(false);
            });
        }
    }

    /** The nearest car of a kind. */
    private static CarEntity car(ServerPlayer p, CarKind kind) {
        return p.serverLevel().getEntitiesOfClass(CarEntity.class, p.getBoundingBox().inflate(60), c -> c.kind() == kind).stream()
                .min(Comparator.comparingDouble(c -> c.distanceToSqr(p))).orElseThrow(() -> new IllegalStateException("no " + kind.id + " near by"));
    }

    /** Waits until a train stands with its front at a rail. */
    private void standing(int x, int z) throws Exception {
        waitFor("a train at " + x + " " + z, 90_000, () -> ask(q -> front(q, site.at(x, 0, z), 1, true)));
    }

    /** Waits until the front of a moving train is just past a rail. */
    private void passing(int x, int z) throws Exception {
        waitFor("a train to pass " + x + " " + z, 120_000, () -> ask(q -> front(q, site.at(x, 0, z), 4, false)));
    }

    private static boolean front(ServerPlayer p, BlockPos at, double near, boolean stands) {
        for (Train t : RailWorld.of(p.serverLevel()).net.trains()) {
            RailGraph.Cell c = t.stepCell(t.noseStep());
            if (t.standing() == stands && new BlockPos(c.x, c.y, c.z).closerThan(at, near)) return true;
        }
        return false;
    }

    /** Built when the camera is there, to see them at it. */
    private void drones() throws Exception {
        look(factory.site.point(-76, 9, 76), factory.site.point(-76, 1, 96));
        Part p = part("drones");
        if (p == null) return;
        at(p);
        fov(WIDE);
        // In a short run they were done long ago
        if (!mod.few) step("drones at work", () -> {
            look(3, 7, -4, -1, 1, 14);
            // The plan stands there as a picture of itself after three seconds
            Thread.sleep(3500);
            mod.shot("91-plan-to-be-built", false);
            Thread.sleep(6000);
            mod.shot("92-drones-at-work", false);
            look(-3, 3.2, 5, -7, 1.5, 11);
            mod.shot("93-building", false);
        });
        works(p, 300);
        world("94-drones-done", 3, 7, -4, -1, 1, 14);
        fov(NEAR);
        world("95-drone-tower", 5, 5, 9, 0, 2, 16);
        world("96-tagged-chest", 1.2, 1.5, 2.4, 0, 0.4, 5);
        screen("drone-request", () -> use(site.at(0, 0, 5), Direction.SOUTH, 0.6, 1.8, 2.5), () -> {
            // The iron, to see what it costs
            click(0);
            aside();
        });
        Step tower = () -> {
            look(4, 3, 11, 0, 1, 16);
            BlockPos at = site.at(0, 0, 16);
            server(q -> {
                if (!(q.serverLevel().getBlockEntity(at) instanceof net.minecraft.world.MenuProvider m)) throw new IllegalStateException("no tower");
                q.openMenu(m);
            });
        };
        screen("drone-tower", tower);
        // The lines about the cost are in the middle
        screen("drone-tower-note", tower, Script::middle);
        step("plan in hand", () -> {
            look(-3, 3.5, 4, -7, 1, 11);
            server(q -> {
                q.getInventory().setItem(0, ModItems.stack("plan", 1));
                q.getInventory().selected = 0;
            });
            client(() -> mc().player.getInventory().selected = 0);
            Thread.sleep(800);
            BlockPos a = site.at(-9, 0, 9), b = site.at(-5, 3, 13);
            client(() -> {
                PlanNet.copy(a, b);
                return null;
            });
            Thread.sleep(1500);
            look(3, 4, 1, 3, 0, 9);
            Thread.sleep(1500);
            mod.shot("97-plan-preview", true);
            client(() -> {
                mc().options.keyShift.setDown(true);
                return null;
            });
            Thread.sleep(400);
            client(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            Thread.sleep(1500);
            client(() -> {
                mc().options.keyShift.setDown(false);
                return null;
            });
            if (client(() -> mc().screen == null)) throw new IllegalStateException("the plan's screen did not open");
            mod.shot("31-screen-plan", true);
            close();
        });
        step("plan placed from the map", this::planFromMap);
        empty();
    }

    /** With the plan that is in hand now the map is there for building: one click on it, on free land beside the part and in reach of the tower. */
    private void planFromMap() throws Exception {
        look(20, 9, 15, 20, 0, 17);
        Thread.sleep(2000);
        BlockPos at = site.at(20, 0, 15);
        int before = ask(q -> planned(q, at));
        key(GLFW.GLFW_KEY_M);
        waitFor("the map", 20_000, () -> client(() -> mc().screen != null));
        // The map begins where the player is
        middle();
        Thread.sleep(3000);
        mod.shot("42-works-map-with-a-plan", true);
        client(() -> {
            Screen map = mc().screen;
            map.mouseClicked(map.width / 2.0, map.height / 2.0, 0);
            map.mouseReleased(map.width / 2.0, map.height / 2.0, 0);
            return null;
        });
        Thread.sleep(1500);
        mod.shot("42-works-map-planned", true);
        close();
        waitFor("what was planned on the map", 30_000, () -> ask(q -> planned(q, at)) != before);
    }

    /** A number that changes with what is planned anywhere and what stands near a place. */
    private static int planned(ServerPlayer p, BlockPos at) {
        int n = Ghosts.of(p.serverLevel()).save(new CompoundTag(), p.registryAccess()).toString().length();
        for (BlockPos b : BlockPos.betweenClosed(at.offset(-4, 0, -4), at.offset(4, 5, 4))) if (!p.serverLevel().getBlockState(b).isAir()) n++;
        return n;
    }

    private Part gear() throws Exception {
        look(factory.site.point(0, 9, 140), factory.site.point(0, 1, 162));
        Part p = part("gear");
        if (p == null) return null;
        at(p);
        fov(NEAR);
        world("100-weapon-rack", -14, 2.2, -2.5, -14, 1.2, 4);
        world("101-vehicles", 2.5, 3.4, -11, 2.5, 1.6, 4);
        fov(WIDE);
        world("102-turrets", -2, 7, 3, 1, 0.5, 20);
        works(p, 240);
        fov(NEAR);
        world("103-flame-turret", -7.5, 2.6, 15.5, -4, 1, 18);
        world("104-long-gun", 4.5, 3.4, 6.5, 1, 1.4, 11);
        world("105-listening-post", 19, 4, 7, 15, 2, 12);
        world("106-lens-and-bolt", 12.5, 3, 11, 7, 0.8, 16);
        fov(WIDE);
        for (String gun : mod.few ? new String[] {"repeater_rifle", "flame_lance"} : new String[] {"repeater_rifle", "scatter_gun", "blast_launcher", "flame_lance"}) step("firing " + gun, () -> fire(gun, null));
        step("firing diamond clips", () -> fire("repeater_rifle", "diamond_clip"));
        step("firing an ember shell", () -> fire("blast_launcher", "ember_shell"));
        step("charges in the ground", this::charges);
        step("plug-ins", () -> {
            look(0, 2, -4, 0, 1, 4);
            server(q -> {
                EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
                List<ItemStack> suit = DemoGear.suit();
                for (int i = 0; i < slots.length; i++) q.setItemSlot(slots[i], suit.get(i));
            });
            Thread.sleep(1500);
            key(GLFW.GLFW_KEY_G);
            Thread.sleep(900);
            if (client(() -> mc().screen == null)) throw new IllegalStateException("the plug-in screen did not open");
            mod.shot("31-screen-plug-ins", true);
            close();
        });
        for (String rig : mod.few ? new String[] {"buggy", "walker"} : new String[] {"buggy", "crawler", "walker"}) step("driving the " + rig, () -> drive(rig));
        empty();
        return p;
    }

    /** All parts on the works map. By now every chunk of theirs has been mapped again since they were built, or soon will be. */
    private void worksMap() throws Exception {
        at(factory);
        // The middle of it all: everything lies within the eight chunks round a player that are mapped
        look(-28, 60, 62, -28, 0, 92);
        Thread.sleep(25_000);
        key(GLFW.GLFW_KEY_M);
        Thread.sleep(3000);
        if (client(() -> mc().screen == null)) throw new IllegalStateException("the map did not open");
        mod.shot("42-works-map", true);
        client(() -> mc().screen.mouseScrolled(mc().screen.width / 2.0, mc().screen.height / 2.0, 0, 1));
        Thread.sleep(2500);
        mod.shot("42-works-map-closer", true);
        close();
    }

    /** Eight hundred from all sides: all of them from high above, then those that come over the wall, seen from behind it. */
    private void horde(Part p) throws Exception {
        at(p);
        fov(WIDE);
        time(MORNING);
        look(0, 50, -24, 0, 0, 16);
        int before = Shots.deaths(), came = ask(q -> SkarnWorld.of(q.serverLevel(), false).swarm(site.at(0, 0, 16), 800, 36));
        facts.put("swarm_day_came", String.valueOf(came));
        Thread.sleep(1200);
        mod.shot("110-swarm-day-a-all", false);
        Thread.sleep(2000);
        mod.shot("110-swarm-day-b-all", false);
        stats("day", before);
        look(5, 2.6, 18.5, 1, 0.9, 32);
        // Columns come from wherever they like: some more straight ahead, so there is something to see over the wall
        server(q -> {
            SkarnWorld.spawn(q.serverLevel(), site.at(0, 0, 46), site.at(0, 0, 14), DemoCommand.wave(90, 0), 7);
        });
        waitFor("Skarn at the wall", 30_000, () -> ask(q -> q.serverLevel().getEntitiesOfClass(SkarnEntity.class,
                new AABB(site.point(-14, -2, 24), site.point(14, 6, 31))).size() >= 15));
        mod.shot("110-swarm-day-c-behind-the-wall", false);
        server(q -> discard(q, site.at(0, 0, 16), 150));
        writeFacts();
    }

    private void stats(String name, int before) throws Exception {
        Swarm.Stats s = ask(p -> SkarnWorld.of(p.serverLevel(), false).swarm().stats());
        double tick = ask(p -> p.server.getAverageTickTimeNanos() / 1e6);
        facts.put("swarm_" + name, String.format(Locale.ROOT, "%d awake, swarm %.2f ms (worst %.2f), tick %.2f ms, %d fps, %d killed",
                s.awake(), s.average(), s.worst(), tick, client(() -> mc().getFps()), Shots.deaths() - before));
    }

    /** A gun in the hand, fired over open grass at a group that comes running, out of the turrets' reach. Taken as it goes off, and again a moment later. */
    /** {@code load}: what it is to fire, or null for the plainest it takes. */
    private void fire(String gun, String load) throws Exception {
        boolean ember = "ember_shell".equals(load);
        int far = ember ? 26 : switch (gun) {
            case "flame_lance" -> 9;
            case "scatter_gun" -> 11;
            default -> 17;
        };
        server(q -> {
            q.getInventory().clearContent();
            q.getInventory().setItem(0, stack(gun, 1));
            if (load != null) q.getInventory().setItem(1, stack(load, 16));
            q.getInventory().selected = 0;
        });
        client(() -> mc().player.getInventory().selected = 0);
        look(48, 1.7, 0, 48, 0.8, far);
        int came = ask(q -> SkarnWorld.spawn(q.serverLevel(), site.at(48, 0, far + 2), site.at(48, 0, -30), new Waking.Wave(9, 2, 1, 0, 0), 2.5));
        if (came == 0) throw new IllegalStateException("nothing to shoot at");
        Thread.sleep(600);
        mod.use = true;
        int before = Shots.deaths();
        String name = "107-firing-" + (load == null ? gun : load).replace('_', '-');
        try {
            Thread.sleep(250);
            mod.shot(name + "-a", true, true);
            Thread.sleep(200);
            mod.shot(name + "-b", true);
            if (ember) {
                waitFor("the ember shell to hit", 15_000, () -> Shots.deaths() > before);
                mod.shot(name + "-c", false);
                mod.shot(name + "-d", false);
            }
        } finally {
            mod.use = false;
        }
        server(q -> {
            discard(q, site.at(48, 0, 0), 60);
            // Or the next picture is of flames
            for (BlockPos p : BlockPos.betweenClosed(site.at(20, -4, -12), site.at(76, 6, 54))) if (q.serverLevel().getBlockState(p).is(Blocks.FIRE)) q.serverLevel().removeBlock(p.immutable(), false);
        });
    }

    private static ItemStack stack(String id, int n) {
        ItemStack s = ModItems.stack(id, n);
        if (s.isEmpty()) throw new IllegalStateException("there is no " + id);
        return s;
    }

    /** Blast charges set into the grass, and Skarn that walk over them. */
    private void charges() throws Exception {
        look(48, 3.6, 5, 48, 0, 13);
        Block charge = BuiltInRegistries.BLOCK.getOptional(Clamorworks.id("blast_charge")).orElseThrow(() -> new IllegalStateException("there is no charge to set"));
        List<BlockPos> at = List.of(site.at(46, 0, 13), site.at(48, 0, 12), site.at(50, 0, 13));
        server(q -> at.forEach(p -> q.serverLevel().setBlockAndUpdate(p, charge.defaultBlockState())));
        Thread.sleep(2500);
        mod.shot("109-charges-in-the-ground", false);
        try {
            server(q -> {
                SkarnWorld.spawn(q.serverLevel(), site.at(48, 0, 22), site.at(48, 0, -30), new Waking.Wave(12, 0, 0, 0, 0), 3);
            });
            waitFor("a charge to go off", 40_000, () -> ask(q -> at.stream().anyMatch(p -> !q.serverLevel().getBlockState(p).is(charge))));
            mod.shot("109-charge-going-off", false);
        } finally {
            server(q -> {
                at.forEach(p -> q.serverLevel().removeBlock(p, false));
                discard(q, site.at(48, 0, 0), 60);
            });
        }
    }

    private static void discard(ServerPlayer p, BlockPos middle, double reach) {
        p.serverLevel().getEntitiesOfClass(SkarnEntity.class, new AABB(middle).inflate(reach)).forEach(SkarnEntity::discard);
    }

    /** In the seat for a moment, seen from behind, along the grass in front of the floor. */
    private void drive(String rig) throws Exception {
        look(-14, 3, -12, -10, 1, -8);
        int id = ask(q -> {
            for (Vehicle v : q.serverLevel().getEntitiesOfClass(Vehicle.class, new AABB(site.point(-60, -10, -40), site.point(60, 20, 50)))) {
                if (!v.rig.id.equals(rig)) continue;
                Vec3 at = site.point(-14, 0.1, -8);
                v.moveTo(at.x, at.y, at.z, Direction.EAST.toYRot(), 0);
                q.getAbilities().flying = false;
                q.onUpdateAbilities();
                if (!q.startRiding(v, true)) throw new IllegalStateException("nobody gets into the " + rig);
                return v.getId();
            }
            throw new IllegalStateException("the " + rig + " is gone");
        });
        waitFor("the seat of the " + rig, 20_000, () -> client(() -> mc().player.getVehicle() != null && mc().player.getVehicle().getId() == id));
        Vec3 from = ask(q -> q.serverLevel().getEntity(id).position());
        client(() -> {
            mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
            mc().player.setYRot(Direction.EAST.toYRot() - 35);
            mc().player.setXRot(18);
            mc().options.keyUp.setDown(true);
            return null;
        });
        try {
            Thread.sleep(2500);
            mod.shot("108-driving-" + rig, true);
        } finally {
            client(() -> {
                mc().options.keyUp.setDown(false);
                mc().options.setCameraType(CameraType.FIRST_PERSON);
                return null;
            });
        }
        double went = ask(q -> q.serverLevel().getEntity(id).position()).distanceTo(from);
        facts.put("driven_" + rig, String.format(Locale.ROOT, "%.1f", went));
        server(q -> {
            q.stopRiding();
        });
        Thread.sleep(500);
        if (went < 2) throw new IllegalStateException("the " + rig + " only went " + went + " blocks");
    }

    private void empty() throws Exception {
        server(p -> {
            p.getInventory().clearContent();
        });
    }

    /** Four hundred from all sides, seen from a place on the part's axes: when they come, and when the turrets are at them. */
    private void swarm(String name, int time, int x, int y, int z, double fromX, double fromY, double fromZ, double atX, double atY, double atZ) throws Exception {
        time(time);
        look(fromX, fromY, fromZ, atX, atY, atZ);
        BlockPos target = site.at(x, y, z);
        int before = Shots.deaths(), came = ask(p -> SkarnWorld.of(p.serverLevel(), false).swarm(target, 400, 36));
        facts.put("swarm_" + name + "_came", String.valueOf(came));
        Thread.sleep(5000);
        mod.shot("110-swarm-" + name + "-a", false);
        Thread.sleep(5000);
        mod.shot("110-swarm-" + name + "-b", false);
        // At player height, in the middle of it
        look(fromX, 3, fromZ, atX, 1, atZ);
        mod.shot("110-swarm-" + name + "-c", false);
        stats(name, before);
        server(p -> discard(p, target, 150));
        time(MORNING);
        writeFacts();
    }

    /** Every item in a big box, to see all the icons. */
    private void items() throws Exception {
        List<Item> all = new ArrayList<>();
        for (Item i : BuiltInRegistries.ITEM) if (BuiltInRegistries.ITEM.getKey(i).getNamespace().equals("clamorworks")) all.add(i);
        facts.put("items", String.valueOf(all.size()));
        for (int page = 0; page * 54 < all.size(); page++) {
            List<Item> some = all.subList(page * 54, Math.min(all.size(), page * 54 + 54));
            server(p -> {
                SimpleContainer box = new SimpleContainer(54);
                for (int i = 0; i < some.size(); i++) box.setItem(i, new ItemStack(some.get(i)));
                p.openMenu(new SimpleMenuProvider((id, inventory, player) -> ChestMenu.sixRows(id, inventory, box), Component.literal("Items")));
            });
            waitFor("the box of items", 20_000, () -> client(() -> mc().screen instanceof AbstractContainerScreen<?>));
            Thread.sleep(800);
            mod.shot("00-items-" + (page + 1), true);
            close();
        }
    }

    private void checkFacts() throws Exception {
        facts.putAll(ask(p -> Demos.check(factory)).all());
        // The same belts as the client has them: it runs a couple of ticks behind, so a few items may be on either side of an end
        int[] server = ask(p -> Part.beltItems(p.serverLevel(), factory)), client = client(() -> Part.beltItems(mc().level, factory));
        facts.put("server_belts", server[0] + " with " + server[1] + " items");
        facts.put("client_belts", client[0] + " with " + client[1] + " items");
        int fps = client(() -> mc().getFps());
        facts.put("fps", String.valueOf(fps));
        writeFacts();
        if (client[0] != server[0]) throw new IllegalStateException("the client has " + client[0] + " belts, the server " + server[0]);
        int off = Math.abs(client[1] - server[1]);
        if (client[1] == 0 || off > Math.max(8, server[1] / 25)) {
            throw new IllegalStateException("the client has " + client[1] + " items on belts, the server " + server[1]);
        }
    }

    private void research() throws Exception {
        open(factory, "reckoner");
        mod.shot("40-screen-reckoner", true);
        client(() -> {
            if (!press(mc().screen, "clamorworks.screen.research")) throw new IllegalStateException("no button to the research board");
            return null;
        });
        Thread.sleep(1500);
        mod.shot("41-research-board", true);
        client(() -> {
            for (int i = 0; i < 8; i++) mc().screen.mouseScrolled(mc().screen.width / 2.0, mc().screen.height / 2.0, 0, -1);
            return null;
        });
        Thread.sleep(800);
        mod.shot("41-research-board-zoomed-out", true);
        close();
    }

    // ------------------------------------------------------------------ keys and hands

    /** How it's made: with the pointer on an item in a chest, and with nothing in hand. */
    private void handbook() {
        step("how it's made, a page", () -> {
            server(p -> {
                p.getInventory().clearContent();
                SimpleContainer box = new SimpleContainer(54);
                for (String id : List.of("steam_engine", "logic_core", "iron_fabricator", "steel_ingot")) box.addItem(stack(id, 1));
                // Made in two ways
                box.setItem(MIDDLE_SLOT, stack("motor", 1));
                p.openMenu(new SimpleMenuProvider((id, inventory, player) -> ChestMenu.sixRows(id, inventory, box), Component.literal("How it's made")));
            });
            waitFor("the chest", 20_000, () -> client(() -> mc().screen instanceof AbstractContainerScreen<?>));
            double[] was = client(() -> new double[] {mc().mouseHandler.xpos(), mc().mouseHandler.ypos()});
            try {
                middle();
                Thread.sleep(900);
                mod.shot("44-item-pointed-at", true);
                client(() -> {
                    int h = GLFW.GLFW_KEY_H;
                    mc().keyboardHandler.keyPress(mc().getWindow().getWindow(), h, GLFW.glfwGetKeyScancode(h), GLFW.GLFW_PRESS, 0);
                    return null;
                });
                waitFor("the page", 10_000, () -> client(() -> mc().screen instanceof HandbookScreen));
                aside();
                Thread.sleep(900);
                mod.shot("44-how-its-made-page", true);
            } finally {
                client(() -> {
                    point(was[0], was[1]);
                    return null;
                });
            }
            close();
        });
        step("how it's made, the list", () -> {
            // At the sky, so no block is meant
            look(0, 60, 0, 0, 90, 10);
            key(GLFW.GLFW_KEY_H);
            waitFor("the list", 10_000, () -> client(() -> mc().screen instanceof HandbookScreen));
            aside();
            Thread.sleep(900);
            mod.shot("44-how-its-made-list", true);
            close();
        });
    }

    /** Relays out of ingots, made by hand: once taken back in the middle, when nothing may be lost, and once to the end. */
    private void byHand() throws Exception {
        String relay = "clamorworks:relay";
        Map<String, Integer> had = new LinkedHashMap<>();
        for (String s : "minecraft:iron_ingot minecraft:copper_ingot minecraft:coal minecraft:stone".split(" ")) had.put(s, 12);
        server(p -> {
            p.setGameMode(GameType.SURVIVAL);
            // The camera hangs in the air: what it is made of must not fall down and die
            p.getAbilities().mayfly = p.getAbilities().flying = p.getAbilities().invulnerable = true;
            p.onUpdateAbilities();
            p.getInventory().clearContent();
            had.forEach((id, n) -> p.getInventory().add(ModItems.stack(id, n)));
        });
        try {
            Thread.sleep(1000);
            client(() -> {
                Handbook.open(null, relay);
                return null;
            });
            waitFor("the page", 10_000, () -> client(() -> mc().screen instanceof HandbookScreen));
            Thread.sleep(900);
            mod.shot("45-by-hand", true);
            client(() -> {
                Hands.make(relay, 2);
                return null;
            });
            waitFor("busy hands", 10_000, () -> ask(p -> p.getInventory().countItem(ModItems.item("minecraft:iron_ingot")) < 12 || p.getInventory().countItem(ModItems.item("minecraft:copper_ingot")) < 12));
            Thread.sleep(1500);
            mod.shot("45-by-hand-at-work", true);
            if (!ask(p -> p.saveWithoutId(new CompoundTag()).contains("clamorworks_hands"))) throw new IllegalStateException("the queue isn't saved with the player");
            client(() -> {
                Hands.takeBack(0, relay);
                return null;
            });
            waitFor("empty hands", 10_000, () -> ask(p -> !p.saveWithoutId(new CompoundTag()).contains("clamorworks_hands")));
            // As ingots, or as the cogs and coils they were made into
            int[] left = ask(p -> new int[] {p.getInventory().countItem(ModItems.item("minecraft:iron_ingot")) + p.getInventory().countItem(ModItems.item("cog")) / 4 * 3,
                    p.getInventory().countItem(ModItems.item("minecraft:copper_ingot")) + p.getInventory().countItem(ModItems.item("wire_coil")) / 5 * 3});
            facts.put("hands_gave_back", left[0] + " iron and " + left[1] + " copper of 12 each");
            if (left[0] != 12 || left[1] != 12) throw new IllegalStateException("taken back: " + left[0] + " iron and " + left[1] + " copper of 12 each");
            client(() -> {
                Hands.make(relay, 2);
                return null;
            });
            Thread.sleep(800);
            close();
            Thread.sleep(600);
            mod.shot("45-by-hand-in-the-world", true);
            waitFor("two relays", 90_000, () -> ask(p -> p.getInventory().countItem(ModItems.item(relay)) >= 2));
        } finally {
            server(p -> {
                p.setGameMode(GameType.CREATIVE);
                p.getInventory().clearContent();
            });
        }
        close();
    }

    /** Thirty motors a minute, as a list and as a tree. */
    private void planner() throws Exception {
        client(() -> {
            PlannerScreen s = new PlannerScreen(null);
            s.pick("clamorworks:motor");
            mc().setScreen(s);
            return null;
        });
        Thread.sleep(900);
        mod.shot("45-planner", true);
        client(() -> {
            // The plate with the tree on it
            Screen s = mc().screen;
            int w = Mth.clamp(s.width - 16, 176, 380), h = Mth.clamp(s.height - 16, 200, 320);
            s.mouseClicked((s.width - w) / 2.0 + 88, (s.height - h) / 2.0 + 10, 0);
            return null;
        });
        Thread.sleep(900);
        mod.shot("45-planner-tree", true);
        close();
    }

    /** The board's Team page: with Everyone, when somebody else's team invites, and as the leader of one's own. All of it is ended again. */
    private void teams() throws Exception {
        List<String> names = List.of("Mirabel", "Otto", "Juno", "Tamsin");
        try {
            server(p -> {
                TeamBook book = Teams.book(p.server);
                for (String n : names) book.player(UUID.nameUUIDFromBytes(n.getBytes(StandardCharsets.UTF_8)), n);
                book.found(book.named("Otto"), "The Quiet Ones", 9);
                book.invite(book.named("Otto"), book.player(p.getUUID(), p.getGameProfile().getName()));
            });
            client(() -> {
                mc().setScreen(new TeamScreen(null));
                return null;
            });
            aside();
            Thread.sleep(1500);
            mod.shot("46-teams", true);
            client(() -> {
                TeamNet.found("The Night Shift");
                return null;
            });
            waitFor("a team", 20_000, () -> ask(p -> Teams.team(p) != Teams.EVERYONE));
            server(p -> {
                TeamBook book = Teams.book(p.server);
                int me = book.number(p.getUUID());
                book.invite(me, book.named("Mirabel"));
                book.join(book.named("Mirabel"), book.teamOf(me));
                book.invite(me, book.named("Juno"));
                book.ask(book.named("Tamsin"), book.teamOf(me));
            });
            Thread.sleep(2000);
            mod.shot("46-team-of-ones-own", true);
            if (ask(p -> Teams.research(p).research().done.size()) != 0) throw new IllegalStateException("a new team knows something already");
        } finally {
            server(p -> {
                TeamBook book = Teams.book(p.server);
                for (TeamBook.Team t : List.copyOf(book.teams())) book.disband(t);
            });
            close();
        }
    }

    /** The slot of a chest of six rows that is in the middle of the window. */
    private static final int MIDDLE_SLOT = 49;

    /** Into the corner, where it points at nothing. Like {@link #middle}, only while a screen is open: else it would turn the player. */
    private static void aside() throws Exception {
        client(() -> {
            point(2, 2);
            return null;
        });
    }

    private static void middle() throws Exception {
        client(() -> {
            point(mc().getWindow().getScreenWidth() / 2.0, mc().getWindow().getScreenHeight() / 2.0);
            return null;
        });
    }

    /** A left click on a slot of the open screen. */
    private static void click(int slot) throws Exception {
        client(() -> {
            if (!(mc().screen instanceof AbstractContainerScreen<?> s)) throw new IllegalStateException("no screen with slots");
            Slot at = s.getMenu().slots.get(slot);
            double x = corner(s, "leftPos") + at.x + 8, y = corner(s, "topPos") + at.y + 8;
            s.mouseClicked(x, y, 0);
            s.mouseReleased(x, y, 0);
            return null;
        });
    }

    private static int corner(AbstractContainerScreen<?> s, String name) throws ReflectiveOperationException {
        Field f = AbstractContainerScreen.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(s);
    }

    /** Moves the pointer, in the window's own pixels. What the system says about it is for the game's ears only. */
    private static void point(double x, double y) throws ReflectiveOperationException {
        Method move = MouseHandler.class.getDeclaredMethod("onMove", long.class, double.class, double.class);
        move.setAccessible(true);
        move.invoke(mc().mouseHandler, mc().getWindow().getWindow(), x, y);
    }

    /** Copies what a fabricator makes to a new one, with the two keys. They share theirs with the game, so here they get others. */
    private void copied() throws Exception {
        at(factory);
        BlockPos from = factory.machines.get("fabricator_cards"), to = site.at(58, 0, -6);
        BlockState kind = ask(p -> p.serverLevel().getBlockState(from));
        server(p -> {
            p.getInventory().clearContent();
            p.serverLevel().setBlockAndUpdate(to, kind);
        });
        try {
            rebind(Stamp.COPY_KEY, GLFW.GLFW_KEY_F15);
            rebind(Stamp.PASTE_KEY, GLFW.GLFW_KEY_F16);
            Vec3 a = Vec3.atBottomCenterOf(from), b = Vec3.atBottomCenterOf(to);
            look(a.add(0, 3.6, 2.6), a.add(0, 1.8, 0.4));
            key(GLFW.GLFW_KEY_F15);
            Thread.sleep(600);
            mod.shot("46-settings-copied", true);
            look(b.add(0, 3.2, 3), b.add(0, 1.6, 0.6));
            key(GLFW.GLFW_KEY_F16);
            Thread.sleep(600);
            mod.shot("46-settings-put-on", true);
            String want = ask(p -> recipe(p, from)), is = ask(p -> recipe(p, to));
            facts.put("settings_copied", want + " to " + is);
            if (want == null || !want.equals(is)) throw new IllegalStateException("the second fabricator makes " + is + ", not " + want);
        } finally {
            rebind(Stamp.COPY_KEY, GLFW.GLFW_KEY_C);
            rebind(Stamp.PASTE_KEY, GLFW.GLFW_KEY_X);
            server(p -> {
                p.serverLevel().removeBlock(to, false);
            });
        }
    }

    private static String recipe(ServerPlayer p, BlockPos at) {
        return p.serverLevel().getBlockEntity(at) instanceof MachineBlockEntity m && m.recipe() != null ? m.recipe().id() : null;
    }

    private static void rebind(String name, int key) throws Exception {
        client(() -> {
            for (KeyMapping k : mc().options.keyMappings) if (k.getName().equals(name)) k.setKey(InputConstants.Type.KEYSYM.getOrCreate(key));
            KeyMapping.resetMapping();
            return null;
        });
    }

    /** A pipe goes on from another without crouching, and the spanner turns a tunnel's mouth. */
    private void pipes() throws Exception {
        at(factory);
        BlockPos pipe = site.at(58, 0, -6), next = site.at(59, 0, -6), mouth = site.at(58, 0, -3);
        Block pipes = BuiltInRegistries.BLOCK.get(Clamorworks.id("pipe")), dive = BuiltInRegistries.BLOCK.get(Clamorworks.id("pipe_dive"));
        server(p -> {
            p.serverLevel().setBlockAndUpdate(pipe, pipes.defaultBlockState());
            p.serverLevel().setBlockAndUpdate(mouth, dive.defaultBlockState());
        });
        try {
            hold("pipe");
            use(pipe, Direction.EAST, 60.5, 2, -7.5);
            waitFor("a second pipe", 5_000, () -> ask(p -> p.serverLevel().getBlockState(next).is(pipes)));
            BlockState was = ask(p -> p.serverLevel().getBlockState(mouth));
            hold("spanner");
            use(mouth, Direction.UP, 59, 2, -5);
            waitFor("the tunnel to turn", 5_000, () -> ask(p -> p.serverLevel().getBlockState(mouth).is(dive) && p.serverLevel().getBlockState(mouth) != was));
        } finally {
            server(p -> {
                for (BlockPos b : List.of(pipe, next, mouth)) p.serverLevel().removeBlock(b, false);
                p.getInventory().clearContent();
            });
        }
    }

    private void hold(String id) throws Exception {
        server(p -> {
            p.getInventory().clearContent();
            ItemStack some = stack(id, 1);
            some.setCount(Math.min(8, some.getMaxStackSize()));
            p.getInventory().setItem(0, some);
            p.getInventory().selected = 0;
        });
        client(() -> mc().player.getInventory().selected = 0);
        waitFor("the " + id + " in hand", 5_000, () -> client(() -> mc().player.getMainHandItem().is(ModItems.item(id))));
    }

    /** The spanner takes the bell, and what it held comes along. */
    private void bellInTheBag() throws Exception {
        BlockPos bell = factory.machines.get("great_bell");
        int held = ask(p -> castings(p, bell)), got = ask(p -> {
            pickUp(p, bell);
            if (p.serverLevel().getBlockEntity(bell) instanceof MachineBlockEntity) throw new IllegalStateException("the bell is still there");
            if (p.getInventory().countItem(ModItems.item("great_bell")) == 0) throw new IllegalStateException("the bell is gone");
            int n = p.getInventory().countItem(ModItems.item("bell_cast"));
            for (ItemEntity e : p.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(bell).inflate(8))) if (e.getItem().is(ModItems.item("bell_cast"))) n += e.getItem().getCount();
            return n;
        });
        facts.put("bell_castings", held + " in it, " + got + " given back");
        empty();
        if (held == 0 || got != held) throw new IllegalStateException("the bell held " + held + " castings and gave back " + got);
    }

    /** As a player in survival does it, crouching. */
    private static void pickUp(ServerPlayer p, BlockPos at) {
        p.getInventory().clearContent();
        ItemStack spanner = stack("spanner", 1);
        p.getInventory().setItem(0, spanner);
        p.getInventory().selected = 0;
        p.setGameMode(GameType.SURVIVAL);
        p.setShiftKeyDown(true);
        try {
            spanner.useOn(new UseOnContext(p, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false)));
        } finally {
            p.setShiftKeyDown(false);
            p.setGameMode(GameType.CREATIVE);
        }
    }

    /** Charge, fluid and a begun cell stay on what the spanner picks up, and are back where it is put down. Mined, the cell comes out. */
    private void contentsAndAll() throws Exception {
        Map<String, CompoundTag> inside = new LinkedHashMap<>();
        inside.put("flywheel", TagParser.parseTag("{work:{stored:1500.0d}}"));
        inside.put("boiler", TagParser.parseTag("{tanks:[{fluid:\"water\",amount:70},{fluid:\"steam\",amount:30}]}"));
        inside.put("tank", TagParser.parseTag("{fluid:\"water\",amount:900}"));
        inside.put("ember_reactor", TagParser.parseTag("{work:{reactor:[2.0d,0.0d,0.0d,0.5d,0.1d,0.0d,0.0d,0.0d,0.0d],temp:400.0d}}"));
        BlockPos at = site.at(58, 0, -6);
        int cells = ask(p -> {
            ServerLevel level = p.serverLevel();
            AABB round = new AABB(at).inflate(6);
            for (Map.Entry<String, CompoundTag> e : inside.entrySet()) {
                Block block = BuiltInRegistries.BLOCK.get(Clamorworks.id(e.getKey()));
                level.setBlockAndUpdate(at, block.defaultBlockState());
                CompoundTag full = level.getBlockEntity(at).saveCustomOnly(p.registryAccess());
                full.merge(e.getValue());
                level.getBlockEntity(at).loadCustomOnly(full, p.registryAccess());
                String was = contents(p, at);
                pickUp(p, at);
                ItemStack item = ItemStack.EMPTY;
                for (ItemStack s : p.getInventory().items) if (s.is(block.asItem())) item = s;
                if (!(item.getItem() instanceof BlockItem placing)) throw new IllegalStateException("no " + e.getKey() + " in hand");
                placing.place(new BlockPlaceContext(p, InteractionHand.MAIN_HAND, item, new BlockHitResult(Vec3.atBottomCenterOf(at), Direction.UP, at, false)));
                String is = contents(p, at);
                if (!is.equals(was)) throw new IllegalStateException("the " + e.getKey() + " held " + was + " and now " + is);
                if (!e.getKey().equals("ember_reactor")) level.removeBlock(at, false);
            }
            level.destroyBlock(at, true, p);
            int n = 0;
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, round)) {
                if (e.getItem().is(ModItems.item("ember_cell")) && e.getItem().has(DataComponents.CUSTOM_DATA)) n += e.getItem().getCount();
                e.discard();
            }
            p.getInventory().clearContent();
            return n;
        });
        facts.put("spanner_keeps", String.join(", ", inside.keySet()));
        if (cells != 1) throw new IllegalStateException(cells + " begun cells fell out of the broken reactor");
    }

    private static String contents(ServerPlayer p, BlockPos at) {
        BlockEntity be = p.serverLevel().getBlockEntity(at);
        if (be == null) throw new IllegalStateException("nothing there");
        CompoundTag tag = be.saveCustomOnly(p.registryAccess());
        return tag.get("work") + " " + tag.get("tanks") + " " + tag.get("fluid") + " " + tag.get("amount");
    }

    private static int castings(ServerPlayer p, BlockPos bell) {
        if (!(p.serverLevel().getBlockEntity(bell) instanceof MachineBlockEntity m)) throw new IllegalStateException("no bell");
        return m.saveWithoutMetadata(p.registryAccess()).getCompound("work").getInt("casts");
    }

    /** The tab as this run has earned it, and with everything done. */
    private void advancements() throws Exception {
        List<String> done = ask(p -> {
            List<String> out = new ArrayList<>();
            for (AdvancementHolder a : steps(p)) if (p.getAdvancements().getOrStartProgress(a).isDone()) out.add(a.id().getPath().substring(STEPS.length()));
            return out;
        });
        facts.put("steps_done", done.size() + " of " + ask(p -> steps(p).size()) + ": " + String.join(" ", done));
        tab("45-advancements");
        server(p -> {
            for (AdvancementHolder a : steps(p)) for (String c : p.getAdvancements().getOrStartProgress(a).getRemainingCriteria()) p.getAdvancements().award(a, c);
        });
        Thread.sleep(1500);
        tab("45-advancements-all");
        // What this run has certainly seen: the bell rung, trains, drones and a plan built
        List<String> missing = new ArrayList<>(List.of("root", "bell", "train", "drone", "builder"));
        missing.removeAll(done);
        if (!missing.isEmpty()) throw new IllegalStateException("these steps should be done: " + missing);
    }

    private static final String STEPS = "works/";

    private static List<AdvancementHolder> steps(ServerPlayer p) {
        List<AdvancementHolder> out = new ArrayList<>();
        for (AdvancementHolder a : p.server.getAdvancements().getAllAdvancements()) if (a.id().getNamespace().equals(Clamorworks.MOD_ID) && a.id().getPath().startsWith(STEPS)) out.add(a);
        if (out.isEmpty()) throw new IllegalStateException("there are no advancements");
        return out;
    }

    private void tab(String name) throws Exception {
        client(() -> {
            ClientAdvancements known = mc().player.connection.getAdvancements();
            AdvancementHolder root = known.get(Clamorworks.id(STEPS + "root"));
            if (root == null) throw new IllegalStateException("the client knows no Clamorworks tab");
            mc().setScreen(new AdvancementsScreen(known));
            known.setSelectedTab(root, true);
            return null;
        });
        aside();
        Thread.sleep(1200);
        mod.shot(name, true);
        close();
    }

    private void zoo() throws Exception {
        // Go there first, so its chunks are loaded
        look(110, 12, -70, 110, 0, -46);
        Site zoo = ask(p -> Zoo.build(p.serverLevel(), site.at(110, 0, -60), Direction.NORTH));
        for (int grade = 0; grade < 4; grade++) {
            int z = Zoo.row(grade);
            look(zoo.point(6, 5, z - 15), zoo.point(6, 1.6, z));
            Thread.sleep(1500);
            mod.shot("50-skarn-grade-" + (grade + 1), false);
        }
        look(zoo.point(-5, 2.6, 5), zoo.point(-9, 0.8, 12));
        mod.shot("51-skarn-close", false);
        look(zoo.point(15, 2.6, 5), zoo.point(18, 1.6, 12));
        mod.shot("51-skarn-spire", false);
        look(zoo.point(4, 7, Zoo.row(4) - 12), zoo.point(4, 5, Zoo.row(4) + 9));
        Thread.sleep(1500);
        mod.shot("51-colossus-and-guards", false);
        // Its geodes would join in the attack
        server(p -> {
            for (int grade = 0; grade < 4; grade++) p.serverLevel().removeBlock(zoo.at(Zoo.GEODES_X, 0, Zoo.row(grade)), false);
            p.serverLevel().removeBlock(zoo.at(20, 0, Zoo.row(4) + 8), false);
            p.serverLevel().getEntitiesOfClass(SkarnEntity.class, new AABB(zoo.point(-30, -4, -10), zoo.point(30, 30, 110))).forEach(SkarnEntity::discard);
        });
    }

    /** A Mother Seam and its Colossus, a Howler and Stone Guards at work. Far in front of everything else, as he wrecks what stands near. */
    private void choir() throws Exception {
        at(factory);
        fov(WIDE);
        look(30, 9, -226, 0, 5, -214);
        BlockPos at = site.at(0, 0, -280);
        Demos.Built b = ask(p -> Demos.build("choir", p.serverLevel(), at, Direction.NORTH));
        Part p = b.part();
        if (p == null) {
            failures.add("choir was not built: " + b.trouble());
            return;
        }
        at(p);
        look(30, 9, 48, 0, 5, 62);
        // Each is noted in the tick in which it begins
        for (String move : new String[] {"rise", "rain", "roar"}) step("colossus " + move, () -> {
            waitFor("the Colossus to " + move, 120_000, () -> ask(q -> Demos.check(p)).all().getOrDefault("colossus_did", "").contains(move));
            Thread.sleep(move.equals("rise") ? 1500 : 500);
            mod.shot("52-colossus-" + move, false);
        });
        works(p, 240);
    }

    private void attack() throws Exception {
        time(NIGHT);
        client(() -> {
            mc().options.gamma().set(1.0);
            return null;
        });
        look(site.point(34, 8, 20), site.point(54, 0, 33));
        int before = Shots.deaths();
        BlockPos from = site.at(WAVE_X, 0, WAVE_Z), to = site.at(33, 0, 31);
        int came = ask(p -> SkarnWorld.spawn(p.serverLevel(), from, to, DemoCommand.wave(21, 0), 5));
        facts.put("wave", String.valueOf(came));
        waitFor("the wave to come near", 90_000, () -> ask(p -> !p.serverLevel().getEntitiesOfClass(SkarnEntity.class,
                new AABB(site.point(40, -3, 10), site.point(64, 12, 58))).isEmpty()));
        mod.shot("60-attack-far", false);
        waitFor("a turret to bring one down", 120_000, () -> Shots.deaths() > before);
        mod.shot("61-attack", false);
        look(site.point(38.5, 4, 23), site.point(48, 0.5, 30));
        mod.shot("62-attack-turrets", false);
        Thread.sleep(15_000);
        mod.shot("63-attack-later", false);
        synchronized (Shots.DEATHS) {
            facts.put("skarn_killed", Shots.DEATHS.toString());
        }
        int left = ask(p -> p.serverLevel().getEntitiesOfClass(SkarnEntity.class,
                new AABB(site.point(-60, -10, -20), site.point(120, 40, 100))).size());
        facts.put("skarn_left", String.valueOf(left));
        writeFacts();
    }

    private void bell() throws Exception {
        time(MORNING);
        open(factory, "great_bell");
        client(() -> {
            if (!(mc().player.containerMenu instanceof MachineMenu menu)) throw new IllegalStateException("no bell menu");
            MachineNet.ringBell(menu);
            return null;
        });
        waitFor("the bell's screen to close", 20_000, () -> client(() -> mc().screen == null));
        mod.shot("70-bell-ringing-a", false);
        mod.shot("71-bell-ringing-b", true);
        Thread.sleep(700);
        mod.shot("72-bell-ringing-c", false);
        int cards = ask(p -> p.getInventory().countItem(ModItems.item("star_card")));
        facts.put("star_cards_for_ringing", String.valueOf(cards));
        if (cards == 0) throw new IllegalStateException("ringing the bell gave no star cards");
    }

    // ------------------------------------------------------------------ pieces

    private void step(String name, Step s) {
        try {
            backToLife(name);
            s.run();
        } catch (Throwable t) {
            Shots.LOG.error("[shots] {} failed", name, t);
            failures.add(name + ": " + t.getMessage());
            try {
                close();
            } catch (Exception ignored) {
            }
        }
    }

    /** A player who died would fail every step that is still to come, and look at the wrong thing in the pictures. */
    private void backToLife(String before) throws Exception {
        if (!client(() -> mc().player != null && mc().player.isDeadOrDying())) return;
        Shots.LOG.error("[shots] the player has died before {}", before);
        failures.add("the player has died before " + before);
        client(() -> {
            mc().player.respawn();
            mc().setScreen(null);
            return null;
        });
        waitFor("a new life", 20_000, () -> client(() -> mc().player != null && !mc().player.isDeadOrDying()));
        server(p -> p.setGameMode(GameType.CREATIVE));
    }

    /** One picture of the demo, from a point towards a point. */
    private void world(String name, double x, double y, double z, double atX, double atY, double atZ) {
        if (mod.few && !FEW.contains(name)) return;
        step(name, () -> {
            look(x, y, z, atX, atY, atZ);
            mod.shot(name, false);
        });
    }

    private void look(double x, double y, double z, double atX, double atY, double atZ) throws Exception {
        look(site.point(x, y, z), site.point(atX, atY, atZ));
    }

    /** Puts the eye at a point, looking at another, and waits until the client has drawn what is there. */
    private void look(Vec3 eye, Vec3 at) throws Exception {
        Vec3 d = at.subtract(eye);
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z)), pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
        server(p -> {
            // Slimes that were there before spawning was turned off
            p.serverLevel().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(200), m -> !(m instanceof SkarnEntity)).forEach(Mob::discard);
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.connection.teleport(eye.x, eye.y - p.getEyeHeight(), eye.z, yaw, pitch);
        });
        waitFor("the camera", 30_000, () -> client(() -> mc().player.getEyePosition().distanceTo(eye) < 1.5
                && Math.abs(Mth.wrapDegrees(mc().player.getYRot() - yaw)) < 2));
        client(() -> {
            mc().player.getAbilities().flying = true;
            mc().player.setDeltaMovement(Vec3.ZERO);
            mc().getToasts().clear();
            return null;
        });
        Thread.sleep(900);
        long end = System.currentTimeMillis() + 30_000;
        for (int quiet = 0; quiet < 3 && System.currentTimeMillis() < end; ) {
            quiet = client(() -> mc().levelRenderer.hasRenderedAllSections()) ? quiet + 1 : 0;
            Thread.sleep(150);
        }
    }

    /** Stands in front of a machine of the demo and opens its screen. */
    private void open(Part p, String name) throws Exception {
        BlockPos pos = p.machines.get(name);
        if (pos == null) throw new IllegalStateException("the demo has no " + name);
        boolean bell = name.equals("great_bell");
        int r = bell ? 2 : 1;
        Vec3 middle = Vec3.atBottomCenterOf(pos);
        // Above the belts and the machine opposite, and near enough to keep the screen open
        look(middle.add(bell ? 4 : 1.5, bell ? 4 : 4.9, r + (bell ? 6 : 3)), middle.add(0, bell ? 3 : 1, 0));
        server(q -> {
            if (!(q.serverLevel().getBlockEntity(pos) instanceof MachineBlockEntity m)) throw new IllegalStateException("no " + name + " at " + pos);
            q.openMenu(m);
        });
        waitFor("the screen of " + name, 20_000, () -> client(() -> mc().player.containerMenu instanceof MachineMenu
                && mc().screen instanceof AbstractContainerScreen<?>));
        aside();
        Thread.sleep(900);
    }

    private void close() throws Exception {
        server(ServerPlayer::closeContainer);
        client(() -> {
            mc().setScreen(null);
            return null;
        });
        Thread.sleep(250);
    }

    private static void fov(int degrees) throws Exception {
        client(() -> {
            mc().options.fov().set(degrees);
            return null;
        });
    }

    private static void time(int of) throws Exception {
        server(p -> {
            p.serverLevel().setDayTime(of);
        });
    }

    private long beltTick() throws Exception {
        return client(() -> BeltWorld.of(mc().level).ticks());
    }

    private void writeFacts() throws Exception {
        StringBuilder text = new StringBuilder();
        facts.forEach((k, v) -> text.append(k).append(": ").append(v).append('\n'));
        for (String f : failures) text.append("FAILED ").append(f).append('\n');
        Files.writeString(mod.out.resolve("facts.txt"), text);
    }

    // ------------------------------------------------------------------ starting a world

    private void world() throws Exception {
        client(() -> {
            CreateWorldScreen.openFresh(mc(), mc().screen);
            return null;
        });
        waitFor("the create world screen", 60_000, () -> client(() -> mc().screen instanceof CreateWorldScreen));
        client(() -> {
            CreateWorldScreen s = (CreateWorldScreen) mc().screen;
            WorldCreationUiState ui = s.getUiState();
            ui.setName("Clamorworks");
            ui.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            ui.setAllowCommands(true);
            WorldCreationUiState.WorldTypeEntry flat = null;
            for (WorldCreationUiState.WorldTypeEntry e : ui.getNormalPresetList()) if (e.preset() != null && e.preset().is(WorldPresets.FLAT)) flat = e;
            if (flat == null) throw new IllegalStateException("no flat world type");
            ui.setWorldType(flat);
            if (!press(s, "selectWorld.create")) throw new IllegalStateException("no Create button");
            return null;
        });
        waitFor("the world", 600_000, () -> client(() -> {
            if (mc().screen != null && !(mc().screen instanceof ReceivingLevelScreen) && mc().level == null) press(mc().screen, "gui.proceed");
            return mc().level != null && mc().player != null && mc().screen == null;
        }));
        Thread.sleep(6000);
    }

    private static boolean press(Screen screen, String key) {
        for (var child : screen.children()) {
            if (child instanceof Button b && b.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals(key)) {
                b.onPress();
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ threads

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    /** Runs something on the client's thread and waits for it. */
    private static <T> T client(Callable<T> c) throws Exception {
        try {
            return mc().submit(() -> {
                try {
                    return c.call();
                } catch (Exception e) {
                    throw new CompletionException(e);
                }
            }).get(120, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw cause(e);
        }
    }

    /** Runs something on the server's thread, with the player, and waits for it. */
    private static <T> T ask(Function<ServerPlayer, T> f) throws Exception {
        MinecraftServer server = mc().getSingleplayerServer();
        if (server == null) throw new IllegalStateException("the world is gone");
        try {
            return server.submit(() -> f.apply(server.getPlayerList().getPlayers().get(0))).get(180, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            throw cause(e);
        }
    }

    private static void server(Consumer<ServerPlayer> c) throws Exception {
        ask(p -> {
            c.accept(p);
            return null;
        });
    }

    private static Exception cause(ExecutionException e) {
        Throwable t = e.getCause() instanceof CompletionException c && c.getCause() != null ? c.getCause() : e.getCause();
        return t instanceof Exception x ? x : new RuntimeException(t);
    }

    private static void waitFor(String what, long ms, Callable<Boolean> ok) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (!ok.call()) {
            if (System.currentTimeMillis() > end) throw new IllegalStateException("timed out waiting for " + what);
            Thread.sleep(250);
        }
    }
}
