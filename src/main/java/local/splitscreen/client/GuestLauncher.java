package local.splitscreen.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class GuestLauncher {
    private static final Pattern EARLY_WINDOW = Pattern.compile("(?m)^[ \t]*earlyWindowControl[ \t]*=[^\r\n]*");

    private GuestLauncher() {}

    static Prepared prepare(Path host, String version, String name, String uuid, int port, Path frames,
                            Path stopFile, String hostController) throws IOException {
        Path libraries = Path.of(requiredProperty("libraryDirectory")).toAbsolutePath();
        Path installation = libraries.getParent();
        Path profile = installation.resolve("versions").resolve(version).resolve(version + ".json");
        JsonObject manifest = JsonParser.parseString(Files.readString(profile)).getAsJsonObject();
        Path guest = stopFile.getParent();
        Files.createDirectories(guest);
        syncMods(host.resolve("mods"), guest.resolve("mods"));
        for (String directory : List.of("config", "defaultconfigs", "kubejs")) {
            syncTree(host.resolve(directory), guest.resolve(directory), false);
        }
        for (String directory : List.of("resourcepacks", "shaderpacks")) {
            syncTree(host.resolve(directory), guest.resolve(directory), true);
        }
        GuestOptions.prepare(host, guest);
        disableGuestSplash(guest);

        Path natives = Files.createDirectories(guest.resolve("natives"));
        String nativeDirectory = System.getProperty("org.lwjgl.system.SharedLibraryExtractPath");
        if (nativeDirectory != null && Files.isDirectory(Path.of(nativeDirectory))) {
            try (var files = Files.list(Path.of(nativeDirectory))) {
                for (Path source : files.filter(Files::isRegularFile).toList()) {
                    String filename = source.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (filename.endsWith(".dll") && !filename.startsWith("jna")) {
                        copyChanged(source, natives.resolve(source.getFileName()));
                    }
                }
            }
        }

        String limit = System.getProperty("splitscreen.guestHeap", "4G");
        if (!limit.matches("[1-9][0-9]*[mMgG]")) {
            throw new IOException("Invalid splitscreen.guestHeap: " + limit);
        }
        var args = new ArrayList<>(List.of("-Xms512m", "-Xmx" + limit,
                "-Djava.library.path=" + natives, "-Djna.tmpdir=" + natives,
                "-Dorg.lwjgl.system.SharedLibraryExtractPath=" + natives,
                "-Dio.netty.native.workdir=" + natives, "-DlibraryDirectory=" + libraries,
                "-DignoreList=" + System.getProperty("ignoreList", "client-extra," + version + ".jar"),
                "-Djava.net.preferIPv6Addresses=system", "-Dminecraft.launcher.brand=splitscreen",
                "-Dminecraft.launcher.version=0.1.0", "-Dsplitscreen.guest.port=" + port,
                "-Dsplitscreen.guest.parent=" + ProcessHandle.current().pid(),
                "-Dsplitscreen.guest.hostDir=" + host,
                "-Dsplitscreen.guest.hostController=" + hostController,
                "-Dsplitscreen.guest.frames=" + frames, "-Dsplitscreen.guest.stop=" + stopFile,
                "--module-path", requiredProperty("jdk.module.path"), "--add-modules", "ALL-MODULE-PATH",
                "--add-opens", "java.base/java.util.jar=cpw.mods.securejarhandler",
                "--add-opens", "java.base/java.lang.invoke=cpw.mods.securejarhandler",
                "--add-exports", "java.base/sun.security.util=cpw.mods.securejarhandler",
                "--add-exports", "jdk.naming.dns/com.sun.jndi.dns=java.naming",
                "-cp", requiredProperty("legacyClassPath"), manifest.get("mainClass").getAsString(),
                "--username", name, "--uuid", uuid, "--accessToken", "0", "--userType", "legacy",
                "--version", version, "--versionType", "release", "--gameDir", guest.toString(),
                "--assetsDir", installation.resolve("assets").toString(),
                "--assetIndex", manifest.getAsJsonObject("assetIndex").get("id").getAsString(),
                "--width", "480", "--height", "480"));
        var gameArgs = manifest.getAsJsonObject("arguments").getAsJsonArray("game");
        for (int i = 0; i < gameArgs.size() - 1; i++) {
            if (gameArgs.get(i).isJsonPrimitive()) {
                String option = gameArgs.get(i).getAsString();
                if (option.startsWith("--fml.") || option.equals("--launchTarget")) {
                    args.add(option);
                    args.add(gameArgs.get(++i).getAsString());
                }
            }
        }

        // Java's Windows command line cannot hold the whole modded classpath.
        Path argFile = Files.createTempFile(guest, "launch-", ".args");
        try {
            List<String> quoted = args.stream().map(arg -> '"' + arg.replace("\\", "\\\\")
                    .replace("\"", "\\\"") + '"').toList();
            Files.write(argFile, quoted, StandardCharsets.UTF_8);
            Path java = Path.of(System.getProperty("java.home"), "bin", "javaw.exe");
            Path log = guest.resolve("launch.log");
            ProcessBuilder builder = new ProcessBuilder(java.toString(), "@" + argFile)
                    .directory(guest.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
            builder.environment().put("SDL_JOYSTICK_ALLOW_BACKGROUND_EVENTS", "1");
            return new Prepared(builder, argFile);
        } catch (RuntimeException | IOException exception) {
            Files.deleteIfExists(argFile);
            throw exception;
        }
    }

    private static void disableGuestSplash(Path guest) throws IOException {
        Path fml = Files.createDirectories(guest.resolve("config")).resolve("fml.toml");
        String config = Files.exists(fml) ? Files.readString(fml) : "";
        String setting = "earlyWindowControl = false";
        var existing = EARLY_WINDOW.matcher(config);
        Files.writeString(fml, existing.find() ? existing.replaceFirst(setting) : setting + System.lineSeparator() + config);
    }

    private static String requiredProperty(String name) throws IOException {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            throw new IOException("Missing NeoForge launch property: " + name);
        }
        return value;
    }

    private static void syncMods(Path source, Path destination) throws IOException {
        Files.createDirectories(destination);
        try (var files = Files.list(source)) {
            for (Path mod : files.filter(GuestLauncher::isModJar).toList()) {
                copyChanged(mod, destination.resolve(mod.getFileName()));
            }
        }
        try (var files = Files.list(destination)) {
            for (Path mod : files.filter(GuestLauncher::isModJar).toList()) {
                if (Files.notExists(source.resolve(mod.getFileName()))) {
                    Files.delete(mod);
                }
            }
        }
    }

    private static boolean isModJar(Path path) {
        return Files.isRegularFile(path) && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar");
    }

    static void syncTree(Path source, Path destination, boolean removeObsoleteFiles) throws IOException {
        if (removeObsoleteFiles && Files.isDirectory(destination, LinkOption.NOFOLLOW_LINKS)) {
            try (var files = Files.walk(destination)) {
                for (Path target : files.toList().reversed()) {
                    if (!target.equals(destination) && Files.notExists(source.resolve(destination.relativize(target)))) {
                        Files.delete(target);
                    }
                }
            }
        }
        if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
            try (var files = Files.walk(source)) {
                for (Path file : files.toList()) {
                    Path target = destination.resolve(source.relativize(file));
                    if (Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) {
                        Files.createDirectories(target);
                    } else if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                        copyChanged(file, target);
                    }
                }
            }
        }
    }

    private static void copyChanged(Path source, Path target) throws IOException {
        if (Files.notExists(target) || Files.size(source) != Files.size(target)
                || !Files.getLastModifiedTime(source).equals(Files.getLastModifiedTime(target))) {
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
        }
    }

    record Prepared(ProcessBuilder builder, Path argFile) {
        void cleanUp() throws IOException {
            Files.deleteIfExists(argFile);
        }
    }
}
