# Testing the table editor (milestone 0.3)

How to validate every table editor change of milestone 0.3 in `ROADMAP.md` (T1.1–T1.7 and T1.13): what the
automated suites cover, how to render the screens without an IDE, and a manual checklist for a real IDE with the
expected result of each step. The feature reference is [Table editor](../TABLE_EDITOR.md).

Run the automated checks first; run the manual checklist before a release and after any change to the grid, its
menus, the inspector side panel or the editor's keyboard handling.

## 1. Automated checks

```sh
./gradlew test                                   # unit and UI-component tests
python -m unittest discover -s scripts/tests -v  # tooling and workflow policy
python scripts/ui-preview.py --checks-only       # headless layout checks of the production screens
```

| Feature | Covered by | What it guards |
|---|---|---|
| T1.1 grid model | `grid/GridModelTest` | Staging, equivalent values unstaging, commit plan keys, rows moving under staged changes |
| T1.2 header sort | `grid/SortOrderTest` | ORDER BY parse and format, the click cycle, Alt adding a level |
| T1.3 bulk edit | `grid/GridModelTest` | Staged deletes in the commit plan and drafts |
| T1.4 copy and paste | `grid/GridClipboardTest` | Every copy format, quoting, NULL vs empty string, clipboard parsing, paste mapping and skip counts |
| T1.5 find and quick filter | `grid/GridFindTest` | Shown-text matching, NULL-safe Filter/Exclude conditions, grouping with existing WHERE, LIKE escaping |
| T1.6 undo and redo | `grid/GridModelTest` (`undoAndRedo…`) | Steps, grouping, no-op edits, redo dropped by a new step, history cleared on reload |
| T1.7 record view | `ui/RecordPanelTest` | Staging from a field, following the selection, NULL markers, field filter |
| T1.8 foreign key navigation | `ui/ForeignKeyActionsTest`, `provider/MetadataRelationshipTest` | Ctrl+Click on a key opens the referenced row without toggling the selection; NULL keys and plain columns stay ordinary clicks; several keys filter with IN; referencing columns read from the driver |
| T1.10 column layout | `grid/ColumnLayoutTest`, `ui/DatabaseTableTest` | Saved layouts survive added and dropped columns; moves never cross the pinned edge; hidden columns keep their slots and the last shown column cannot hide; the freeze grip's pin count; pinned columns take the pointer at the viewport edge and scrolling cells clear them |
| T1.9 selection aggregates | `grid/SelectionAggregatesTest`, `ui/SelectionAggregateReadoutTest` | NULL, DEFAULT, text, NaN and infinities skipped like SQL aggregates; distinct by numeric value; scale cap and scientific notation; dates and date-times on one timeline, mixed kinds without min/max; the footer's fallback; the two-cell threshold and rows marked for deletion left out |
| T1.11 value editors | `ui/CellValuePresentationTest`, `ui/CellDetailsPanelTest` | Views chosen from the content and the grid's binary format labels; hex dump alignment and its 64 KB stop; JSON errors with line, column and what was expected; JSON columns refusing a draft that does not parse while text columns only warn; image preview and the chosen view staying with its column |
| T1.12 actions and toolbar | `ui/TableEditorActionsTest` (`platformTest`) | Every command registered in `plugin.xml`; the default shortcuts, with their macOS equivalents |
| T1.13 inline banners | `ui/ErrorBannerTest` | Banner text and the HSQLDB statement echo |

Not covered automatically: keyboard shortcuts through the IDE keymap, the system clipboard, focus moves between
the grid, the find bar and the side panel, and every theme other than the headless light render. The manual
checklist covers those.

## 2. Headless renders (no IDE)

`python scripts/ui-preview.py` paints the production table editor with a fixture and writes
`build/ui-preview/index.html`; pass `--all-previews` for light and dark. See [UI previews](../UI_PREVIEW.md).
Real-IDE captures of the grid run with `-Plattice.ui.review=true -Plattice.ui.cellDetailsOnly=true` through
`scripts/linux/capture-intellij-ui.sh` (header sort, row gutter, bulk delete marks, Revert).

Sections 3.8 (steps 1–7), 3.9 and 3.12 (steps 1–7) run in a real IDE with real key and mouse events through a focused scenario,
`-Plattice.ui.review=true -Plattice.ui.gridNavigationOnly=true` (on Windows: `LATTICE_UI_GRID_NAVIGATION_ONLY=true`
with `scripts/windows/capture-intellij-ui.ps1 -Review`). It seeds `CUSTOMERS` and `ORDERS` in the harness's own
HSQLDB fixture, takes over the desktop's mouse, keyboard and clipboard for a few minutes, and writes one PASS, FAIL
or NOT RUN line per step to `grid-navigation-results.txt` with a `grid-*.png` screenshot each in the output
directory. 3.9's long-value step checks that a 26-digit sum stays fully visible with the editor at full, 1000 px and
800 px widths. Where another program holds Ctrl+Shift+C as a global hotkey (the C never arrives), set
`LATTICE_UI_INJECT_RESERVED_KEYS=true`: 3.9 #4, #5 and #11 then post the key into the IDE's event queue, which still
exercises the keymap and Lattice's dispatcher but not the OS keystroke. Not covered there: 3.8 #8 (another keymap), font scale 2.0 and macOS Cmd+Click.

Section 3.10 runs the same way with `-Plattice.ui.columnLayoutOnly=true` (on Windows: `LATTICE_UI_COLUMN_LAYOUT_ONLY=true`).
It seeds a 19-column `CUSTOMERS`, drives steps 1–7, 10, 11, 8 (close and reopen) and 9 (rename to `CLIENTS`) with
real key and mouse events, then starts the same IDE profile again to check the restored layout (8) and Reset Layout
(12). Results go to `column-layout-results.txt` with a `columns-*.png` screenshot each. The pinned count is checked by
hit-testing the scrolled grid. Not covered there: step 3's one-column refusal and font scale 2.0.

Section 3.11 runs the same way with `-Plattice.ui.valueEditorsOnly=true` (on Windows: `LATTICE_UI_VALUE_EDITORS_ONLY=true`).
It seeds a 6-row `CUSTOMERS` with a `JSON` domain column (HSQLDB reports it as `PUBLIC.JSON`), a text column holding
JSON, PNG and gzip BLOBs and a CLOB over 1 Mi characters, then drives steps 1–6 with real key and mouse events,
including the save and open dialogs (native on Windows). Saved files are compared with the database. Results go to
`value-editors-results.txt` with a `values-*.png` screenshot each. Not covered there: the 8 and 16 byte hex rows on a
panel resize, and font scale 2.0.

## 3. Manual checklist in a real IDE

### Setup

1. Build and install the plugin: `python scripts/dev-deploy.py` (or `./gradlew runIde` for a sandbox IDE).
2. In Lattice, add an **H2** connection to a file database you can throw away, with
   `DATABASE_TO_LOWER=TRUE` so names stay lower case as this guide spells them, for example
   `jdbc:h2:~/lattice-test/fixture;DATABASE_TO_LOWER=TRUE`. Never use real data.
3. Right-click the connection, **Run SQL script…**, choose
   [`table-editor-fixture.sql`](table-editor-fixture.sql), **Execute**. It (re)creates schema `shop` with
   `customers` (12 rows, 15 columns), `orders` (250 rows), `event_log` (no primary key), `statuses` and the view
   `active_customers`.
4. Open `shop.customers`. Leave the page size at 100 unless a step says otherwise.

Repeat the checklist once in a light theme and once in a dark theme; repeat section 3.1 and 3.6 once at
**Settings > Appearance > Zoom 200%** (or font size doubled). Record each step as passed or failed with the
IDE version, OS and theme.

### 3.1 Grid basics (T1.1, T1.13)

| # | Steps | Expected |
|---|---|---|
| 1 | Open `customers`. | 12 rows, 15 columns, row numbers 1–12 in the gutter. NULL cells read *NULL* in italics. Footer shows the row count and timing. |
| 2 | Edit `name` of 1002 to `Liam C.` and press Enter. | Cell turns light blue (modified). Footer: "1 pending change · Commit to save". Commit enables. |
| 3 | Edit it back to `Liam Chen`. | The cell is no longer marked; Commit disables. |
| 4 | Type `abc` into `balance` of 1003. | Cell turns red with a red border; footer "1 invalid cell · Fix before committing" and the message below it. Commit stays disabled. Revert Selected on it clears the error. |
| 5 | Type `status = ` (incomplete) in WHERE, press Enter. | A banner above the grid shows the driver's error with Details; the footer adds only a consequence or returns to Ready. No modal dialog. Clear the WHERE. |
| 6 | Click **+**. | A green new row with `(Auto)` id, `(Default)` status/balance/created_at; name and country invalid until filled. |

### 3.2 Header sort (T1.2)

| # | Steps | Expected |
|---|---|---|
| 1 | Click the arrow at the right edge of the `balance` header. | ORDER BY becomes `balance ASC` (quoted as the database needs) and the page reloads ascending; an up arrow marks the header. |
| 2 | Click it again, then again. | Descending (down arrow), then off (ORDER BY empty). |
| 3 | Sort by `balance`, then Alt+click the `name` arrow. | Two levels; headers show 1 and 2; ORDER BY lists both. |
| 4 | Click elsewhere on a header. | The column is selected (not sorted). |
| 5 | Stage an edit, then click a sort arrow. | Nothing reloads; footer says "Commit or revert to sort". |
| 6 | Header right-click menu. | Sort Ascending, Sort Descending, Add to Sort, Clear Sort, Inspect Column; Add to Sort is disabled with no current sort. |

### 3.3 Selection, bulk edit and deletes (T1.3)

| # | Steps | Expected |
|---|---|---|
| 1 | Drag over rows 2–4 in the gutter. | Whole rows selected; gutter numbers highlighted. Shift and Ctrl clicks in the gutter extend as in the grid. |
| 2 | Select `email` of rows 2–4, right-click, **Set to NULL**. | All three become *NULL*; 1004 was already NULL so 2 cells are modified. |
| 3 | Select rows 5–6, **Delete Rows**. | Rows stay visible, struck through on a red tint; footer counts "2 rows to delete". |
| 4 | **Revert Selected** on one of them. | That row is no longer marked. |
| 5 | **Commit**. | One confirmation names the deleted keys and the edits; after confirming, a success footer and a reload. |
| 6 | Select a cell in `created_at` of a saved row, right-click. | **Use database default** is enabled only where the column declares a default (not on `id`). |

### 3.4 Copy and paste (T1.4)

Use a text editor or spreadsheet to inspect and prepare clipboard contents.

| # | Steps | Expected |
|---|---|---|
| 1 | Select `id`, `name`, `email` for rows 1002–1004, Ctrl+C, paste into a text editor. | Three tab-separated lines, no header; 1004's email is an empty field. |
| 2 | Right-click, **Copy As > Markdown Table**. | A table with a header row and `NULL` for 1004's email. |
| 3 | **Copy As > JSON**, with **Include Column Names** on, then off. | Objects keyed by column, then arrays; NULL as `null`. The toggle stays as set after reopening the menu and the IDE. |
| 4 | **Copy As > SQL INSERT**, then **SQL UPDATE**. | One statement per row; UPDATE sets the non-key columns and matches `WHERE id = …` on the loaded key; NULL as `NULL`. |
| 5 | Open `event_log`, select a cell, **Copy As**. | **SQL UPDATE** is disabled, with a tooltip about the missing primary key. |
| 6 | Copy 4 lines × 3 tab-separated values (`a@example.org⇥active⇥1.00`, …) from a text editor. Select `email` of 1010 in `customers`, Ctrl+V. | Rows 1010–1012 take the values (modified), the 4th row is skipped; footer "Pasted 9 cells · 1 clipboard row skipped: past the last row · Commit to save". Pasted cells flash an accent tint that fades in under a second. |
| 7 | Paste the same clipboard starting at `balance` of 1001, then starting at `preferences` of 1001. | First paste: `balance_cents` (generated) is skipped and counted as read-only. Second: the third field of each line has no column left and is counted as past the last column. |
| 8 | Ctrl+Shift+V with the grid focused. | Four new green rows with the values in the selected columns; the IDE's Paste from History does not open. |
| 9 | Copy one word, select 3 cells, Ctrl+V. | All three cells take the word. |
| 10 | Copy `"x"` (a quoted empty CSV field over two lines, e.g. `a,""` and `b,`) and paste into two text columns. | The quoted field pastes as an empty string, the bare empty field as NULL (where the column allows NULL). |
| 11 | Open `active_customers` (a view). | Paste and Paste as New Rows are disabled. |

### 3.5 Find and quick filter (T1.5)

| # | Steps | Expected |
|---|---|---|
| 1 | Click a cell, Ctrl+F (Cmd+F), type `li`. | A bar under the filters; matches highlighted in the editor's search colour; "N of M · this page". The WHERE field keeps its own text. |
| 2 | Press Enter repeatedly, then Shift+Enter. | Selection steps through matches in reading order and wraps; the count follows. |
| 3 | Tick **Match case**, type `Li`. | Only case-exact matches. |
| 4 | Tick **Matching rows only**. | Other rows on the page hide; gutter numbers keep the real row numbers (gaps). Stage an edit on a visible row so it no longer matches: it stays visible. |
| 5 | Type `zz`, then click **Search all rows with WHERE**. | First: the field turns red, "No matches on this page", and the link appears. Then: WHERE gets `(LOWER(name) LIKE '%zz%' ESCAPE '!' OR …)` over the text columns (identifiers quoted as the database needs) and the page reloads. |
| 6 | Escape in the bar. | Bar closes, highlights and the row filter clear, focus returns to the grid. |
| 7 | Right-click `status` of 1005 (`inactive`). | **Filter: status = 'inactive'** and **Exclude: status <> 'inactive'** (identifiers quoted as the database needs; status is NOT NULL, so no IS NULL part). |
| 8 | Choose **Filter**. | WHERE shows the condition and the page reloads with 1 row. |
| 9 | With that WHERE in place, right-click `email` and choose **Exclude**. | WHERE becomes `(status = 'inactive') AND (email <> '…' OR email IS NULL)`. |
| 10 | Right-click 1004's NULL `email`. | **Filter: … IS NULL** / **Exclude: … IS NOT NULL**. |
| 11 | Open `orders` (250 rows, page 1 of 3), Ctrl+F `order 2`. | Only page 1 is searched; the count says "this page". |
| 12 | Stage an edit, then try Filter. | Items are disabled with "Commit or revert to filter". |

### 3.6 Undo and redo (T1.6)

| # | Steps | Expected |
|---|---|---|
| 1 | Set NULL on 3 emails, paste 3×3 cells, delete one row. | Three staged steps. |
| 2 | Right-click a cell. | **Undo Delete 1 Row** (named), **Undo To** listing the three steps newest first, **Redo** disabled. |
| 3 | Ctrl+Z with the grid focused. | The delete is undone; that row is selected and briefly tinted; footer "Undid Delete 1 Row · Ctrl+Shift+Z redoes" (your keymap's shortcut). |
| 4 | Ctrl+Shift+Z. | The row is marked again; footer "Redid Delete 1 Row". |
| 5 | **Undo To > Set NULL on 3 Cells**. | All three steps are undone; the grid has no pending changes. |
| 6 | Edit a cell and, while the cell editor is open, press Ctrl+Z. | The text in the cell editor is undone, not a grid step. |
| 7 | Stage something, then **Commit** (or Revert, or change page). | Undo is disabled afterwards: history is cleared. |
| 8 | With nothing staged, Ctrl+Z. | Footer "Nothing to undo"; no file or IDE action is undone. |

### 3.7 Record view (T1.7)

| # | Steps | Expected |
|---|---|---|
| 1 | Select 1005, Shift+Enter. | The side panel opens on the **Record** tab: "Record 5 of 12", every column with its type (`id` marked key, `status` foreign key). The grid row stays selected. |
| 2 | Alt+Down, Alt+Up (and the arrow buttons). | The record and the grid selection move together; the arrows disable at the first and last row. |
| 3 | Type `at` in **Filter fields**. | Only `status`, `created_at`, `updated_at`. Clear it. |
| 4 | Change `balance` to `12.00`, press Enter. | The field and the grid cell turn light blue; footer counts the pending change; Undo names "Edit balance". |
| 5 | Change `city`, then press Escape. | The original text returns; nothing is staged. |
| 6 | Look at `notes` (long text) and `avatar` (binary). | Read-only previews with **Open in Cell**, which switches to the Cell tab on that column. |
| 7 | `balance_cents`. | Read-only (generated). |
| 8 | Click **+**, Shift+Enter. | "New row"; `id` shows *(Auto)*, `status` and `balance` *(Default)*, NULLs italic; required `name` and `country` are red. |
| 9 | Alt+Enter. | Switches to the **Cell** tab for the selected cell. Escape closes the panel from either tab. |
| 10 | Drag the panel's left edge. | Both tabs share the width. |
| 11 | Open `active_customers`. | Record fields are read-only. |

### 3.8 Foreign key navigation (T1.8)

| # | Steps | Expected |
|---|---|---|
| 1 | Open `orders`. Hold Ctrl (Cmd on macOS) over a `customer_id` cell. | The value underlines in the link colour and the pointer becomes a hand; after about 300 ms a hint shows `customers · id = …`, the customer's first values and the keys. Releasing Ctrl or moving off removes both. |
| 2 | Ctrl+Click the cell. | `customers` opens in its tab with WHERE `"id" = …`; the customer row is selected and briefly tinted; the footer ends "From orders … · customer_id = …". The click does not change the selection in `orders`. |
| 3 | Back in `orders`, select a `customer_id` cell and press Ctrl+B. Then the IDE's Back (Ctrl+Alt+Left). | The same `customers` tab is reused with the new key. Back returns to `orders`. |
| 4 | Select `customer_id` in three rows with different customers, right-click, **Go to customers · id in 3 values**. | `customers` filtered with IN; all three rows selected. |
| 5 | Open `customers`, select 1005, press Alt+F7. | A popup "Rows Referencing customers 1005" lists `orders.customer_id` with its row count; Enter opens `orders` filtered by `customer_id`, the rows selected. |
| 6 | In `orders`, click **+** and right-click the new row's `customer_id`. | **Go to customers (customer_id is NULL)** is disabled; **Find Rows Referencing** is disabled with a tooltip. |
| 7 | Stage an edit in `customers`, return to `orders` and Ctrl+Click a key. | `customers` comes forward with a warning banner: pending edits block the jump; nothing reloads. |
| 8 | Repeat 1-5 with a keymap that moves Go to Declaration and Find Usages. | The menu shows and the grid uses the keymap's keys. |

### 3.9 Selection aggregates (T1.9)

| # | Steps | Expected |
|---|---|---|
| 1 | Open `orders`, select one `total` cell, then drag over `total` in rows 1-5. | One cell: no readout. Five cells: "5 cells · Sum …" left of **Rows**, equal to the five values added up. |
| 2 | Click the readout. | A list above it shows Count 5, NULL Count, Distinct, Sum, Average, Min, Max with values; Sum is checked. |
| 3 | Choose **Average** with Enter. Select other cells, then open another table and select numbers. | The footer shows Average in every table until another is chosen. |
| 4 | Press Ctrl+Shift+C (Cmd+Shift+C) in the grid, paste into a text editor. | The plain value (no grouping comma); the readout briefly tints; the status says "Copied average …" and returns after about 2 s. The IDE's Copy Path does not run. |
| 5 | Open the list, move to Max, press Ctrl+Shift+C. | Max is copied; the footer keeps its aggregate. |
| 6 | Select `note` cells including a NULL (every fifth order). | Count includes the NULL; the footer falls back to Distinct; Sum and Average show "–" in the list. |
| 7 | Select `customers.created_at` (or any date column). | The footer shows Range earliest – latest; Min and Max in the list are dates. |
| 8 | Edit a selected `total`, keep it selected. | The sum includes the staged value; the pending-changes status stays on the left. |
| 9 | Drag across `id` and `total` rows 1-3. | Six cells; Sum adds both columns' numbers (as a spreadsheet does). |
| 10 | Select `total` in rows 1-4, then mark row 2 for deletion (**−**). | The readout drops to 3 cells and the sum leaves out row 2. |
| 11 | Select a single cell and press Ctrl+Shift+C. | No readout, so the IDE's Copy Path runs as usual. |

### 3.10 Column hide, reorder and pin (T1.10)

| # | Steps | Expected |
|---|---|---|
| 1 | Open `customers`, click **Columns** in the toolbar. | A list of every column with its type under **Scrolling**; typing "at" narrows it; Escape closes. |
| 2 | In the list, press Space on `notes` and `avatar`. | They strike through; the grid drops them; the button reads "Columns · 2 hidden"; the footer says "2 of N columns hidden". |
| 3 | Select a cell in `email`, press Ctrl+0 (Cmd+0). | `email` hides. With one column left, Hide Column is disabled and Ctrl+0 shows a warning. |
| 4 | Right-click the `name` header, **Pin Column**. Scroll right. | `name` moves left under **Pinned** and stays in place while the rest scroll, with a divider line; clicking and editing pinned cells works at any scroll position. |
| 5 | Drag the grip in the middle of the pinned edge two columns right, release. | A line, tint and "Pin 3 columns" label follow the drag; three columns are pinned. Dragging back to the start unpins all. |
| 6 | Drag a scrolling header left past the pinned edge. Drag a pinned header. | The column stops at the first scrolling slot; pinned headers do not drag. |
| 7 | In the list, Alt+Down on a column; resize a column in the grid. | The grid order and width follow. |
| 8 | Close and reopen the table, then restart the IDE. | Order, hidden, pinned and widths are restored. |
| 9 | Rename the table from the explorer. | The layout follows the new name. |
| 10 | Shift+Enter on a row with hidden columns. | Record lists shown fields in grid order, then hidden ones marked "hidden in grid". |
| 11 | Ctrl+F, type a value only in a hidden column, enable Matching rows only. | Rows are not matched by hidden columns. |
| 12 | **Columns**, **Reset Layout**. | Natural order and widths, nothing hidden or pinned; the button reads "Columns". |
| 13 | Repeat 2 and 4 in dark and at font scale 2.0. | Struck-through names, pin icons and the pinned divider stay legible. |

### 3.11 Value editors (T1.11)

Use a fixture table with a JSON column, an image BLOB, another BLOB (for example gzip), a multi-line TEXT value and a
LONGTEXT over 1 Mi characters.

| # | Steps | Expected |
|---|---|---|
| 1 | Inspect a JSON cell (Alt+Enter). | **JSON** view: indented, keys, strings, numbers and keywords coloured in the editor scheme's colours; summary "JSON · N characters". **Text** shows the stored text. |
| 2 | **Edit value**, delete a comma. | The next token is underlined; "Not valid JSON · line L, column C: expected , or }" appears. On a JSON column **Stage change** is disabled ("Fix it to stage."); on a text column it stays enabled with a warning. **Format** indents a valid draft. |
| 3 | Inspect an image BLOB. | **Image** fits the picture on a checkerboard; summary "PNG · W × H · size"; the grid shows "PNG · 5.5 KB". **Hex** switches; the choice holds for other rows of the column. |
| 4 | Inspect a non-image BLOB; resize the side panel. | **Hex**: offset, byte pairs and characters; 8 bytes a row in a narrow panel, 16 when wide. **Text** decodes UTF-8 with dots for control characters. |
| 5 | **Save to File** on the image, then on the LONGTEXT. | A save dialog named `<table>-<column>.png` / `.txt`; the file matches the database value in full, including the truncated LONGTEXT. |
| 6 | **Load from File** on a BLOB cell with an image under 2 MB, then with a larger file. | The first is staged ("Commit saves it") and previews as an image; the second shows a warning banner and stages nothing. |
| 7 | Repeat 1–3 in dark and at font scale 2.0. | Colours stay legible; the summary truncates instead of overlapping "Value". |

### 3.12 Actions and toolbar (T1.12)

| # | Steps | Expected |
|---|---|---|
| 1 | On a grid cell press Alt+Insert, then Revert All; press Ctrl+Y, then Ctrl+Alt+Z. | A row is added; the row is marked and Commit reads "Commit 1" in blue; the mark goes, Commit is plain and the footer shows the load summary again. |
| 2 | Edit a cell and press Ctrl+Enter before leaving it. | The value is committed and the page reloads. In the Cell tab Ctrl+Enter stages the draft and does not commit. |
| 3 | In WHERE press Ctrl+Y and Alt+Insert. | The grid does not change. |
| 4 | Press Ctrl+F5; on a table with several pages Ctrl+Alt+Down and Ctrl+Alt+Up. | The page reloads; the next and previous pages load. |
| 5 | Open Refresh, Export and More. | Refresh: Reload Page and the auto-refresh intervals with the current one checked. Export: three scopes with CSV, JSON and SQL. More: pages, Count Rows, Run SQL Script, View CREATE TABLE, Truncate Table. |
| 6 | Open the cell menu; hover Commit with a pending change. | Both show the keymap's shortcuts; the tooltip reads "Write 1 pending change to …". |
| 7 | In **Settings > Keymap** give Commit another shortcut. | The new key commits; the tooltip shows it; Ctrl+Enter no longer commits. |
| 8 | Narrow the editor. | The buttons that do not fit move into the toolbar's overflow; Commit stays. |

### 3.13 Cross-cutting

| # | Steps | Expected |
|---|---|---|
| 1 | Close the editor tab with staged changes, reopen the table. | The draft is restored (edits, new rows, delete marks); undo history starts empty. |
| 2 | Run a long reload (large page size on `orders`) and try to edit, paste, undo or filter while it loads. | Actions are disabled until the load finishes. |
| 3 | Use a screen reader or check accessible names (find bar, record fields, row numbers). | Each control has a name; no state is shown by colour alone (NULL, (Default), counts and banners have text). |
| 4 | Repeat 3.4 #6 and 3.6 #3 with a different keymap (e.g. macOS or Emacs). | Copy, Paste, Undo, Redo and the commands of 3.12 follow the keymap; Find and Alt+Up/Down keep their fixed keys. |

## 4. Reporting

For a failure, note the checklist number, IDE version, OS, theme, zoom and keymap, and attach the IDE log
(**Help > Show Log**) and a screenshot. Report through **Report to Lattice on GitHub** from the error dialog when
one appears, or [Issue reporting](../ISSUE.md). Screenshots can contain data: use only the fixture.
