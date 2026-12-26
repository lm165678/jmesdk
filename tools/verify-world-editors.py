#!/usr/bin/env python3
"""Targeted SDK world/editor diagnostics using already available dependencies.

第一步：先编译引擎，准备本机 SDK 的既有依赖目录。
第二步：python tools/verify-world-editors.py --java-home <JDK25>。
第三步：检查 build/world-editor-verification 的逐项日志与退出码。
This compiles isolated diagnostic classes only. SDK product builds/exports,
installation and launch remain owned by the user.
"""
from pathlib import Path
import argparse
import os
import shutil
import subprocess
import sys

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

SDK = Path(__file__).resolve().parent.parent
SUITES = {
    'world-regions': ('com.jme3.gde.terraineditor.WorldTerrainCreationSmoke', True),
    'world-regions': ('com.jme3.gde.terraineditor.WorldTerrainCreationSmoke', True),
    'world-location': ('com.jme3.gde.terraineditor.WorldCreationLocationSmoke', True),
    'vegetation-collision': ('com.jme3.gde.core.scene.vegetation.VegetationCollisionSmoke', False),
    'world-delete': ('com.jme3.gde.core.assets.WorldAssetDeletionSmoke', True),
    'world-root': ('com.jme3.gde.scenecomposer.tools.shortcuts.WorldRootGuardSmoke', False),
    'terrain-ownership': ('com.jme3.gde.core.assets.WorldTerrainOwnershipSmoke', True),
    'terrain-cursor': ('com.jme3.gde.terraineditor.TerrainCursorInputSmoke', False),
    'edit': ('com.jme3.gde.core.assets.WorldEditSessionSmoke', True),
    'rebuild': ('com.jme3.gde.terraineditor.WorldTerrainRebuildSmoke', False),
    'snapshot': ('com.jme3.gde.core.assets.WorldSaveSnapshotSmoke', True),
    'ui': ('com.jme3.gde.core.assets.WorldEditorPanelSmoke', False),
    'explorer': ('com.jme3.gde.core.sceneexplorer.nodes.WorldExplorerChildrenSmoke', False),
    'watcher': ('com.jme3.gde.core.assets.ExternalAssetImportSmoke', True),
    'animation': ('com.jme3.gde.core.assets.AnimationEditorSmoke', True),
    'vegetation-terrain': ('com.jme3.gde.core.scene.vegetation.VegetationTerrainSurfaceSmoke', False),
    'vegetation-input': ('com.jme3.gde.core.scene.vegetation.VegetationInputLifecycleSmoke', True),
    'vegetation-type': ('com.jme3.gde.core.scene.vegetation.VegetationTypeDataObjectSmoke', True),
    'vegetation': ('com.jme3.gde.core.scene.vegetation.VegetationStrokeSmoke', True),
    'vegetation-fast': ('com.jme3.gde.core.scene.vegetation.FastVegetationSmoke', False),
    'fast-instance-edits': ('com.jme3.gde.core.scene.instances.FastInstanceEditingSmoke', False),
    'vegetation-ui': ('com.jme3.gde.core.scene.vegetation.VegetationEditorPanelSmoke', True),
    'instances': ('com.jme3.gde.core.scene.instances.InstanceSceneEditSmoke', True),
    'brush': ('com.jme3.gde.terraineditor.TerrainBrushStrokeSmoke', False),
    'selection': ('com.jme3.gde.terraineditor.TerrainSelectionSmoke', False),
}


def execute(command, log):
    for attempt in range(3):
        with log.open('w', encoding='utf-8') as output:
            result = subprocess.run(command, cwd=SDK, stdout=output, stderr=subprocess.STDOUT)
        if result.returncode & 0xffffffff == 0xc0000005:
            shutil.copyfile(log, str(log) + '.startup-av-' + str(attempt + 1))
            print('Process startup AV; preserved attempt log:', log.name, flush=True)
            continue
        text = log.read_text(encoding='utf-8', errors='replace')
        print(log.name, 'exit', result.returncode, flush=True)
        for line in text.splitlines():
            if '_PASS' in line:
                print(line, flush=True)
        if result.returncode:
            print('\n'.join(text.splitlines()[-35:]), flush=True)
            raise SystemExit(result.returncode)
        return
    raise SystemExit('Repeated process startup failure: ' + log.name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java-home', type=Path, default=Path(os.environ['JAVA_HOME']) if 'JAVA_HOME' in os.environ else None)
    parser.add_argument('--engine', type=Path, default=SDK.parent / 'jmonkeyengine')
    parser.add_argument('--dependencies', type=Path, default=SDK / 'build/cluster/libs')
    parser.add_argument('--suite', action='append', choices=SUITES)
    options = parser.parse_args()
    suffix = '.exe' if os.name == 'nt' else ''
    javac = str(options.java_home / 'bin' / ('javac' + suffix)) if options.java_home else shutil.which('javac')
    java = str(options.java_home / 'bin' / ('java' + suffix)) if options.java_home else shutil.which('java')
    if not javac or not java:
        parser.error('Provide --java-home for the SDK JDK (25).')
    engine = options.engine.resolve()
    if not (engine / 'jme3-core/build/classes/java/main').is_dir():
        parser.error('Compile the matching engine first; diagnostics never build the SDK.')
    if not options.dependencies.is_dir() or not (SDK / 'netbeans/platform').is_dir():
        parser.error('Provide populated SDK dependencies and NetBeans platform directories.')
    output = SDK / 'build/world-editor-verification'
    output.mkdir(parents=True, exist_ok=True)
    empty = output / 'empty-source'
    empty.mkdir(exist_ok=True)
    temporary = output / 'temp'
    temporary.mkdir(exist_ok=True)
    # The installed SDK uses patched Minie; do not accidentally prefer engine JBullet
    # or an older native Bullet JAR when compiling/running SDK diagnostics.
    minie = SDK / 'build/minie-fix/lib/Minie-9.0.3.jar'
    if not minie.is_file():
        minie = next(options.dependencies.glob('Minie-*.jar'), None)
    entries = [output] + ([minie] if minie else [])
    entries += sorted(engine.glob('*/build/classes/java/main'))
    entries += sorted(engine.glob('*/build/resources/main'))
    entries += sorted(SDK.glob('*/build/classes'))
    entries += sorted(SDK.glob('*/src'))
    entries += sorted(path for path in options.dependencies.glob('*.jar')
                      if not path.name.startswith('jme3-') and not path.name.endswith('-sources.jar'))
    entries += sorted((SDK / 'build/cluster/modules').rglob('*.jar'))
    entries += sorted((SDK / 'netbeans').rglob('*.jar'))
    classpath = os.pathsep.join(str(path.resolve()) for path in entries)
    sources = [line.strip() for line in (SDK / 'tools/tests/world-editor-sources.txt').read_text(encoding='utf-8').splitlines()
               if line.strip() and not line.startswith('#')]
    arguments = ['-encoding', 'UTF-8', '-proc:none', '-sourcepath', str(empty), '-cp', classpath, '-d', str(output)] + sources
    # Java argument files use quoted forward-slash paths, with no shell interpolation.
    argfile = output / 'compile.args'
    argfile.write_text('\n'.join('"' + argument.replace('\\', '/') + '"' for argument in arguments), encoding='utf-8')
    execute([javac, '@' + str(argfile)], output / 'compile.log')
    for module, package in [('jme3-core', 'com/jme3/gde/core/assets'), ('jme3-terrain-editor', 'com/jme3/gde/terraineditor')]:
        target = output / package
        target.mkdir(parents=True, exist_ok=True)
        for resource in (SDK / module / 'src' / package).glob('*.properties'):
            shutil.copyfile(resource, target / resource.name)
    # Use platform APIs in standalone diagnostics; loading the IDE startup modules
    # would select MainLookup without a running NetBeans module system.
    runtime_entries = [path for path in entries if path.is_dir()]
    if minie:
        runtime_entries.insert(1, minie)
    runtime_entries += sorted(path for path in options.dependencies.glob('*.jar')
                              if not path.name.startswith('jme3-') and not path.name.endswith('-sources.jar'))
    runtime_entries += sorted((SDK / 'build/cluster/modules/ext').rglob('*.jar'))
    runtime_entries += sorted((SDK / 'netbeans/platform/lib').glob('*.jar'))
    runtime_entries += sorted((SDK / 'netbeans/platform/modules').glob('org-openide-*.jar'))
    runtime_entries += sorted((SDK / 'netbeans/platform/modules').glob('org-netbeans-api-progress*.jar'))
    runtime_entries += sorted((SDK / 'netbeans/platform/core').glob('org-openide-filesystems.jar'))
    runtime_entries += sorted((SDK / 'netbeans/ide/modules').glob('org-netbeans-modules-projectapi*.jar'))
    runtime_entries += sorted((SDK / 'netbeans/platform/modules/ext').glob('jsvg-*.jar'))
    runtime_classpath = os.pathsep.join(str(path.resolve()) for path in runtime_entries)
    animation_entries = [output, SDK / 'jme3-terrain-editor/src', SDK / 'jme3-core/build/classes']
    animation_entries += sorted(engine.glob('*/build/classes/java/main'))
    animation_entries += [engine / 'jme3-core/build/resources/main', engine / 'jme3-terrain/build/resources/main']
    animation_entries += [path for path in runtime_entries if str(path).startswith(str(SDK / 'netbeans'))]
    for pattern in ('j-ogg-*.jar', 'jbullet*.jar', 'vecmath*.jar'):
        animation_entries += sorted(options.dependencies.glob(pattern))
    animation_classpath = os.pathsep.join(str(path.resolve()) for path in animation_entries)
    for name in options.suite or SUITES:
        main_class, needs_output = SUITES[name]
        suite_classpath = classpath if name == "watcher" else animation_classpath if name in ("animation", "vegetation-input") else runtime_classpath
        if name == 'world-location':
            suite_classpath += os.pathsep + str(SDK / 'netbeans/ide/modules/org-netbeans-modules-projectui.jar')
        command = [java, '-ea', '-Xshare:off', '-Dfile.encoding=UTF-8', '-Djava.io.tmpdir=' + str(temporary),
                   '--enable-native-access=ALL-UNNAMED', '-cp', suite_classpath, main_class]
        if needs_output:
            command.append(str(output))
        if name == 'watcher':
            command.append('--clipboard-only')
        runtime_args = output / (name + '.args')
        runtime_args.write_text('\n'.join(chr(34) + argument.replace(chr(92), '/') + chr(34) for argument in command[1:]), encoding='utf-8')
        execute([java, '@' + str(runtime_args)], output / (name + '.log'))


if __name__ == '__main__':
    main()
