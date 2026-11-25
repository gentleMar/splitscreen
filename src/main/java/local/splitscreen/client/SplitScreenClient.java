package local.splitscreen.client;

import dev.isxander.controlify.Controlify;
import dev.isxander.controlify.controller.ControllerEntity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import local.splitscreen.SplitScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerNegotiationEvent;

public final class SplitScreenClient {
    private static final SystemToast.SystemToastId NOTICE = new SystemToast.SystemToastId();
    private final GuestClient guest = System.getProperty("splitscreen.guest.port") == null ? null : new GuestClient();
    private volatile HostSession session;
    private Process closingGuest;

    public static void register() {
        var client = new SplitScreenClient();
        NeoForge.EVENT_BUS.addListener(client::screenInit);
        NeoForge.EVENT_BUS.addListener(client::tick);
        NeoForge.EVENT_BUS.addListener(client::logout);
        NeoForge.EVENT_BUS.addListener(client::negotiate);
    }

    private void screenInit(ScreenEvent.Init.Post event) {
        if (guest != null || !(event.getScreen() instanceof PauseScreen pause) || !pause.showsPauseMenu()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        var server = minecraft.getSingleplayerServer();
        if (server == null || minecraft.player == null) {
            return;
        }
        boolean running = session != null;
        int bottom = event.getListenersList().stream().filter(AbstractWidget.class::isInstance)
                .map(AbstractWidget.class::cast).mapToInt(widget -> widget.getY() + widget.getHeight())
                .max().orElse(pause.height / 2);
        Button button = Button.builder(Component.translatable(running ? "splitscreen.stop" : "splitscreen.title"),
                        widget -> {
                            if (session != null) {
                                end(minecraft);
                                minecraft.setScreen(null);
                            } else if (closingGuest == null || !closingGuest.isAlive()) {
                                minecraft.setScreen(new PairingScreen(pause, false, "", pad -> start(minecraft, pad)));
                            } else {
                                notice(minecraft, "splitscreen.closing");
                            }
                        })
                .bounds(pause.width / 2 - 102, Math.min(bottom + 4, pause.height - 22), 204, 20).build();
        button.active = running || !server.isPublished();
        event.addListener(button);
    }

    private void start(Minecraft minecraft, ControllerEntity controller) {
        if (session != null || minecraft.player == null || minecraft.getSingleplayerServer() == null) {
            return;
        }
        Path host = minecraft.gameDirectory.toPath().toAbsolutePath().normalize();
        Path stopFile = host.resolve("splitscreen/player2/stop-" + UUID.randomUUID());
        Path frames = stopFile.resolveSibling("frames.bin");
        String version = minecraft.getLaunchedVersion();
        try {
            minecraft.options.save();
            Controlify.instance().config().saveIfDirty();
            SplitDisplay display = SplitDisplay.create(frames);
            LocalWorld world = LocalWorld.open(minecraft.getSingleplayerServer(), minecraft.getUser().getName());
            HostSession starting = new HostSession(world, display, stopFile, minecraft.options.pauseOnLostFocus);
            session = starting;
            starting.assignment = Controllers.assign(controller);
            String hostController = controller.uid();
            SplitScreen.LOGGER.info("Split screen: player 1 paired with {} ({})", controller.name(), hostController);
            minecraft.options.pauseOnLostFocus = false;
            display.start(minecraft);
            minecraft.setScreen(null);
            notice(minecraft, "splitscreen.starting");
            CompletableFuture.supplyAsync(() -> {
                try {
                    return GuestLauncher.prepare(host, version, world.guest().getName(), world.guest().getId().toString(),
                            world.port(), frames, stopFile, hostController);
                } catch (IOException exception) {
                    throw new CompletionException(exception);
                }
            }).whenComplete((prepared, failure) -> minecraft.execute(() -> finishStart(minecraft, starting, prepared, failure)));
        } catch (IOException | RuntimeException exception) {
            fail(minecraft, exception);
        }
    }

    private void finishStart(Minecraft minecraft, HostSession starting, GuestLauncher.Prepared prepared, Throwable failure) {
        if (failure != null) {
            if (session == starting) {
                fail(minecraft, failure);
            }
            return;
        }
        try {
            if (session == starting) {
                starting.process = prepared.builder().start();
                starting.argFile = prepared.argFile();
                SplitScreen.LOGGER.info("Split screen: started player 2 on 127.0.0.1:{}", starting.world.port());
            } else {
                prepared.cleanUp();
            }
        } catch (IOException exception) {
            try {
                prepared.cleanUp();
            } catch (IOException cleanup) {
                exception.addSuppressed(cleanup);
            }
            fail(minecraft, exception);
        }
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (guest != null) {
            guest.tick(minecraft);
            return;
        }
        HostSession current = session;
        if (current == null) {
            return;
        }
        if (minecraft.getSingleplayerServer() != current.world.server()) {
            end(minecraft);
        } else if (current.process != null && !current.process.isAlive()) {
            int exitCode = current.process.exitValue();
            SplitScreen.LOGGER.info("Split screen: player 2 exited with code {}", exitCode);
            end(minecraft);
            notice(minecraft, exitCode == 0 ? "splitscreen.ended" : "splitscreen.failed");
        } else {
            Controllers.maintainAssignment();
        }
    }

    private void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        if (session != null) {
            end(Minecraft.getInstance());
        }
    }

    private void negotiate(PlayerNegotiationEvent event) {
        HostSession current = session;
        if (current != null) {
            current.world.negotiate(event);
        }
    }

    private void fail(Minecraft minecraft, Throwable exception) {
        SplitScreen.LOGGER.error("Split screen: cannot start player 2", exception);
        end(minecraft);
        notice(minecraft, "splitscreen.failed");
    }

    private void end(Minecraft minecraft) {
        HostSession current = session;
        if (current == null) {
            return;
        }
        current.world.close();
        session = null;
        if (current.process != null) {
            closingGuest = current.process;
            try {
                Files.writeString(current.stopFile, "stop");
            } catch (IOException exception) {
                SplitScreen.LOGGER.warn("Split screen: could not signal player 2 to exit", exception);
            }
            current.process.onExit().thenRun(() -> {
                try {
                    Files.deleteIfExists(current.stopFile);
                    Files.deleteIfExists(current.argFile);
                } catch (IOException exception) {
                    SplitScreen.LOGGER.warn("Split screen: could not remove temporary session files", exception);
                }
            });
            CompletableFuture.delayedExecutor(10, TimeUnit.SECONDS).execute(() -> {
                if (current.process.isAlive()) {
                    current.process.destroy();
                }
            });
        }
        if (current.assignment != null) {
            current.assignment.restore();
        }
        minecraft.options.pauseOnLostFocus = current.pauseOnLostFocus;
        current.display.stop(minecraft);
    }

    private static void notice(Minecraft minecraft, String message) {
        SystemToast.addOrUpdate(minecraft.getToasts(), NOTICE, Component.translatable("splitscreen.title"),
                Component.translatable(message));
    }

    private static final class HostSession {
        final LocalWorld world;
        final SplitDisplay display;
        final Path stopFile;
        final boolean pauseOnLostFocus;
        Controllers.Assignment assignment;
        Process process;
        Path argFile;

        HostSession(LocalWorld world, SplitDisplay display, Path stopFile, boolean pauseOnLostFocus) {
            this.world = world;
            this.display = display;
            this.stopFile = stopFile;
            this.pauseOnLostFocus = pauseOnLostFocus;
        }
    }
}
