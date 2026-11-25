package local.splitscreen.client;

import dev.isxander.controlify.Controlify;
import dev.isxander.controlify.controller.ControllerEntity;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import local.splitscreen.SplitScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

final class GuestClient {
    private final int port = Integer.getInteger("splitscreen.guest.port");
    private final ProcessHandle parent = ProcessHandle.of(Long.getLong("splitscreen.guest.parent")).orElse(null);
    private final String hostController = System.getProperty("splitscreen.guest.hostController", "");
    private final Path stopFile = Path.of(System.getProperty("splitscreen.guest.stop"));
    private final GuestOptions options = new GuestOptions(Path.of(System.getProperty("splitscreen.guest.hostDir")),
            stopFile.getParent());
    private boolean ready;
    private boolean joined;

    GuestClient() {
        try {
            SplitDisplay.prepareGuest();
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot open the split screen frame buffer", exception);
        }
    }

    void tick(Minecraft minecraft) {
        if (Files.exists(stopFile) || parent == null || !parent.isAlive()) {
            minecraft.stop();
            return;
        }
        if (!ready && minecraft.isGameLoadFinished() && minecraft.getOverlay() == null) {
            ready = true;
            minecraft.options.pauseOnLostFocus = false;
            Controlify.instance().config().getSettings().globalSettings().outOfFocusInput = true;
            showPairing(minecraft);
        }
        if (ready) {
            options.tick(minecraft);
        }
        SplitDisplay.updateGuestSize(minecraft);
        if (minecraft.level != null) {
            joined = true;
        } else if (joined) {
            minecraft.stop();
        }
        if (ready && !joined && minecraft.screen instanceof TitleScreen) {
            showPairing(minecraft);
        }
        Controllers.maintainAssignment();
    }

    private void showPairing(Minecraft minecraft) {
        minecraft.setScreen(new PairingScreen(null, true, hostController, controller -> connect(minecraft, controller)));
    }

    private void connect(Minecraft minecraft, ControllerEntity controller) {
        Controllers.assign(controller);
        SplitScreen.LOGGER.info("Split screen: player 2 paired with {} ({})", controller.name(), controller.uid());
        String address = "127.0.0.1:" + port;
        ServerData server = new ServerData("Local Split Screen", address, ServerData.Type.LAN);
        ConnectScreen.startConnecting(new TitleScreen(), minecraft, ServerAddress.parseString(address),
                server, false, null);
    }
}
