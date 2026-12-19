package top.luotiany1.mcqq.clientsdk;

import java.util.List;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class ContentCreativeTab implements ModInitializer {
    private static final List<Page> pages = List.of(new Page(true), new Page(false));

    @Override
    public void onInitialize() {
        try {
            for (Page page : pages) page.register();
        } catch (LinkageError incompatible) {
            org.slf4j.LoggerFactory.getLogger("FabricMaster").warn("Creative tab API unavailable", incompatible);
        }
    }

    // The tab keeps its title for its entire lifetime. Delegate to a fresh literal on each update.
    private static final class Page implements Component {
        private final boolean blocks;
        private Component title;
        private CreativeModeTab tab;

        Page(boolean blocks) {
            this.blocks = blocks;
            title = Component.literal(CreativeSections.title(blocks, List.of()));
        }

        public Style getStyle() { return title.getStyle(); }
        public ComponentContents getContents() { return title.getContents(); }
        public List<Component> getSiblings() { return title.getSiblings(); }
        public FormattedCharSequence getVisualOrderText() { return title.getVisualOrderText(); }

        void register() {
            ResourceKey<CreativeModeTab> key = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
                    ClientContent.id(blocks ? "server_blocks" : "server_content"));
            tab = Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, key,
                    FabricCreativeModeTab.builder().title(this).icon(this::icon).build());
            CreativeModeTabEvents.modifyOutputEvent(key).register(output -> {
                for (var catalog : ClientContent.catalogs().reversed()) {
                    for (var stack : catalog.sections().select(catalog.items(), blocks).reversed()) {
                        if (!stack.isEmpty()) output.prepend(stack.copyWithCount(1));
                    }
                }
            });
        }

        ItemStack icon() {
            for (var catalog : ClientContent.catalogs()) {
                for (var stack : catalog.sections().select(catalog.items(), blocks)) {
                    if (!stack.isEmpty()) return stack.copyWithCount(1);
                }
            }
            return new ItemStack(blocks ? Items.STONE : Items.CHEST);
        }

        void update(List<CreativeSections> sections) {
            title = Component.literal(CreativeSections.title(blocks, sections));
            // Vanilla memoizes the supplier across world changes and has no public reset.
            try {
                var field = CreativeModeTab.class.getDeclaredField("iconItemStack");
                if (field.trySetAccessible()) field.set(tab, null);
            } catch (ReflectiveOperationException | SecurityException ignored) {
                // Newer versions may no longer cache the icon.
            }
        }
    }

    static void refresh() {
        var level = Minecraft.getInstance().level;
        var sections = ClientContent.catalogs().stream().map(ClientContent.Catalog::sections).toList();
        for (var page : pages) {
            if (page.tab == null) continue;
            page.update(sections);
            if (level != null) page.tab.buildContents(new CreativeModeTab.ItemDisplayParameters(
                    level.enabledFeatures(), false, level.registryAccess()));
        }
    }
}
