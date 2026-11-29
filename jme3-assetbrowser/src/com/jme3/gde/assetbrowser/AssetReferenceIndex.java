package com.jme3.gde.assetbrowser;

import com.jme3.gde.core.assets.ProjectAssetManager;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * On-demand reverse references in saved project assets, including indirect uses.
 * Confined to the browser's reference worker; never loads assets on the EDT.
 * 第一步：在后台调用 inspect；第二步：在 EDT 显示结果并用左箭头定位引用者。
 * Closing the dialog cancels enumeration between assets. Failed loads are
 * reported as incomplete results and are retried on the next query.
 */
final class AssetReferenceIndex {
    record Result(Set<String> paths, int failed) {
    }

    private record Cached(Set<String> paths, Map<String, String> stamps) {
        boolean unchanged(FileObject root) {
            return stamps.entrySet().stream().allMatch(entry ->
                    entry.getValue().equals(AssetDependencies.stamp(root.getFileObject(entry.getKey()))));
        }
    }

    private String rootIdentity;
    private final Map<String, Cached> cache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
            return size() > 512;
        }
    };

    Result inspect(ProjectAssetManager project, String target, BooleanSupplier cancelled) {
        FileObject root = project.getAssetFolder();
        String identity = root.toURL().toExternalForm();
        if (!identity.equals(rootIdentity)) {
            cache.clear();
            rootIdentity = identity;
        }
        Set<String> users = new TreeSet<>();
        Set<String> present = new HashSet<>();
        ProjectAssetManager isolated = AssetDependencies.isolated(project);
        int failed = 0;
        try {
            var files = root.getChildren(true);
            while (files.hasMoreElements()) {
                if (cancelled.getAsBoolean()) {
                    throw new CancellationException();
                }
                FileObject file = files.nextElement();
                if (!file.isData() || !canReference(file)) {
                    continue;
                }
                String path = FileUtil.getRelativePath(root, file);
                if (path == null) {
                    continue;
                }
                present.add(path);
                Cached cached = cache.get(path);
                if (cached == null || !cached.unchanged(root)) {
                    AssetDependencies.Scan scan = AssetDependencies.inspect(isolated, file, path);
                    isolated.clearCache();
                    Map<String, String> stamps = new HashMap<>();
                    stamps.put(path, AssetDependencies.stamp(file));
                    for (String dependency : scan.paths()) {
                        stamps.put(dependency, AssetDependencies.stamp(root.getFileObject(dependency)));
                    }
                    cached = new Cached(scan.paths(), Map.copyOf(stamps));
                    if (scan.warning().isEmpty()) {
                        cache.put(path, cached);
                    } else {
                        failed++;
                        cache.remove(path);
                    }
                }
                if (!path.equals(target) && cached.paths().contains(target)) {
                    users.add(path);
                }
            }
            cache.keySet().retainAll(present);
            return new Result(Set.copyOf(users), failed);
        } finally {
            isolated.clearCache();
        }
    }

    private static boolean canReference(FileObject file) {
        return switch (AssetKind.of(file)) {
            case MODEL, MATERIAL, SHADER, FILTER, LIGHTMAP, GUI -> true;
            default -> file.getExt().equalsIgnoreCase("j3sn") || file.getExt().equalsIgnoreCase("mtl");
        };
    }
}
