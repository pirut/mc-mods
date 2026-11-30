package io.github.pirut.axismundi.playtest;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = PlaytestMod.MOD_ID, dist = Dist.CLIENT)
public final class NeoForgePlaytest {
    public NeoForgePlaytest() {
        if (io.github.pirut.axismundi.retail.PackTest.enabled()) {
            var test = new io.github.pirut.axismundi.retail.PackTest();
            NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> test.tick(net.minecraft.client.Minecraft.getInstance()));
            NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Post event) -> test.afterFrame());
            return;
        }
        PlaytestMod driver = new PlaytestMod();
        if (driver.out == null) return;
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> driver.tick());
        NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Post e) -> driver.afterFrame());
        NeoForge.EVENT_BUS.addListener((ClientChatReceivedEvent e) -> driver.chat(e.getMessage()));
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent e) -> {
            boolean sky = e.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY;
            if (sky || e.getStage() == RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS)
                driver.sampleFog(sky, e.getCamera().getPosition().y);
        });
    }
}
