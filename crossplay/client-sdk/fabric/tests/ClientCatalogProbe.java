package top.luotiany1.mcqq.clientsdk;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.registration.IModIngredientRegistration;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;

public final class ClientCatalogProbe {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BuiltInRegistries.ITEM.listElements().forEach(item -> item.bindComponents(DataComponentMap.EMPTY));
        var catalog = ClientContent.decodeCatalog(Files.readAllBytes(Path.of(args[0])));
        if (catalog.items().size() != 16 || catalog.recipes().size() != 6) {
            throw new AssertionError("Incomplete catalog");
        }
        var secondCatalog = ClientContent.decodeCatalog("""
                {"version":1,"namespace":"sdk_probe","items":[{"item":"minecraft:stone",
                  "id":"sdk_probe:sample","name":"SDK sample","pdc":{"sdk_probe:tag":"independent"}}],"recipes":[]}
                """.getBytes(StandardCharsets.UTF_8));

        if (args.length > 1) {
            byte[] plain = Files.readAllBytes(Path.of(args[1]));
            var buffer = new java.io.ByteArrayOutputStream();
            try (var zip = new java.util.zip.GZIPOutputStream(buffer)) { zip.write(plain); }
            if (buffer.size() > 8192) throw new AssertionError("Compressed frame too large");
            secondCatalog = ClientContent.decodeCatalog(ClientContent.inflate(buffer.toByteArray()));
            if (secondCatalog.items().size() != 32 || secondCatalog.recipes().size() != 13)
                throw new AssertionError("Incomplete lunar catalog");
        }
        List<Object> indexed = new ArrayList<>();
        List<Object> registeredRecipes = new ArrayList<>();
        var plugin = new ContentJeiPlugin();
        List<IIngredientHelper<?>> helpers = new ArrayList<>();
        plugin.registerIngredients(proxy(IModIngredientRegistration.class, (object, method, values) -> {
            if (method.getName().equals("register")) {
                helpers.add((IIngredientHelper<?>) values[2]);
            }
            return null;
        }));
        var ingredients = proxy(IIngredientManager.class, (object, method, values) -> {
            if (method.getName().equals("addIngredientsAtRuntime")) indexed.addAll((Collection<?>) values[1]);
            return null;
        });
        var recipes = proxy(IRecipeManager.class, (object, method, values) -> {
            if (method.getName().equals("addRecipes")) registeredRecipes.addAll((Collection<?>) values[1]);
            return null;
        });

        var runtime = proxy(IJeiRuntime.class, (object, method, values) -> switch (method.getName()) {
            case "getIngredientManager" -> ingredients;
            case "getRecipeManager" -> recipes;
            default -> null;
        });
        plugin.refresh(runtime, List.of(catalog, secondCatalog));
        plugin.refresh(runtime, List.of(catalog, secondCatalog));

        @SuppressWarnings("unchecked")
        var helper = (IIngredientHelper<ContentJeiPlugin.ServerItem>) helpers.getFirst();
        var uids = new HashSet<>();
        for (var entry : indexed) {
            var item = (ContentJeiPlugin.ServerItem) entry;
            uids.add(helper.getUid(item, UidContext.Ingredient));
        }
        if (indexed.size() != 16 + secondCatalog.items().size() || uids.size() != indexed.size() || registeredRecipes.size() != 6 + secondCatalog.recipes().size()) {
            throw new AssertionError("JEI missed entries or recipes");
        }
        var purified = indexed.stream().map(ContentJeiPlugin.ServerItem.class::cast)
                .filter(item -> helper.getDisplayName(item).equals("净化水")).findFirst().orElseThrow();
        var data = purified.stack().get(DataComponents.CUSTOM_DATA).copyTag().getCompoundOrEmpty("PublicBukkitValues");
        if (data.getIntOr("galthirst:purity", -1) != 3) {
            throw new AssertionError("Purity did not survive the catalog");
        }
        System.out.println("PASS two namespaces, JEI entries=" + uids.size() + ", recipes=" + registeredRecipes.size() + ", water purity=3");
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }
}
