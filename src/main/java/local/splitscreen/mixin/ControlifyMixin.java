package local.splitscreen.mixin;

import dev.isxander.controlify.Controlify;
import dev.isxander.controlify.controller.ControllerEntity;
import local.splitscreen.client.Controllers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Controlify.class, remap = false)
abstract class ControlifyMixin {
    @Inject(method = "setCurrentController", at = @At("HEAD"), cancellable = true, remap = false)
    private void splitscreen$keepAssignedController(ControllerEntity controller, boolean manual, CallbackInfo callback) {
        if (!Controllers.permits(controller)) {
            callback.cancel();
        }
    }
}
