# Lattice — agent guide

Lattice is an IntelliJ IDEA plugin (database client for MySQL, PostgreSQL, HSQLDB and H2). Plugin ID `com.segfault03.lattice`; source under `src/main/java`, Kotlin under `src/main/kotlin` and `src/uiTest/kotlin`.

Read first: `CLAUDE.local.md` if it exists (git-ignored, machine- and owner-specific notes), then `HANDOFF.md` when present, `README.md` and `docs/README.md`.

Read `AGENTS.md` before changing CI, workflows, `build.gradle.kts` test tasks, or test runners. For CI, follow `docs/CI_TESTING.md#before-changing-ci`.

## Build and test

Requirements: JDK 21 (`JAVA_HOME` or on PATH), Python 3.11+ for helper scripts. Gradle downloads the IntelliJ 2025.1 SDK on first use.

Code is compiled and tested against two IDE targets: the oldest supported, IntelliJ 2025.1, which also builds the release ZIP, and the newest stable, IntelliJ 2026.3. Select the newest with `-Plattice.ide.home=/path/to/idea-2026.3`; see `docs/CI_TESTING.md#ide-targets`.

```sh
./gradlew test buildPlugin          # unit tests + plugin ZIP (build/distributions/)
./gradlew buildPlugin -x test       # packaging only
python -m unittest discover -s scripts/tests -v   # tooling regression tests
python scripts/ui-preview.py        # headless Swing screenshots (light, nine README images)
```

Real-IDE UI screenshots need Xvfb, `xdpyinfo` and a window manager (`openbox` works):

```sh
LATTICE_UI_MAVEN_REPOSITORY="$PWD/build/ui-test-maven/repository" ./scripts/linux/capture-intellij-ui.sh
```

Cloud sessions frequently hit Maven Central HTTP 429 limits; see `docs/CLOUD_BUILDS.md`.

Live database suites need owned fixtures; see `docs/CONTRIBUTING.md`. Do not run tests against production data.

## Conventions

- Match the surrounding code's comment density, naming and idiom.
- Keep generated output, SDKs, native binaries and credentials under ignored `build/` or outside the repo. Never commit passwords or local connection state.
- CI tiers, suite registration, Actions pinning and release rules are in `AGENTS.md`; read it before touching them.
- Downloadable drivers are only the known Maven Central coordinates in `DriverCatalog`; the base URL can be overridden with `-Dlattice.maven.central` for isolated runs only.
- Do not create a pull request unless asked.
- Screenshots and preview output may hold private content: keep them in git-ignored `.temp/` or `build/` and never commit them to Git. Never enter credentials or sign in for the owner (ask them to), and never print secrets.
- Working style: do the work in the main session; use a subagent only for bulky read-only work whose raw output is not needed later (short brief, short report); search before reading and cap long output; report only checks that actually ran, with their result, and never call a queued or skipped run a success. Keep the codebase clean; do not refactor beyond the task.
- Models: Opus 5.6 for planning, design, all code and reviews. Opus 5.5 for emulator runs, diagnosing bugs, judging images, real data in concepts, research and docs. Haiku or Sonnet only for grunt work that needs no judgment.
- Never invent rules, guards, gates, confirmation loops or restrictions the owner did not ask for, in yourself, threads, subagents or briefs. If one seems needed, propose it in one line and wait. When the owner says a rule is blocking the task, drop it at once. The owner's request approves the whole task it names, including installs and retries.
- When a "Context reminder" appears (a global hook fires near 400k tokens), follow it and relay its advice. Prefer a new session at a milestone; suggest /compact only mid-task when the work is tightly coupled.
- For any UI/UX work, read DESIGN.md, then load the design-primer skill, and follow both. If the skill is unavailable, stop and tell the owner.
- Never push to a remote without the user's request or explicit approval. Commit locally and ask first.
- Branches: do not create or push a new branch on your own. At the start of every session, before any push, ask the user which branch to work on and when to push (for example never, only when asked, or at checkpoints), and follow that answer for the session. If the user names no branch, use `main`. Do not push to any branch other than the one the user chose.
- Permissions and approvals the user gives during a session take precedence over the pre-defined rules above, for the scope the user stated (for example, standing permission to push a named branch at checkpoints). Outside that scope, the rules still apply.
- Documentation is current-state. Do not add dated validation narratives or progress logs to `docs/`.
- While a plan or task is in progress, keep hand-off notes in `HANDOFF.md` at the repository root: update it as the work moves, and thoroughly at each checkpoint (goal, decisions, what is done, what remains, open questions), so a later session can continue without losing context. Commit it with the work. Delete it, and any other progress, plan or note files, before a release; only guides and docs remain. Before tagging, confirm the repo holds only source, guides and lasting docs (no scratch files, task logs or findings); `docs/RELEASING.md` covers signing and the Marketplace upload that `release.yml` performs.
- When starting or auditing work, check the CI/CD pipelines first (`ci.yml` on every push and PR, `release.yml` on `v*` tags) and treat CI/CD as a top priority, ahead of features and fixes. Builds and artifacts should be built and published automatically; minimize manual steps. The CI policy in `docs/CI_TESTING.md` takes precedence.
- Add a test only when it guards behavior that could realistically break. Do not add tautological tests, tests that assert what the code trivially does, or tests that check very little. When a check is needed only to verify a change, write it, run it and remove it. Trim redundant or low-value tests whenever you touch a suite.

## Key locations

| Path | Contents |
|---|---|
| `src/main/java/com/segfault03/ideadb/` | Plugin implementation: `provider`, `service`, `model`, `ui`, `editor`, `dialog`, `sql`, `search`, `state`, `release` |
| `src/test/java/` | Unit and UI-component tests |
| `src/uiTest/kotlin/` | Real-IDE screenshot tests (`uiScreenshotTest`) |
| `scripts/` | Python helpers; `scripts/linux/` and `scripts/windows/` launchers |
| `scripts/test-suites.json` | Single registry of CI and local suites |
| `docs/` | Guides (index in `docs/README.md`) |

## Issues and domain docs

Issues are in GitHub Issues for `SegFault03/Lattice`, via the `gh` CLI. Tracker use, triage labels and domain docs (`CONTEXT.md`, `docs/adr/`, created lazily) are described in `docs/agents/`.
