#!/usr/bin/env python3
"""Install the Maven Central mirror init script into the Gradle user home.

Gradle reads every script in GRADLE_USER_HOME/init.d (default ~/.gradle/init.d). The script routes Maven Central
through mirrors because repo.maven.apache.org rate-limits shared hosts with HTTP 429; see docs/CLOUD_BUILDS.md.
Used by CI, scripts/linux/cloud-setup.sh and local runs on rate-limited networks.
"""
import argparse
import os
import shutil
from pathlib import Path

SOURCE = Path(__file__).resolve().parent / 'gradle' / 'central-mirror.init.gradle.kts'
# Earlier setups wrote the same script under this name; replacing it avoids two copies applying twice.
LEGACY = 'mirror.gradle.kts'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--gradle-user-home', type=Path,
                        default=Path(os.environ.get('GRADLE_USER_HOME') or Path.home() / '.gradle'))
    args = parser.parse_args()
    init_d = args.gradle_user_home.expanduser() / 'init.d'
    init_d.mkdir(parents=True, exist_ok=True)
    (init_d / LEGACY).unlink(missing_ok=True)
    target = init_d / SOURCE.name
    shutil.copyfile(SOURCE, target)
    print(f'Maven Central mirror: {target}')


if __name__ == '__main__':
    main()
