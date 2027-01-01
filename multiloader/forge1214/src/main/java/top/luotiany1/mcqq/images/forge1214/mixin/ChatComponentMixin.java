package top.luotiany1.mcqq.images.forge1214.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import net.minecraft.client.GuiMessageTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.luotiany1.mcqq.images.forge1214.Forge1214Images;

@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
    @Unique private boolean mcqq$addingPreparedMessage;

    // Private shadow aliases bridge the development name and Forge 54's SRG
    // name. A standalone refmap remaps injection selectors, not this owner.
    @Shadow(remap = false, aliases = {"m_240964_"})
    private void addMessage(Component message, MessageSignature signature, GuiMessageTag tag) {
        throw new AssertionError();
    }

    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V",
            at = @At("HEAD"), cancellable = true)
    private void mcqq$prepare(Component message, MessageSignature signature, GuiMessageTag tag, CallbackInfo ci) {
        if (mcqq$addingPreparedMessage) return;
        Component prepared = Forge1214Images.prepare(message);
        if (prepared == message) return;
        mcqq$addingPreparedMessage = true;
        try { addMessage(prepared, signature, tag); }
        finally { mcqq$addingPreparedMessage = false; }
        ci.cancel();
    }

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;IIIZ)V", at = @At("TAIL"))
    private void mcqq$render(GuiGraphics graphics, int tick, int mouseX, int mouseY, boolean focused, CallbackInfo ci) {
        Forge1214Images.render(graphics, mouseX, mouseY);
    }

    @Inject(method = "clearMessages(Z)V", at = @At("TAIL"))
    private void mcqq$clear(boolean clearHistory, CallbackInfo ci) {
        Forge1214Images.reset();
    }
}
