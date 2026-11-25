package local.splitscreen.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import local.splitscreen.client.SplitDisplay;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(RenderSystem.class)
abstract class RenderSystemMixin {
    @Redirect(method = "flipFrame", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V"))
    private static void splitscreen$swapVisibleWindow(long window) {
        if (!SplitDisplay.isOffscreenGuest()) {
            GLFW.glfwSwapBuffers(window);
        }
    }
}
