package io.github.pirut.clamorworks.fabric;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import io.github.pirut.clamorworks.client.settings.SettingsView;

/** The settings behind Mod Menu's button. Only Mod Menu asks for this class, so it is never loaded without it. */
public final class ClamorworksModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return SettingsView::screen;
    }
}
