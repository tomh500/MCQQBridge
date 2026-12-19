package top.luotiany1.mcqq.clientsdk;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import me.shedaniel.math.Point;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.gui.Renderer;
import me.shedaniel.rei.api.client.gui.widgets.Widget;
import me.shedaniel.rei.api.client.gui.widgets.Widgets;
import me.shedaniel.rei.api.client.registry.display.DisplayCategory;
import me.shedaniel.rei.api.common.category.CategoryIdentifier;
import me.shedaniel.rei.api.common.display.DisplaySerializer;
import me.shedaniel.rei.api.common.display.basic.BasicDisplay;
import me.shedaniel.rei.api.common.entry.EntryIngredient;
import me.shedaniel.rei.api.common.entry.EntryStack;
import me.shedaniel.rei.api.common.entry.type.VanillaEntryTypes;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

final class ServerProcessCategory implements DisplayCategory<ServerProcessCategory.Process> {
    private static final CategoryIdentifier<Process> ID = CategoryIdentifier.of(ClientContent.id("server_process"));

    static final class Process extends BasicDisplay {
        private final String label;

        Process(ClientContent.Recipe recipe, List<EntryIngredient> inputs, List<EntryIngredient> outputs) {
            super(inputs, outputs, Optional.of(recipe.id()));
            label = recipe.label();
        }

        @Override public CategoryIdentifier<Process> getCategoryIdentifier() { return ID; }
        // Dynamic, local-only displays have no network serializer.
        @Override public DisplaySerializer<Process> getSerializer() { return null; }
    }

    @Override public CategoryIdentifier<Process> getCategoryIdentifier() { return ID; }
    @Override public Component getTitle() { return Component.literal("服务器配方"); }
    @Override public Renderer getIcon() { return EntryStack.of(VanillaEntryTypes.ITEM, new ItemStack(Items.FURNACE)); }
    @Override public int getDisplayWidth(Process process) { return 160; }
    @Override public int getDisplayHeight() { return 78; }

    @Override public List<Widget> setupDisplay(Process process, Rectangle bounds) {
        var widgets = new ArrayList<Widget>();
        widgets.add(Widgets.createRecipeBase(bounds));
        int x = bounds.getCenterX();
        int y = bounds.getY() + 18;
        String title = Minecraft.getInstance().font.plainSubstrByWidth(process.label, bounds.getWidth() - 10);
        widgets.add(Widgets.createLabel(new Point(x, y - 13), Component.literal(title)).centered()
                .color(0xff404040, 0xffededed).shadow(false));
        var inputs = process.getInputEntries();
        for (int i = 0; i < inputs.size(); i++) {
            widgets.add(Widgets.createSlot(new Point(x - 53 + 18 * (i % 3), y + 18 * (i / 3)))
                    .markInput().entries(inputs.get(i)));
        }
        widgets.add(Widgets.createArrow(new Point(x + 7, y + 18)));
        widgets.add(Widgets.createSlot(new Point(x + 38, y + 18)).markOutput().entries(process.getOutputEntries().getFirst()));
        return widgets;
    }
}
