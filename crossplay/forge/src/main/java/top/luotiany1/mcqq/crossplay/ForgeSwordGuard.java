package top.luotiany1.mcqq.crossplay;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.util.EnumHand;
import net.minecraft.util.EnumHandSide;
import net.minecraftforge.client.event.RenderSpecificHandEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

public final class ForgeSwordGuard {
    private final SwordGuardSession<Minecraft> guard;

    ForgeSwordGuard(GalApi<Minecraft> api) {
        guard = new SwordGuardSession<>(api);
    }

    void register() {
        guard.register();
    }

    void tick(Minecraft client) {
        guard.tick(client, held(client));
    }

    void reset() {
        guard.reset();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void renderHand(RenderSpecificHandEvent event) {
        Minecraft client = Minecraft.getMinecraft();
        if (event.getHand() != EnumHand.MAIN_HAND || !guard.showPose()
                || !held(client) || !isSword(event.getItemStack())) {
            return;
        }
        boolean left = client.player.getPrimaryHand() == EnumHandSide.LEFT;
        float side = left ? -1.0F : 1.0F;
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(0.28F * side, -0.36F - 0.6F * event.getEquipProgress(), -0.69F);
            GlStateManager.rotate(-34.0F * side, 0.0F, 1.0F, 0.0F);
            GlStateManager.rotate(-41.0F, 1.0F, 0.0F, 0.0F);
            GlStateManager.rotate(49.0F * side, 0.0F, 0.0F, 1.0F);
            client.getItemRenderer().renderItemSide(client.player, event.getItemStack(),
                    left ? TransformType.FIRST_PERSON_LEFT_HAND : TransformType.FIRST_PERSON_RIGHT_HAND, left);
            event.setCanceled(true);
        } finally {
            GlStateManager.popMatrix();
        }
    }

    private static boolean held(Minecraft client) {
        return client.player != null && client.getConnection() != null && !client.player.isSpectator()
                && client.player.isEntityAlive() && client.inGameHasFocus && client.currentScreen == null
                && client.gameSettings.keyBindUseItem.isKeyDown() && isSword(client.player.getHeldItemMainhand());
    }

    private static boolean isSword(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof ItemSword;
    }
}
