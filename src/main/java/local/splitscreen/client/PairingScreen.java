package local.splitscreen.client;

import dev.isxander.controlify.controller.ControllerEntity;
import dev.isxander.controlify.gui.screen.DontInteruptScreen;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class PairingScreen extends Screen implements DontInteruptScreen {
    private final Screen parent;
    private final boolean guest;
    private final String excludedController;
    private final Consumer<ControllerEntity> confirm;
    private ControllerEntity controller;
    private Button start;
    private int deviceCount;

    PairingScreen(Screen parent, boolean guest, String excludedController, Consumer<ControllerEntity> confirm) {
        super(Component.translatable("splitscreen.title"));
        this.parent = parent;
        this.guest = guest;
        this.excludedController = excludedController;
        this.confirm = confirm;
    }

    @Override
    protected void init() {
        if (!guest) {
            start = addRenderableWidget(Button.builder(Component.translatable("splitscreen.start"),
                    button -> confirm.accept(controller)).bounds(width / 2 - 85, height / 2 + 20, 170, 20).build());
            start.active = controller != null;
        }
        Component back = Component.translatable(guest ? "menu.quit" : "gui.back");
        addRenderableWidget(Button.builder(back, button -> onClose())
                .bounds(width / 2 - 85, height / 2 + 46, 170, 20).build());
    }

    @Override
    public void tick() {
        List<ControllerEntity> connected = Controllers.connected().stream()
                .filter(pad -> !pad.uid().equals(excludedController)).toList();
        deviceCount = connected.size();
        if (controller != null && !connected.contains(controller)) {
            controller = null;
        }
        if (deviceCount >= (guest ? 1 : 2)) {
            Controllers.pressedMenuButton(connected).ifPresent(pad -> {
                controller = pad;
                if (guest) {
                    confirm.accept(pad);
                }
            });
        }
        if (start != null) {
            start.active = controller != null && deviceCount >= 2;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 55, 0xffffff);
        String key = guest ? "splitscreen.pair.guest" : "splitscreen.pair.host";
        graphics.drawCenteredString(font, Component.translatable(key), width / 2, height / 2 - 32, 0xffffff);
        Component state = controller == null ? Component.translatable(
                guest ? "splitscreen.pair.available" : "splitscreen.pair.count", deviceCount)
                : Component.translatable("splitscreen.pair.assigned", controller.name());
        graphics.drawCenteredString(font, state, width / 2, height / 2 - 14, 0xa0a0a0);
    }

    @Override
    public void onClose() {
        if (guest) {
            minecraft.stop();
        } else {
            minecraft.setScreen(parent);
        }
    }
}
