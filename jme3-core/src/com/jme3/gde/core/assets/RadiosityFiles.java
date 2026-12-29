package com.jme3.gde.core.assets;

import java.util.regex.Pattern;

/** Recognize only the SDK's immutable Radiosity output, including legacy staging paths. */
final class RadiosityFiles {
    private static final Pattern OUTPUT = Pattern.compile(
            "(?:^|/)GI/Lightmaps/Radiosity/(?:\\.pending-[^/]+|[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12})"
            + "(?:/[0-9]+(?:-direction)?\\.j3o)?$");

    private RadiosityFiles() {
    }

    // NetBeans FileObject paths and relative asset keys use forward slashes.
    static boolean isGenerated(String path) {
        return path != null && path.contains("GI/Lightmaps/Radiosity/") && OUTPUT.matcher(path).find();
    }
}
