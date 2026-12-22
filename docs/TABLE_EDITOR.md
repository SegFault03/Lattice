# Table editor

Open a table or view from the explorer (double-click, or **Open** in its menu). The editor shows one page of rows,
a toolbar, the WHERE and ORDER BY fields, the grid with row numbers, and a footer with the row count and status.
Changes are staged in the grid until **Commit**; nothing is written to the database before that.

## Toolbar and shortcuts

The left of the toolbar changes data: **Refresh** (its menu reloads the page or sets auto-refresh, from every 10 seconds
to every minute; it pauses while changes are pending), **Add Row**, **Delete Rows**, **Commit** and **Revert All**.
Commit turns blue and counts the pending changes ("Commit 4") when it can run. The right changes the view: **Columns**,
**Export**, **Open Console**, **Inspect** and **More** (pages, Count Rows, Run SQL Script, View CREATE TABLE, Truncate Table).

Every command is an IDE action: change its shortcut in **Settings | Keymap** under **Plugins | Lattice**, or run it from
Find Action. The toolbar's tooltips and the menus show the shortcut in use.

| Command | Default | macOS |
|---|---|---|
| Commit | Ctrl+Enter | Cmd+Enter |
| Add Row | Alt+Insert | Cmd+N |
| Delete Rows | Ctrl+Y | Cmd+Backspace |
| Revert Selected | Ctrl+Alt+Z | Cmd+Alt+Z |
| Reload Page | Ctrl+F5 | Cmd+R |
| Previous Page, Next Page | Ctrl+Alt+Up, Ctrl+Alt+Down | Cmd+Alt+Up, Cmd+Alt+Down |
| Paste as New Rows | Ctrl+Shift+V | Cmd+Shift+V |
| Columns | Ctrl+F12 | Cmd+F12 |
| Hide Column | Ctrl+0 | Cmd+0 |
| Inspect | Alt+Enter | Alt+Enter |
| Show Record | Shift+Enter | Shift+Enter |
| Copy Aggregate | Ctrl+Shift+C | Cmd+Shift+C |

Revert All, Set to NULL, Use Database Default, Export, Open Console, Count Rows, Run SQL Script, View CREATE TABLE and
Truncate Table have no default shortcut. The IDE uses most of these keys elsewhere; in a table editor Lattice's command
runs. Shortcuts that change rows need the focus in the grid, so the keys keep their usual meaning in WHERE and ORDER BY.
Commit also works while a cell is being edited; in the **Cell** tab Ctrl+Enter stages the open draft instead.

## Reading rows

| Task | How |
|---|---|
| Filter | Type a condition in **WHERE** (no keyword) and press Enter or **Apply**. **Clear** empties both fields. |
| Sort | Click the arrow at a column header's trailing edge: ascending, descending, off. Alt+click adds the column as the next sort level (shown as a number). The header menu has Sort Ascending, Sort Descending, Add to Sort and Clear Sort. Sorting writes ORDER BY and reloads; it waits until pending edits are committed or reverted. |
| Page | **Rows** sets the page size (50–1000); the arrows, or Ctrl+Alt+Up / Ctrl+Alt+Down, move between pages. |
| Find on this page | Ctrl+F (Cmd+F on macOS) with the grid focused. Matches are highlighted and counted ("2 of 7 · this page"); Enter and Shift+Enter step through them and wrap. **Match case** and **Matching rows only** (hides other rows on the page; rows with staged changes stay visible) are in the bar. With no match, **Search all rows with WHERE** adds a LIKE search over the text columns to WHERE. Escape closes the bar. |
| Filter from a cell | Right-click a cell: **Filter: …** and **Exclude: …** name the exact condition they add to WHERE (ANDed with existing text). A NULL cell gives IS NULL / IS NOT NULL; Exclude keeps NULL rows of a nullable column. |
| Inspect a cell | Alt+Enter or **Inspect** opens the side panel's **Cell** tab: formatted and raw value, column details, editing. Click a column header to inspect the column. |
| Read JSON, binary and long text | The Cell tab picks its views from the value: JSON shows **JSON** (indented and coloured) or **Text**; an image (PNG, JPEG, GIF, BMP) shows **Image** (fitted on a checkerboard, at most 2x) or **Hex**; other bytes show **Hex** (offset, byte pairs and their characters, 8 or 16 bytes a row by panel width, first 64 KB) or **Text** (UTF-8, control characters as dots). The choice is remembered per column while it applies. The summary names the kind and size ("PNG · 160 × 160 · 5.5 KB", "JSON · 346 characters", "4,907 characters · 72 lines"). The grid shows known binary formats as "PNG · 5.5 KB" and other bytes as hex. The soft-wrap toggle (the IDE editor's icon, filled while on) wraps text views. |
| Go to the referenced row | On a foreign key cell: Ctrl+Click (Cmd+Click on macOS), the keymap's Go to Declaration (Ctrl+B), or **Go to customers · id = 1005** in the cell menu. The referenced table opens in its tab (an open tab is reused) filtered by the key in WHERE; the row arrives selected with the accent tint, and the footer names the row it came from. Several selected keys in one column filter with IN. The IDE's Back returns. Holding Ctrl (Cmd) over a key underlines it and, after a moment, previews the target row's first values. |
| Find rows referencing a row | The keymap's Find Usages (Alt+F7) or **Find Rows Referencing …** in the cell menu lists every single-column foreign key that points at the table, with the number of rows that reference the selected row; Enter opens that table filtered by the key. |
| Summarise a selection | With two or more cells selected, the footer shows the cell count and one aggregate ("12 cells · Sum 2,239.08"). Click it for Count, NULL Count, Distinct, Sum, Average, Min and Max with their values; choosing one (click or Enter) shows it in the footer for every table. Ctrl+Shift+C (Cmd+Shift+C on macOS) in the grid copies the footer's aggregate, and in the list copies the highlighted one, without grouping separators; it replaces the IDE's Copy Path only while the readout is showing. Aggregates follow SQL: NULLs are counted apart and skipped; Sum and Average use numeric cells; Min and Max use numbers, or dates when there are no numbers (dates are ignored when numbers are selected too; the footer then shows the range); text gets Distinct, which compares numbers by value (42 and 42.00 are one). NaN and infinite floating-point values count as cells and distinct values but not as numbers. Dates and date-times compare on one timeline (a date is its midnight); a selection that mixes them with times of day or zoned timestamps has no Min or Max. Long fractions show at most 10 places, and values past 40 integer digits or smaller than 1e-10 in scientific notation; whole numbers such as large keys and BIGINT sums stay exact. They cover the visible selected cells on the page as shown, staged edits included, and leave out rows marked for deletion. Selecting whole rows also counts them in the status ("3 rows selected"). |
| Hide, reorder and pin columns | **Columns** in the toolbar, or Ctrl+F12 (Cmd+F12 on macOS) with the grid focused, opens a list of every column with its type, in grid order under **Pinned** and **Scrolling**. Type to find a column; Space or the checkbox shows or hides it (hidden columns are struck through); Alt+Up / Alt+Down moves it; the pin icon pins or unpins it. **Reset Layout** restores the table's natural order, widths and no pins. In the grid, Ctrl+0 (Cmd+0) hides the selected columns, and the header menu has **Hide Column**, **Pin Column** / **Unpin Column**, **Show All Columns** and **Columns…**. Drag a header to reorder; pinned columns stay left of the others and do not scroll horizontally. Drag the grip in the middle of the pinned edge (the header's left edge when none is pinned) to pin or unpin several columns at once; at least one column always stays shown and at least 160 px stays scrolling. A shown column arrives with the accent tint and scrolls into view. The footer reads "3 of 14 columns hidden" while any are hidden, and the toolbar button's tooltip counts them. The layout (order, hidden, pinned, widths) is remembered per table in the project's workspace and follows a table rename; the Record tab lists hidden fields last, marked "hidden in grid", and Matching rows only searches shown columns. |
| See a whole row | Shift+Enter or **Show Record** opens the side panel's **Record** tab: every field of the selected row with its type and key, a field filter, and Alt+Up / Alt+Down for the previous and next record. Long, multi-line, binary and truncated values open in the Cell tab. |

## Editing

| Task | How |
|---|---|
| Edit a cell | Double-click or type; Enter stages the value. In the Record tab, Enter or leaving a field stages it; Escape restores it. |
| Edit JSON | In the Cell tab, editing a value shown as JSON starts from its indented text. Strings, keys, numbers and keywords are coloured, and the first syntax error is underlined with its line, column and what was expected. A JSON or JSONB column refuses **Stage change** until the text parses; a text column only warns. **Format** indents the draft. |
| Files | **Save to File** (Cell tab) writes the whole value; a truncated value is read again from the database by primary key. **Load from File** stages a file's bytes into a binary cell (up to 2 MB); Commit saves it. |
| Select | Drag, Shift+click and Ctrl+click select ranges and cells; click or drag row numbers to select whole rows; Ctrl+A selects all. |
| NULL and defaults | **Set to NULL** and **Use database default** apply to every selected cell that allows them. DEFAULT applies to saved rows only where the column declares one. |
| New rows | **+** (Alt+Insert) adds a row with its defaults. Required columns show as invalid until filled. |
| Delete rows | **−** or **Delete Rows** (Ctrl+Y) marks the selected rows: struck through on a red tint. Commit deletes them in the same transaction as the edits, after one confirmation naming them. |
| Undo and redo | Ctrl+Z / Ctrl+Shift+Z with the grid focused, or **Undo …** / **Redo …** in the cell menu, which name the step. **Undo To** (two or more steps) takes back several at once. One action is one step: an edit, Set NULL on a selection, a paste, Add Row, Delete Rows, Revert Selected. History clears on Commit, Revert and reload. Changed cells are selected and briefly tinted. |
| Revert | **Revert Selected** (Ctrl+Alt+Z) unstages the selection; **Revert All** (toolbar) drops every staged change and reloads the page. |
| Commit | **Commit** (Ctrl+Enter) applies edits, inserts and deletes in one transaction. Failures appear in a banner above the grid; the staged changes stay. |

## Copy and paste

| Task | How |
|---|---|
| Copy | Ctrl+C copies the selection as TSV without column names, as spreadsheets expect. |
| Copy As | Cell menu **Copy As**: TSV, CSV, Markdown Table, JSON, SQL INSERT, SQL UPDATE, and **Include Column Names** (remembered; SQL always names its columns). SQL UPDATE matches each row on its loaded primary key and is unavailable without a primary key or for new rows. Truncated values refuse to copy. |
| NULL in text | TSV and CSV write NULL as an empty field and an empty string as `""`; Markdown and SQL write NULL; JSON writes null. |
| Paste | Ctrl+V fills from the selection's top-left cell. One copied value fills every selected cell. Read-only cells, clipboard rows past the page and fields past the last column are skipped and counted in the footer. An unquoted empty field pastes as NULL where the column allows it. |
| Paste as New Rows | Ctrl+Shift+V in the grid (it replaces the IDE's Paste from History there) adds one staged row per clipboard row. |
| Clipboard formats | Tab-separated text is a table; two or more lines of CSV with the same field count are a table; anything else is one value per line. |

Pasted, undone and redone cells, and rows reached through a foreign key, take a short accent tint (22%, held 200 ms, faded over 400 ms).

## Errors and status

Routine failures (load, filter, commit, export, refused copy) appear once, in a banner above the grid with the
first line of the driver's message and any recovery actions. The footer adds only a consequence the banner does not
state, such as "Pending edits kept". Invalid cells are counted in the footer and described below it.

## Limits

- Selection aggregates cover only the loaded page.
- Values over 2 MiB or 1 Mi characters load as a read-only preview; save them to a file to see all of them. JSON colouring and Format stop past 200,000 characters, and the hex view at 64 KB. Binary values are edited as `0x` hex text or loaded from a file.
- Column layouts are kept per project and table, not shared between projects or synced; Copy and Copy As copy the shown columns in grid order.
- Find searches only the loaded page; use WHERE (or the find bar's link) to search the whole table.
- Views and tables without a primary key are read-only for edits that need a row identity.
- The shortcuts for Find (Ctrl+F) and Alt+Up / Alt+Down in the Record tab and the Columns popup are fixed; all others follow the keymap.
- Go to and Find Rows Referencing follow single-column foreign keys. A column of a composite key goes to the rows matching that column only, and Find Rows Referencing leaves composite keys out.
- A NULL key has nothing to go to (the menu says so); a key whose row no longer exists opens the table empty with a banner naming the dangling row and a link back. Pending edits in the target tab block the jump, as they block a reload.
