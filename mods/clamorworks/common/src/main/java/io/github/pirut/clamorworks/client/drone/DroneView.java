package io.github.pirut.clamorworks.client.drone;

import io.github.pirut.clamorworks.client.ClientSink;
import io.github.pirut.clamorworks.client.WorldDraw;
import io.github.pirut.clamorworks.drone.ChunkFeed;
import io.github.pirut.clamorworks.drone.DroneContent;
import io.github.pirut.clamorworks.drone.DroneNet;
import io.github.pirut.clamorworks.drone.TagUse;
import io.github.pirut.clamorworks.drone.TowerMenu;
import io.github.pirut.clamorworks.drone.WishKind;
import io.github.pirut.clamorworks.drone.WishMenu;
import io.github.pirut.clamorworks.plan.PlanNet;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** What this client knows of drones, tags and plans, and where that is hooked into the game. */
public final class DroneView {
    private static final ChunkFeed.Mirror TAGS = new ChunkFeed.Mirror();
    private static final GhostWorld GHOSTS = new GhostWorld();
    private static final TowerRange RANGE = new TowerRange();
    /** Made late: models can't be asked for before the game has loaded its resources. */
    private static Drones drones;
    private static TagPlates plates;
    private static Level level;

    public static void init() {
        PlanClient.init();
        DroneNet.clientDrones = tag -> {
            fresh();
            drones().accept(tag);
        };
        DroneNet.clientPlates = tag -> {
            fresh();
            TAGS.accept(tag);
        };
        PlanNet.clientGhosts = tag -> {
            fresh();
            GHOSTS.ghosts.accept(tag);
        };
        PlanNet.clientMarks = tag -> {
            fresh();
            GHOSTS.marks.accept(tag);
        };
        TagUse.client = TAGS::get;
        PlanNet.clientGhost(GHOSTS::at);
        WorldDraw.solid((ps, buffers, camera, partial) -> {
            drones().draw(ps, buffers, camera, partial);
            if (plates == null) plates = new TagPlates(TAGS);
            plates.draw(ps, buffers, camera, partial);
        });
        WorldDraw.seeThrough(GHOSTS::draw);
        WorldDraw.seeThrough(PlanClient::draw);
        WorldDraw.seeThrough(RANGE::draw);
    }

    public static void register(ClientSink sink) {
        sink.blockEntity(DroneContent.TOWER_ENTITY.get(), TowerRenderer::new);
        sink.<TowerMenu, TowerScreen>screen(DroneContent.TOWER_MENU.get(), TowerScreen::new);
        for (WishKind k : WishKind.values()) sink.<WishMenu, WishScreen>screen(DroneContent.wishes(k), WishScreen::new);
    }

    private static Drones drones() {
        if (drones == null) drones = new Drones();
        return drones;
    }

    /** Another level, or another world: nothing known of the last one holds here. */
    private static void fresh() {
        Level now = Minecraft.getInstance().level;
        if (now == level) return;
        level = now;
        drones().clear();
        TAGS.clear();
        GHOSTS.clear();
        RANGE.clear();
        PlanClient.clear();
    }

    /** For the label at the crosshair: where the planned block is that somebody looks at, or null. */
    @Nullable
    public static BlockPos planned(Vec3 eye, HitResult hit) {
        return GHOSTS.seen(eye, hit);
    }

    /** What is planned at a place, or null. */
    @Nullable
    public static BlockState plannedAt(BlockPos pos) {
        return GHOSTS.at(pos);
    }

    public static void tick() {
        fresh();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        drones().tick();
        if (mc.player.tickCount % 40 == 0) {
            TAGS.trim(mc.player.blockPosition());
            GHOSTS.ghosts.trim(mc.player.blockPosition());
            GHOSTS.marks.trim(mc.player.blockPosition());
        }
        PlanClient.tick();
        RANGE.tick();
    }

    private DroneView() {}
}
