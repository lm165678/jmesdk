package com.jme3.gde.core.scene;

import java.awt.EventQueue;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.ElementFilter;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.api.java.project.JavaProjectConstants;
import org.netbeans.api.java.source.ClassIndex;
import org.netbeans.api.java.source.ClasspathInfo;
import org.netbeans.api.java.source.ElementHandle;
import org.netbeans.api.java.source.JavaSource;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectUtils;
import org.openide.util.Exceptions;
import org.openide.util.RequestProcessor;

/**
 * Finds instantiable project and library extensions without loading classes.
 * 第一步：在项目中添加依赖并等待索引。第二步：在 Custom Control 或 AppState
 * 向导中选择有 public 无参构造函数的实现，也可直接输入完整类名。
 */
public final class ProjectExtensionIndex {
    private ProjectExtensionIndex() {
    }

    public static void find(Project project, String contract, Consumer<List<String>> result) {
        RequestProcessor.getDefault().post(() -> {
            Set<String> names = new TreeSet<>();
            Project root = ProjectUtils.rootOf(project);
            Set<Project> projects = new HashSet<>();
            Set<Project> children = ProjectUtils.getContainedProjects(root, true);
            if (children != null) {
                projects.addAll(children);
            }
            projects.add(root);
            projects.add(project);
            for (Project item : projects) {
                for (var source : ProjectUtils.getSources(item).getSourceGroups(JavaProjectConstants.SOURCES_TYPE_JAVA)) {
                    var folder = source.getRootFolder();
                    ClassPath boot = ClassPath.getClassPath(folder, ClassPath.BOOT);
                    ClassPath compile = ClassPath.getClassPath(folder, ClassPath.COMPILE);
                    ClassPath sources = ClassPath.getClassPath(folder, ClassPath.SOURCE);
                    if (boot == null || compile == null || sources == null) {
                        continue;
                    }
                    try {
                        collect(ClasspathInfo.create(boot, compile, sources), contract, names);
                    } catch (IOException | RuntimeException error) {
                        Exceptions.printStackTrace(error);
                    }
                }
            }
            EventQueue.invokeLater(() -> result.accept(List.copyOf(names)));
        });
    }

    private static void collect(ClasspathInfo info, String contract, Set<String> names) throws IOException {
        JavaSource java = JavaSource.create(info);
        if (java == null) {
            return;
        }
        ClassIndex index = info.getClassIndex();
        var scopes = EnumSet.of(ClassIndex.SearchScope.SOURCE, ClassIndex.SearchScope.DEPENDENCIES);
        var pending = new ArrayDeque<ElementHandle<TypeElement>>();
        var seen = new HashSet<ElementHandle<TypeElement>>();
        java.runUserActionTask(controller -> {
            TypeElement base = controller.getElements().getTypeElement(contract);
            if (base != null) {
                pending.add(ElementHandle.create(base));
            }
        }, true);
        // Index queries must run outside the compiler task. IMPLEMENTORS returns direct subtypes.
        while (!pending.isEmpty()) {
            var current = pending.removeFirst();
            if (seen.add(current)) {
                var children = index.getElements(current, EnumSet.of(ClassIndex.SearchKind.IMPLEMENTORS), scopes);
                if (children != null) {
                    pending.addAll(children);
                }
            }
        }
        java.runUserActionTask(controller -> {
            TypeElement base = controller.getElements().getTypeElement(contract);
            if (base == null) {
                return;
            }
            for (var handle : seen) {
                TypeElement type = handle.resolve(controller);
                if (type != null && constructible(type)
                        && controller.getTypes().isAssignable(type.asType(), base.asType())) {
                    names.add(controller.getElements().getBinaryName(type).toString());
                }
            }
        }, true);
    }

    static boolean constructible(TypeElement type) {
        var flags = type.getModifiers();
        if (type.getKind() != ElementKind.CLASS || !flags.contains(Modifier.PUBLIC)
                || flags.contains(Modifier.ABSTRACT)
                || (type.getNestingKind() != NestingKind.TOP_LEVEL && !flags.contains(Modifier.STATIC))) {
            return false;
        }
        for (var enclosing = type.getEnclosingElement(); enclosing instanceof TypeElement;
                enclosing = enclosing.getEnclosingElement()) {
            if (!enclosing.getModifiers().contains(Modifier.PUBLIC)) {
                return false;
            }
        }
        return ElementFilter.constructorsIn(type.getEnclosedElements()).stream()
                .anyMatch(c -> c.getModifiers().contains(Modifier.PUBLIC) && c.getParameters().isEmpty());
    }
}
