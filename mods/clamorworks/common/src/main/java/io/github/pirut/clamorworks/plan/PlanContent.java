package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.drone.DroneContent;
import io.github.pirut.clamorworks.world.BlockUse;
import io.github.pirut.clamorworks.world.PersonalDrones;
import io.github.pirut.lib.ServerEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;

/** Plans, markers and everything planned. */
public final class PlanContent {
    public static final Reg<Item> PLAN = DroneContent.item("plan", () -> new PlanItem(new Item.Properties().stacksTo(16), false));
    public static final Reg<Item> BOOK = DroneContent.item("plan_book", () -> new PlanItem(new Item.Properties().stacksTo(1), true));
    public static final Reg<Item> TAKE_DOWN = DroneContent.item("takedown_marker", () -> new PlanTool(new Item.Properties().stacksTo(1)));
    public static final Reg<Item> UPGRADE = DroneContent.item("upgrade_marker", () -> new PlanTool(new Item.Properties().stacksTo(1)));

    public static void init() {
        // Before the gear declares its plug-ins: with this there is a dock among them
        PersonalDrones.core = new DockWork();
        PlanNet.init();
        Ghosts.listen();
        Remote.hands = new RemoteWork();
        // A tool in the main hand works on blocks that would open otherwise
        BlockUse.listen((player, hand, hit) -> {
            if (!PlanTool.is(player.getMainHandItem())) return false;
            if (hand == InteractionHand.MAIN_HAND && player.level().isClientSide) PlanTool.click.run();
            return hand == InteractionHand.MAIN_HAND;
        });
        BlockUse.listen(HandWork::use);
        ServerEvents.onUseItem(HandWork::use);
        ServerEvents.onTick(HandWork::tickAll);
        ServerEvents.onTick(DockWork::tickAll);
        ServerEvents.onTick(PlanNet::tick);
        ServerEvents.onTick(RemoteWork::tick);
        ServerEvents.onStopped(server -> {
            Ghosts.clear();
            HandWork.clear();
            DockWork.clear();
            RemoteWork.clear();
        });
    }

    /** For the client's start-up code. */
    public static void onClick(Runnable click) {
        PlanTool.click = click;
    }

    private PlanContent() {}
}
