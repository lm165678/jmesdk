package com.jme3.gde.cinematics;

import java.nio.file.*;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntConsumer;
import javax.imageio.ImageIO;
import org.openide.filesystems.FileObject;

/**
 * Serial PNG output with bounded memory and collision protection, never on EDT.
 */
final class MovieExport {

    static void run(MovieSequence movie, FileObject assets, Path directory, int width, int height, int first, int last, int warmup, AtomicBoolean cancel, IntConsumer progress) throws Exception {
        movie.validate();
        if (first < 0 || last < first || last >= movie.frames || warmup < 0) {
            throw new IllegalArgumentException("Invalid export range");
        }
        Files.createDirectories(directory);
        for (int at = first; at <= last; at++) {
            if (Files.exists(file(directory, at))) {
                throw new IllegalArgumentException("Output exists: " + file(directory, at));
            }
        }
        if (Files.exists(directory.resolve("movie-settings.txt"))) {
            throw new IllegalArgumentException("Choose a fresh output directory; a movie manifest already exists");
        }
        MovieRenderSession session = new MovieRenderSession(movie, assets, width, height);
        try (session) {
            session.open();
            for (int i = 0; i < warmup && !cancel.get(); i++) {
                session.render(0, i == 0).get(60, TimeUnit.SECONDS);
            }
            for (int at = 0; at <= last && !cancel.get(); at++) {
                var image = session.render(at, at == 0 && warmup == 0).get(60, TimeUnit.SECONDS);
                if (!session.missingFilters().isEmpty()) {
                    throw new IllegalStateException("Missing FPP properties " + session.missingFilters());
                }
                if (at >= first) {
                    Path destination = file(directory, at);
                    // Encode before publishing so a failed frame never looks complete.
                    Path temporary = Files.createTempFile(directory, ".movie-frame-", ".png");
                    try {
                        if (!ImageIO.write(image, "png", temporary.toFile())) {
                            throw new java.io.IOException("PNG encoder unavailable");
                        }
                        Files.move(temporary, destination);
                    } finally {
                        Files.deleteIfExists(temporary);
                    }
                    progress.accept(at + 1);
                }
            }
            Files.writeString(directory.resolve("movie-settings.txt"), "fps=" + movie.fps + "\nfirst=" + first + "\nlast=" + last + "\nwidth=" + width + "\nheight=" + height + "\nwarmup=" + warmup + "\ncancelled=" + cancel.get() + "\n", StandardOpenOption.CREATE_NEW);
        } finally {
            if (session.getContext() != null && session.getContext().isCreated()) {
                session.awaitClosed();
            }
        }
    }

    private static Path file(Path directory, int frame) {
        return directory.resolve(String.format(Locale.ROOT, "frame-%06d.png", frame));
    }
}
