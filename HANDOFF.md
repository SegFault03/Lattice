# Hand-off

Delete before a release (see `CLAUDE.md`).

## Goal
Take Lattice from 0.2.0-alpha to 1.0 as the data tools layer for IntelliJ IDEA without the Ultimate subscription. Plan, task list and milestones: `ROADMAP.md`. UI rules, chosen directions, tokens, motion and bans: `DESIGN.md`.

## Standing decisions (owner)
- Positioning (2026-11-26): data tools layer; reuse the IDE's free data sources where available; own connections for 2025.1–2025.2 and when the Database plugin is off.
- 1.0 engines: MySQL, MariaDB, PostgreSQL, SQLite, H2, HSQLDB (MariaDB and SQLite not built yet; they need providers and icons).
- Branch (2026-12-04): ask the owner which branch to work on at the start of every session; do not default to `claude/workspace`. Push only to the branch the owner names. No PRs unless asked.
- UI work: research, then concepts, owner picks, then build; follow `DESIGN.md` and the `anthropic-skills:design-primer` skill. Research (2026-11-29, every concept round): 5–8 real products from their docs or pages, JetBrains' Database tools first; report in `.temp/research/<task>.md`; never describe another product from memory.
- Explorer status shows only what Lattice already knows; never contact a server just to show status.
- Environment tags are a fixed set: none, local, development, staging, production.
- Motion: quiet, ease-out-quart, one authored moment per surface (`DESIGN.md` → Motion scheme). Grid sorting, marking and reloads are instant.
- T0.8 red inspector Cancel stays as documented.

## Done
- Milestone 0.2.x: T0.1–T0.7, T0.9–T0.12.
- R7 / T5.1 welcome as home (accepted): explorer home (`EmptyConnectionPanel`, `ExplorerRecentSection`, `state/RecentItemsState`), Search Everywhere tab (`search/LatticeSearch*`), environment tags (`model/Environment`), arrival motion (`ui/ConnectionArrival`).
- R3 (complete): no routine error or success modals. `ui/ErrorBanner` (platform `InlineBanner`; `reason` drops HSQLDB's " in statement [" echo) in the explorer, table editor (8 px above and below), dry-run tab, connection, create-table and alter-table dialogs. SQL run refusals are editor hints (`SqlRunActionSupport.refuse`, `setRefusalsForTests`). Draft conflict after rename: balloon in the "Lattice tables" notification group. Footers state only the consequence (`AlterTablePanel.holdStatus` keeps it through the preview). Confirmations stay modal.
- Milestone 0.3 data editor:
  - T1.1 grid model (`grid` package): `CellValue` (sealed NULL/DEFAULT/Present, converted at the Swing, JDBC and draft edges), `RowId`, immutable `ChangeSet`, `GridModel` (page, ChangeSet, `commitPlan`, drafts in `TableDraftState`), `GridTableModel` adapter; renderer in `ui/GridCellRenderer`.
  - T1.2 header sort (accepted; concept A): `grid/SortOrder` (parse/format ORDER BY, click cycle; Alt adds a level), markers painted by `DatabaseTable.HeaderRenderer` in a 26 px reserved area, header menu (Sort Ascending/Descending, Add to Sort, Clear Sort, Inspect Column), footer "Sorted by …", banner "Clear sort". ORDER BY stays the one source of truth; a header click applies typed WHERE text too, as Apply does.
  - T1.3 bulk edit (accepted; concept B with C's gutter): multi-interval selection, `ui/RowGutter` (whole-row selection, page-offset numbers), Set NULL / Use database default on every selected cell (DEFAULT on saved rows only for declared defaults), Revert Selected, deletes staged in `ChangeSet` and committed in the same transaction as edits (`DataService.commitChanges(..., deletes)`), one Commit confirmation naming the deleted keys, drafts keep `deletedRows`.
  - T1.4 copy and paste (accepted; chosen A Copy As menu with B's paste tint): `grid/GridClipboard` (formats, clipboard parsing: TSV, then even multi-line CSV, else one value per line; unquoted empty field = NULL where nullable, `""` = empty string, as CSV export), `GridTableModel.paste`/`pasteAsNewRows` (one notification, counts read-only, rows past the page, cells past the last column), `ui/GridClipboardActions` (menu items, `CopyProvider`/`PasteProvider` via the panel's `UiDataProvider` only while the grid itself has focus, Ctrl+Shift+V as a component-local action over the IDE's Paste from History, Include Column Names in `PropertiesComponent`), `ui/PasteArrival` (tint painted by `GridCellRenderer`). Deviation: after Paste as New Rows leaves invalid cells, the footer keeps the invalid-cell error instead of the paste summary (R3).
  - T1.5 find and quick filter (accepted; chosen A Find bar): `grid/GridFind` (shown-text matching that skips NULL/DEFAULT, NULL-safe quick filter, AND with grouped existing WHERE, search-all LIKE with `!` escape and LOWER() without match case), `ui/GridFindBar` (Ctrl+F on the grid, editor search-result colour from the scheme, `TableRowSorter` that never sorts and only hides rows for Matching rows only; staged rows stay visible), `RowGutter` now follows view rows and shows model row numbers, cell menu Filter/Exclude labelled with the exact condition (`updateQuickFilterItems`). WHERE literals for plain strings are `'…'`; strings with a backslash or control character keep the provider's literal (MySQL's `CONVERT(X'…')`).
  - T1.6 undo (accepted; chosen A Keys and menu with an Undo To submenu): `GridModel` keeps undo/redo stacks of `ChangeSet` snapshots (100 steps; `ChangeSet.equals` skips no-op steps; cleared by `load`, `markCommitted`, `revert()`, `removeRows`), `GridTableModel.step(label, action)` groups nested edits (Set NULL / Use Default on a selection), each model operation records its own named step (Edit <column>, Paste N Cells, Paste N New Rows, Add Row, Delete N Rows, Revert Selected). The panel binds the keymap's `$Undo`/`$Redo` shortcuts as component actions on the grid (disabled while a cell is edited, so text undo still works), names the steps in the cell menu, selects and tints the changed cells, and states the step in the footer.
  - T1.7 record view (accepted; chosen A as a Record tab): `ui/RecordPanel` (fields in view column order, name + type + key/foreign key, `JBTextField` values staged through `GridTableModel.setValueAt` on Enter or focus loss, Escape restores, NULL/DEFAULT/(Auto) as italic empty-text markers, long/multi-line/binary/truncated values read-only with Open in Cell, field filter, Alt+Up/Alt+Down via the grid selection). The inspector's side area is a `JBTabbedPane` (`sidePanel`: Cell | Record) in the place `cellDetails` had; Shift+Enter (replacing JTable's move-up binding) and the cell menu's Show Record open it; Escape closes either tab; Alt+Enter opens Cell. Staged-state colours are shared from `GridCellRenderer` (`MODIFIED_BG`, `NEW_ROW_BG`, `ERROR_BG`).
  - T1.13 inline banners for filter/commit/export errors (R3).
- Concept artifacts (republished with "Chosen" banners; concept code deleted): welcome https://claude.ai/artifact/SzpE9pCdFyDxAyewLuDbnK, table sort https://claude.ai/artifact/RiNNUrMkYxzC7XcDv8GtPc, bulk edit https://claude.ai/artifact/4e74NxHjV9wbCjaupBuEuY, copy and paste https://claude.ai/artifact/MkX2QFzc2b9MSha4oP2vTq, find and quick filter https://claude.ai/artifact/8eQvsMzbkPu1eeFc5sjh53, undo https://claude.ai/artifact/9Q1viq78Nza1pb2HViEXPD, record view https://claude.ai/artifact/BvMVqEfKD2EbFFkKysqpUB.

## Verification status
- `./gradlew test` (includes `GridModelTest` 8, `SortOrderTest` 5, `ErrorBannerTest` 2), `python scripts/ui-preview.py --checks-only`, `platformTest` `DryRunActionsFixtureTest`, `javaPlatformTest` `SqlCardToolbarStateJavaFixtureTest`: passed.
- Real IDE (light): full review run passed after T1.3; `createTableOnly`, `alterTableOnly` and `cellDetailsOnly` (header sort against the database order, gutter Shift-select, bulk delete marks, Revert) passed.
- T1.4 verified headlessly only (production menu, paste at 0/400/700 ms, new rows, dark, font 2.0, rendered by the now-deleted study); `GridClipboardTest` 5. Not verified in a real IDE: Ctrl+C/Ctrl+V through the IDE keymap, Ctrl+Shift+V over Paste from History, the system clipboard.
- T1.5 verified headlessly only (production find bar, matching-only, no-match, menu on value and NULL, filtered, dark, font 2.0); `GridFindTest` 3. Not verified in a real IDE: Ctrl+F reaching the grid through the IDE keymap, focus moving between grid and bar, highlight colours on real schemes.
- T1.6 verified headlessly only (production menu with Undo/Undo To/Redo, undo, redo, nothing to undo, dark, font 2.0); `GridModelTest` undo test. Not verified in a real IDE: the keymap's Undo/Redo reaching the grid ahead of the global actions, and passing through while a cell is edited.
- T1.7 verified headlessly (production Record tab: record, filter, edited, new row, Cell tab, dark, font 2.0); `RecordPanelTest` 1. Not verified in a real IDE: Shift+Enter and Alt+Up/Down reaching the grid and panel through the keymap; tab switching while the Cell tab holds an unapplied draft.
- Not verified: dark theme and font scale 2.0 for the sort markers, gutter and deletion marks; Alt+click in the real IDE (the Xvfb window manager may take Alt+click; the run used the menu's Add to Sort); the gutter on page 2 and later; hover markers live.

## Next
- T1.8 FK navigation: research done (8 products, JetBrains first; `.temp/research/T1.8.md`, copy in the project's shared files `t1.8/T1.8.md`). Concepts published, waiting for the owner's pick: https://claude.ai/artifact/1vM9L7bqLKzGNsvkydjAM9 (A Go to and Find Usages: Ctrl+B / Alt+F7, target opens in a tab, recommended; B References tab beside Cell and Record; C radical, same-editor trail with Back). Concept code is git-ignored in `.temp/fk-navigation/` (`render.py`, `FkNavigationConcepts.java`; copies in `t1.8/`); 31 frames, light, dark and font 2.0 for each concept's default state.
- After the pick: build, update `docs/TABLE_EDITOR.md` and `docs/testing/TABLE_EDITOR_TESTING.md`, tick `ROADMAP.md`.
- Then the rest of milestone 0.3 in `ROADMAP.md` order.

## CI and debug builds
- Push CI failures were all HTTP 429 from Maven Central on the first dependency fetch (non-default branches get no Gradle cache restore). Every Gradle job now runs `python scripts/install-gradle-mirror.py` after `setup-gradle` (policy test in `test_ci_workflow.py`); the init script is tracked at `scripts/gradle/central-mirror.init.gradle.kts` and shared with `cloud-setup.sh`. `release.yml` runs the same step in its two Gradle jobs (owner's decision); the policy test covers both workflows.
- `SegFault03/lattice-debug-builds`: `c22762d` on `main` (fast-forwarded from `claude/safe-debug-builds`). It splits build (read-only) from publish (write, runs no source code, verifies the ZIP's SHA-256), installs the mirror before Gradle (source installer or vendored copy), and makes re-runs replace the existing release's ZIP instead of failing on the duplicate tag.
- actionlint was not run in the session (install blocked); YAML parsed and `bash -n` passed on every run block.

## Testing guides
- Feature reference: `docs/TABLE_EDITOR.md`. Testing guide for milestone 0.3: `docs/testing/TABLE_EDITOR_TESTING.md` with the H2 fixture `docs/testing/table-editor-fixture.sql` (needs `DATABASE_TO_LOWER=TRUE` in the URL; verified with H2 2.5.252). Update both when a table editor feature changes.

## Known gaps and findings
- `RowGutter` is a `JBTable`, so a page with 0 rows paints a clipped second "Nothing to show" in the gutter beside the grid's own (seen in T1.8 concept renders); clear the gutter's empty text.
- Concept renders: text measured for layout is a few pixels narrower than text painted at 2x, so concept-only labels clip unless padded (`FkNavigationConcepts.pad`).
- At font scale 2.0 the row gutter keeps the old row height after the table's row height changes (seen in the T1.4 font-2 concept frames); check `RowGutter` follows `rowHeight` changes.
- The row-state renderer still draws a 2 px coloured left bar for modified and new cells, which `DESIGN.md` bans ("colored bars along one side of a row"); deletion marks use a tint instead. Candidate refine pass.
- Headless renders painted with `printAll` show no table selection (JTable paints none while printing); the README previews have the same limit.
- Page, sort and filter state still live in `TableDataEditorPanel`; nothing so far needed them in the grid.
- Narrow tool windows clip the tree row's tag; the tooltip carries it (approved).
- The arrival tint covers the row's icon and text, not the full tree width.
- `DatabaseUi.SECONDARY_TEXT` may fall below 4.5:1 on the light panel (estimate, never measured).
- Font scale 2.0 was checked only in headless previews; the real-IDE harness scales components, not fonts.

## Open questions
- See `ROADMAP.md` → Open questions (Settings Sync roaming, minimum IDE, licensing).

## Notes for the next session
- Gradle in cloud sessions: Maven Central answers 429. `~/.gradle/init.d/mirror.gradle.kts` (from `docs/CLOUD_BUILDS.md`) must exist. Unit tests: `./gradlew test`. Platform fixtures: `./gradlew platformTest` and `javaPlatformTest` (Java fixtures run only there).
- Concept render scripts need the same five jars; a 404 from repo.maven.apache.org means pre-fetch them as below.
- Headless previews (`python scripts/ui-preview.py`) download five jars from Central; if that 429s, pre-fetch them from `https://maven-central.storage-download.googleapis.com/maven2` into `~/.cache/lattice-development/` (`tools/junit/junit-4.13.2.jar`, `tools/junit/hamcrest-core-1.3.jar`, `tools/flatlaf/flatlaf-3.8.jar`, `jdbc/hsqldb/hsqldb-2.7.4.jar`, `jdbc/mysql/mysql-connector-j-26.10.0.jar`). The preview harness drives the grid by reflection (`tableModel` → `GridTableModel`: `load`, `addRow`, `refreshColumns`); update it with model renames.
- Tracked images: render on IntelliJ 2026.2.3 (`scripts/dependencies.py` `Dependencies.ide(version='2026.2.3')`, `java(major=25)`, `org.gradle.java.installations.paths=<jdk-25>` in `~/.gradle/gradle.properties`), then `python scripts/ui-preview.py --ide-home <idea-2026.2.3> --java-home <jdk-25>`. Commit only images whose screens changed.
- Real-IDE captures: `LATTICE_UI_MAVEN_REPOSITORY="$PWD/build/ui-test-maven/repository" ./scripts/linux/capture-intellij-ui.sh -Plattice.ui.output=$PWD/.temp/reviews/<name> -Plattice.ui.theme=ExperimentalLight` plus a focused flag. `createTableOnly`, `alterTableOnly`, `cellDetailsOnly`, `sqlEditorOnly` and `sqlScriptOnly` need `-Plattice.ui.review=true`. Focused runs: `LATTICE_UI_SKIP_REMOTE_DOWNLOADS=true`. The full review run downloads drivers: set `LATTICE_UI_MAVEN_CENTRAL=https://maven-central.storage-download.googleapis.com/maven2` instead. Create `.temp/` before redirecting logs into it. Failure screenshots and the UI hierarchy land in `out/ide-tests/.../log/`.
- UI test lookups: `x { … }` needs exactly one match; `InlineBanner` wraps text, so match the component and a short substring; tree paths match the full rendered row text. The driver's `withContext(OnDispatcher.EDT)` is not a coroutine call (no `suspend`).
- Concept studies (`design/<screen>/`, deleted after accept): reuse the preview harness by reflection (`UiPreview.table`, `initializePreviewApplication`, `installIslandsTheme`, `layout`, `updateToolbars`); the 2025.1 SDK has no Islands theme, so FlatLaf approximates it; JTable renderers must be laid out explicitly when wrapped (`setSize` + `doLayout`), and selection must be passed in because frames paint through `printAll`.
- Flaky: `homeOnly`'s create-table combo selection ("TIMESTAMP") sometimes misses; rerun. The UI-scale-2.0 full run needs a larger Xvfb screen than 1920x1080.
- Xvfb captures show subpixel colour fringes on text; text is black.
