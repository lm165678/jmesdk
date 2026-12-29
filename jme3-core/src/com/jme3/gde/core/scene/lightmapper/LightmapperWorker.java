package com.jme3.gde.core.scene.lightmapper;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.zip.ZipFile;
import org.openide.modules.InstalledFileLocator;

/** No JNI or classpath entries for games. Each invocation owns a private working directory. */
final class LightmapperWorker implements AutoCloseable {
    private final Path work;
    private final Path launcher;
    private final String version;
    private volatile Process current;
    private volatile boolean cancelled;

    static File bundles() throws IOException {
        File manifest = InstalledFileLocator.getDefault().locate("lib/lightmapper/sha256.properties", null, false);
        if (manifest == null) {
            throw new IOException("SDK lightmapper native JARs are missing.");
        }
        return manifest.getParentFile();
    }

    LightmapperWorker(File dir) throws IOException {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        os = os.startsWith("windows") ? "windows" : os.startsWith("mac") ? "macos" : os;
        String arch = switch (System.getProperty("os.arch").toLowerCase(Locale.ROOT)) {
            case "amd64", "x86_64" -> "x86_64";
            case "arm64", "aarch64" -> "arm64";
            default -> throw new IOException("Unsupported Lightmapper CPU");
        };
        String library = switch (os) {
            case "windows" -> "jme-lightmapper.dll";
            case "macos" -> "libjme-lightmapper.dylib";
            case "linux" -> "libjme-lightmapper.so";
            default -> throw new IOException("Unsupported Lightmapper OS");
        };
        String name = "lightmapper-natives-" + os + "-" + arch + ".jar";
        String exe = os.equals("windows") ? "lightmapper-worker.exe" : "lightmapper-worker";
        Properties pins = new Properties();
        try (var in = Files.newInputStream(dir.toPath().resolve("sha256.properties"))) {
            pins.load(in);
        }
        Path jar = dir.toPath().resolve(name);
        version = fingerprint(jar);
        if (!version.equals(pins.getProperty(name))) {
            throw new IOException("Invalid Lightmapper native JAR " + name);
        }
        work = Files.createTempDirectory("sdk-lightmapper-");
        launcher = work.resolve(exe);
        try (var archive = new ZipFile(jar.toFile())) {
            for (String file : List.of(exe, library)) {
                var entry = archive.getEntry("native/" + os + "/" + arch + "/" + file);
                if (entry == null) {
                    throw new IOException("Missing " + file);
                }
                try (var input = archive.getInputStream(entry)) {
                    Files.copy(input, work.resolve(file));
                }
            }
            if (!os.equals("windows") && !launcher.toFile().setExecutable(true, true)) {
                throw new IOException("Cannot enable execution of the private Lightmapper process");
            }
        } catch (IOException ex) {
            close();
            throw ex;
        }
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new AssertionError(ex);
        }
    }

    private static String fingerprint(Path file) throws IOException {
        try (var in = new DigestInputStream(Files.newInputStream(file), digest())) {
            in.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(in.getMessageDigest().digest());
        }
    }

    void cancel() {
        cancelled = true;
        Process process = current;
        if (process != null) {
            process.destroyForcibly();
        }
    }

    void check() {
        if (cancelled) {
            throw new CancellationException();
        }
    }

    Path run(BakeScene scene, Path cache, Consumer<String> report) throws IOException, InterruptedException {
        MessageDigest sha = digest();
        sha.update(HexFormat.of().parseHex(version));
        try (var out = new DigestOutputStream(Files.newOutputStream(work.resolve("scene.bin")), sha)) {
            scene.write(out, line -> {
                check();
                report.accept(line);
            });
        }
        check();
        String key = HexFormat.of().formatHex(sha.digest());
        long expected = scene.receivers.stream().mapToLong(r -> (long) r.size * r.size).sum()
                * (scene.settings.directional() ? 32 : 16);
        Path samples = work.resolve("samples.dat");
        Path previous = cache.resolve(key + ".dat");
        if (scene.settings.incremental() && Files.isRegularFile(previous) && Files.size(previous) == expected) {
            report.accept("Reusing transport, rebuilding charts and filters");
            // Read-only until the single offline bake releases its queue slot.
            // A High bake can otherwise copy several GiB just to read them back.
            return previous;
        }
        var builder = new ProcessBuilder(launcher.toAbsolutePath().toString());
        builder.directory(work.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        current = process;
        try {
            check();
            String last = "";
            try (var reader = process.inputReader()) {
                String line;
                while ((line = reader.readLine()) != null) {
                    check();
                    last = line;
                    report.accept(line);
                }
            }
            int code = process.waitFor();
            check();
            if (code != 0 || !Files.exists(samples) || Files.size(samples) != expected) {
                throw new IOException("Lightmapper exit " + code + ". " + last);
            }
        } catch (IOException failure) {
            // A concurrent cancellation can close the worker pipe while readLine is waiting.
            check();
            throw failure;
        } finally {
            // One process owns all CPU threads and GL contexts. Wait for its exit
            // before close() removes the private launcher, DLL and working files.
            if (process.isAlive()) {
                process.destroyForcibly();
            }
            process.waitFor();
            current = null;
        }
        if (scene.settings.incremental()) {
            Files.createDirectories(cache);
            Path temp = Files.createTempFile(cache, "bake-", ".tmp");
            try {
                Files.copy(samples, temp, StandardCopyOption.REPLACE_EXISTING);
                Files.move(temp, previous, StandardCopyOption.REPLACE_EXISTING);
                // One complete transport solution per scene. Any lighting, visibility
                // or material change may affect every receiver after multiple bounces.
                try (var files = Files.newDirectoryStream(cache, "*.dat")) {
                    for (Path entry : files) {
                        if (!entry.equals(previous) && entry.getFileName().toString().matches("[0-9a-f]{64}\\.dat")) {
                            Files.deleteIfExists(entry);
                        }
                    }
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        }
        return samples;
    }

    @Override
    public void close() throws IOException {
        try (var files = Files.newDirectoryStream(work)) {
            for (Path file : files) {
                Files.deleteIfExists(file);
            }
        }
        Files.deleteIfExists(work);
    }
}
