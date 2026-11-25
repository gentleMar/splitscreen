package local.splitscreen.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import local.splitscreen.client.SplitDisplay;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Shadow @Final private Window window;
    @Shadow
    private int getFramerateLimit() {
        throw new AssertionError();
    }

    @Redirect(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen(II)V"))
    private void splitscreen$presentViews(RenderTarget target, int width, int height) {
        int fullWidth = ((WindowFramebufferAccessor) (Object) window).splitscreen$getFullFramebufferWidth();
        SplitDisplay.present(target, width, height, fullWidth);
    }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;updateDisplay()V", shift = At.Shift.AFTER))
    private void splitscreen$paceGuest(boolean tick, CallbackInfo callback) {
        if (SplitDisplay.hasGuestFrameTransport()) {
            SplitDisplay.paceGuest(getFramerateLimit());
        }
    }

    @Redirect(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;limitDisplayFPS(I)V"))
    private void splitscreen$limitVisibleClient(int fpsLimit) {
        if (!SplitDisplay.hasGuestFrameTransport()) {
            RenderSystem.limitDisplayFPS(fpsLimit);
        }
    }
}
