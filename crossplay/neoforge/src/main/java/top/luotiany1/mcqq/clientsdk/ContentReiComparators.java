package top.luotiany1.mcqq.clientsdk;

import me.shedaniel.rei.api.common.entry.comparison.ItemComparatorRegistry;
import me.shedaniel.rei.api.common.plugins.REICommonPlugin;
import net.minecraft.core.component.DataComponents;

@me.shedaniel.rei.forge.REIPluginCommon
public final class ContentReiComparators implements REICommonPlugin {
    @Override public void registerItemComparators(ItemComparatorRegistry registry) {
        registry.registerGlobal((context, item) -> {
            var id = item.get(DataComponents.ITEM_MODEL);
            return id == null || id.getNamespace().equals("minecraft") ? 0L : id.hashCode();
        });
    }
}
