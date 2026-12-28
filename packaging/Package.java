import java.io.IOException;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.zip.ZipFile;

/** Run from the repository root with the target platform's JBR SDK after :stageApp. */
class Package {
    static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    static final Path BUILD = Path.of("build").toAbsolutePath();
    static final Path WORK = BUILD.resolve("package");
    static final Path DEST = BUILD.resolve("distributions");
    static final Path IMAGE = WORK.resolve("Termora");
    static final Path LIB = WINDOWS ? IMAGE : IMAGE.resolve("lib");
    static final Path ICONS = Path.of("src/main/resources/icons").toAbsolutePath();
    static final Path JDK = Path.of(System.getProperty("java.home"), "bin");

    static void run(Object... args) throws Exception {
        var command = Arrays.stream(args).map(Object::toString).toList();
        int result = new ProcessBuilder(command).inheritIO().start().waitFor();
        if (result != 0) throw new IOException(command.getFirst() + " failed with exit code " + result);
    }

    static void image(String version) throws Exception {
        if (Files.exists(WORK)) {
            try (var files = Files.walk(WORK)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                    if (WINDOWS && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && !Files.isWritable(path))
                        Files.setAttribute(path, "dos:readonly", false, LinkOption.NOFOLLOW_LINKS);
                    Files.delete(path);
                }
            }
        }
        Files.createDirectories(WORK);
        Path runtime = WORK.resolve("runtime");
        String modules = "java.se,jdk.crypto.ec,jdk.unsupported,jdk.httpserver,jdk.charsets,jdk.localedata,"
            + "jdk.management,jdk.zipfs,jdk.naming.dns,jdk.security.auth,jdk.security.jgss"
            + (WINDOWS ? ",jdk.crypto.mscapi" : "");
        run(JDK.resolve("jlink" + (WINDOWS ? ".exe" : "")), "--strip-debug", "--no-header-files",
            "--no-man-pages", "--strip-native-commands", "--compress=zip-6", "--add-modules", modules,
            "--output", runtime);

        String options = "-Xmx2048m -Dlogger.console.level=off -Dkotlinx.coroutines.debug=off"
            + " -Dapp-version=" + version + " -Drelease-date=" + LocalDate.now(ZoneOffset.UTC)
            + " --add-exports=java.base/sun.nio.ch=ALL-UNNAMED --enable-native-access=ALL-UNNAMED"
            + (WINDOWS ? " -Djpackage.app-layout=exe"
                : " --add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED -Djpackage.app-layout=tar.gz");
        run(JDK.resolve("jpackage" + (WINDOWS ? ".exe" : "")), "--type", "app-image",
            "--runtime-image", runtime, "--name", "Termora", "--app-version", version.split("-")[0],
            "--main-jar", "termora-" + version + ".jar", "--main-class", "app.termora.MainKt",
            "--input", BUILD.resolve("stage/app"), "--dest", WORK, "--app-content", BUILD.resolve("stage/plugins"),
            "--icon", ICONS.resolve(WINDOWS ? "termora.ico" : "termora.png"), "--java-options", options);
        try (var plugins = Files.list(LIB.resolve("plugins"))) {
            if (!plugins.map(p -> p.getFileName().toString()).toList().equals(List.of("migration")))
                throw new IOException("Unexpected bundled plugins");
        }
        Files.copy(Path.of("THIRDPARTY"), IMAGE.resolve("THIRDPARTY"));
        Files.copy(Path.of("plugins/LICENSE"), IMAGE.resolve("PLUGIN-LICENSE"));
        natives();
    }

    // Extract the selected platform's binaries without rewriting upstream JARs.
    static void natives() throws IOException {
        String pty = (WINDOWS ? "win" : "linux") + "/x86-64/";
        String os = WINDOWS ? "win32" : "linux";
        var entries = Map.of(
            "resources/com/pty4j/native/" + pty, "pty4j/" + pty,
            "org/sqlite/native/" + (WINDOWS ? "Windows" : "Linux") + "/x86_64/", "sqlite-jdbc",
            "com/sun/jna/" + os + "-x86-64/", "jna",
            "com/formdev/flatlaf/natives/" + (WINDOWS ? "flatlaf-windows-x86_64.dll" : "libflatlaf-linux-x86_64.so"), "flatlaf",
            os + "/x86_64/restarter" + (WINDOWS ? ".exe" : ""), "restart4j");
        var missing = new HashSet<>(entries.values());
        Path app = LIB.resolve("app");
        try (var jars = Files.newDirectoryStream(app, "*.jar")) {
            for (var jar : jars) {
                try (var zip = new ZipFile(jar.toFile())) {
                    for (var entry : Collections.list(zip.entries())) {
                        if (entry.isDirectory()) continue;
                        for (var prefix : entries.entrySet()) {
                            if (!entry.getName().startsWith(prefix.getKey())) continue;
                            Path dir = app.resolve("dylib").resolve(prefix.getValue());
                            Files.createDirectories(dir);
                            Path out = dir.resolve(Path.of(entry.getName()).getFileName());
                            try (var in = zip.getInputStream(entry)) {
                                Files.copy(in, out);
                            }
                            if (!WINDOWS && !out.toFile().setExecutable(true, false)) throw new IOException(out.toString());
                            missing.remove(prefix.getValue());
                        }
                    }
                }
            }
        }
        if (!missing.isEmpty()) throw new IOException("Missing native libraries: " + missing);
    }

    static void installer(String version, String name) throws Exception {
        run(Objects.requireNonNull(System.getenv("ISCC"), "Set ISCC to the Inno Setup 7 compiler"),
            "/DMyAppId=Termora", "/DMyAppName=Termora", "/DMyAppVersion=" + version,
            "/DMyOutputDir=" + DEST, "/DMySetupIconFile=" + ICONS.resolve("termora.ico"),
            "/DMyWizardSmallImageFile=" + ICONS.resolve("termora_128x128.bmp"),
            "/DMySourceDir=" + IMAGE, "/F" + name, "src/main/resources/termora.iss");
    }

    static Path tool(String name, String sha256) throws Exception {
        Path path = BUILD.resolve("toolchain").resolve(name);
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path));
        if (!HexFormat.of().formatHex(hash).equals(sha256)) throw new IOException("Checksum mismatch: " + name);
        return path;
    }

    static void linux(String name) throws Exception {
        Path packager = tool("appimagetool", "e8c1169c4af66c3184d7ee110713d4be04befe671fa358e2c1591ee840553b03");
        Path runtime = tool("runtime-x86_64", "617aa77314d57c8b8e4fae9c3f0b35af7b30d5529cb69e98f64f92510ed98a46");
        run("chmod", "-R", "a+rX", IMAGE);
        run("tar", "-czf", DEST.resolve(name + ".tar.gz"), "-C", WORK, "Termora");
        Path cfg = LIB.resolve("app/Termora.cfg");
        Files.writeString(cfg, Files.readString(cfg).replace("jpackage.app-layout=tar.gz", "jpackage.app-layout=AppImage"));
        Files.copy(ICONS.resolve("termora_256x256.png"), IMAGE.resolve("Termora.png"));
        Files.writeString(IMAGE.resolve("Termora.desktop"), """
            [Desktop Entry]
            Type=Application
            Name=Termora
            Icon=Termora
            Exec=AppRun
            Categories=Development;
            Terminal=false
            StartupWMClass=Termora
            """);
        Path launcher = IMAGE.resolve("AppRun");
        Files.writeString(launcher, """
            #!/bin/sh
            HERE=$(dirname "$(readlink -f "$0")")
            export LinuxAppImage=true
            exec "$HERE/bin/Termora" "$@"
            """);
        if (!launcher.toFile().setExecutable(true, false)) throw new IOException("Cannot set AppRun permissions");
        run("chmod", "a+r", launcher, IMAGE.resolve("Termora.desktop"), IMAGE.resolve("Termora.png"));
        run(packager, "--appimage-extract-and-run", "--runtime-file", runtime, IMAGE, DEST.resolve(name + ".AppImage"));
    }

    public static void main(String[] args) throws Exception {
        if (!(WINDOWS || System.getProperty("os.name").equals("Linux"))
                || !Set.of("amd64", "x86_64").contains(System.getProperty("os.arch")))
            throw new IllegalStateException("Only Windows or Linux x86-64 is supported");
        String version = Files.readString(Path.of("VERSION")).strip();
        if (!version.matches("[0-9]+\\.[0-9]+\\.[0-9]+(-[0-9A-Za-z.-]+)?"))
            throw new IllegalArgumentException("Invalid VERSION");
        image(version);
        if (args[0].equals("dist")) {
            Files.createDirectories(DEST);
            String name = "termora-" + version + (WINDOWS ? "-windows" : "-linux") + "-x86-64";
            if (WINDOWS) installer(version, name);
            else linux(name);
        }
    }
}
