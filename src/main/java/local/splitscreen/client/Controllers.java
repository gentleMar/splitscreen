package local.splitscreen.client;

import dev.isxander.controlify.Controlify;
import dev.isxander.controlify.controller.ControllerEntity;
import dev.isxander.controlify.controller.input.GamepadInputs;
import java.util.List;
import java.util.Optional;

public final class Controllers {
    private static String assignedUid;

    private Controllers() {}

    static List<ControllerEntity> connected() {
        return Controlify.instance().getControllerManager()
                .map(manager -> manager.getConnectedControllers().stream()
                        .filter(controller -> controller.input().isPresent()).toList())
                .orElseGet(List::of);
    }

    static Optional<ControllerEntity> pressedMenuButton(List<ControllerEntity> controllers) {
        return controllers.stream().filter(controller -> controller.input().map(input ->
                input.rawStateNow().isButtonDown(GamepadInputs.START_BUTTON)
                        && !input.rawStateThen().isButtonDown(GamepadInputs.START_BUTTON)).orElse(false)).findFirst();
    }

    public static boolean permits(ControllerEntity controller) {
        return assignedUid == null || controller == null || assignedUid.equals(controller.uid());
    }

    static void maintainAssignment() {
        if (assignedUid == null) {
            return;
        }
        Controlify controlify = Controlify.instance();
        if (controlify.getCurrentController().filter(Controllers::permits).isEmpty()) {
            connected().stream().filter(Controllers::permits).findFirst()
                    .ifPresent(controller -> controlify.setCurrentController(controller, false));
        }
    }

    static Assignment assign(ControllerEntity controller) {
        Controlify controlify = Controlify.instance();
        var settings = controlify.config().getSettings().globalSettings();
        var assignment = new Assignment(controlify.getCurrentController().orElse(null), settings.outOfFocusInput);
        assignedUid = controller.uid();
        settings.outOfFocusInput = true;
        controlify.setCurrentController(controller, false);
        return assignment;
    }

    record Assignment(ControllerEntity previousController, boolean previousBackgroundInput) {
        void restore() {
            assignedUid = null;
            Controlify controlify = Controlify.instance();
            controlify.config().getSettings().globalSettings().outOfFocusInput = previousBackgroundInput;
            boolean previousConnected = previousController != null && connected().contains(previousController);
            controlify.setCurrentController(previousConnected ? previousController : null, false);
        }
    }
}
