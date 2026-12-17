package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The plain Fabric test registry only contains vanilla items. Check the real data files by ID on both loaders. */
class SurvivalContentTest {
    private static JsonObject data(String path) throws IOException {
        try (var stream = SurvivalContentTest.class.getResourceAsStream("/data/microcosm/" + path + ".json")) {
            assertNotNull(stream, path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test void eachHarvestHasOneUnconditionalRollAndNoToolOrCountModifiers() throws IOException {
        drop("dewbell", "dew_silk");
        drop("sunbell", "sun_resin");
        drop("field_lantern", "field_lantern");
    }

    private static void drop(String block, String item) throws IOException {
        JsonObject table = data("loot_table/blocks/" + block);
        assertEquals("minecraft:block", table.get("type").getAsString());
        assertFalse(table.has("functions"));
        assertEquals(1, table.getAsJsonArray("pools").size());
        JsonObject pool = table.getAsJsonArray("pools").get(0).getAsJsonObject();
        assertEquals(Set.of("rolls", "entries"), pool.keySet());
        assertEquals(1, pool.get("rolls").getAsDouble());
        assertEquals(1, pool.getAsJsonArray("entries").size());
        JsonObject entry = pool.getAsJsonArray("entries").get(0).getAsJsonObject();
        assertEquals(Set.of("type", "name"), entry.keySet());
        assertEquals("minecraft:item", entry.get("type").getAsString());
        assertEquals("microcosm:" + item, entry.get("name").getAsString());
    }

    @Test void recipesFitThePlayerGridAndConsumeExactlyTheListedIngredients() throws IOException {
        recipe("petal_sail", "microcosm:dew_silk", "minecraft:string", "minecraft:stick", "minecraft:stick");
        recipe("sun_sail", "microcosm:petal_sail", "microcosm:sun_resin", "minecraft:copper_ingot");
        recipe("field_lantern", "microcosm:dew_silk", "microcosm:sun_resin", "minecraft:copper_ingot", "minecraft:glass");
    }

    private static void recipe(String name, String... ingredients) throws IOException {
        JsonObject recipe = data("recipe/" + name);
        assertEquals("minecraft:crafting_shapeless", recipe.get("type").getAsString());
        var inputs = recipe.getAsJsonArray("ingredients").asList();
        assertTrue(inputs.size() <= 4);
        assertEquals(Arrays.stream(ingredients).sorted().toList(),
                inputs.stream().map(i -> i.getAsJsonObject().get("item").getAsString()).sorted().toList());
        assertEquals("microcosm:" + name, recipe.getAsJsonObject("result").get("id").getAsString());
        assertEquals(1, recipe.getAsJsonObject("result").get("count").getAsInt());
    }

    @Test void firstMaterialAloneUnlocksTheRecipeEvenWhenGatheredInReverseOrder() throws IOException {
        unlock("petal_sail", "dew_silk");
        unlock("sun_sail", "sun_resin");
        unlock("field_lantern", "dew_silk");
        unlock("field_lantern", "sun_resin");
    }

    private static void unlock(String recipe, String pickup) throws IOException {
        JsonObject advancement = data("advancement/recipes/" + recipe);
        var rewards = advancement.getAsJsonObject("rewards").getAsJsonArray("recipes");
        assertEquals(List.of("microcosm:" + recipe), rewards.asList().stream().map(JsonElement::getAsString).toList());
        var requirements = advancement.getAsJsonArray("requirements");
        assertEquals(1, requirements.size());
        assertTrue(requirements.get(0).getAsJsonArray().asList().stream().anyMatch(key ->
                pickup(advancement.getAsJsonObject("criteria").getAsJsonObject(key.getAsString()), pickup)));
    }

    private static boolean pickup(JsonObject criterion, String item) {
        if (!"minecraft:inventory_changed".equals(criterion.get("trigger").getAsString())) return false;
        var items = criterion.getAsJsonObject("conditions").getAsJsonArray("items");
        return items.size() == 1 && ("microcosm:" + item).equals(items.get(0).getAsJsonObject().get("items").getAsString());
    }

    @Test void milestonesUseInventoryExceptForTheServerAwardedLaunch() throws IOException {
        for (String name : List.of("dew_silk", "sun_resin", "petal_sail", "sun_sail", "field_lantern", "first_flight")) {
            JsonObject advancement = data("advancement/" + name);
            JsonObject display = advancement.getAsJsonObject("display");
            assertFalse(display.get("announce_to_chat").getAsBoolean());
            assertEquals("advancements.microcosm." + name + ".title", display.getAsJsonObject("title").get("translate").getAsString());
            JsonObject criteria = advancement.getAsJsonObject("criteria");
            assertEquals(1, criteria.size());
            if (name.equals("first_flight")) {
                assertEquals("minecraft:impossible", criteria.getAsJsonObject("launched").get("trigger").getAsString());
            } else {
                assertTrue(pickup(criteria.entrySet().iterator().next().getValue().getAsJsonObject(), name), name);
            }
        }
    }
}
