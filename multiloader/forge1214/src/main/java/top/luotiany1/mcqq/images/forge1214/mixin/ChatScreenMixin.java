package top.luotiany1.mcqq.images.forge1214.mixin;

import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.luotiany1.mcqq.images.forge1214.Forge1214Images;

@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin extends Screen {
    protected ChatScreenMixin(Component title) { super(title); }

    @Inject(method = "mouseClicked(DDI)Z", at = @At("HEAD"), cancellable = true)
    private void mcqq$click(double x, double y, int button, CallbackInfoReturnable<Boolean> cir) {
        if (Forge1214Images.click(x, y, button)) cir.setReturnValue(true);
    }

    @Inject(method = "mouseScrolled(DDDD)Z", at = @At("HEAD"), cancellable = true)
    private void mcqq$scroll(double x, double y, double horizontal, double vertical, CallbackInfoReturnable<Boolean> cir) {
        if (Forge1214Images.scroll(x, y, vertical)) cir.setReturnValue(true);
    }

    @Inject(method = "keyPressed(III)Z", at = @At("HEAD"), cancellable = true)
    private void mcqq$key(int key, int scanCode, int modifiers, CallbackInfoReturnable<Boolean> cir) {
        if (key == 256 && Forge1214Images.escape()) cir.setReturnValue(true);
    }

    @Inject(method = "removed()V", at = @At("TAIL"))
    private void mcqq$close(CallbackInfo ci) { Forge1214Images.closeViewer(); }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        Forge1214Images.release();
        return super.mouseReleased(x, y, button);
    }
}
