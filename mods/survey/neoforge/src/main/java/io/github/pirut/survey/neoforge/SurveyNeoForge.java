package io.github.pirut.survey.neoforge;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import io.github.pirut.survey.Discrepancies;
import io.github.pirut.survey.Placer;
import io.github.pirut.survey.Survey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

import java.util.Map;

@Mod(Survey.MOD_ID)
public final class SurveyNeoForge {
    public SurveyNeoForge() {
        Survey.init();
        NeoForge.EVENT_BUS.addListener(AddReloadListenerEvent.class, e -> e.addListener(new Reload()));
    }

    /** Reads {@code data/<namespace>/survey/discrepancy/*.json} whenever datapacks load (world start and /reload). */
    private static final class Reload extends SimpleJsonResourceReloadListener {
        Reload() {
            super(new Gson(), Discrepancies.FOLDER);
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
            Discrepancies.load(files);
            Placer.reset();
        }
    }
}
