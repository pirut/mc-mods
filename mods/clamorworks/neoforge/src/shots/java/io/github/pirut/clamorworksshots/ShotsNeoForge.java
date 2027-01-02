package io.github.pirut.clamorworksshots;

import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Runs {@link Shots} on NeoForge. CI only: see ../shots. */
@Mod("clamorworksshots")
public final class ShotsNeoForge {
    public ShotsNeoForge() {
        Shots shots = Shots.start();
        if (shots == null) return;
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Pre.class, e -> shots.before());
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> shots.after());
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> shots.frame());
    }
}
