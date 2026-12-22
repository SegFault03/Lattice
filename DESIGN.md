# DESIGN.md: Lattice

<!-- Created by `init`, kept by `create`, `refine` and `accept`. This is the one place for this project's UI/UX rules. Project facts: under 120 lines. Write from what is built, not from intent. Every line is read from the repo or stated by the owner. -->

## How to work on UI here
For any UI/UX task, read this file, then load the design-primer skill (`anthropic-skills:design-primer`, or `.claude/skills/design-primer/SKILL.md` in a checkout that has it; paths in the skill are relative to its own folder). If neither is available, stop and tell the owner rather than working without it. Project rules in this file override the skill.

| Task | Command (file in the skill folder) | Reads |
|---|---|---|
| Set up or refresh this file | `commands/init.md` | stack file, this template |
| New screen, redesign, concepts | `commands/create.md` | inventory, design, concept-sheets, motion, platform, craft-floor |
| Critique or audit, no edits | `commands/review.md` | inventory, review, platform, craft-floor |
| Targeted pass (polish, harden, typeset...) | `commands/refine.md` | refine, the pass's topic file, craft-floor |
| List every UI surface | `commands/inventory.md` | inventory, platform |
| Owner accepted the build | `commands/accept.md` | this file |

Always: real renders with real data, the skill's coverage matrix, motion designed in, verify on the real render, concepts published as an artifact, local renders git-ignored.

## Project overrides
- Cloud sessions have no emulator or device: verify UI with the headless Swing previews (`python scripts/ui-preview.py`, `docs/UI_PREVIEW.md`) and say so. [from CLAUDE.md]
- Before wiring a UI change, produce one to three concepts and get the owner's opinion. [from CLAUDE.md]
- Tracked images are rendered headlessly on IntelliJ 2026.2.3 in Islands Light with the default Periwinkle schema colors (`docs/UI_PREVIEW.md#baseline-for-tracked-images`). [from CLAUDE.md]
- Design studies follow `design/README.md`: concepts stay out of the plugin source set, reuse production parts (`DatabaseInputs`, `DatabaseUi`, `DatabaseTable`, `Icons`), add no behavior, share one fixture, include a production baseline, and label renders as Swing painting at 2x with FlatLaf approximating the IDE themes. [from design/README.md]

## Platform and stack
- Platform: IntelliJ Platform plugin, Java Swing with IntelliJ UI classes (`JBColor`, `JBUI.scale`); compiled against IntelliJ 2025.1 and 2026.3. [from CLAUDE.md]
- Component library: IntelliJ Platform UI; icon set: bundled SVGs in `src/main/resources/icons/` (29 files, 8 `_dark` variants) and `META-INF/pluginIcon*.svg`.
- Shared UI helpers: `src/main/java/com/segfault03/ideadb/ui/DatabaseUi.java`, `DatabaseInputs.java`, `Icons.java`.

## Users and job
- TODO(owner): who uses it, in what situation.
- Database client for MySQL, PostgreSQL, HSQLDB and H2 inside IntelliJ IDEA. [from CLAUDE.md]

## Surface modes (proposed; full inventory via `inventory`)
| Surface | Mode |
|---|---|
| Explorer tool window (`Lattice`, `DatabaseMainPanel`, tree, search, toolbar) | Operate |
| Table data editor (`TableDataEditorPanel`, filter, cell details) | Operate |
| SQL console and SQL editor (cards, dry run, run actions, status widget) | Operate |
| Connection dialog, create/alter table, create database, SQL script dialogs | Operate |
| Explorer home (`EmptyConnectionPanel` first run, `ExplorerRecentSection`) | Operate |
| Search Everywhere Lattice tab (`LatticeSearchContributor`) | Operate |
| What's New page (`ReleaseNotesPanel`) | Read |
| Plugin icon, Marketplace assets | Persuade |

## Chosen direction
- Established world in code: the IDE's own look. Colors come from `JBColor` pairs and named IDE keys (for example `Button.default.startBackground` in `DatabaseUi.java`), sizes go through `JBUI.scale`, the What's New page follows the current IDE theme.
- Explorer home (chosen 2026-11-26): Lattice owns no editor tab. Home is the tool window (first-run links per data source; a collapsible Recent section of the last four tables, views, consoles and scripts above the tree) plus a Lattice tab in Search Everywhere (recents, tables in loaded schemas, connections; Enter opens, Alt+Enter opens a console). Thesis: the editor area belongs to the user's code; the IDE already has a home for tools (tool windows) and for jumping (Search Everywhere).
- Status shows only what Lattice already knows (open session, last open failed); it never contacts a server to show status. Environment tags (local, development, staging, production) sit beside the connection name in their own color; local stays unmarked.

## Tokens
- Location in code: `src/main/java/com/segfault03/ideadb/ui/DatabaseUi.java` (action colors `POSITIVE_ACTION_COLOR`, `PRIMARY_ACTION_COLOR`, button metrics, rounded fills of 10 and 6 scaled px).
- Table editor row states (`ui/GridCellRenderer`): modified (ocean), new (mint), invalid (rose with a 2 px border), marked for deletion (rose tint 0xFCE8E8/0x4A2B2D, ink 0x9B2C2C/0xF2B8B5, struck through, no side bar). Sort markers: platform `AllIcons.General.ArrowUp/ArrowDown` in a 26 px reserved trailing area of each header, level number in bold at -2 pt (`DatabaseTable.HeaderRenderer`). Row gutter (`ui/RowGutter`): header background, secondary-text numbers (`DatabaseUi.SECONDARY_TEXT`; the disabled foreground was unreadable in dark), selection colors for whole selected rows.
- Inspector side panel: `JBTabbedPane` with Cell and Record tabs; Record fields use the grid's staged-state backgrounds (`GridCellRenderer.MODIFIED_BG`, `NEW_ROW_BG`, `ERROR_BG`) and italic grey empty-text markers for NULL, (Default) and (Auto); field labels 120 px wide.
- Find highlights (`ui/GridFindBar`): the editor scheme's `SEARCH_RESULT_ATTRIBUTES` background (fallback 0xFFE58A/0x5C4A1E); no-match field 0xFFDCDC/0x5E3232 with text 0xB3261E/0xF2B8B5 and the words "No matches on this page".
- Selection readout (`ui/SelectionAggregateReadout`): footer, left of the page controls, 12 px gap, vertically centred on them (as is the footer status); "N cells · <Aggregate>" in the context-help foreground, the value in the label foreground, `AllIcons.General.ArrowDown`; 1 px/6 px padding; copy tint `ConnectionArrival.ACCENT` at `PasteArrival.tint` strength over the footer.
- Paste tint (`ui/PasteArrival`, painted by `GridCellRenderer`): `ConnectionArrival.ACCENT` at 22% over the cell's state colour.
- Environment tag colors: `DatabaseUi.environmentColor(Environment)`, light/dark pairs with at least 4.5:1 on the panel backgrounds (production 0xAD241D/0xF2B8B5, staging 0x855000/0xF0BE6E, development 0x2A56A3/0xB4CEFB, local 0x3D6829/0xB4D9A3).
- Spacing in the explorer home: 4-based (4, 8, 12, 16, 24), inline in `EmptyConnectionPanel` and `ExplorerRecentSection`. Radii, elevation: no token file; values are inline in `DatabaseUi`.
- Dark theme: `JBColor` light/dark pairs and `_dark` SVG variants. Dynamic color: not applicable.

## Fonts and licenses
- No bundled font files. Text uses IDE fonts; SQL highlighting follows the IDE editor scheme (`SqlSwingHighlighter`).

## Motion scheme
- No animation framework found. Timers exist only for delays: hover cards (`SqlCardHoverController`), alter-table preview (300 ms), copied hint (1800 ms), copy hover (120 ms).
- Personality (owner, 2026-11-26): quiet and IDE-native. Feedback 100-150 ms, state changes 150 ms, ease-out-quart (cubic-bezier(0.25, 1, 0.5, 1)), exits about 2/3 of entrances, no bounce, one authored moment per surface.
- Instant by design (platform list behavior): filtering, moving the selection, expanding and collapsing, opening an item.
- Explorer's authored moment (`ConnectionArrival`, painted by `DatabaseTreeCellRenderer`): a newly added connection's row rises 8 px and fades in over 240 ms on an accent tint (`ConnectionArrival.ACCENT`, 22%) that holds 200 ms and fades over 400 ms. The tint covers the row's icon and text, not the full tree width.
- Table editor's authored moment (`PasteArrival`): pasted, undone and redone cells take the accent tint (22%), hold 200 ms, fade 400 ms ease-out-quart; a new paste replaces the last. Copy, paste staging and Paste as New Rows are otherwise instant.
- Console's authored moment (`SqlRunMarks`): a statement that has just run takes the accent tint (22%), holds 200 ms, fades 400 ms (`PasteArrival.tint`). The frame and gutter icons change at once.
- Console results: switching tabs is instant; choosing one gives its statement the same tint, so the eye finds it.
- Reduced motion: the IDE has no reduced-motion setting, so Lattice reduces motion when a screen reader is active or in a remote desktop session: nothing moves, the tint shows at once and fades the same way. Feedback that carries meaning (opacity, color) is never removed.

## Banned in this project
- A plugin-owned editor tab as a home or marketing page; marketing heroes and card grids on Operate surfaces.
- Status by color alone (every status has its word: Unreachable, tag text); gray text on tinted surfaces; colored bars along one side of a row.
- Pinging servers just to show status.
- Modals for routine failures. The explorer and the table editor report them in `ErrorBanner` (platform `InlineBanner`, one at a time, first line of the driver message, recovery links and Details; warning style for requests refused before reaching the database). A failure is said once per place: the banner names it; the footer adds only a consequence the banner does not state ("Pending edits kept", "Check database before retrying") and otherwise returns to "Ready". Commit and delete failures offer no Retry, since after a lost connection the change may have applied. The connection, create-table and alter-table dialogs and the dry-run tab use the same banner above their footer or header. A SQL action refused before it runs (wrong statement kind, a dry run already running) says so in an editor error hint at the caret. A problem with no surface left (a draft conflict after a rename closed its tab) is a balloon notification. Confirmations (discard changes, remove, destructive drops) stay modal.
- Modals for routine success. A finished write is confirmed in the surface's footer (SUCCESS tone): the table editor keeps it ahead of the reload that follows ("Changes committed · 1 row · …"); in the explorer the refresh may replace it, and the tree change is the confirmation.

## Other consolidated UI rules
- Preview and screenshot output may hold private content: keep it in git-ignored `.temp/` or `build/` and never commit or upload it (the line also covers credentials and stays in CLAUDE.md). [from CLAUDE.md]
- Real-IDE screenshots come from `uiScreenshotTest` (`src/uiTest/kotlin/`) and `scripts/linux/capture-intellij-ui.sh`; they need Xvfb, `xdpyinfo` and a window manager. [from CLAUDE.md]
- Native UI tests reveal explorer paths one parent at a time and wait for lazy metadata; they must not assume fixed row numbers or automatic expansion. [from docs/UI_PREVIEW.md]

## Fixtures and real data
- Design studies use one fixture per screen (for example the six-column `shop.customers` table with `email` selected). [from design/create-table/README.md]
- README images come from `WhatsNewRendersJavaFixtureTest`; the nine tracked images live in `screenshots/`.
- Private content: renders go in `.temp/` (git-ignored).

## Concepts
- Render pipeline: `design/<screen>/render.py` compiles the plugin and `<Screen>Concepts.java` and paints every frame in light and dark. Studies keep their tracked `renders/` gallery; new studies write the primer's concept viewer into a git-ignored output folder and publish it as an artifact.
- Existing studies: `design/alter-table/`, `design/create-table/` (with `final/` native captures).
- Concept frames painted with `printAll` show no table selection (JTable paints none while printing); a study that needs selection passes `isCellSelected` to the renderer itself.
- New concept tasks: `design/<screen>/` per `design/README.md`; images may also go in `.temp/concepts/<task>/`. Publish each as a private concept-viewer artifact; delete local code and images after `accept`, the artifact stays.
- Concept artifacts: welcome as home (R7), https://claude.ai/artifact/SzpE9pCdFyDxAyewLuDbnK (chosen 04 Explorer home; concept code deleted after accept).
- Concept artifacts: table sort (T1.2), https://claude.ai/artifact/RiNNUrMkYxzC7XcDv8GtPc (chosen A Arrow in the header; concept code deleted after accept).
- Concept artifacts: bulk edit (T1.3), https://claude.ai/artifact/4e74NxHjV9wbCjaupBuEuY (chosen B Deletes wait for Commit with C's row gutter; concept code deleted after accept).
- Concept artifacts: copy and paste (T1.4), https://claude.ai/artifact/MkX2QFzc2b9MSha4oP2vTq (chosen A Copy As menu with B's paste tint; concept code deleted after accept).
- Concept artifacts: find and quick filter (T1.5), https://claude.ai/artifact/8eQvsMzbkPu1eeFc5sjh53 (chosen A Find bar; concept code deleted after accept).
- Concept artifacts: undo (T1.6), https://claude.ai/artifact/9Q1viq78Nza1pb2HViEXPD (chosen A Keys and menu with an Undo To submenu; concept code deleted after accept).
- Concept artifacts: record view (T1.7), https://claude.ai/artifact/BvMVqEfKD2EbFFkKysqpUB (chosen A Record panel as a Record tab beside Cell in the inspector's side panel; concept code deleted after accept).
- Concept artifacts: FK navigation (T1.8), deleted at the owner's request (chosen A Go to and Find Usages, built without the New Tab item; concept code deleted after accept).
- Concept artifacts: selection aggregates (T1.9), deleted at the owner's request (chosen B One aggregate whose readout is the chooser; concept code deleted after accept).
- Concept artifacts: column hide, reorder and pin (T1.10), deleted at the owner's request (chosen 2026-12-13: A Columns popup with B's freeze grip; built as one table with the pinned columns painted over the scrolled area, not a second grid; no drag reorder inside the popup (Alt+Up/Down and header drag); the grip sits in the middle of the pinned edge, whose top and bottom still resize; pinned headers do not drag; built and accepted 2026-12-14; concept code deleted after accept).
- Concept artifacts: value editors (T1.11), deleted at the owner's request (chosen 2026-12-18: A Views in the Cell tab; built and accepted 2026-12-19; concept code deleted after accept).
- Concept artifacts: table editor actions and toolbar (T1.12), https://claude.ai/artifact/KdWCDSJs5h9BT74syoVCG9 (A One toolbar, B Commit in the footer, C No toolbar; chosen 2026-12-22: A One toolbar; built and accepted 2026-12-22; concept code deleted after accept).
- Concept artifacts: SQL formatting (T2.10), https://claude.ai/artifact/QyweSejmoYSyR7yyyGJoQP (chosen A Clause blocks, plus a "Keep line breaks" option that is C's behaviour; built and accepted 2026-12-22; concept code deleted after accept).
- Concept artifacts: console prompts (T2.14, with T2.15's card), https://claude.ai/artifact/5Zzox5Sxiw3uXhwt8iG8oT (chosen A Banner; built and accepted 2026-12-22; concept code deleted after accept).
- Concept artifacts: run current statement (T2.2), https://claude.ai/artifact/31GSRw9RYfycyQjuutmkX6 (A Frame, B Ask, C Outcomes; chosen A Frame; built and accepted 2026-12-22; concept code deleted after accept).
- Concept artifacts: console result tabs (T2.1), https://claude.ai/artifact/4yz9n6YUtTtQhqtbSqihyF (A Tabs, B One page, C Run list; chosen 2026-12-22: A with C's caret link; built, awaiting acceptance; study in `design/result-tabs/`).

## Verification setup
- Headless Swing: `python scripts/ui-preview.py` (light, nine README images). Real IDE: Xvfb capture script above.
- Untested without an owner: any physical display, high-DPI hardware, the Windows native UI scripts.

## Decisions log
| Date | Decision | Why |
|---|---|---|
| 2026-11-26 | Created by `init`; UI rules moved from CLAUDE.md | One home for UI rules |
| 2026-11-26 | `init` re-run against design-primer 2.0.0: shared block, artifact-based concepts, pointer line | Match the updated skill |
| 2026-11-26 | Welcome as home: built and accepted 04 Explorer home with 03's ranked search as the Search Everywhere tab and 02's tags and status; welcome tab removed | A data tools layer should not compete with code for the editor area. Rejected: 02 Connection board (longest page, recents split per connection), 03 Command home as a tab (fallback). Deviations approved: Recent fixed above the tree, platform SE rendering, known-status only, four engines, no motion yet. Artifact: https://claude.ai/artifact/SzpE9pCdFyDxAyewLuDbnK |
| 2026-11-29 | Table sort: A Arrow in the header. The arrow at a header's trailing edge sorts through ORDER BY (ascending, descending, off; Alt+click adds the next level, shown as a number); the rest of the header still selects the column; the header menu has Sort Ascending/Descending, Add to Sort, Clear Sort, Inspect Column; sorting waits for pending edits; header sort writes the ORDER BY field | Matches the JetBrains Database tools' icon and Alt+click and keeps the header for column actions (Beekeeper Studio's reversal). Rejected: B Header click sorts (takes column selection), C Sort keys (new control; C's level list kept for later). Artifact: https://claude.ai/artifact/RiNNUrMkYxzC7XcDv8GtPc |
| 2026-11-29 | Bulk edit: B Deletes wait for Commit, plus C's row-number gutter. Rows are selected by range (Shift, Ctrl, Ctrl+A) or from the gutter; Delete marks rows (struck through on a red tint) and Commit applies edits and deletes in one transaction after one confirmation naming the deleted rows; Set NULL and Use database default act on every selected cell; Revert Selected unstages the selection | Every client read stages deletes (DataGrip, DBeaver, TablePlus, Beekeeper); one review point and one transaction; ground for undo (T1.6). Rejected: A Delete applies at once (two lifecycles), C's environment-scaled confirmation (not chosen). Artifact: https://claude.ai/artifact/4e74NxHjV9wbCjaupBuEuY |
| 2026-11-29 | Copy and paste: A Copy As menu, plus B's paste tint. Ctrl+C copies TSV; the cell menu has Copy, Copy As (TSV, CSV, Markdown Table, JSON, SQL INSERT, SQL UPDATE, Include Column Names), Paste and Paste as New Rows; Ctrl+V overwrites from the anchor cell and skips and counts clipboard rows past the page; pasted cells take the table editor's one authored moment (accent tint 22%, hold 200 ms, fade 400 ms ease-out-quart) | Ctrl+C stays predictable for spreadsheets (DBeaver, Beekeeper); formats one submenu away (DBeaver, TablePlus); paste stays staged until Commit (pgAdmin). Rejected: B's Ctrl+C format mode (hidden state), C's copy and paste popups (more UI). Artifact: https://claude.ai/artifact/MkX2QFzc2b9MSha4oP2vTq |
| 2026-11-29 | Find and quick filter: A Find bar. Ctrl+F opens a find bar under the filters that highlights matches on the loaded page, counts them ("2 of 7 · this page"), steps with Enter/Shift+Enter, offers Match case and Matching rows only, and on no match a link that searches all rows through WHERE; the cell menu's Filter and Exclude items write NULL-safe conditions into WHERE (ANDed with existing text), waiting for pending edits as sort does | Find stays find and states its scope (DataGrip, DBeaver); quick filter keeps WHERE the one source of truth and names the condition it writes (DBeaver); NULL handled explicitly (pgAdmin's bug). Rejected: B Find filters (hides staged rows, no step-through), C Type to find (takes typing-to-edit away). Artifact: https://claude.ai/artifact/8eQvsMzbkPu1eeFc5sjh53 |
| 2026-11-29 | Undo: A Keys and menu, plus B's step list as an "Undo to" submenu in the cell menu when there are two or more steps. Ctrl+Z / Ctrl+Shift+Z (the IDE's Undo/Redo shortcuts) in the grid; the cell menu names the step ("Undo Delete 1 Row"); the footer says what was undone; one user action is one step; history clears on Commit, Revert and reload; undone and redone cells take the paste tint | Database clients document only all-or-nothing discard; IDE keys; Office's step list without new toolbar chrome. Rejected: B toolbar buttons (toolbar space), C staged-changes log (second side panel). Artifact: https://claude.ai/artifact/9Q1viq78Nza1pb2HViEXPD |
| 2026-11-29 | Record view: A Record panel, as a Record tab beside Cell in the inspector's one side panel. The record shows every field of the selected row (name, type, key or foreign key, editable value staged like a grid edit), a field filter, previous/next record (Alt+Up/Alt+Down) and follows the grid's selection; long values open in the Cell tab | Keeps the grid and reuses the inspector's place and width handle (DataGrip Record View, TablePlus sidebar); field search from Beekeeper. Rejected: B Transpose (a second grid model for every feature), C Expand in place (custom row layer, Space conflict). Artifact: https://claude.ai/artifact/BvMVqEfKD2EbFFkKysqpUB |
| 2026-12-13 | Column layout: A Columns popup, plus B's freeze grip. A **Columns** toolbar button (and Ctrl+F12) opens a searchable popup listing every column with its type under Pinned and Scrolling: Space or the checkbox hides, Alt+Up/Down moves, the pin icon pins, Reset Layout restores; the header menu has Hide Column (Ctrl+0), Pin/Unpin Column, Show All Columns and Columns…; a grip in the middle of the pinned edge drags to pin several columns; pinned columns paint over the scrolled area; shown columns take the paste tint; the layout is saved per table in the workspace | One known place for every column (DataGrip's column list, TablePlus's Columns button), hide from the header (DataGrip, TablePlus), Airtable's freeze divider for pinning. Rejected: B stubs left in place (hidden columns still take width), C Columns tab (a third side tab for an occasional task). Artifact deleted at the owner's request. |
| 2026-12-18 | Value editors: A Views in the Cell tab. The Cell tab chooses two views from the content (JSON or Text; Image or Hex; Hex or Text), remembered per column while they apply; JSON is coloured with the editor scheme and validated while editing (squiggle plus "Not valid JSON · line, column: expected …"), JSON/JSONB columns refuse a draft that does not parse, text columns only warn; **Format** indents a draft; Save to File and Load from File sit beside the views; the grid names known binary formats ("PNG · 5.5 KB") | Keeps one inspector for every value (DataGrip's value editor, TablePlus's sidebar, DBeaver's value panel content types). Rejected: B Value in an editor tab (a second editing surface with its own staging), C Quick Look popup (read-only, hides the grid). Deviations: drafts over 200,000 characters lose live colour and Format; hex stops at 64 KB; binary is still edited as `0x` text. Artifact deleted at the owner's request. |
| 2026-12-22 | Table editor actions: A One toolbar. Two native toolbars in one row: data changes on the left (Refresh menu with auto-refresh, Add, Delete, Commit with its label and count, Revert All), view on the right (Columns, Export, Console, Inspect, More); icon-only except Commit, which takes the primary blue only when it can run. Drop-downs are the platform's action popups; the cell and header menus stay Swing menus with accelerators read from the keymap. Every command is a registered action with JetBrains' data editor keys as defaults | One keymap entry feeds the toolbar, menus, tooltips and Find Action; the commit state is visible without reading the footer. Rejected: Commit in the footer; no toolbar |
| 2026-12-22 | Missing WHERE in the console: A Banner. An `UPDATE` or `DELETE` without `WHERE` is not run; an `ErrorBanner` over the results names the table (and the line in a script) and offers **Run Anyway**; the footer says Not run; editing the query or changing the database clears it | The query stays visible and editable, scripts are handled, and it matches how Lattice already reports refused requests. It sits over the results because under the query it covered the SQL in the short query pane. Rejected: B Dialog (a routine modal, covers the query), C Statement card (scripts cannot use its Run and Roll Back) |
| 2026-11-26 | Motion confirmed by the owner as proposed in the welcome concepts; built the explorer's arrival moment | One quiet moment confirms where a new connection landed. Rejected: no motion; tint only |
| 2026-12-22 | T2.2 console runs: chosen A Frame, the statement at the caret is framed and Ctrl+Enter runs it at once | One key, and what will run is visible first. Rejected: B Ask (a list on every run), C Outcomes (can follow T2.1's result tabs) |
| 2026-12-22 | T2.1 console results: A Tabs with C's caret link. A tab for each statement that returned rows, a Summary for runs of several, pinned results first; Compare opens a tab with both results merged into one grid. Choosing a tab frames and tints its statement, and moving the caret into a statement opens its tab, or its line in Summary when it has no rows. Results show the time they ran, not when they were pinned, because a comparison is about the age of the data. A single statement that fails keeps the results before it | Tabs are what the database tools read use and give a result the full width; the caret link ties each tab to its SQL. Rejected: B One page (long results push the others out of view), C Run list (takes width from every grid). Artifact: https://claude.ai/artifact/4yz9n6YUtTtQhqtbSqihyF |
