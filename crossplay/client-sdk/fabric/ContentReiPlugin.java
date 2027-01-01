package top.luotiany1.mcqq.clientsdk;

import java.util.*;
import me.shedaniel.rei.api.client.plugins.REIClientPlugin;
import me.shedaniel.rei.api.client.registry.display.DisplayRegistry;
import me.shedaniel.rei.api.client.registry.display.DynamicDisplayGenerator;
import me.shedaniel.rei.api.client.registry.entry.EntryRegistry;
import me.shedaniel.rei.api.common.display.Display;
import me.shedaniel.rei.api.common.entry.EntryIngredient;
import me.shedaniel.rei.api.common.entry.EntryStack;
import me.shedaniel.rei.api.common.entry.type.VanillaEntryTypes;
import me.shedaniel.rei.plugin.client.displays.ClientsidedCraftingDisplay;
import me.shedaniel.rei.plugin.common.displays.DefaultCampfireDisplay;
import me.shedaniel.rei.plugin.common.displays.DefaultInformationDisplay;
import net.minecraft.network.chat.Component;
import me.shedaniel.rei.plugin.common.displays.cooking.DefaultSmeltingDisplay;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;

/** Optional integration. Only REI loads this entry point. */
public final class ContentReiPlugin implements REIClientPlugin {
    private volatile List<ClientContent.Catalog> current = List.of();
    private final Set<EntryStack<?>> inserted = Collections.newSetFromMap(new IdentityHashMap<>());

    private static EntryStack<ItemStack> entry(ItemStack stack) {
        return EntryStack.of(VanillaEntryTypes.ITEM, stack.copy());
    }

    @Override public void registerEntries(EntryRegistry registry) {
        ClientContent.reiChanged = catalogs -> refresh(registry, catalogs);
        ClientContent.reiActive = true;
        Minecraft.getInstance().execute(() -> refresh(registry, ClientContent.catalogs()));
    }

    private void refresh(EntryRegistry registry, List<ClientContent.Catalog> catalogs) {
        current = catalogs;
        if (!inserted.isEmpty()) registry.removeEntryIf(inserted::contains);
        inserted.clear();
        var entries = catalogs.stream().flatMap(c -> c.items().stream()).map(ContentReiPlugin::entry).toList();
        inserted.addAll(entries);
        if (!entries.isEmpty()) registry.addEntries(entries);
        if (!registry.isReloading()) registry.refilter();
    }

    @Override public void registerDisplays(DisplayRegistry registry) {
        registry.registerGlobalDisplayGenerator(new DynamicDisplayGenerator<Display>() {
            @Override public Optional<List<Display>> getRecipeFor(EntryStack<?> stack) { return lookup(stack, false); }
            @Override public Optional<List<Display>> getUsageFor(EntryStack<?> stack) { return lookup(stack, true); }
        });
    }

    static boolean same(ItemStack a, ItemStack b) {
        return a.getItem() == b.getItem() && Objects.equals(a.get(DataComponents.ITEM_MODEL), b.get(DataComponents.ITEM_MODEL))
                && Objects.equals(a.get(DataComponents.POTION_CONTENTS), b.get(DataComponents.POTION_CONTENTS));
    }

    private Optional<List<Display>> lookup(EntryStack<?> stack, boolean usage) {
        if (!(stack.getValue() instanceof ItemStack item)) return Optional.empty();
        List<Display> result = new ArrayList<>();
        for (var catalog : current) for (var recipe : catalog.recipes()) {
            boolean matches = usage ? recipe.inputs().stream().flatMap(List::stream).anyMatch(i -> same(i, item))
                    : same(recipe.output(), item);
            if (!matches) continue;
            var in = recipe.inputs().stream().map(slot -> EntryIngredient.of(
                    slot.stream().map(ContentReiPlugin::entry).toList())).toList();
            var out = List.of(EntryIngredient.of(entry(recipe.output())));
            switch (recipe.type()) {
                case "campfire" -> result.add(new DefaultCampfireDisplay(in, out, Optional.of(recipe.id()), recipe.ticks()));
                case "smelting" -> result.add(new DefaultSmeltingDisplay(in, out, Optional.of(recipe.id()), 0, recipe.ticks()));
                case "crafting_shapeless" -> result.add(new ClientsidedCraftingDisplay.Shapeless(in, out, Optional.empty()));
                case "crafting_shaped" -> result.add(new ClientsidedCraftingDisplay.Shaped(
                        in, out, Optional.empty(), 3, 3));
                default -> {
                    var info = DefaultInformationDisplay.createFromEntry(entry(recipe.output()),
                            Component.literal(recipe.label()));
                    for (var slot : recipe.inputs()) {
                        if (slot.isEmpty()) continue;
                        info.line(Component.literal(slot.stream().map(ContentReiPlugin::quantity)
                                .collect(java.util.stream.Collectors.joining(" / "))));
                    }
                    info.line(Component.literal("→ " + quantity(recipe.output())));
                    result.add(info);
                }
            }
        }
        return result.isEmpty() ? Optional.empty() : Optional.of(result);
    }

    private static String quantity(ItemStack stack) {
        return stack.getHoverName().getString() + " × " + stack.getCount();
    }
}
