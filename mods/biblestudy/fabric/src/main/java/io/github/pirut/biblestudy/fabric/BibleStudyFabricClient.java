package io.github.pirut.biblestudy.fabric;

import io.github.pirut.biblestudy.client.BibleClient;
import net.fabricmc.api.ClientModInitializer;

public final class BibleStudyFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        BibleClient.init();
    }
}
