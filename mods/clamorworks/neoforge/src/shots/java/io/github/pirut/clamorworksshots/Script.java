package io.github.pirut.clamorworksshots;

import io.github.pirut.clamorworks.DemoCommand;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.logistics.BeltWorld;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.MachineNet;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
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
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * What the driver does, in order. Runs on its own thread and hands work to the client and the server. Places are in the
 * demo's own axes ({@link DemoCommand.Site#point}): x to the right, z away, y up. A step that fails is noted and the rest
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
    private DemoCommand.Site site;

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
            site = DemoCommand.demo(level, p.blockPosition(), Direction.NORTH);
        });
        long built = System.currentTimeMillis();

        step("items", this::items);
        world("01-loops", 0, 17, -12, 0, 0, 10);

        step("running", () -> {
            waitFor("the demo to work", 480_000, () -> "true".equals(ask(p -> DemoCommand.facts(site)).get("works")));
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
        world("08-merge", -8, 6, 24, -2, 0, 31);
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

        for (String name : new String[] {"burner_drill", "bore_copper_1", "stone_kiln", "arc_kiln_copper_1", "fabricator_cards", "fabricator_clips",
                "diamond_fabricator", "mixer", "still", "boiler_1", "steam_engine_1", "flywheel", "great_bell"}) {
            step("screen " + name, () -> {
                open(name);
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

        fov(WIDE);
        step("zoo", this::zoo);
        step("attack", this::attack);
        step("bell", this::bell);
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
        facts.putAll(ask(p -> DemoCommand.facts(site)));
        // The same belts as the client has them: it runs a couple of ticks behind, so a few items may be on either side of an end
        int[] server = ask(p -> DemoCommand.beltItems(site.level, site)), client = client(() -> DemoCommand.beltItems(mc().level, site));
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
        open("reckoner");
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
        close();
    }

    private void zoo() throws Exception {
        // Go there first, so its chunks are loaded
        look(-110, 12, -14, -110, 0, 10);
        DemoCommand.Site zoo = ask(p -> DemoCommand.zoo(p.serverLevel(), site.at(-110, 0, -4), Direction.NORTH));
        for (int grade = 0; grade < 4; grade++) {
            int z = DemoCommand.Site.zooRow(grade);
            look(zoo.point(2, 4.5, z - 12), zoo.point(2, 1.6, z));
            Thread.sleep(1500);
            mod.shot("50-skarn-grade-" + (grade + 1), false);
        }
        look(zoo.point(-5, 2.6, 5), zoo.point(-9, 0.8, 12));
        mod.shot("51-skarn-close", false);
        // Its geodes would join in the attack
        server(p -> {
            for (int grade = 0; grade < 4; grade++) p.serverLevel().removeBlock(zoo.at(18, 0, DemoCommand.Site.zooRow(grade)), false);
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
        open("great_bell");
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
    private void open(String name) throws Exception {
        BlockPos pos = site.machines.get(name);
        boolean bell = name.equals("great_bell");
        int r = bell ? 2 : 1;
        Vec3 middle = Vec3.atBottomCenterOf(pos);
        // Above the belts and the machine opposite, and near enough to keep the screen open
        look(middle.add(bell ? 4 : 1.5, bell ? 4 : 4.9, r + (bell ? 6 : 3)), middle.add(0, bell ? 3 : 1, 0));
        server(p -> {
            if (!(p.serverLevel().getBlockEntity(pos) instanceof MachineBlockEntity m)) throw new IllegalStateException("no " + name + " at " + pos);
            p.openMenu(m);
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
