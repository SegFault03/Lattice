#!/usr/bin/env python3
"""Compile the plugin, the preview harness and TableColumnsConcepts, then paint every frame in light and dark.

Reuses scripts/ui-preview.py's SDK, dependency and FlatLaf setup. It does not run tests, connect to databases,
or touch production code or the tracked README images. Frames go to .temp/concepts/table-columns/raw/.
"""
import argparse
import importlib.util
import os
import shutil
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT / 'scripts'))
from dependencies import Dependencies, add_dependency_options, executable

spec = importlib.util.spec_from_file_location('lattice_ui_preview', ROOT / 'scripts/ui-preview.py')
preview = importlib.util.module_from_spec(spec)
spec.loader.exec_module(preview)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java-home', type=Path)
    parser.add_argument('--ide-home', type=Path)
    parser.add_argument('--flatlaf-jar', type=Path)
    parser.add_argument('--output', type=Path, default=ROOT / '.temp/concepts/table-columns/raw')
    parser.add_argument('--production', action='store_true', help='paint the built feature (p- frames) instead of the concepts')
    add_dependency_options(parser)
    args = parser.parse_args()
    build = ROOT / 'build/table-columns-pocs'
    shutil.rmtree(build, ignore_errors=True)
    build.mkdir(parents=True)
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    with Dependencies(args) as deps:
        gradle_cache = Path(args.gradle_user_home or os.environ.get('GRADLE_USER_HOME', Path.home() / '.gradle'))
        sdk = deps.ide(args.ide_home) if args.ide_home else preview.cached_sdk(gradle_cache) or deps.ide()
        java = executable(deps.java(args.java_home, major=preview.ide_java_major(sdk)), 'java').resolve()
        javac = java.with_name('javac.exe' if os.name == 'nt' else 'javac')
        jars = sorted((sdk / 'lib').glob('*.jar')) + sorted((sdk / 'lib/modules').glob('*.jar'))
        test_jars = (preview.cached_test_runtime_jars(gradle_cache) or []) + preview.cached_platform_test_jars(sdk, gradle_cache)
        flatlaf = deps.file('tools/flatlaf/flatlaf-3.8.jar',
                            'https://repo.maven.apache.org/maven2/com/formdev/flatlaf/3.8/flatlaf-3.8.jar',
                            '8d8489dee6b9512a669be7670fd2d010f6a7dcfb23b622329ce3c61f8529e76b', args.flatlaf_jar)
        subprocess.run([preview.gradle_wrapper(), '--quiet', 'compileKotlin'], check=True, cwd=ROOT, timeout=900)
        cp = os.pathsep.join(map(str, jars + test_jars + [ROOT / 'build/classes/kotlin/main']))
        production, presentation = build / 'production', build / 'presentation'
        production.mkdir(); presentation.mkdir()
        injectors = [ROOT / 'src/main/java/com/segfault03/ideadb/sql/inject' / language for language in ('java', 'kotlin')]
        sources = sorted(path for path in (ROOT / 'src/main/java').rglob('*.java') if not any(root in path.parents for root in injectors))
        preview.java_args(javac, ['--release', '21', '-encoding', 'UTF-8', '-cp', cp, '-d', str(production)] + list(map(str, sources)), build / 'compile.args')
        # The preview harness supplies the fixture table, the offscreen task service and the theme setup.
        concept_sources = sorted((ROOT / 'scripts/ui-preview').glob('*.java')) + [HERE / 'TableColumnsConcepts.java']
        preview.java_args(javac, ['--release', '21', '-encoding', 'UTF-8', '-cp', os.pathsep.join([str(production), str(flatlaf), cp]),
                                  '-d', str(presentation)] + list(map(str, concept_sources)), build / 'compile-concepts.args')
        runtime = os.pathsep.join([str(presentation), str(production), str(ROOT / 'src/main/resources'), str(flatlaf), cp])
        opens = ['java.base/java.lang', 'java.base/java.io', 'java.base/java.nio', 'java.base/java.util', 'java.base/java.util.concurrent',
                 'java.desktop/java.awt', 'java.desktop/java.awt.event', 'java.desktop/javax.swing', 'java.desktop/javax.swing.plaf.basic',
                 'java.desktop/sun.awt', 'java.desktop/sun.font', 'java.desktop/sun.java2d', 'java.desktop/sun.swing']
        for theme in ('light', 'dark'):
            config, system = build / f'config-{theme}', build / f'system-{theme}'
            flags = ['--add-exports=java.desktop/sun.awt=ALL-UNNAMED'] + [f'--add-opens={name}=ALL-UNNAMED' for name in opens]
            flags += ['-Djava.awt.headless=true', '-Didea.is.unit.test=true', f'-Didea.platform.prefix={preview.platform_prefix(sdk)}',
                      '-Didea.force.use.core.classloader=true', f'-Didea.home.path={sdk}', f'-Didea.config.path={config}',
                      f'-Didea.system.path={system}', '-cp', runtime, 'TableColumnsConcepts', str(output), theme] + (['production'] if args.production else [])
            preview.java_args(java, flags, build / f'{theme}.args')
    print(f'Frames: {output}')


if __name__ == '__main__':
    main()
