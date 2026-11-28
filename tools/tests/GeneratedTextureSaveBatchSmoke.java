package com.jme3.gde.core.assets;

import com.jme3.gde.texturetools.GeneratedTextures;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/** Ordinary-save DDS batch checks, including ownership/source changes during encoding. */
public final class GeneratedTextureSaveBatchSmoke {
    public static final class TestLookup extends ProxyLookup {
        public TestLookup() {
            super(Lookups.fixed(GeneratedTextureSaveBatchSmoke.class.getClassLoader()),
                    Lookups.metaInfServices(GeneratedTextureSaveBatchSmoke.class.getClassLoader()));
        }
    }

    public static void main(String[] args) {
        System.setProperty("org.openide.util.Lookup", TestLookup.class.getName());
        try {
            Path scratch = Path.of(args[0]).toAbsolutePath();
            Files.createDirectories(scratch);
            existingAndUnsupported(Files.createTempDirectory(scratch, "existing-"));
            generationAndAliases(Files.createTempDirectory(scratch, "generate-"));
            races(Files.createTempDirectory(scratch, "races-"));
            System.out.println("GENERATED_TEXTURE_SAVE_BATCH_PASS");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    private static void existingAndUnsupported(Path root) throws Exception {
        GeneratedTextures store = new GeneratedTextures(root);
        Path manifest = root.resolve(GeneratedTextures.MANIFEST);
        Files.writeString(manifest, "version=999\n");
        store.ensureMissingPortableBc3Batch(List.of(), (image, output, levels) -> {
            throw new AssertionError("Empty batch encoded a texture");
        });
        expectIo(() -> store.ensureMissingPortableBc3Batch(List.of("color.png"), PortableModelDds::write));
        Files.delete(manifest);
        image(root.resolve("color.png"), 0xff112233);
        Path manual = root.resolve("dds/color.png.dds");
        Files.createDirectories(manual.getParent());
        Files.writeString(manual, "Artist-created DDS must stay untouched");
        byte[] original = Files.readAllBytes(manual);
        var timestamp = Files.getLastModifiedTime(manual);
        Files.writeString(root.resolve("environment.hdr"), "Unrelated HDR source");
        Files.writeString(root.resolve("imported.dds"), "Unrelated imported DDS");
        store.ensureMissingPortableBc3Batch(List.of("color.png", "color.png", "environment.hdr",
                "imported.dds", "missing.png"), (pixels, output, levels) -> {
                    throw new AssertionError("Existing, unsupported or absent source was encoded");
                });
        require(Arrays.equals(original, Files.readAllBytes(manual))
                && timestamp.equals(Files.getLastModifiedTime(manual)) && !Files.exists(manifest),
                "Ordinary save rewrote or claimed manually authored DDS");
        System.out.println("GENERATED_TEXTURE_BATCH_EXISTING_EMPTY_UNSUPPORTED_PASS");
    }

    private static void generationAndAliases(Path root) throws Exception {
        GeneratedTextures store = new GeneratedTextures(root);
        String png = "Textures/color.png";
        String jpg = "Textures/photo.jpg";
        String jpeg = "Textures/other.jpeg";
        image(root.resolve(png), 0xff112233);
        image(root.resolve(jpg), 0xff445566);
        image(root.resolve(jpeg), 0xff778899);
        AtomicInteger encodes = new AtomicInteger();
        GeneratedTextures.PortableBc3Encoder encoder = (pixels, output, levels) -> {
            encodes.incrementAndGet();
            PortableModelDds.write(pixels, output, levels);
        };
        store.ensureMissingPortableBc3Batch(List.of(png, jpg, png, jpeg, jpg), encoder);
        require(encodes.get() == 3, "Duplicate keys encoded repeatedly or JPEG sources were skipped");
        Path originalOutput = store.resolve(png);
        require(originalOutput != null && store.resolve(jpg) != null && store.resolve(jpeg) != null,
                "Generated mappings did not persist");
        byte[] originalBytes = Files.readAllBytes(originalOutput);
        image(root.resolve(png), 0xffaabbcc);
        store.ensureMissingPortableBc3Batch(List.of(png), encoder);
        require(encodes.get() == 3 && Arrays.equals(originalBytes, Files.readAllBytes(originalOutput)),
                "Save-only batch regenerated an existing DDS for source freshness");

        Path moved = root.resolve("Moved/color.png");
        Files.createDirectories(moved.getParent());
        store.move(root.resolve(png), moved);
        Path movedOutput = root.resolve("Moved/dds/color.png.dds");
        Files.delete(movedOutput);
        store.ensureMissingPortableBc3Batch(List.of(png, "Moved/color.png", png), encoder);
        require(encodes.get() == 4 && Files.isRegularFile(movedOutput) && moved.equals(store.source(png)),
                "Source alias did not restore the current output exactly once");

        Path manifest = root.resolve(GeneratedTextures.MANIFEST);
        Properties properties = read(manifest);
        String id = sourceId(properties, "Moved/color.png");
        properties.setProperty(id + ".aliases", "Legacy/texture.dds\n");
        write(manifest, properties);
        Files.delete(movedOutput);
        store.ensureMissingPortableBc3Batch(List.of("Legacy/texture.dds"), encoder);
        require(encodes.get() == 5 && Files.isRegularFile(movedOutput),
                "Registered missing DDS alias did not follow its PNG source");
        properties = read(manifest);
        properties.setProperty(id + ".output", "NewOutputs/rebound.dds");
        write(manifest, properties);
        store.ensureMissingPortableBc3Batch(List.of("Legacy/texture.dds"), encoder);
        require(encodes.get() == 5, "Changed registry bypassed an existing conventionally named DDS");
        Path retained = root.resolve("Moved/artist-held.dds");
        Files.move(movedOutput, retained);
        store.ensureMissingPortableBc3Batch(List.of("Legacy/texture.dds"), encoder);
        require(encodes.get() == 6 && Files.isRegularFile(root.resolve("NewOutputs/rebound.dds"))
                && Files.isRegularFile(retained), "Batch retained stale registry state between calls");
        System.out.println("GENERATED_TEXTURE_BATCH_GENERATION_ALIASES_REFRESH_PASS");
    }

    private static void races(Path root) throws Exception {
        Path registryRoot = Files.createDirectories(root.resolve("registry"));
        image(registryRoot.resolve("source.png"), 0xff112233);
        GeneratedTextures store = new GeneratedTextures(registryRoot);
        expectIo(() -> store.ensureMissingPortableBc3Batch(List.of("source.png"), (pixels, output, levels) -> {
            PortableModelDds.write(pixels, output, levels);
            Properties changed = new Properties();
            changed.setProperty("version", "1");
            changed.setProperty("external-change", "retained");
            write(registryRoot.resolve(GeneratedTextures.MANIFEST), changed);
        }));
        require(!Files.exists(registryRoot.resolve("dds/source.png.dds"))
                && "retained".equals(read(registryRoot.resolve(GeneratedTextures.MANIFEST)).getProperty("external-change")),
                "Encoding ignored a concurrent ownership change");
        noTemporaryFiles(registryRoot);

        Path sourceRoot = Files.createDirectories(root.resolve("source"));
        image(sourceRoot.resolve("source.png"), 0xff112233);
        GeneratedTextures sourceStore = new GeneratedTextures(sourceRoot);
        expectIo(() -> sourceStore.ensureMissingPortableBc3Batch(List.of("source.png"), (pixels, output, levels) -> {
            PortableModelDds.write(pixels, output, levels);
            image(sourceRoot.resolve("source.png"), 0xffaabbcc);
        }));
        require(!Files.exists(sourceRoot.resolve("dds/source.png.dds")), "Encoding published after a concurrent source edit");
        noTemporaryFiles(sourceRoot);

        Path destinationRoot = Files.createDirectories(root.resolve("destination"));
        image(destinationRoot.resolve("source.png"), 0xff112233);
        GeneratedTextures destinationStore = new GeneratedTextures(destinationRoot);
        Path reserved = destinationRoot.resolve("dds/source.png.dds");
        expectIo(() -> destinationStore.ensureMissingPortableBc3Batch(List.of("source.png"), (pixels, output, levels) -> {
            PortableModelDds.write(pixels, output, levels);
            Files.createDirectories(reserved.getParent());
            Files.writeString(reserved, "Artist file appeared during encoding");
        }));
        require(Files.readString(reserved).equals("Artist file appeared during encoding")
                && !destinationStore.containsGenerated(reserved), "Encoding overwrote or claimed a concurrent artist file");
        noTemporaryFiles(destinationRoot);
        System.out.println("GENERATED_TEXTURE_BATCH_RACE_VALIDATION_PASS");
    }

    private static void image(Path file, int rgb) throws IOException {
        Files.createDirectories(file.getParent());
        BufferedImage image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, rgb);
        String extension = file.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        require(ImageIO.write(image, extension.endsWith(".png") ? "png" : "jpg", file.toFile()), "Source image write failed");
    }
    private static Properties read(Path manifest) throws IOException {
        Properties properties = new Properties();
        try (var input = Files.newInputStream(manifest)) {
            properties.load(input);
        }
        return properties;
    }
    private static void write(Path manifest, Properties properties) throws IOException {
        try (var output = Files.newOutputStream(manifest)) {
            properties.store(output, "Test-controlled registry mutation");
        }
    }
    private static String sourceId(Properties properties, String source) {
        for (String name : properties.stringPropertyNames()) {
            if (name.endsWith(".source") && source.equals(properties.getProperty(name))) {
                return name.substring(0, name.length() - 7);
            }
        }
        throw new AssertionError("Missing source registry entry: " + source);
    }
    private static void noTemporaryFiles(Path root) throws IOException {
        try (var entries = Files.list(root)) {
            require(entries.noneMatch(path -> path.getFileName().toString().startsWith(".texture-generation-")),
                    "Failed batch left an encoding temporary file");
        }
    }
    private static void expectIo(Operation operation) throws Exception {
        try {
            operation.run();
            throw new AssertionError("Expected an IOException");
        } catch (IOException expected) {
            // The original per-key publication guards must remain active.
        }
    }
    @FunctionalInterface
    private interface Operation {
        void run() throws Exception;
    }
    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
