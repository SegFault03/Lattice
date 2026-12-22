#!/usr/bin/env python3
"""Paint the T2.2 concepts on the production console, in the IDE's own Islands themes.

Copies RunStatementConceptsJavaFixtureTest.java into the platform test sources for the run and removes it afterwards.
Needs an IDE that has the Islands themes, such as IntelliJ 2026.2.3. Frames go to .temp/concepts/run-statement/raw/.
"""
import argparse
import os
import subprocess
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
NAME = 'RunStatementConceptsJavaFixtureTest'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--ide-home', type=Path, required=True)
    parser.add_argument('--output', type=Path, default=ROOT / '.temp/concepts/run-statement/raw')
    args = parser.parse_args()
    target = ROOT / f'src/platformTest/java/com/segfault03/ideadb/sql/card/{NAME}.java'
    target.write_text((HERE / f'{NAME}.java').read_text(encoding='utf-8'), encoding='utf-8')
    try:
        gradle = r'.\gradlew.bat' if os.name == 'nt' else './gradlew'
        subprocess.run([gradle, 'javaPlatformTest', '--tests', f'*{NAME}', '--rerun', f'-Plattice.ide.home={args.ide_home}'],
                       check=True, cwd=ROOT, env={**os.environ, 'LATTICE_CONCEPTS_OUTPUT': str(args.output.resolve())})
    finally:
        target.unlink(missing_ok=True)
    print(f'Frames: {args.output}')


if __name__ == '__main__':
    main()
