package io.github.pirut.clamorworksshots;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.DemoCommand;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.demo.DemoGear;
import io.github.pirut.clamorworks.demo.Demos;
import io.github.pirut.clamorworks.demo.Part;
import io.github.pirut.clamorworks.demo.Site;
import io.github.pirut.clamorworks.demo.Zoo;
import io.github.pirut.clamorworks.gear.GearNet;
import io.github.pirut.clamorworks.gear.Vehicle;
import io.github.pirut.clamorworks.logic.LogicNet;
import io.github.pirut.clamorworks.logistics.BeltWorld;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.MachineNet;
import io.github.pirut.clamorworks.plan.PlanNet;
import io.github.pirut.clamorworks.rail.CarEntity;
import io.github.pirut.clamorworks.rail.RailWorld;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.skarn.Swarm;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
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
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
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

    private final ShotsMod mod;
    private final Map<String, String> facts = new LinkedHashMap<>();
    private final List<String> failures = new ArrayList<>();
    /** The part of the demo the camera is at: places are on its axes. */
    private Site site;
    private Part factory;
    /** Where the player stood at first: every part's place follows from it. */
    private BlockPos start;

    Script(ShotsMod mod) {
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
            ShotsMod.LOG.error("[shots] stopped", t);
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
            level.setDayTime(MORNING);
            level.setWeatherParameters(1000000, 0, false, false);
            p.getInventory().clearContent();
            start = p.blockPosition();
        });
        long built = System.currentTimeMillis();
        factory = build(Demos.FACTORY);
        if (factory == null) throw new IllegalStateException("no factory");
        at(factory);
        // These take a while to get going, so they start now. The others begin when the camera is there
        Part logic = build("logic"), heat = build("heat"), trains = build("trains");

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
        step("din map", () -> {
            client(() -> {
                MachineNet.openDinMap.run();
                return null;
            });
            Thread.sleep(3000);
            mod.shot("42-din-map", true);
            close();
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

        if (logic != null) logic(logic);
        if (heat != null) heat(heat);
        if (trains != null) trains(trains);
        drones();
        Part gear = gear();
        step("works map", this::worksMap);
        if (gear != null) step("swarm by day", () -> horde(gear));

        at(factory);
        fov(WIDE);
        step("zoo", this::zoo);
        step("bell", this::bell);
        step("attack", this::attack);
        step("swarm by night", () -> swarm("night", NIGHT, 33, 0, 31, 30, 9, 16, 54, 0, 34));
    }

    // ------------------------------------------------------------------ the other parts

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
        step("screen " + name, () -> {
            open.run();
            waitFor("the screen of " + name, 20_000, () -> client(() -> mc().screen != null));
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
        screen("ledger", () -> client(() -> {
            LogicNet.openLedger.run();
            return null;
        }));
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

    private void trains(Part p) throws Exception {
        at(p);
        fov(WIDE);
        look(0, 12, -8, 0, 0, 20);
        works(p, 300);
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
        step("riding the train", () -> {
            server(q -> {
                if (!q.startRiding(car(q, CarKind.ENGINE), true)) throw new IllegalStateException("nobody gets into the engine");
            });
            try {
                waitFor("the seat", 20_000, () -> client(() -> mc().player.getVehicle() instanceof CarEntity));
                client(() -> {
                    mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
                    return null;
                });
                Thread.sleep(3000);
                mod.shot("98-riding-the-train", true);
            } finally {
                client(() -> {
                    mc().options.setCameraType(CameraType.FIRST_PERSON);
                    return null;
                });
                server(q -> {
                    q.stopRiding();
                });
            }
        });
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
        Part p = build("drones");
        if (p == null) return;
        at(p);
        fov(WIDE);
        step("drones at work", () -> {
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
        screen("drone-request", () -> use(site.at(0, 0, 5), Direction.SOUTH, 0.6, 1.8, 2.5));
        screen("drone-tower", () -> {
            look(4, 3, 11, 0, 1, 16);
            BlockPos tower = site.at(0, 0, 16);
            server(q -> {
                if (!(q.serverLevel().getBlockEntity(tower) instanceof net.minecraft.world.MenuProvider m)) throw new IllegalStateException("no tower");
                q.openMenu(m);
            });
        });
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
        empty();
    }

    private Part gear() throws Exception {
        look(factory.site.point(0, 9, 140), factory.site.point(0, 1, 162));
        Part p = build("gear");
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
        for (String gun : new String[] {"repeater_rifle", "scatter_gun", "blast_launcher", "flame_lance"}) step("firing " + gun, () -> fire(gun));
        step("plug-ins", () -> {
            look(0, 2, -4, 0, 1, 4);
            server(q -> {
                EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
                List<ItemStack> suit = DemoGear.suit();
                for (int i = 0; i < slots.length; i++) q.setItemSlot(slots[i], suit.get(i));
            });
            Thread.sleep(1500);
            client(() -> {
                GearNet.openPlugs.run();
                return null;
            });
            Thread.sleep(900);
            if (client(() -> mc().screen == null)) throw new IllegalStateException("the plug-in screen did not open");
            mod.shot("31-screen-plug-ins", true);
            close();
        });
        for (String rig : new String[] {"buggy", "crawler", "walker"}) step("driving the " + rig, () -> drive(rig));
        empty();
        return p;
    }

    /** All parts on the works map. By now every chunk of theirs has been mapped again since they were built, or soon will be. */
    private void worksMap() throws Exception {
        at(factory);
        // The middle of it all: everything lies within the eight chunks round a player that are mapped
        look(-28, 60, 62, -28, 0, 92);
        Thread.sleep(25_000);
        client(() -> {
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_M));
            return null;
        });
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
        int before = ShotsMod.deaths(), came = ask(q -> SkarnWorld.of(q.serverLevel()).swarm(site.at(0, 0, 16), 800, 36));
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
        Swarm.Stats s = ask(p -> SkarnWorld.of(p.serverLevel()).swarm().stats());
        double tick = ask(p -> p.server.getAverageTickTimeNanos() / 1e6);
        facts.put("swarm_" + name, String.format(Locale.ROOT, "%d awake, swarm %.2f ms (worst %.2f), tick %.2f ms, %d fps, %d killed",
                s.awake(), s.average(), s.worst(), tick, client(() -> mc().getFps()), ShotsMod.deaths() - before));
    }

    /** A gun in the hand, fired over open grass at a group that comes running, out of the turrets' reach. Taken as it goes off, and again a moment later. */
    private void fire(String gun) throws Exception {
        int far = switch (gun) {
            case "flame_lance" -> 9;
            case "scatter_gun" -> 11;
            default -> 17;
        };
        server(q -> {
            q.getInventory().clearContent();
            q.getInventory().setItem(0, ModItems.stack(gun, 1));
            q.getInventory().selected = 0;
        });
        client(() -> mc().player.getInventory().selected = 0);
        look(48, 1.7, 0, 48, 0.8, far);
        int came = ask(q -> SkarnWorld.spawn(q.serverLevel(), site.at(48, 0, far + 2), site.at(48, 0, -30), new Waking.Wave(9, 2, 1, 0, 0), 2.5));
        if (came == 0) throw new IllegalStateException("nothing to shoot at");
        Thread.sleep(600);
        mod.use = true;
        String name = "107-firing-" + gun.replace('_', '-');
        try {
            Thread.sleep(250);
            mod.shot(name + "-a", true, true);
            Thread.sleep(200);
            mod.shot(name + "-b", true);
        } finally {
            mod.use = false;
        }
        server(q -> discard(q, site.at(48, 0, 0), 60));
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
        int before = ShotsMod.deaths(), came = ask(p -> SkarnWorld.of(p.serverLevel()).swarm(target, 400, 36));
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
        // The button to the board lies between the card slots and the inventory
        client(() -> {
            if (!(mc().screen instanceof AbstractContainerScreen<?> s)) throw new IllegalStateException("the reckoner's screen is gone");
            for (int y = 48; y < 74 && mc().screen == s; y += 3) s.mouseClicked(s.getGuiLeft() + 30, s.getGuiTop() + y, 0);
            if (mc().screen == s) throw new IllegalStateException("no button to the research board");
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

    private void zoo() throws Exception {
        // Go there first, so its chunks are loaded
        look(110, 12, -14, 110, 0, 10);
        Site zoo = ask(p -> Zoo.build(p.serverLevel(), site.at(110, 0, -4), Direction.NORTH));
        for (int grade = 0; grade < 4; grade++) {
            int z = Zoo.row(grade);
            look(zoo.point(2, 4.5, z - 12), zoo.point(2, 1.6, z));
            Thread.sleep(1500);
            mod.shot("50-skarn-grade-" + (grade + 1), false);
        }
        look(zoo.point(-5, 2.6, 5), zoo.point(-9, 0.8, 12));
        mod.shot("51-skarn-close", false);
        // Its geodes would join in the attack
        server(p -> {
            for (int grade = 0; grade < 4; grade++) p.serverLevel().removeBlock(zoo.at(Zoo.GEODES_X, 0, Zoo.row(grade)), false);
            p.serverLevel().getEntitiesOfClass(SkarnEntity.class, new AABB(zoo.point(-30, -4, -10), zoo.point(30, 20, 80))).forEach(SkarnEntity::discard);
        });
    }

    private void attack() throws Exception {
        time(NIGHT);
        client(() -> {
            mc().options.gamma().set(1.0);
            return null;
        });
        look(site.point(34, 8, 20), site.point(54, 0, 33));
        int before = ShotsMod.deaths();
        BlockPos from = site.at(WAVE_X, 0, WAVE_Z), to = site.at(33, 0, 31);
        int came = ask(p -> SkarnWorld.spawn(p.serverLevel(), from, to, DemoCommand.wave(21, 0), 5));
        facts.put("wave", String.valueOf(came));
        waitFor("the wave to come near", 90_000, () -> ask(p -> !p.serverLevel().getEntitiesOfClass(SkarnEntity.class,
                new AABB(site.point(40, -3, 10), site.point(64, 12, 58))).isEmpty()));
        mod.shot("60-attack-far", false);
        waitFor("a turret to bring one down", 120_000, () -> ShotsMod.deaths() > before);
        mod.shot("61-attack", false);
        look(site.point(38.5, 4, 23), site.point(48, 0.5, 30));
        mod.shot("62-attack-turrets", false);
        Thread.sleep(15_000);
        mod.shot("63-attack-later", false);
        synchronized (ShotsMod.DEATHS) {
            facts.put("skarn_killed", ShotsMod.DEATHS.toString());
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
            s.run();
        } catch (Throwable t) {
            ShotsMod.LOG.error("[shots] {} failed", name, t);
            failures.add(name + ": " + t.getMessage());
            try {
                close();
            } catch (Exception ignored) {
            }
        }
    }

    /** One picture of the demo, from a point towards a point. */
    private void world(String name, double x, double y, double z, double atX, double atY, double atZ) {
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
