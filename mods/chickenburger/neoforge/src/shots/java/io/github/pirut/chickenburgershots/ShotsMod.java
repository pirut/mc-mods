package io.github.pirut.chickenburgershots;

import io.github.pirut.chickenburger.neoforge.ChickenBurgerNeoForge;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Walks a real client through Chicken Burger and saves a screenshot of each screen, then quits. Runs only when
 * CHICKENBURGER_SHOTS_OUT is set (the CI workflow sets it); it is never in a release jar.
 */
@Mod("chickenburgershots")
public final class ShotsMod {
    static final Logger LOG = LoggerFactory.getLogger("chickenburgershots");
    private final Path out;
    private int titleTicks;
    private boolean started;
    private volatile String pendingName;
    private volatile CompletableFuture<Void> pendingDone;
    private int frames;

    public ShotsMod(IEventBus modBus) {
        String dir = System.getenv("CHICKENBURGER_SHOTS_OUT");
        out = dir == null ? null : Path.of(dir);
        if (out == null) return;
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> tick());
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> frame());
    }

    private void tick() {
        if (started) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            if (++titleTicks < 40) return;
            started = true;
            Thread t = new Thread(this::run, "Chicken Burger screenshots");
            t.setDaemon(true);
            t.start();
        }
    }

    private void frame() {
        if (pendingName == null) return;
        if (++frames < 4) return;
        String name = pendingName;
        CompletableFuture<Void> done = pendingDone;
        pendingName = null;
        Minecraft mc = Minecraft.getInstance();
        try {
            Screenshot.grab(out.toFile(), name + ".png", mc.getMainRenderTarget(), m -> {});
            done.complete(null);
        } catch (Throwable t) {
            done.completeExceptionally(t);
        }
    }

    private void shot(String name) throws Exception {
        Thread.sleep(400);
        CompletableFuture<Void> done = new CompletableFuture<>();
        frames = 0;
        pendingDone = done;
        pendingName = name;
        done.get(60, TimeUnit.SECONDS);
        LOG.info("[shots] saved {}", name);
    }

    private void show(Screen s, String name) throws Exception {
        run(() -> mc().setScreen(s));
        Thread.sleep(600);
        shot(name);
    }

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    private static <T> T call(Callable<T> c) throws Exception {
        try {
            return mc().submit(() -> {
                try {
                    return c.call();
                } catch (Exception e) {
                    throw new CompletionException(e);
                }
            }).get(60, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            throw new RuntimeException(e.getCause());
        }
    }

    private static void run(Runnable r) throws Exception {
        call(() -> {
            r.run();
            return null;
        });
    }

    private static void waitFor(String what, long ms, BooleanSupplier ok) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (!ok.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new IllegalStateException("timed out waiting for " + what);
            Thread.sleep(250);
        }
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

    private void run() {
        try {
            Files.createDirectories(out.resolve("screenshots"));
            script();
            Files.writeString(out.resolve("done"), "ok");
        } catch (Throwable t) {
            LOG.error("[shots] failed", t);
            try {
                Files.writeString(out.resolve("done"), "failed: " + t);
            } catch (Exception ignored) {
            }
        } finally {
            try {
                run(() -> mc().stop());
            } catch (Exception e) {
                Runtime.getRuntime().halt(0);
            }
        }
    }

    private void script() throws Exception {
        // A fresh survival world, so the hunger bar shows.
        run(() -> CreateWorldScreen.openFresh(mc(), mc().screen));
        waitFor("create world screen", 60_000, () -> mc().screen instanceof CreateWorldScreen);
        run(() -> {
            CreateWorldScreen s = (CreateWorldScreen) mc().screen;
            WorldCreationUiState ui = s.getUiState();
            ui.setName("Chicken Burger");
            ui.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL);
            ui.setAllowCommands(true);
            if (!press(s, "selectWorld.create")) throw new IllegalStateException("no Create button");
        });
        waitFor("world", 600_000, () -> {
            try {
                return call(() -> {
                    if (mc().screen != null && !(mc().screen instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen)
                            && mc().level == null) press(mc().screen, "gui.proceed");
                    return mc().level != null && mc().player != null && mc().screen == null;
                });
            } catch (Exception e) {
                return false;
            }
        });
        Thread.sleep(8000);

        // 1. The recipe: bread, cooked chicken, bread down the middle column of a crafting table.
        server(p -> {
            ServerLevel level = p.serverLevel();
            level.setDayTime(6000);
            level.setWeatherParameters(100000, 0, false, false);
            p.teleportTo(p.getX(), p.getY() + 12, p.getZ());
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.setXRot(-10);
            p.getInventory().clearContent();
            p.getInventory().setItem(0, new ItemStack(ChickenBurgerNeoForge.CHICKEN_BURGER.get(), 3));
            p.getInventory().setItem(1, new ItemStack(Items.BREAD, 16));
            p.getInventory().setItem(2, new ItemStack(Items.COOKED_CHICKEN, 8));
            p.getInventory().selected = 0;
            BlockPos table = p.blockPosition().below();
            level.setBlockAndUpdate(table, Blocks.CRAFTING_TABLE.defaultBlockState());
            p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new CraftingMenu(id, inv, ContainerLevelAccess.create(level, table)),
                    Component.translatable("container.crafting")));
            AbstractContainerMenu menu = p.containerMenu;
            if (!(menu instanceof CraftingMenu)) throw new IllegalStateException("crafting table did not open");
            // Slots 1-9 are the grid, row by row; 2, 5 and 8 are the middle column.
            menu.getSlot(2).set(new ItemStack(Items.BREAD));
            menu.getSlot(5).set(new ItemStack(Items.COOKED_CHICKEN));
            menu.getSlot(8).set(new ItemStack(Items.BREAD));
            menu.broadcastChanges();
        });
        waitFor("crafting screen", 30_000, () -> mc().screen instanceof CraftingScreen);
        Thread.sleep(1500);
        run(() -> mc().getToasts().clear());
        if (!call(() -> mc().player.containerMenu.getSlot(0).getItem().is(ChickenBurgerNeoForge.CHICKEN_BURGER.get())))
            throw new IllegalStateException("the recipe did not make a Chicken Burger");
        shot("01-recipe");
        server(p -> {
            p.containerMenu.getSlot(2).set(ItemStack.EMPTY);
            p.containerMenu.getSlot(5).set(ItemStack.EMPTY);
            p.containerMenu.getSlot(8).set(ItemStack.EMPTY);
            p.closeContainer();
            p.serverLevel().setBlockAndUpdate(p.blockPosition().below(), Blocks.AIR.defaultBlockState());
        });
        run(() -> mc().setScreen(null));

        // 2. Starving, burger in hand.
        server(p -> {
            p.getFoodData().setFoodLevel(2);
            p.getFoodData().setSaturation(0);
            p.setXRot(-10);
        });
        Thread.sleep(2000);
        run(() -> {
            mc().player.getInventory().selected = 0;
            mc().getToasts().clear();
        });
        Thread.sleep(500);
        shot("02-hungry");

        // 3. Eat it, by holding use like a player does.
        run(() -> mc().options.keyUse.setDown(true));
        waitFor("eating to start", 10_000, () -> mc().player.isUsingItem());
        Thread.sleep(800);
        shot("03-eating");
        waitFor("the hunger bar to fill", 10_000, () -> mc().player.getFoodData().getFoodLevel() == 20);
        run(() -> mc().options.keyUse.setDown(false));
        Thread.sleep(300);
        shot("04-full");
        boolean slowFalling = call(() -> mc().player.hasEffect(MobEffects.SLOW_FALLING));
        LOG.info("[shots] food {} saturation {} slow falling {}", call(() -> mc().player.getFoodData().getFoodLevel()),
                call(() -> mc().player.getFoodData().getSaturationLevel()), slowFalling);
        if (!slowFalling) throw new IllegalStateException("no Slow Falling after eating");

        // 4. Fluttering down, seen from the front.
        server(p -> {
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
        });
        run(() -> mc().options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        Thread.sleep(1500);
        shot("05-flutter");
        run(() -> mc().options.setCameraType(CameraType.FIRST_PERSON));
        LOG.info("[shots] all screenshots in {}", out);
    }

    private static void server(java.util.function.Consumer<ServerPlayer> action) throws Exception {
        call(() -> mc().getSingleplayerServer().submit(() -> {
            action.accept(mc().getSingleplayerServer().getPlayerList().getPlayers().get(0));
        }).get(30, TimeUnit.SECONDS));
    }
}
