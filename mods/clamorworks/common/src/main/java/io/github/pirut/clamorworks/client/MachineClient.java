package io.github.pirut.clamorworks.client;

import io.github.pirut.clamorworks.client.screen.DinScreen;
import io.github.pirut.clamorworks.client.screen.ForkHud;
import io.github.pirut.clamorworks.client.screen.Handbook;
import io.github.pirut.clamorworks.client.screen.LookHud;
import io.github.pirut.clamorworks.client.screen.MachineScreen;
import io.github.pirut.clamorworks.client.team.TeamScreen;
import io.github.pirut.clamorworks.core.MachineSpec;
import io.github.pirut.clamorworks.machine.Hands;
import io.github.pirut.clamorworks.machine.MachineContent;
import io.github.pirut.clamorworks.machine.MachineMenu;
import io.github.pirut.clamorworks.machine.MachineNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

/** The client side of the machines: renderer, screens, and the messages about research. */
public final class MachineClient {
    /** The connection {@link ClientTech} is about. */
    private static ClientPacketListener connection;

    public static void init() {
        Handbook.init();
        MachineNet.clientTech = tag -> {
            freshConnection();
            ClientTech.accept(tag);
        };
        Hands.client = tag -> {
            freshConnection();
            ClientHands.accept(tag);
        };
        MachineNet.seen = LookHud::seen;
        TeamScreen.listen();
        MachineNet.openDinMap = () -> Minecraft.getInstance().setScreen(new DinScreen(null));
    }

    public static void register(ClientSink sink) {
        sink.blockEntity(MachineContent.ENTITY.get(), MachineRenderer::new);
        for (MachineSpec spec : MachineSpec.values()) sink.<MachineMenu, MachineScreen>screen(MachineContent.menu(spec), MachineScreen::new);
    }

    public static void tick() {
        freshConnection();
        ClientHands.tick();
        ForkHud.tick();
    }

    /** Another world: its research comes with its first message. */
    private static void freshConnection() {
        ClientPacketListener now = Minecraft.getInstance().getConnection();
        if (now == connection) return;
        connection = now;
        ClientTech.forget();
        ClientHands.forget();
    }

    private MachineClient() {}
}
