import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import java.util.List;
import java.util.stream.Collectors;

/** Prints the crafting-table recipes of the core as JSON, for data.py. Not part of the mod. */
public final class DumpRecipes {
    public static void main(String[] args) {
        System.out.println(Recipes.hand().stream()
                .map(r -> "{\"id\":\"" + r.id() + "\",\"in\":" + list(r.in()) + ",\"out\":" + list(r.out()) + "}")
                .collect(Collectors.joining(",\n", "[", "]")));
    }

    private static String list(List<Ing> ings) {
        return ings.stream().map(i -> "{\"item\":\"" + i.item() + "\",\"count\":" + i.count() + "}").collect(Collectors.joining(",", "[", "]"));
    }
}
