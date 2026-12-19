package top.luotiany1.mcqq.crossplay;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mezz.jei.api.IGuiHelper;
import mezz.jei.api.IJeiRuntime;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.IModRegistry;
import mezz.jei.api.IRecipeRegistry;
import mezz.jei.api.JEIPlugin;
import mezz.jei.api.gui.IDrawable;
import mezz.jei.api.gui.IGuiIngredientGroup;
import mezz.jei.api.gui.IRecipeLayout;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRegistry;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.ingredients.IModIngredientRegistration;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IIngredientType;
import mezz.jei.api.recipe.IRecipeCategory;
import mezz.jei.api.recipe.IRecipeCategoryRegistration;
import mezz.jei.api.recipe.IRecipeRegistryPlugin;
import mezz.jei.api.recipe.IRecipeWrapper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderItem;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.ForgeVersion;
import top.luotiany1.mcqq.crossplay.LegacyCatalog.Entry;
import top.luotiany1.mcqq.crossplay.LegacyCatalog.Recipe;

/** Only JEI discovers this entry point. No legacy client bootstrap depends on JEI. */
@JEIPlugin
public final class LegacyJei implements IModPlugin {
    private static final String UID = "mastergal.server_recipes";

    @Override public void registerIngredients(IModIngredientRegistration registration) {
        if (ForgeVersion.getMajorVersion() == 14)
            registration.register(Session.TYPE, Collections.emptyList(), new Icons(), new Icons());
    }

    @Override public void registerCategories(IRecipeCategoryRegistration registration) {
        if (ForgeVersion.getMajorVersion() == 14)
            registration.addRecipeCategories(new Category(registration.getJeiHelpers().getGuiHelper()));
    }

    @Override public void register(IModRegistry registry) {
        if (ForgeVersion.getMajorVersion() != 14) return;
        Session.ingredients = registry.getIngredientRegistry();
        registry.addRecipeRegistryPlugin(new Session());
    }

    @Override public void onRuntimeAvailable(IJeiRuntime runtime) {
        if (ForgeVersion.getMajorVersion() == 14) Session.connect(runtime.getRecipeRegistry());
    }

    // JEI 4 removeRecipe only hides wrappers. A live query avoids retaining prior servers' recipes.
    static final class Session implements IRecipeRegistryPlugin {
        static final IIngredientType<Entry> TYPE = () -> Entry.class;
        static final Map<String, LegacyCatalog> catalogs = new LinkedHashMap<>();
        private static final LegacyCatalogPages pages = new LegacyCatalogPages();
        private static IIngredientRegistry ingredients;
        private static IRecipeRegistry recipes;

        static void connect(IRecipeRegistry registry) {
            if (recipes == null) {
                LegacyCatalogConsent consent = new LegacyCatalogConsent(pages);
                consent.install();
                pages.register(ForgeMaster.api(), data -> publish(new LegacyCatalog(data)), consent::offer);
                ForgeMaster.onSessionClosed(client -> {
                    consent.clear(client);
                    reset();
                });
                ForgeMaster.api().onRequest("mastergal:sdk_profile_v1", (client, bytes) -> bytes.length == 0
                        ? ("forge|1.12.2|" + ForgeVersion.getVersion() + "|JEI").getBytes(StandardCharsets.US_ASCII) : null);
            }
            if (recipes != registry) {
                recipes = registry;
                for (LegacyCatalog catalog : catalogs.values()) add(catalog);
                refresh();
            }
        }

        static void publish(LegacyCatalog catalog) {
            if (!catalogs.containsKey(catalog.namespace) && catalogs.size() >= 16) return;
            LegacyCatalog old = catalogs.put(catalog.namespace, catalog);
            if (old != null) remove(old);
            add(catalog);
            refresh();
        }

        static void reset() {
            pages.clear();
            List<LegacyCatalog> old = new ArrayList<>(catalogs.values());
            catalogs.clear();
            refresh();
            old.forEach(Session::remove);
        }

        private static void add(LegacyCatalog catalog) {
            if (!catalog.items.isEmpty()) ingredients.addIngredientsAtRuntime(TYPE, catalog.items);
        }

        private static void remove(LegacyCatalog catalog) {
            if (!catalog.items.isEmpty()) ingredients.removeIngredientsAtRuntime(TYPE, catalog.items);
        }

        private static void refresh() {
            if (catalogs.values().stream().anyMatch(c -> !c.recipes.isEmpty())) recipes.unhideRecipeCategory(UID);
            else recipes.hideRecipeCategory(UID);
        }

        private static String key(IFocus<?> focus) {
            Object value = focus.getValue();
            if (value instanceof Entry) return ((Entry) value).id;
            if (value instanceof ItemStack) {
                ItemStack stack = (ItemStack) value;
                if (!stack.isEmpty() && !stack.hasTagCompound() && stack.getMetadata() == 0)
                    return String.valueOf(stack.getItem().getRegistryName());
            }
            return null;
        }

        @Override public <V> List<String> getRecipeCategoryUids(IFocus<V> focus) {
            String id = key(focus);
            if (id != null) for (LegacyCatalog catalog : catalogs.values()) for (Recipe recipe : catalog.recipes)
                if (recipe.matches(id, focus.getMode() == IFocus.Mode.INPUT)) return Collections.singletonList(UID);
            return Collections.emptyList();
        }

        @Override public <T extends IRecipeWrapper> List<T> getRecipeWrappers(IRecipeCategory<T> category) {
            return getRecipeWrappers(category, null);
        }

        @Override @SuppressWarnings("unchecked")
        public <T extends IRecipeWrapper, V> List<T> getRecipeWrappers(IRecipeCategory<T> category, IFocus<V> focus) {
            if (!UID.equals(category.getUid())) return Collections.emptyList();
            String id = focus == null ? null : key(focus);
            if (focus != null && id == null) return Collections.emptyList();
            List<T> results = new ArrayList<>();
            for (LegacyCatalog catalog : catalogs.values()) for (Recipe recipe : catalog.recipes)
                if (focus == null || recipe.matches(id, focus.getMode() == IFocus.Mode.INPUT))
                    results.add((T) new Wrapper(recipe));
            return results;
        }
    }

    static final class Icons implements IIngredientHelper<Entry>, IIngredientRenderer<Entry> {
        @Override public Entry getMatch(Iterable<Entry> values, Entry target) {
            for (Entry value : values) if (value.id.equals(target.id)) return value;
            return null;
        }
        @Override public String getDisplayName(Entry value) { return value.name; }
        @Override public String getUniqueId(Entry value) { return "mastergal:" + value.id; }
        @Override public String getWildcardId(Entry value) { return getUniqueId(value); }
        @Override public String getModId(Entry value) { return value.id.split(":")[0]; }
        @Override public String getResourceId(Entry value) { return value.id.split(":")[1]; }
        @Override public Entry copyIngredient(Entry value) { return value; }
        @Override public String getErrorInfo(Entry value) { return value == null ? "empty" : value.id; }
        @Override public List<String> getTooltip(Minecraft mc, Entry value, ITooltipFlag flag) {
            return value == null ? Collections.emptyList() : Arrays.asList(value.name, value.id);
        }
        @Override public void render(Minecraft mc, int x, int y, Entry value) {
            if (value == null) return;
            Item item = Item.REGISTRY.getObject(new ResourceLocation(value.carrier));
            ItemStack stack = new ItemStack(item == null || item == Items.AIR ? Items.PAPER : item, value.count);
            RenderItem renderer = mc.getRenderItem();
            renderer.renderItemAndEffectIntoGUI(stack, x, y);
            renderer.renderItemOverlayIntoGUI(mc.fontRenderer, stack, x, y, null);
        }
    }

    private static final class Wrapper implements IRecipeWrapper {
        final Recipe recipe;
        Wrapper(Recipe recipe) { this.recipe = recipe; }
        @Override public void getIngredients(IIngredients contents) {
            contents.setInputLists(Session.TYPE, recipe.inputs);
            contents.setOutput(Session.TYPE, recipe.output);
        }
        @Override public void drawInfo(Minecraft mc, int width, int height, int mouseX, int mouseY) {
            mc.fontRenderer.drawString(mc.fontRenderer.trimStringToWidth(recipe.label, width), 0, 0, 0x404040);
            mc.fontRenderer.drawString("->", 64, 34, 0x404040);
        }
    }

    private static final class Category implements IRecipeCategory<Wrapper> {
        final IDrawable background, slot;
        Category(IGuiHelper gui) {
            background = gui.createBlankDrawable(128, 66);
            slot = gui.getSlotDrawable();
        }
        @Override public String getUid() { return UID; }
        @Override public String getTitle() { return "Server Recipes"; }
        @Override public String getModName() { return "ForgeMaster"; }
        @Override public IDrawable getBackground() { return background; }
        @Override public void setRecipe(IRecipeLayout layout, Wrapper wrapper, IIngredients contents) {
            IGuiIngredientGroup<Entry> group = layout.getIngredientsGroup(Session.TYPE);
            List<List<Entry>> inputs = wrapper.recipe.inputs;
            for (int i = 0; i < 9; i++) {
                group.init(i, true, i % 3 * 18, 12 + i / 3 * 18);
                group.setBackground(i, slot);
                if (i < inputs.size() && !inputs.get(i).isEmpty()) group.set(i, inputs.get(i));
            }
            group.init(9, false, 90, 30);
            group.setBackground(9, slot);
            group.set(9, wrapper.recipe.output);
        }
    }
}
