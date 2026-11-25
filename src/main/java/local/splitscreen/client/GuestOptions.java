package local.splitscreen.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import local.splitscreen.SplitScreen;
import net.minecraft.client.Minecraft;

final class GuestOptions {
    private final Path host;
    private final Path guest;
    private List<String> applied;
    private FileStamp lastHostStamp;
    private FileStamp lastGuestStamp;
    private int ticksUntilCheck;
    private boolean warned;

    GuestOptions(Path host, Path guest) {
        this.host = host;
        this.guest = guest;
    }

    static void prepare(Path host, Path guest) throws IOException {
        Path source = host.resolve("options.txt");
        List<String> options = readHostOptions(source, FileStamp.read(source));
        if (options == null) {
            throw new IOException("Could not read a complete copy of the host's options.txt");
        }
        Files.write(guest.resolve("options.txt"), options, StandardCharsets.UTF_8);
    }

    void tick(Minecraft minecraft) {
        if (ticksUntilCheck-- > 0 || minecraft.getOverlay() != null) {
            return;
        }
        ticksUntilCheck = 19;
        try {
            Path hostOptions = host.resolve("options.txt");
            Path guestOptions = guest.resolve("options.txt");
            FileStamp hostStamp = FileStamp.read(hostOptions);
            FileStamp guestStamp = Files.isRegularFile(guestOptions) ? FileStamp.read(guestOptions) : null;
            if (hostStamp.equals(lastHostStamp) && Objects.equals(guestStamp, lastGuestStamp)) {
                return;
            }
            List<String> desired = readHostOptions(hostOptions, hostStamp);
            if (desired == null) {
                return;
            }
            boolean guestOptionsMatch = guestStamp != null
                    && desired.equals(Files.readAllLines(guestOptions, StandardCharsets.UTF_8));
            if (!desired.equals(applied) || !guestOptionsMatch) {
                apply(minecraft, desired, guestOptions, guestOptionsMatch);
            }
            lastHostStamp = hostStamp;
            lastGuestStamp = guestOptionsMatch ? guestStamp : FileStamp.read(guestOptions);
            warned = false;
        } catch (IOException exception) {
            if (!warned) {
                SplitScreen.LOGGER.warn("Split screen: could not refresh player 2's settings", exception);
                warned = true;
            }
        }
    }

    private void apply(Minecraft minecraft, List<String> desired, Path guestOptions, boolean guestOptionsMatch)
            throws IOException {
        var options = minecraft.options;
        List<String> previousPacks = List.copyOf(options.resourcePacks);
        List<String> previousIncompatiblePacks = List.copyOf(options.incompatibleResourcePacks);
        String previousLanguage = options.languageCode;
        int previousMipmaps = options.mipmapLevels().get();

        if (applied == null ? !guestOptionsMatch : !packOptions(applied).equals(packOptions(desired))) {
            GuestLauncher.syncTree(host.resolve("resourcepacks"), guest.resolve("resourcepacks"), true);
        }
        if (!guestOptionsMatch) {
            Files.write(guestOptions, desired, StandardCharsets.UTF_8);
        }
        options.load();

        boolean reload = false;
        if (!previousPacks.equals(options.resourcePacks)
                || !previousIncompatiblePacks.equals(options.incompatibleResourcePacks)) {
            var packs = minecraft.getResourcePackRepository();
            packs.reload();
            options.loadSelectedResourcePacks(packs);
            reload = true;
        }
        if (!Objects.equals(previousLanguage, options.languageCode)) {
            minecraft.getLanguageManager().setSelected(options.languageCode);
            reload = true;
        }
        int mipmaps = options.mipmapLevels().get();
        if (previousMipmaps != mipmaps) {
            minecraft.updateMaxMipLevel(mipmaps);
            reload = true;
        }
        if (reload) {
            minecraft.reloadResourcePacks();
        }
        options.broadcastOptions();
        applied = desired;
    }

    private static List<String> packOptions(List<String> options) {
        return options.stream().filter(line -> line.startsWith("resourcePacks:")
                || line.startsWith("incompatibleResourcePacks:")).toList();
    }

    private static List<String> readHostOptions(Path source, FileStamp before) throws IOException {
        var options = new ArrayList<>(Files.readAllLines(source, StandardCharsets.UTF_8));
        if (options.isEmpty() || !before.equals(FileStamp.read(source))) {
            return null;
        }

        // These options describe the offscreen context, rather than the player's graphics settings.
        options.removeIf(line -> line.startsWith("fullscreen:") || line.startsWith("fullscreenResolution:")
                || line.startsWith("overrideWidth:") || line.startsWith("overrideHeight:")
                || line.startsWith("pauseOnLostFocus:") || line.startsWith("enableVsync:"));
        options.addAll(List.of("fullscreen:false", "pauseOnLostFocus:false", "enableVsync:false"));
        return List.copyOf(options);
    }

    private record FileStamp(long size, FileTime modified) {
        static FileStamp read(Path path) throws IOException {
            var attributes = Files.readAttributes(path, BasicFileAttributes.class);
            return new FileStamp(attributes.size(), attributes.lastModifiedTime());
        }
    }
}
