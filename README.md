# Lattice

<img src="assets/icon.png" alt="Lattice logo" width="80" height="80">

[![Version](https://img.shields.io/jetbrains/plugin/v/34772.svg?label=Marketplace)](https://plugins.jetbrains.com/plugin/34772)
[![Downloads](https://img.shields.io/jetbrains/plugin/d/34772.svg)](https://plugins.jetbrains.com/plugin/34772)
[![Rating](https://img.shields.io/jetbrains/plugin/r/rating/34772.svg)](https://plugins.jetbrains.com/plugin/34772)
[![Get from JetBrains Marketplace](https://img.shields.io/badge/JetBrains%20Marketplace-Lattice-087CFA?logo=intellij-idea&logoColor=white)](https://plugins.jetbrains.com/plugin/34772)

Lattice is a database client for IntelliJ IDEA. Connect to MySQL, PostgreSQL, HSQLDB or H2; browse schemas, work with table data, run SQL and manage database definitions without leaving your IDE.

Lattice is in alpha; the current release is **0.2.0-alpha**. Expect changes between releases.

## Features

- Explorer groups connections by database type, with search and filters for sources, schemas, tables and columns.
- SQL console that runs the statement at the caret, the selection or everything, with a result tab per query that can be pinned and compared, history, row limits, timeouts and cancellation.
- SQL editor for `.sql` files and SQL in Java and Kotlin strings: dialect highlighting, completion, hover, validation, Send to Console with parameter values, Explain and Run and Roll Back ([details](docs/SQL_EDITOR.md)).
- Value Workspace for formatted/raw inspection, column details, editing and explicit change staging.
- Editable table grids with pagination, filtering, header sort, multi-row selection and staged deletes, copy as TSV/CSV/Markdown/JSON/SQL, multi-cell paste, find on the page, filter from a cell, undo/redo of staged edits, a record view for wide rows, explicit NULL/default values and draft recovery ([details](docs/TABLE_EDITOR.md)).
- Create/alter table dialogs with a full SQL preview, batched changes and recovery after partial DDL failures.
- CSV, JSON, SQL INSERT and CREATE TABLE exports. CSV writes SQL NULL as an empty field and an empty string as `""`.
- Bundled, checksum-verified downloadable and local JAR drivers, with cached driver reuse.
- Server and driver version information through **Test Connection**.
- Offline schema browsing from cached metadata; changes refresh the explorer and affected editors.
- Passwords and custom JDBC URLs stored through IntelliJ PasswordSafe.

## 0.2.0-alpha highlights

**0.2.0-alpha** is a minor alpha release, with the following changes since
**0.1.0-alpha**. Open **Tools → What's New in Lattice**
or the help button in Lattice's explorer for illustrated, offline feature guides.
A dismissible update notice appears once per version across projects; **Don't show
again** disables future notices without hiding the guide.

- **Schema-aware SQL:** Dialect highlighting, schema colors, completion with foreign key joins, and hover cards in `.sql` files and in SQL strings in Java and Kotlin.
- **SQL cards and dry runs:** Run, Explain, Send to Console or Run and Roll Back a statement from the card behind it, with parameter values typed in place.
- **Validation:** Syntax errors and unknown tables and columns are underlined as you type, with no calls to the database.
- **Project connections:** Lattice reads the databases your configuration files point at and applies a saved connection that matches.
- **Everywhere SQL is shown:** The console, filter fields and table dialogs use the same highlighting and colors.

In IntelliJ IDEA Ultimate, Lattice's SQL support starts off, and SQL cards and dry runs need the Database plugin disabled. In the Community edition it stays on, with a warning that you may notice conflicts if that plugin is enabled; see [SQL editor support](docs/SQL_EDITOR.md#the-database-plugin).

See the [changelog](docs/CHANGELOG.md) and [commits since the last release](https://github.com/SegFault03/Lattice/compare/v0.1.0-alpha...main) for details.

## Screenshots

Previews use sample data and show the current production Swing screens.

### Explorer home and value inspector

<img src="screenshots/explorer-home.png" alt="Lattice explorer with recent tables and consoles above the connection tree" width="340">

<img src="screenshots/side-panel.png" alt="Table editor with the Value Workspace inspector open beside a selected cell" width="900">

### Connection and schema

<p>
<img src="screenshots/connection-dialog.png" alt="Connection dialog with a scrollable data source picker and grouped settings" width="740">
</p>
<p>
<img src="screenshots/alter-table-dialog.png" alt="Alter table dialog with a column inspector and SQL preview" width="800">
</p>

### SQL editor

<p>
<img src="screenshots/sql-editor.png" alt="SQL file with schema colors, a completion list offering foreign key joins and a hover card describing the customers table" width="900">
</p>
<p>
<img src="screenshots/dry-run.png" alt="Parameter card over an update statement, above a Dry Run tab reporting three rows affected and rolled back" width="900">
</p>

### Table data and SQL

<p>
<img src="screenshots/table-view.png" alt="Table data grid with filtering and pagination" width="900">
</p>
<p>
<img src="screenshots/table-editing.png" alt="Table editor with modified cells, a new row and pending changes" width="900">
</p>
<p>
<img src="screenshots/sql-console.png" alt="SQL console with a query and its results" width="900">
</p>

## Requirements and compatibility

IntelliJ IDEA **2025.1 or later**, Community or Ultimate/unified editions, using the IDE's Java 21+ runtime. Windows, Linux and macOS are intended targets; hosted checks cover all three platforms. Real-IDE UI testing is available through the scripts below.

| Database | Server releases exercised |
|---|---|
| MySQL | 5.5.62, 5.6.51, 5.7.44 and 8.4.2 |
| HSQLDB | 2.2.9 through 2.7.4; file, memory and server modes |
| H2 | 2.1.214, 2.2.224, 2.3.232 and 2.5.252; memory/file and TCP matrix, plus bundled-driver TLS workflows |
| PostgreSQL | 8.4 through 18; select a Java 8 compatible pgJDBC (42.7.3 or 42.2.27 for servers older than 9.1) |

Choose a JDBC driver compatible with your server. HSQLDB requires a matching server/file format; some releases offer a `-jdk8` classifier. Java 8 coverage applies to matrix-selected drivers and runtimes; H2 2.3 and later require Java 11+. MySQL and PostgreSQL are native servers. The plugin requires Java 21. See the [compatibility report](docs/compatibility.md) for tested combinations and limits.

## Install and connect

### From JetBrains Marketplace (Recommended)
1. Open IntelliJ IDEA, go to **Settings → Plugins**.
2. Select the **Marketplace** tab, search for **Lattice**, and click **Install**.
   *(Direct link: [JetBrains Marketplace — Lattice](https://plugins.jetbrains.com/plugin/34772))*.

### From Disk (Offline / Release ZIP)
1. Download `Lattice-<version>.zip` from this repository's GitHub Releases.
2. Open **Settings → Plugins → gear menu → Install Plugin from Disk** in IntelliJ.
3. Select the ZIP and restart if prompted.
4. Open the **Lattice** tool window and add a data source.

Select MySQL, HSQLDB, PostgreSQL or H2, enter connection details, and choose a driver:

- **Bundled driver**: the plugin includes Connector/J 26.10.0, HSQLDB 2.7.4, pgJDBC 42.7.14 and H2 2.5.252, plus every version you have downloaded. Pick one from the list to reuse it without downloading again.
- **Download a version**: choose or enter a version and click **Download**. Downloads are explicit and checksum-verified, and a release is fetched at most once. Afterwards it appears in the bundled list.
- **Local JAR**: select an existing JDBC driver.

Older releases with known security vulnerabilities stay available for old servers and show a warning when selected.

**Test Connection** reports the server product/version after authentication and the driver's version. Failed authentication or negotiation can prevent detection. Downloaded drivers are kept in the IDE system cache and are reused across restarts.

For H2, select Memory for a named database that lasts until its last connection closes, File for a persistent database path, or Server for TCP (default port 9092). File mode accepts the database base path or an existing `.mv.db` file. The bundled driver is H2 2.5.252 (Java 11+ bytecode, tested on Java 21); H2 2.1.214 and 2.2.224 also pass Java 8 probes. Custom URLs preserve options such as `IFEXISTS` and SSL settings. Service workflows also run in H2 MySQL/PostgreSQL compatibility modes; this does not establish complete SQL emulation. H2 1.x file migration is not validated. H2 DDL can commit an open transaction, so finish console transactions before schema changes.

Generated MySQL URLs request TLS when the server offers it (`sslMode=PREFERRED`), use UTC for the driver/server session and give up connecting after 10 seconds. For servers that require TLS or certificate checks, use a custom JDBC URL with the security options you need. Custom URLs retain your options.

## Inspect and edit data

The [table editor guide](docs/TABLE_EDITOR.md) covers sorting, selection, copy and paste, find, filters from a cell, undo and the record view. Select a row and press Shift+Enter (**Show Record**) to see every field of it in the side panel's **Record** tab.

Select a table cell and click **Inspect** (Alt+Enter) to open its value and column details in the **Cell** tab. Click a column header for its definition. The inspector follows selection while viewing and stays on the current cell while editing. Structured values offer formatted/raw views; Copy appears inside the value box on hover and copies raw text.

Choose **Edit value**, then change the text or choose **Set default** or **Set NULL**. **Stage change** adds the draft to the grid's pending batch; **Commit** saves that batch to the database. An empty string is entered as text and differs from NULL or a database default. After staging, **Revert** restores the original value. Cancel discards the current inspector edit; X or Escape cancels it and closes the inspector. Closing the table tab preserves unconfirmed text for recovery, without staging or committing it. Recovered text stays available while metadata loads; staging requires an editable column and valid row identity.

Create/alter table dialogs retain changes across the column navigator and show the complete SQL before applying. Batched alterations can rename the table and add, modify, rename or drop columns. PostgreSQL batches use a transaction; MySQL, HSQLDB and H2 may commit DDL incrementally. After a failure, review the refreshed schema and remaining changes before retrying.

### Run a SQL script

Right-click a connection, schema or table and choose **Run SQL script…**, or use **Script…** in the SQL console toolbar or **Run SQL script…** in a table's **More** menu. Choose a `.sql` file. Lattice checks it offline against the cached schema (syntax, unknown tables and columns) and shows a read-only, highlighted preview with each problem marked on its line. **Execute** runs the statements in order on a connection of their own, in the selected database or schema. The run log shows each statement's result: rows affected or returned, or the server's error with its code. Clicking a row in the log or the problem list scrolls the preview to that line.

- **On error:** **Stop** (default) skips the remaining statements; **Continue** runs them anyway.
- **Run in one transaction, roll back on error:** commits only if every statement succeeds. MySQL, HSQLDB and H2 commit DDL (`CREATE`, `ALTER`, `DROP`...) immediately, together with everything that ran before it, so after an error only the statements after the last DDL are rolled back; the run log marks the others **committed by DDL**. PostgreSQL rolls back DDL too.
- A script with check errors asks for confirmation before it runs, since the check cannot see tables the script itself creates.
- MySQL `DELIMITER` lines are handled as the `mysql` client does, so stored routines run as one statement.
- Statements that return rows are only counted. Files larger than 5 MB are refused.
- After a run stops at an error without a rollback, **Run from Statement N** resumes at the failed statement, so the statements that already committed do not run twice; **Run All** starts over. Editing a statement before the failed one in the file removes the resume option.

Database changes automatically refresh the explorer and affected editors. Explorer refreshes preserve expanded and collapsed branches, selection and scroll position, including changes made while a refresh runs. Pending edits defer a grid reload until Commit or Revert. When Lattice first opens in each IDE project session, it attempts to refresh every saved connection in the background, including cached connections. Unavailable servers retain their cached metadata and show a retry status without startup error dialogs. The explorer also retains the last successful metadata for offline browsing and SQL generation; cached metadata can be stale and contains no table rows. Connect or refresh for current definitions and live operations. Generating an INSERT on a connected table loads its columns when needed.

## Build from source

Install **JDK 21**, then clone this repository. The Gradle wrapper downloads the pinned Gradle distribution, IntelliJ SDK and dependencies; a preinstalled IntelliJ or database is not required for ordinary builds and pure tests.

Linux/macOS:

```bash
./gradlew test buildPlugin
```

Windows:

```powershell
.\gradlew.bat test buildPlugin
```

The ZIP is written to `build/distributions/`. The default version comes from `gradle.properties`; `-PreleaseVersion=1.0.1` overrides it. An optional `-Plattice.ide.home=/path/to/idea-2025.1` uses your own SDK.

For a common command on all three platforms, install Python 3.11+ and run:

```text
python scripts/test.py --build
python -m unittest discover -s scripts/tests -v
```

Use `python3` if that is your system's Python command. All optional development/release helpers live in `scripts/`; see the [script reference](docs/SCRIPTS.md).

### Quick local UI testing

To render the seven featured production Swing screens in light mode, run `python scripts/ui-preview.py` with optional JDK 21 and IntelliJ SDK paths (missing inputs are downloaded), then open `build/ui-preview/index.html`. It uses a headless IntelliJ test application for platform services without opening an IDE window. Pass `--all-previews` for the light/dark gallery. The nine README images in `screenshots/` are refreshed by default; review them and commit them with UI changes. Seven are painted by the helper. The two SQL editor images are rendered through Gradle and need an IDE with the Islands Light theme such as IntelliJ 2026.2.3; pass `--skip-sql-editor` to keep the tracked ones. See [UI previews](docs/UI_PREVIEW.md) for setup and the full-IDE capture commands.

To run the tooling and pure Java tests, build the ZIP, find an installed IntelliJ IDEA, and deploy the freshly built plugin:

```text
python scripts/dev-deploy.py
```

The cross-platform helper shows each step in the terminal. It prefers a running IDEA installation, validates the archive, replaces only Lattice, and restarts the selected IDE if it was running. A closed IDE stays closed. Save your IDE work first and respond to any exit prompts; the helper waits for shutdown and never force-kills the process. On Linux it uses `wmctrl` if available, otherwise SIGTERM.

Use `--dry-run` to inspect the target without making changes, `--list-ides` to list installations, or `--ide-home`, `--plugins-dir` and `--java-home` for explicit paths. Java 21 and an installed IDEA 2025.1+ are required; Gradle still compiles against the pinned 2025.1 SDK. See the [deployment helper reference](docs/SCRIPTS.md#quick-local-ide-deployment) for discovery, recovery, custom profiles and restart options.

## Validation

On Linux or Windows, run the full disposable validation flow with [the one-shot validation runner](scripts/one-shot-test.py), Python 3.11+ (Linux uses Docker; Windows uses native MySQL ZIP fixtures):

```text
python scripts/one-shot-test.py
```

The default run builds and tests the plugin, checks the ZIP, runs live database functional tests (including PostgreSQL on Linux), verifies IntelliJ 2025.1–2025.3, 2026.2.3 and 2026.3, and exercises the complete JDBC/Java 8 matrix. It does not render screenshots; use `python scripts/ui-preview.py` for standalone Swing previews or `./scripts/linux/review-intellij-ui.sh` on Linux/X11 and `.\scripts\windows\review-intellij-ui.ps1` on Windows for real-IDE UI flows.

Use `--skip-compatibility` for the build and live functional checks, `--compatibility-only` for the IDE and JDBC matrices, or `--database-compatibility-only` for just the JDBC matrix when Plugin Verifier runs separately. Actions uses the isolated compatibility modes only for PRs targeting `main`; routine checks use the Gradle cache.

The runner uses temporary Gradle, verifier and JDBC caches. It uses an installed JDK 21 or downloads one, and downloads a temporary Java 8 runtime when needed. Network access for missing dependencies and at least 10 GiB of download space are required; Linux fixtures also require Docker.

Ports 3306 and 9001 are used by the base functional checks, 3306 by the database matrix, and 19020–19029 by Plugin Verifier. A failure exits nonzero, preserves command logs and a failure summary in `build/one-shot-test/`, and removes owned tools and caches by default. Use `--download-dir`, `--binaries-dir`, explicit binary paths and `--no-cleanup` for reusable local assets. Every Python CLI has a matching PowerShell launcher under `scripts/windows/`; see [Windows commands and options](docs/WINDOWS_SCRIPTS.md) and [dependency options](docs/SCRIPTS.md#binary-paths-downloads-and-cleanup).

Use `--java-home` to select a full JDK 21 explicitly. For a shorter check against disposable MySQL 8.4/HSQLDB fixtures, see [the functional test guide](docs/CONTRIBUTING.md). The lower-level `scripts/test.py` runner remains available for focused build and fixture tests.

### H2 end-to-end checks

On Linux with JDK 21, Xvfb and a window manager, run `python scripts/h2-test.py` for
functional/regression, owned TCP/TLS, packaging, driver/runtime compatibility and
full dark/light real-IDE UI tests. See [H2 validation](docs/H2_TESTING.md) for
focused commands, prerequisites and report paths.

## Project layout

| Location | Contents |
|---|---|
| `src/` | Plugin source, resources and Java tests |
| [docs/](docs/README.md) | Development, release, support and compatibility guides |
| [design/](design/README.md) | Design study instructions, plus create/alter table concept galleries and presentation prototypes |
| `scripts/` | Portable development and release helpers; tooling tests in `scripts/tests/` |
| `.github/` | GitHub issue forms, pull request template and workflows |
| `assets/`, `licenses/` | Branding and dependency license texts |
| `build/` | Ignored build output, distribution ZIPs and validation reports |
| `screenshots/` | The nine tracked README preview images |

The nine README screenshots are the featured product previews. Concept renders under `design/` are tracked with their design studies; validation output and other generated files belong under ignored `build/`.

## Releases and support

Code is compiled and tested against the oldest supported IDE, IntelliJ 2025.1, and the newest stable, IntelliJ 2026.3 (on PRs targeting `main`). Every branch push and PR runs embedded functional checks and plugin build/archive validation on Linux, Windows and macOS. PRs targeting `main` additionally run grouped tooling, regression/integration, production Swing and real-IDE UI, JDBC/Java and IntelliJ 2025.1–2025.3, 2026.2.3 and 2026.3 compatibility checks. PRs targeting `staging` run the commit tier. See [CI test groups](docs/CI_TESTING.md) for scope and commands.

A new tag such as `v0.2.0-alpha` triggers the [release workflow](.github/workflows/release.yml) only after its commit is verified as reachable from `main`. Tags have no branch of their own; a tag on an unmerged feature commit is rejected before any build, signing or publication job. The tag pipeline runs release functional/build checks, ZIP validation, signing and signature verification, then publishes a GitHub Release and submits the same signed ZIP to JetBrains Marketplace. Compatibility matrices are confined to PRs. GitHub Releases include patch notes, commit history, checksums and corresponding MySQL sources. Prereleases are not designated latest; Marketplace submissions use the public Stable channel and become available after JetBrains approval. There is no manual release trigger; use the local dry-run commands in [Releasing](docs/RELEASING.md).

See [CHANGELOG](docs/CHANGELOG.md), [RELEASING](docs/RELEASING.md), [Marketplace publishing](docs/MARKETPLACE.md), [issue reporting](docs/ISSUE.md) and [security reporting](docs/SECURITY.md).

## Roadmap

Planned work includes:

1. Broader database compatibility coverage and support for more relational databases.
2. More SQL and schema actions, including generating POJOs, DTOs and JavaBeans from tables and query results.
3. Running a whole SQL file in the Lattice console. Sending one statement to the console, parameter preview and dry runs are described in [SQL editor support](docs/SQL_EDITOR.md#running-statements).
4. Relationship graphs and dependency trees to explore how tables connect through foreign keys.

More improvements are planned as Lattice evolves. These features are not available yet, and priorities may change based on feedback and technical feasibility.

## Known limits

HSQLDB multi-statement DDL is not atomic. Stable pagination without a primary key requires an explicit unique order. Partial CREATE reconstruction is labeled when native SCRIPT is unavailable. Connection failure during commit can leave an uncertain server outcome; verify persisted state before retrying. Dynamic plugin unload and project-close behavior are not covered by the UI suite.

## License

Lattice source is [MIT licensed](LICENSE). Bundled libraries retain their licenses; see [third-party notices](docs/THIRD_PARTY_NOTICES.md).
