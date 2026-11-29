# Table editor

Open a table or view from the explorer (double-click, or **Open** in its menu). The editor shows one page of rows,
a toolbar, the WHERE and ORDER BY fields, the grid with row numbers, and a footer with the row count and status.
Changes are staged in the grid until **Commit**; nothing is written to the database before that.

Shortcuts below use the default keymap. Undo, Redo, Copy and Paste follow the IDE keymap; the others are fixed.

## Reading rows

| Task | How |
|---|---|
| Filter | Type a condition in **WHERE** (no keyword) and press Enter or **Apply**. **Clear** empties both fields. |
| Sort | Click the arrow at a column header's trailing edge: ascending, descending, off. Alt+click adds the column as the next sort level (shown as a number). The header menu has Sort Ascending, Sort Descending, Add to Sort and Clear Sort. Sorting writes ORDER BY and reloads; it waits until pending edits are committed or reverted. |
| Page | **Rows** sets the page size (50–1000); the arrows move between pages. |
| Find on this page | Ctrl+F (Cmd+F on macOS) with the grid focused. Matches are highlighted and counted ("2 of 7 · this page"); Enter and Shift+Enter step through them and wrap. **Match case** and **Matching rows only** (hides other rows on the page; rows with staged changes stay visible) are in the bar. With no match, **Search all rows with WHERE** adds a LIKE search over the text columns to WHERE. Escape closes the bar. |
| Filter from a cell | Right-click a cell: **Filter: …** and **Exclude: …** name the exact condition they add to WHERE (ANDed with existing text). A NULL cell gives IS NULL / IS NOT NULL; Exclude keeps NULL rows of a nullable column. |
| Inspect a cell | Alt+Enter or **Inspect** opens the side panel's **Cell** tab: formatted and raw value, column details, editing. Click a column header to inspect the column. |
| See a whole row | Shift+Enter or **Show Record** opens the side panel's **Record** tab: every field of the selected row with its type and key, a field filter, and Alt+Up / Alt+Down for the previous and next record. Long, multi-line, binary and truncated values open in the Cell tab. |

## Editing

| Task | How |
|---|---|
| Edit a cell | Double-click or type; Enter stages the value. In the Record tab, Enter or leaving a field stages it; Escape restores it. |
| Select | Drag, Shift+click and Ctrl+click select ranges and cells; click or drag row numbers to select whole rows; Ctrl+A selects all. |
| NULL and defaults | **Set to NULL** and **Use database default** apply to every selected cell that allows them. DEFAULT applies to saved rows only where the column declares one. |
| New rows | **+** adds a row with its defaults. Required columns show as invalid until filled. |
| Delete rows | **−** or **Delete Rows** marks the selected rows: struck through on a red tint. Commit deletes them in the same transaction as the edits, after one confirmation naming them. |
| Undo and redo | Ctrl+Z / Ctrl+Shift+Z with the grid focused, or **Undo …** / **Redo …** in the cell menu, which name the step. **Undo To** (two or more steps) takes back several at once. One action is one step: an edit, Set NULL on a selection, a paste, Add Row, Delete Rows, Revert Selected. History clears on Commit, Revert and reload. Changed cells are selected and briefly tinted. |
| Revert | **Revert Selected** unstages the selection; **Revert** (toolbar) drops every staged change after a confirmation. |
| Commit | **Commit** applies edits, inserts and deletes in one transaction. Failures appear in a banner above the grid; the staged changes stay. |

## Copy and paste

| Task | How |
|---|---|
| Copy | Ctrl+C copies the selection as TSV without column names, as spreadsheets expect. |
| Copy As | Cell menu **Copy As**: TSV, CSV, Markdown Table, JSON, SQL INSERT, SQL UPDATE, and **Include Column Names** (remembered; SQL always names its columns). SQL UPDATE matches each row on its loaded primary key and is unavailable without a primary key or for new rows. Truncated values refuse to copy. |
| NULL in text | TSV and CSV write NULL as an empty field and an empty string as `""`; Markdown and SQL write NULL; JSON writes null. |
| Paste | Ctrl+V fills from the selection's top-left cell. One copied value fills every selected cell. Read-only cells, clipboard rows past the page and fields past the last column are skipped and counted in the footer. An unquoted empty field pastes as NULL where the column allows it. |
| Paste as New Rows | Ctrl+Shift+V in the grid (it replaces the IDE's Paste from History there) adds one staged row per clipboard row. |
| Clipboard formats | Tab-separated text is a table; two or more lines of CSV with the same field count are a table; anything else is one value per line. |

Pasted, undone and redone cells take a short accent tint (22%, held 200 ms, faded over 400 ms).

## Errors and status

Routine failures (load, filter, commit, export, refused copy) appear once, in a banner above the grid with the
first line of the driver's message and any recovery actions. The footer adds only a consequence the banner does not
state, such as "Pending edits kept". Invalid cells are counted in the footer and described below it.

## Limits

- Find searches only the loaded page; use WHERE (or the find bar's link) to search the whole table.
- Views and tables without a primary key are read-only for edits that need a row identity.
- Keyboard shortcuts for Paste as New Rows, Find, Record, and Alt+Up / Alt+Down are fixed; Undo, Redo, Copy and Paste follow the keymap.
