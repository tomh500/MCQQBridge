package top.luotiany1.mcqq.clientsdk;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.gui.builder.IIngredientAcceptor;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.types.IRecipeType;
import mezz.jei.api.registration.IModIngredientRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;

@mezz.jei.api.JeiPlugin
public final class ContentJeiPlugin implements IModPlugin {
    record ServerItem(ItemStack stack) {}

    private static final IIngredientType<ServerItem> ITEMS = () -> ServerItem.class;
    private static final IRecipeType<ClientContent.Recipe> RECIPES =
            IRecipeType.create(ClientContent.id("server_recipes"), ClientContent.Recipe.class);
    private final Map<String, ClientContent.Catalog> indexed = new LinkedHashMap<>();

    @Override public Identifier getPluginUid() { return ClientContent.id("content_jei"); }

    @Override
    public void registerIngredients(IModIngredientRegistration registration) {
        registration.register(ITEMS, List.of(), new ItemHelper(), new ItemRenderer(),
                ItemStack.CODEC.xmap(ServerItem::new, ServerItem::stack));
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        registration.addRecipeCategories(new ServerRecipes(
                registration.getJeiHelpers().getGuiHelper().createDrawableItemLike(Items.CRAFTING_TABLE)));
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        ClientContent.jeiActive = true;
        ClientContent.catalogsChanged = catalogs -> refresh(runtime, catalogs);
        refresh(runtime, ClientContent.catalogs());
    }

    @Override
    public void onRuntimeUnavailable() {
        ClientContent.jeiActive = false;
        indexed.clear();
        ClientContent.catalogsChanged = ignored -> {};
    }

    void refresh(IJeiRuntime runtime, List<ClientContent.Catalog> catalogs) {
        var ingredients = runtime.getIngredientManager();
        var recipes = runtime.getRecipeManager();
        indexed.values().removeIf(old -> {
            if (catalogs.contains(old)) return false;
            ingredients.removeIngredientsAtRuntime(ITEMS, old.items().stream().map(ServerItem::new).toList());
            recipes.hideRecipes(RECIPES, old.recipes());
            return true;
        });
        for (var catalog : catalogs) {
            if (indexed.putIfAbsent(catalog.namespace(), catalog) != null) continue;
            ingredients.addIngredientsAtRuntime(ITEMS, catalog.items().stream().map(ServerItem::new).toList());
            recipes.addRecipes(RECIPES, catalog.recipes());
            recipes.unhideRecipes(RECIPES, catalog.recipes());
        }
    }

    private static void add(String namespace, IIngredientAcceptor<?> slot, ItemStack stack) {
        if (ClientContent.custom(stack, namespace)) slot.add(ITEMS, new ServerItem(stack));
        else slot.add(stack);
    }

    private static final class ItemHelper implements IIngredientHelper<ServerItem> {
        @Override public IIngredientType<ServerItem> getIngredientType() { return ITEMS; }
        @Override public String getDisplayName(ServerItem item) { return item.stack().getHoverName().getString(); }
        @Override public Object getUid(ServerItem item, UidContext context) { return getIdentifier(item); }
        @Override public Identifier getIdentifier(ServerItem item) { return item.stack().get(DataComponents.ITEM_MODEL); }
        @Override public ServerItem copyIngredient(ServerItem item) { return new ServerItem(item.stack().copy()); }
        @Override public boolean isValidIngredient(ServerItem item) { return item != null && getIdentifier(item) != null; }
        @Override public String getErrorInfo(ServerItem item) { return String.valueOf(item); }
    }

    @SuppressWarnings("rawtypes")
    private static final class ItemRenderer implements IIngredientRenderer {
        @Override public void render(GuiGraphicsExtractor graphics, Object item) { graphics.item(((ServerItem) item).stack(), 0, 0); }
        @SuppressWarnings("removal")
        public List<Component> getTooltip(Object item, TooltipFlag flag) { return List.of(((ServerItem) item).stack().getHoverName()); }
        public List<Component> getTooltip(Object item, net.minecraft.world.item.Item.TooltipContext context,
                net.minecraft.world.entity.player.Player player, TooltipFlag flag) { return getTooltip(item, flag); }
    }

    private record ServerRecipes(IDrawable icon) implements IRecipeCategory<ClientContent.Recipe> {
        @Override public IRecipeType<ClientContent.Recipe> getRecipeType() { return RECIPES; }
        @Override public Component getTitle() { return Component.literal("服务器配方"); }
        @Override public int getWidth() { return 118; }
        @Override public int getHeight() { return 72; }
        @Override public IDrawable getIcon() { return icon; }
        @Override public Identifier getIdentifier(ClientContent.Recipe recipe) { return recipe.id(); }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, ClientContent.Recipe recipe, IFocusGroup focuses) {
            String namespace = recipe.id().getNamespace();
            for (int i = 0; i < recipe.inputs().size(); i++) {
                var slot = builder.addInputSlot(4 + (i % 3) * 19, 15 + (i / 3) * 18).setStandardSlotBackground();
                recipe.inputs().get(i).forEach(stack -> add(namespace, slot, stack));
            }
            add(namespace, builder.addOutputSlot(91, 28).setOutputSlotBackground(), recipe.output());
        }

        @Override
        public void draw(ClientContent.Recipe recipe, mezz.jei.api.gui.ingredient.IRecipeSlotsView slots,
                         GuiGraphicsExtractor graphics, double mouseX, double mouseY) {
            graphics.centeredText(Minecraft.getInstance().font, recipe.label(), getWidth() / 2, 1, 0xFFF1F1F1);
        }
    }
}
