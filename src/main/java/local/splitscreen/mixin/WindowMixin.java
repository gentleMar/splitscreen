package local.splitscreen.mixin;

import com.mojang.blaze3d.platform.Window;
import local.splitscreen.client.SplitDisplay;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Window.class)
abstract class WindowMixin {
    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/neoforged/fml/loading/ImmediateWindowHandler;setupMinecraftWindow(Ljava/util/function/IntSupplier;Ljava/util/function/IntSupplier;Ljava/util/function/Supplier;Ljava/util/function/LongSupplier;)J"))
    private void splitscreen$hideGuestBeforeCreation(CallbackInfo callback) {
        if (SplitDisplay.isOffscreenGuest()) {
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUSED, GLFW.GLFW_FALSE);
        }
    }

    @Inject(method = "toggleFullScreen", at = @At("HEAD"), cancellable = true)
    private void splitscreen$keepGuestWindowed(CallbackInfo callback) {
        if (SplitDisplay.isOffscreenGuest()) {
            callback.cancel();
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void splitscreen$releaseGuestReadback(CallbackInfo callback) {
        SplitDisplay.closeGuestReadback();
    }

    @Inject(method = {"getWidth", "getScreenWidth"}, at = @At("RETURN"), cancellable = true)
    private void splitscreen$viewportWidth(CallbackInfoReturnable<Integer> callback) {
        callback.setReturnValue(SplitDisplay.viewportWidth(callback.getReturnValueI()));
    }

    @Inject(method = {"getHeight", "getScreenHeight"}, at = @At("RETURN"), cancellable = true)
    private void splitscreen$viewportHeight(CallbackInfoReturnable<Integer> callback) {
        callback.setReturnValue(SplitDisplay.viewportHeight(callback.getReturnValueI()));
    }

    @Redirect(method = {"calculateScale", "setGuiScale"}, at = @At(value = "FIELD", target = "Lcom/mojang/blaze3d/platform/Window;framebufferWidth:I"))
    private int splitscreen$guiWidth(Window window) {
        return window.getWidth();
    }

    @Redirect(method = {"calculateScale", "setGuiScale"}, at = @At(value = "FIELD", target = "Lcom/mojang/blaze3d/platform/Window;framebufferHeight:I"))
    private int splitscreen$guiHeight(Window window) {
        return window.getHeight();
    }
}
