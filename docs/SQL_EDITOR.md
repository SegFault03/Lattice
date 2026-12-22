# SQL editor support

Lattice edits SQL in your own project, not only in its console. Today that means dialect-aware syntax highlighting, code completion, hover details, formatting, local validation, and sending, explaining or dry-running a statement, in `.sql` files and in SQL strings of Java and Kotlin code.

## What you get

`.sql` files are highlighted for the database dialect of the connection you choose. The same text is colored differently where the dialects differ:

| Dialect | Differences handled |
|---|---|
| MySQL | `#` and `-- ` comments (`--` needs a following space), backtick identifiers, double-quoted strings, backslash escapes, `@variables`, `/*! ... */` |
| PostgreSQL | Double-quoted identifiers, `$$ ... $$` and `$tag$ ... $tag$` strings, `E'...'` escape strings, `::` casts, `$1` parameters, nested `/* */` comments |
| HSQLDB | Standard quoting and comments |
| H2 | `//` line comments and `$$ ... $$` strings, otherwise standard |
| Generic SQL | Standard quoting and `--` comments; used when no connection applies |

Keywords, built-in functions and data types are colored from per-dialect word lists, so `RETURNING` is a keyword for PostgreSQL but an ordinary name for MySQL. A function name is colored as a function only when a call parenthesis follows it. A data type is colored as a type and a function call as a function even where the dialect also lists the word as a keyword (`BINARY`, `LEFT(...)`), except for words that are syntax first (`SET`, `IDENTITY`, `IN (`, `EXISTS (`, `VALUES (`...). Types and functions inherit colors of their own, so they show next to keywords in any color scheme. Parameters (`?`, `:name`, `$1`, `@name`) have their own color.

## Completion

Completion works in `.sql` files, follows the file's dialect, and needs no shortcut while you type a word, after a dot, after a clause word that expects a table or column (`FROM`, `JOIN`, `ON`, `WHERE`, `SET`, `ORDER BY`...), and after the `(` or `,` of an `INSERT` column list, a `SET` list or an `ORDER BY` list. `Ctrl+Space` opens it anywhere else. Comments before or inside a statement do not change what is suggested.

| Where the caret is | Suggestions |
|---|---|
| Start of a statement | `SELECT`, `INSERT INTO`, `UPDATE`, `DELETE FROM`, `CREATE TABLE`... plus the dialect's own (`SHOW` and `USE` for MySQL, `COPY` for PostgreSQL, `MERGE INTO` for H2 and HSQLDB) |
| After `FROM`, `JOIN`, `UPDATE`, `INSERT INTO`, `DROP TABLE` | Tables and views of the default schema, and the other schemas (partitioned and foreign tables count as tables, materialized views as views) |
| After `FROM`, when the select list names columns | The same, with the tables and views of the default schema that hold the most of those columns first and the columns each holds after the name: after `SELECT total, customer_id FROM`, `orders has total, customer_id` |
| After `schema.` | That schema's tables |
| Select list, `WHERE`, `HAVING`, `ORDER BY`, `GROUP BY` | Columns of the tables in the statement, aliases, functions, and keywords where the word before the caret ends an expression (`IS NULL`, `ASC`, `GROUP BY`...) |
| Select list of a statement that names no table yet | Every column of the default schema, once per name, with the tables that hold it after the name (`id customers, orders, order_items`); choosing one inserts the name alone |
| After `alias.` or `table.` | That table's columns |
| After `JOIN`, with tables already in the statement | Every table joined to one of them by a foreign key, in either direction, first and written out with an alias and its condition: after `FROM orders o JOIN`, `customers c ON c.id = o.customer_id` and `order_items oi ON oi.order_id = o.id`. The alias is the initials of the table's words (`order_items` gives `oi`), numbered when that name is taken (`c2`) or a keyword. Plain tables follow |
| `ON` after a `JOIN` | The foreign key equality between the joined table and an earlier one, such as `o.customer_id = c.id`, first |
| `INSERT INTO t (`, `UPDATE t SET` | The table's columns, minus the ones already listed |
| After `::` or `CAST(x AS` | The dialect's data types |
| After a table | `WHERE`, joins, `GROUP BY`, `ORDER BY`, and the dialect's row limit: `LIMIT` for MySQL, PostgreSQL, H2 and HSQLDB; `FETCH FIRST` for every dialect but MySQL |

Details:

- Tables, views and columns have the explorer's icons (a view differs from a table; a primary key column shows a key and a foreign key column the foreign key mark). A column's type is prefixed with `PK` or `FK`, and the table is named after the column only where the qualifier does not already say it: after `alias.` the list shows no table.
- Tables resolve through aliases, schema-qualified names and subqueries: a subquery sees its own tables and the enclosing query's. A column that exists in several tables of the statement is inserted as `alias.column`.
- Names are quoted only when the dialect needs it: PostgreSQL folds unquoted names to lower case and H2 and HSQLDB to upper case, so a name stored in another case is inserted quoted there; MySQL keeps case as written. If you already typed an opening quote, the suggestion closes it.
- Keywords follow your case: type `sel` and get `select`, type `SEL` and get `SELECT`. Functions follow the same case and insert their parentheses.
- Nothing is suggested inside comments and string literals.
- Names come from the metadata cache. The first completion for a connection reads its default schema in the background (columns for up to 300 tables) and the popup says so; the next popup includes the result. Completion never connects on its own to a connection nobody used, and a DDL change run in the console refreshes only the affected table.
- Without a connection that applies, keywords, functions and types are still offered.
- A MySQL connection whose URL names no database has no default schema. Lattice then reads every user database (all but `information_schema`, `mysql`, `performance_schema` and `sys`; columns for up to 300 tables per database and 1,000 in all). An unqualified table name resolves when exactly one database holds it, completion inserts tables as `database.table`, and `USE database;` makes the statements after it resolve in that database.

## Brackets and quotes

In `.sql` files, the SQL console and SQL strings, `(` and `[` are matched with their closing bracket: the pair at the caret is highlighted, `Ctrl+Shift+M` (`Ctrl+M` on macOS) jumps between the two, and typing an opening bracket adds the closing one. Brackets inside string literals, comments and quoted names are ignored. In a `.sql` file, typing an opening quote adds the closing one, and typing the closing quote moves over it. **Settings | Editor | General | Smart Keys** turns the automatic pairs off.

## Formatting

**Code | Reformat Code** (`Ctrl+Alt+L`, `Cmd+Option+L` on macOS) lays out a `.sql` file or the console's text. In a Java or Kotlin string the same keys, or **Format SQL** in the **Lattice SQL** menu, format the SQL of that string; with the caret anywhere else they reformat the file as usual and leave its SQL alone.

```sql
SELECT o.id, o.total, c.name
FROM orders o
JOIN customers c ON c.id = o.customer_id
WHERE o.status = 'paid'
    AND o.placed_at >= DATE '2026-10-01'
    AND o.total BETWEEN 100 AND 500
ORDER BY o.placed_at DESC;
```

Each clause starts a line, joins line up with `FROM`, and a list or condition that does not fit the line width opens to one item per line (long lists of values fill their lines). The options are under **Settings | Editor | Code Style | Lattice SQL**, with a live preview, and are saved with the project's code style:

| Option | Default | What it does |
|---|---|---|
| **Keyword case** | Upper | Upper, lower, or as written. A word that may also be a name (`date`, `comment`, `key`...) keeps its case where it could be one |
| **Indent** | 4 | Columns per level |
| **Line width** | 80 | Where lists and conditions open |
| **Keep line breaks** | Off | Keeps every line break as you wrote it and changes only spacing, indentation and keyword case |
| **Keep one-line statements that fit** | On | A statement written on one line stays there while it fits the line width |

- Only whitespace and the case of keywords change. The result is read again, and a statement whose words, names, values or comments would differ is left as written.
- Statements with unbalanced brackets or `${...}` and `{{...}}` templates are left as written, as is everything from a stored routine or a `DELIMITER` line to the end of the file.
- With a selection, the statements it touches are formatted as a whole.
- Java text blocks and Kotlin raw strings are laid out over lines at the string's own indentation. One-line strings and strings joined with `+` stay on their lines; only spacing and keyword case change, and the parts known only at run time are not touched.

## Schema colors

Once the file's connection has its schema cached, names the schema knows are colored by what they are, on top of the syntax colors:

| Name | Look (periwinkle, the default) |
|---|---|
| Table | periwinkle, bold |
| View | lighter periwinkle, bold italic |
| Table alias, and the alias in `o.id` | light periwinkle |
| Primary key column | gold, bold |
| Foreign key column | purple, bold |
| Any other column | by the kind of value it holds: numbers blue, text green, dates and times orange, booleans teal, binary pink, JSON, enums and the like tan |

Tables, views and aliases come in four families, chosen under **Settings | Tools | Lattice SQL Editor | Schema name colors**, with the families listed on the left and the same SQL shown on a light and on a dark editor on the right (the defaults of the family; colors you have set in the color scheme are not shown): **Coral**, **Periwinkle** (the default), **Lime**, and **Neutral**, which uses the editor's text color (bold for tables and views, faded for aliases) and so follows any theme. Columns look the same in every family. A column that is both a primary key and a foreign key shows as a primary key. Names the schema does not know (a typo, an expression alias, a derived table) and files with no connection keep the syntax colors. The colors are the same everywhere SQL is shown: `.sql` files, SQL in Java and Kotlin strings and its cards, the SQL console and the WHERE and ORDER BY fields, the Generated SQL, Create table and Alter table previews, the parameter card, and the hover cards. They are read from the cached schema only (a dialog opened before the schema is cached shows the syntax colors alone), and follow the editor color scheme: each family's colors are keys under **Settings | Editor | Color Scheme | Lattice SQL | Schema names**, with defaults that are lighter on a dark scheme and deeper on a light one. The hover cards use the same colors. They turn off with **Syntax highlighting** in the SQL editor settings, and files over 300,000 characters keep the syntax colors only.

## Hover details

Hover over a name in a `.sql` file (or press `Ctrl+Q`, `F1` on macOS) to see what the file's connection knows about it. The popup's location bar names the connection and its database type (`shop-mysql · MySQL`) with the type's icon; the card itself does not repeat it.

| Over | Card |
|---|---|
| A table or view | Comment, the columns as an aligned table of name and type with the flags `PK`, `FK` and `not null`, foreign keys (`column → target`, the target a link), the columns that reference it (`column ← table.column`, naming which column of this table is pointed at), and **Open in Lattice** to open its data editor |
| A column, bare or after `alias.`, `table.` or `schema.table.` | Type, comment, nullability (`nullable` or `not null`), default, primary or foreign key (the target is a link), auto increment or generated |
| An alias | The table it stands for, as a link, then the table's card: comment, columns, keys and what references it |
| A schema | Its tables, as links |

Cards are colored to be read at a glance, with the same colors as [Schema colors](#schema-colors): primary key columns and their `PK` flag are gold, foreign key columns and `FK` purple, and each type has the color of what it holds (numbers blue, text green, dates and times orange, booleans teal, binary pink, JSON, enums and the like tan). The palette is lighter on a dark editor color scheme and deeper on a light one. Links in a card open the card of the target. Names resolve the way completion resolves them: through aliases, schema-qualified names, `UPDATE ... SET` and `INSERT` column lists, ignoring case, and with quoted names unquoted. Keywords, unknown names and derived-table aliases show nothing, as does a file with no connection or a connection whose schema has not been read yet; hovering starts that read, so the card appears on the next hover. The cards read the metadata cache and never contact the database.

## SQL in Lattice's own editors

The SQL that Lattice itself shows follows the same support as a `.sql` file, for the dialect of the connection it belongs to, with the colors of the editor color scheme (Settings | Editor | Color Scheme | Lattice SQL):

| Where | What it has |
|---|---|
| **SQL console** | Highlighting, completion, hover, [Reformat Code](#formatting) and the checks of [Validation](#validation), against the connection and the database chosen in the console's picker; the findings are underlined as in a file and shown on hover. See [Running statements in the console](#running-statements-in-the-console) |
| **WHERE and ORDER BY fields** of the table editor | Highlighting and completion. The field holds the end of `select * from <table> where ...` (or `order by ...`), so it completes the table's columns, functions and keywords; `Enter` applies the filter unless the completion popup is open |
| **Create and Alter table preview**, **Generated SQL**, **parameter card** | Highlighting only, as these are generated and read-only |

The console and the filter fields are IDE editors only inside a project and while **Enable Lattice SQL editor support** is on; otherwise they are plain text fields as before. Their findings come from the same cached schema as a file's and are not inspections, so they cannot be silenced with `-- noinspection`; **Validation** in the settings turns them off with the rest. Console history and templates are not colored.

## Running statements

Right-click in a `.sql` file or in a SQL string of Java or Kotlin code and open **Lattice SQL**, or press `Alt+Enter` on the statement:

| Action | What it does |
|---|---|
| **Run** | Runs a query (`SELECT`, or a `WITH` that only reads) in the Lattice console of the file's connection and schema, with parameter values written in, and shows its results there. The console's text is replaced by the query. Other statements are refused |
| **Send to Console** | Puts the statement, as written, in the Lattice console of the file's connection and schema, replacing the console's text. Parameters are left as they are; the console asks for their values when you run it there. It does not run it |
| **Explain Statement** | Shows the database's execution plan in a **Dry Run** tab. The statement is not executed |
| **Run and Roll Back** | Runs an `INSERT`, `UPDATE`, `DELETE` or `MERGE` (and MySQL `REPLACE`) in a transaction, reports the rows it affects, and always rolls it back |
| **Format SQL** | In a Java or Kotlin string only: lays out its SQL, see [Formatting](#formatting). Needs no connection |

The actions work on the selection if there is one, otherwise on the statement around the caret. In a Java or Kotlin string they work on the whole string. Except for Format SQL, they need a file bound to a connection (see [Choosing a connection](#choosing-a-connection)).

| Action | Windows, Linux | macOS |
|---|---|---|
| **Run** | `Ctrl+Enter` | `Cmd+Enter` |
| **Run and Roll Back** | `Ctrl+Alt+Shift+Enter` | `Cmd+Option+Shift+Enter` |
| **Explain Statement** | `Ctrl+Alt+Shift+X` | `Cmd+Option+Shift+X` |
| **Send to Console** | `Ctrl+Alt+Shift+G` | `Cmd+Option+Shift+G` |

The shortcuts work only with the caret in SQL that Lattice handles and that has a connection. Anywhere else the keys do what the IDE assigns them; `Ctrl+Enter` still splits the line in Java code. Search for them by name under Settings | Keymap to change them.

### SQL cards

Each statement of a `.sql` file, and the SQL of each Java or Kotlin string, sits on a card: a rounded background that hugs the SQL text. A string built by concatenation or templates is one card. Rest the mouse on a card, or put the caret in it, and a toolbar appears above its top-right corner:

| Button | What it does |
|---|---|
| **No connection** | Shown only while the file has no connection; chooses one |
| **Run** | On a query card: runs the query in the console straight away |
| **Run and Roll Back** | On any other card: as above, on the card's statement |
| **Send to Console** | As above, on the card's SQL |
| **Copy SQL** | Copies the SQL as plain text: quotes, escapes and concatenation removed, `?` for the parts built at run time |
| **More** | **Explain Statement** and **SQL Connection for This File...** |

The toolbar acts on the card it is shown above, not on the statement at the caret. It stays pinned while the caret is in the card: clicking inside the card, typing and scrolling keep it, and it follows the card as the text changes and the editor scrolls (it hides only while the card is entirely out of view). For a moment after an edit, while the card is read again, the buttons work on the statement at the caret and **Copy SQL** waits, so nothing acts on SQL that has changed. It follows the caret to the next card, and a card under the mouse takes it from the caret's card while the mouse rests there. A toolbar that is only there because the mouse rests on a card (the caret is elsewhere) hides when you type or scroll. It goes away when the caret leaves the card and the mouse is not on one, and when the editor loses focus. After you use a button it closes and stays closed until the caret leaves the card and comes back, the editor regains focus, or the mouse rests on the card again. A query card (`SELECT`, or a `WITH` that only reads) shows **Run**; every other card shows **Run and Roll Back** in its place. A button that does not suit the card stays visible but disabled, and its tooltip says why: Run and Roll Back on DDL, Explain on DDL, either on a string holding more than one statement ("Select a single statement"), and every action except Copy SQL while the file has no connection.

Cards are not shown in Lattice's own SQL editors, in viewers and diffs, or in files too large to analyse. A card is drawn over the IDE's injected-language background and the caret-row highlight, and the selection is drawn over the card.

### Parameters

`?`, `:name` and `$1` are parameters. MySQL `@name` is a session variable and is left alone. In a `.sql` file for PostgreSQL, `?`, `?|` and `?&` are jsonb operators; in a Java or Kotlin string `?` is a JDBC parameter for every database. The parts of a string that are only known at run time (`"... where id = " + id`) become positional parameters. A statement that mixes positional and named parameters is refused.

Before a statement with parameters is run or explained, its card lifts into a focused card of its own over the editor, with the SQL where the card's SQL was and a field in the place of each parameter. Code around the card does not move. A statement without a card (cards turned off) gets the same card over its first line. What you type replaces the parameter exactly as typed: nothing is quoted, escaped or converted, so write `'Ace%'` with its quotes for text and `42` without them for a number. No type is guessed, and nothing is said about what a field expects. A field has a fixed width while it is empty or short and grows with its value. The buttons are under the SQL, at the left. Every occurrence of a repeated `:name` is the same value. **Enter** runs; **Esc**, a click elsewhere or switching to another editor tab cancels. Values are remembered per file and parameter in the project's workspace file (`.idea/workspace.xml`), never in shared project files, and fill the fields the next time.

Run, Explain and Run and Roll Back run the SQL with the values written in; nothing is bound.

### Running statements in the console

| Action | Windows, Linux | macOS | What it runs |
|---|---|---|---|
| **Run** | `Ctrl+Enter` | `Cmd+Enter` | The selection if there is one (the button then reads **Run Selection**), otherwise the statement at the caret |
| **Run All** | `Ctrl+Shift+Enter` | `Cmd+Shift+Enter` | Every statement, in order |
| Run icon in the gutter | | | The statement that starts on that line; the first one, when there are several |

When the console holds several statements, a frame marks the one **Run** takes. With the caret between two statements that is the one above; before the first, it is the first. There is no frame around a single statement or while text is selected.

Statements are sent one at a time on the console's own session, so a `SET` or `USE` in one applies to the ones after it in the same run. A run stops at the first statement that fails or when you press **Stop**: the statements before it keep their effect and the ones after it are not run. After a failure in a run of several, the caret goes to the statement that failed. The [results](#results) show what each one did. While a statement runs, a spinner takes the place of its gutter icon; once it has run, it is tinted for a moment.

The body of a stored routine (`CREATE FUNCTION`, `PROCEDURE`, `TRIGGER` or `EVENT` with `BEGIN ... END`) is one statement, with or without MySQL's `DELIMITER` lines. In the plain text field used without SQL editor support, the shortcuts work the same, without frame and icons.

#### Results

Every statement that returns rows gets a tab of its own, named after the comment right above it, else its main table, with the number of rows (`orders (100+)` when **Max rows** cut it short). The first result opens as soon as it is there.

- After a run of several statements, **Summary** lists each one with its line, what came of it and how long it took. When one fails, Summary opens on it with the whole message, and marks the ones after it **Not run**. Click a line, or press **Enter** on it, to open its result or go to its statement.
- One statement that returns no rows, fails or is stopped shows its message in **Messages**.
- Choosing a tab moves the caret to its statement and tints it. Moving the caret into a statement of the last run opens its tab, or its line in Summary when it returned no rows. This also works after you edit other parts of the text; a statement that has itself changed has no result to open until it runs again. Typing and selecting text do not switch tabs.
- Results are read-only. **Ctrl+F** finds in one, and the cell menu copies as TSV, CSV, Markdown, JSON or SQL INSERT.

A new run replaces the results, except when a single statement fails or is stopped: the last ones then stay beside the message, marked with the time they ran. **Pin** keeps a result until you unpin or close it, or close the console. A tab's menu (right-click, or **Shift+F10** on the tab) also has **Rename…**, **Go to Statement**, **Close** and **Close Others**, which leaves pinned results open.

**Compare With…** puts two results in one grid: rows are marked **Changed**, **Added** or **Removed**, and a changed cell reads `old to new`. Rows are matched by the primary key when both results have the same one, else by the first column whose values do not repeat; **Rows matched by** chooses another. Clear **Only differences** to see every row. To see what a change did, pin a result, run the query again and compare the two.

#### Parameters in the console

The console asks the same way: running text with `?`, `:name` or `$1` opens the card over the query, and **Enter** runs it with the values written in. The console's text and its history keep the query as written, so running it again asks again.

- The card asks only about what is about to run. When several statements run at once, it shows only those with parameters, and the whole text runs. A `:name` or `$1` is one value throughout; each `?` is its own.
- In PostgreSQL a `?` after a value is the jsonb operator (`data ? 'key'`) and a `?` anywhere else (`id = ?`) is a parameter.
- A statement that mixes positional and named parameters is not run, and a banner over the results says so.
- Values are remembered per connection, in the project's workspace file.

#### UPDATE or DELETE without WHERE

The console does not run an `UPDATE` or `DELETE` that has no `WHERE` straight away. Only the statements about to run are checked. A banner over the results names the table, and the line when the console holds several statements, and the footer shows **Not run**. **Run Anyway** runs the text (asking for parameter values first, if it has any); changing the query or the database removes the banner. Running the same text again warns again.

- `WHERE TRUE`, `LIMIT` and `FETCH FIRST` count as bounds, so writing `WHERE TRUE` says every row is meant.
- Statements inside a `WITH` and under `EXPLAIN ANALYZE` are checked too. A plain `EXPLAIN`, `FOR UPDATE`, `ON DELETE CASCADE`, upserts and `MERGE` are not warned about.
- When the text defines a stored routine, the routine and anything after it are not checked.

### Dry Run tab

Each connection has one **Dry Run** tab, reused by every run. Its header names the connection, schema, statement kind and the values used; **Copy**, **Re-run** (same statement and values) and **Send to Console** act on the shown run. One dry run per connection runs at a time.

| Database | Explain sends |
|---|---|
| MySQL | `EXPLAIN FORMAT=TREE` from 8.0.16, `EXPLAIN` before |
| PostgreSQL | `EXPLAIN (FORMAT TEXT, VERBOSE)` |
| H2 | `EXPLAIN` |
| HSQLDB | `EXPLAIN PLAN FOR` |

`EXPLAIN ANALYZE` is never sent. Explain accepts queries and the statements Run and Roll Back accepts. When a database does not accept bound parameters in its explain statement (HSQLDB), the plan is computed with the values written into the SQL and the tab says so.

Dry runs use a connection of their own, opened for the run and closed after it, so the console and any transaction open in it are never touched.

### Run and Roll Back

Before connecting, Run and Roll Back refuses anything that could commit or change the schema: DDL, `COMMIT`, `ROLLBACK`, `SET`, `CALL`, `LOCK TABLES`, `LOAD DATA`, `COPY`, `SELECT ... INTO`, more than one statement, and MySQL executable comments (`/*! ... */`). Queries are refused too; use Explain for them.

On MySQL it also refuses, without running the statement, when it cannot confirm the change can be rolled back: a table on an engine without transactions (MyISAM, MEMORY, ARCHIVE...), a table that has triggers, a view, a table it cannot find, and a call to a function that is not built in. MySQL's lock wait is limited to the run's 60-second timeout.

A confirmation lists what a rollback does not undo:

- Sequence and auto-increment values are consumed.
- Triggers fire, including any effects outside the database.
- Row locks are held until the rollback, and other sessions can wait on them.

**Don't ask again for this project** skips it; turn it back on with **Confirm before Run and Roll Back** under Settings | Tools | Lattice SQL Editor | Project Defaults.

| Result | Meaning |
|---|---|
| **Rolled back** | Rows affected, time taken and any warnings; the changes were undone |
| An error | The statement failed and was rolled back |
| **Cancelled** | Stopped from the progress bar; "Cancelled; any changes were rolled back" once it had started |
| **Outcome unknown** | The rollback could not be confirmed. Lattice closed its connection, so the database should discard the changes; check the data if it matters |

If the tab was closed while a run was going, a rolled-back or unknown outcome is also shown as a notification.

## SQL in Java and Kotlin strings

A string that holds SQL gets the same highlighting, completion and hover as a `.sql` file, for the dialect and schema of the connection that applies to the file. A string is treated as SQL when any of these holds, each of which can be switched off in the settings:

| Way | What counts |
|---|---|
| Marked by you | `@Language("SQL")` (or `MySQL`, `PostgreSQL`, `H2`, `HSQLDB`) on a variable, field, parameter or method, or a `// language=SQL` comment above the statement. |
| Passed to a known call | The first argument of a method in the list under the settings: JDBC (`prepareStatement`, `executeQuery`...), Spring `JdbcTemplate` (`query`, `queryForObject`, `update`, `batchUpdate`...), JPA and Hibernate (`createNativeQuery`, `createSQLQuery`), jOOQ and Exposed (`resultQuery`, `fetch`, `exec`), and the `value` of a Spring Data `@Query(nativeQuery = true)`, `@NativeQuery` or `@NamedNativeQuery`. Names that are common outside SQL (`query`, `update`, `execute`, `fetch`, `exec`, `addBatch`) only count when the string begins like a statement. The list is editable. |
| Held in a variable | A string that begins like a statement and is stored in a local variable, field or constant (Kotlin property) that is then passed to a known call, as in `String q = "select name from users"; c.prepareStatement(q)`. A variable also built up with `+=` is left to the check below. |
| Looks like a statement | A strict check of the text itself: `select ... from ...` with a second sign it is not prose (a `where`, a placeholder, a join, `*`, several columns...), `insert into ... values`, `update ... set x =`, `delete from ... where`, `with ... as (select`, and `create`/`alter`/`drop table`. "Select an item from the list" is left alone. |

Strings built from pieces work: Java `+` chains and text blocks, Kotlin `+` chains, raw strings (also with `trimIndent()` and `trimMargin()`) and templates. Whatever is only known at run time (`" + table + "`, `$id`, `${expr}`) is shown to the SQL support as a `?`, so `select * from ? where id = ?` still completes the columns of aliases you wrote in the literal parts.

Not followed: SQL assembled with `StringBuilder` or `+=` across statements, format strings (`String.format`, `formatted`) and variables passed on to another method of yours. Such a string is SQL only if the check above recognizes it by itself or you mark it.

To settle a string yourself, press `Alt+Enter` inside it:

- **Treat this string as SQL** adds `// language=SQL` above the statement.
- **Do not treat this string as SQL** adds `// lattice:not-sql` above the statement. Delete the comment to undo.

The connection comes from the Java or Kotlin file: its own choice (right-click in the string, **Lattice: SQL Connection for This File...**), then the project default, then the only saved connection.

While Lattice's SQL support is on, a string it recognizes is Lattice's even when the IDE's own SQL support or another plugin would also inject it, so it gets Lattice's highlighting, hover and card. To hand a string back, use **Do not treat this string as SQL**; to hand back all of them, switch off SQL in Java and Kotlin strings. The one exception is a Doma `@Sql` annotation while the Doma Tools plugin is installed, which is left to that plugin.

The IDE's language injection also honors `@Language("SQL")` and `// language=SQL` when Lattice's support is off; manage those under **Settings | Editor | Language Injections**.

## Choosing a connection

A file's dialect comes from, in order:

1. The connection or dialect chosen for that file.
2. The project's default connection.
3. The saved connection that the project's own configuration files point at (see below), when exactly one does.
4. The only saved connection, when there is exactly one.
5. The database type the project's configuration files agree on, with no connection (so keywords and quoting are right, but there is no schema).
6. Generic SQL.

When a `.sql` file has no choice, the project has no default and there are two or more connections, a banner reads "Generic SQL: no connection chosen" and offers **Choose connection...** and **Use generic SQL**. You can also use:

- The **SQL: ...** entry in the status bar, which shows the dialect and connection of the current file and opens the chooser above itself when clicked, like Encoding and Line Separator. It shows for `.sql` files and for Java and Kotlin files that currently have SQL in strings; choosing there binds the Java or Kotlin file.
- **Lattice: SQL Connection for This File...** in the editor's right-click menu.
- **Lattice: SQL Connection for Project...** in the Tools menu.

The chooser lists the saved connections first, each with its database icon and type, and preselects the one in effect. After a separator come **Generic SQL**, **Follow project default (...)** (only for a file with a choice of its own; it clears that choice and names what it falls back to), **Add ...** for each database found in the project's files, and **Set project default...**, which opens the same list for the whole project.

Choices are stored in the project's workspace file, not in version control, because connection IDs are local to your machine. A file's choice follows it when it or a folder above it is renamed or moved, and is forgotten when it is deleted. When a connection is deleted, files bound to it become unbound and a default that pointed to it is cleared; an explicit generic-SQL choice is kept.

## Validation

Mistakes are underlined as you type, from the same cached schema that completion uses. Nothing is sent to the database. Each kind is its own inspection under **Settings | Editor | Inspections | Lattice SQL**, so its severity and on/off state are yours to set; **Validation** in the SQL editor settings turns all of them off.

| Inspection | Reports | Default |
|---|---|---|
| Syntax error | Unbalanced brackets; an unterminated string, quoted name or comment; a misspelled statement keyword (`selct`); clauses out of order or repeated (`WHERE` after `GROUP BY`, two `FROM`s); an empty select list; a missing table name, operand or `VALUES`/`SET`; stray commas; a missing comma between select items. | Error |
| Unknown table | A table the cached schema does not list, with a "did you mean" fix. | Warning |
| Unknown column | A column none of the query's tables has, in a select list, condition, `ORDER BY`, `SET` or `INSERT` column list, with a fix for a likely typo. | Warning |
| Ambiguous column | An unqualified column that more than one table of the query has. | Warning |
| Table alias problem | A qualifier no table or alias provides, a table used by its own name after being aliased (`orders.id` after `FROM orders o`), the same alias twice in one `FROM`. | Warning |

To silence one finding, put `-- noinspection <ShortName>` (several names separated by commas, or `ALL`) on its own line directly above the statement, with no blank line between. A comment at the top of the file, before the first statement and separated from it by a blank line, covers the whole file. The short names are `LatticeSqlSyntax`, `LatticeSqlUnknownTable`, `LatticeSqlUnknownColumn`, `LatticeSqlAmbiguousColumn` and `LatticeSqlAlias`. Alt+Enter on a finding offers **Suppress for statement** and **Suppress for file**, which write the comment or add the name to the one already there. In SQL inside Java and Kotlin strings, suppress through the host language instead.

It is built to be quiet when unsure:

- **Needs the schema, or says nothing.** Table and column checks run only when a connection applies and its schema is cached. They are suspended while a change to the connection may have made the cache out of date (every statement run in a console reports one); the schema is then read again in the background and the checks return. Completion and hover start the first read for a connection; once a connection has been read, a change that marks its schema stale is read again in the background when a file is next checked.
- **Only names it can be sure of.** A column is judged only against a table whose columns could be read; a table whose columns could not be read is skipped. An unqualified column is judged only when every table the query can see is a real table with its columns read. A derived table, a CTE, a function that returns rows, a table the file creates, renames or alters, a `USING` or `NATURAL` join, `UPDATE` with several tables or `DELETE ... USING` make the query's unqualified names unjudged. Select list aliases, the SQL standard's words (`PRECEDING`, `ZONE`, `EPOCH`...), `ON CONFLICT`, `ON DUPLICATE KEY` and `RETURNING` clauses, window definitions and index hints are never called columns. The pseudo columns an engine adds to its tables (PostgreSQL `ctid` and `xmin`, H2 `_ROWID_`) are accepted; a generic dialect accepts every engine's.
- **Scripts that are not plain statement lists.** A statement with `${...}` or `{{...}}` is skipped. After `DELIMITER`, a stored routine with a `BEGIN` body, `DO` or `DECLARE`, the rest of the file is skipped because one statement then spans several semicolons. After `SET SCHEMA`, `SET search_path`, or a MySQL `USE` of a database the schema does not list, unqualified table names are not judged; after a `USE` of a listed database they are judged against that database. On a MySQL connection with no default database, an unqualified table that several databases hold is reported as ambiguous.
- **Strings in code.** SQL in a Java or Kotlin string is validated like a file, except when part of it is only known at run time (`" + table + "`, `$id`), or when it contains an escape such as `\n`: then it is not judged at all.
- **Unfinished statements.** The last statement of a script file with no `;` after it may still be being typed, so a missing final piece is not reported as incomplete. SQL in a code string is complete by itself and is checked as such.
- **Large files.** A script over 200,000 characters is not validated.
- **Names** match ignoring case and quoting, so a difference only in case is never reported.

## Status icon

Each editor with Lattice SQL (`.sql` files, and Java or Kotlin files with SQL in strings) shows Lattice's state for the file at its top right, beside the error and warning counts:

| Icon | State |
|---|---|
| Spinner | Reading the schema of the file's connection, checking the file's SQL, or finding the SQL in it (for cards) |
| Unplugged | No connection; SQL is checked for syntax only |
| Warning | The schema could not be read; table and column names are not checked. Retried after 30 seconds |
| Lattice | Ready, or the schema is not read yet or may be out of date (the tooltip says which) |

Clicking it shows the file, connection, schema (table count or state) and number of cards, with **Reload Schema** (**Read Schema** before the first read), which reads the schema now, and **Choose Connection...** or **Change Connection...**.

## Connections found in the project

Lattice reads the database URLs in the project's configuration files, so a Spring or Jakarta EE project needs no setup:

| Files | Keys read |
|---|---|
| `application*.properties`, `.yml`, `.yaml`, `bootstrap*` | any key ending in `url`, `jdbc-url` or `connection-url`: `spring.datasource.url`, `quarkus.datasource.jdbc.url`, `datasources.default.url` |
| `persistence.xml` | `jakarta.persistence.jdbc.url`, `javax.persistence.jdbc.url`, `hibernate.connection.url` |
| `hibernate.cfg.xml`, `hibernate.properties`, `context.xml` (Tomcat `Resource`), `jdbc*.properties`, `database*.properties`, `db*.properties` | URL properties and attributes |

Only values that start with `jdbc:` for MySQL (and MariaDB), PostgreSQL, H2 or HSQLDB count. Spring placeholders resolve to their default (`${DB_HOST:localhost}`) or to another setting of the same file; the environment is not consulted, and a part that stays unknown matches any saved connection. `.properties` escapes (`jdbc\:mysql\://host`, as `Properties.store` writes them), continuation lines and `!` comments are read as Java reads them. Build output (`build`, `target`, `out`) is skipped. Each `---` document of a YAML file is read on its own, so profiles are all found.

What this does:

- **A saved connection that a URL points at applies by itself** (same type, server, port and database; `localhost` and `127.0.0.1` are the same). When the files point at two different saved connections, such as dev and test, none is guessed; the chooser lists them.
- **A database that is not saved yet is offered.** A banner on the SQL file reads "application.properties: PostgreSQL billing on db.internal" (the port only when it is not the default; the full description is in the tooltip) with **Add connection...**, which opens the connection dialog with the type, server, port, database and user name filled in. **Choose...** (when connections are saved) opens the chooser, and **Not now** turns that offer down for the project. **Tools | Lattice: Add Connection from Project Configuration...** and the file's connection chooser offer the same. Saving it also makes it the project default if there is none.
- **Passwords are never read.** Passwords, tokens and other secrets in these files are skipped as the file is read, and URL parameters other than `user` (`?password=...`, `;PASSWORD=...`, `user:pass@host`) are dropped when the URL is parsed. The one credential kept is the user name: the setting beside the URL (`spring.datasource.username` or `.user`, `jakarta.persistence.jdbc.user`, `javax.persistence.jdbc.user`, `hibernate.connection.username`, `quarkus.datasource.username`, a Tomcat `Resource`'s `username`) or, failing that, a `user=` parameter of the URL. It pre-fills the new connection's user; the password is empty for you to enter.

The status bar entry says when a connection was chosen because of the project's files. Files are read in the background when the project opens and again when one of them changes.

## Settings

**Settings | Tools | Lattice SQL Editor** (and its **Project Defaults** page)

| Setting | Default |
|---|---|
| Enable Lattice SQL editor support | On. Off in IntelliJ IDEA Ultimate where the Database plugin is enabled. |
| Handle `.sql` files | On |
| Syntax highlighting | On |
| Code completion | On |
| Keyword case when inserted | As typed (or always upper or lower case) |
| Hover documentation | On |
| Show SQL cards | On |
| Validation | On, as five inspections whose severities you set under Editor | Inspections; **Configure inspections...** opens that page at Lattice SQL |
| SQL in Java and Kotlin strings | On, as three switches: marked strings, known calls and strict content check |
| Known calls | A list of JDBC, Spring `JdbcTemplate`, JPA, Hibernate, jOOQ and Exposed method names, edited with the add, edit and remove buttons; an empty list means the default one |

Everything on the page except the first checkbox is disabled while Lattice SQL editor support is off.

The **Project Defaults** page sets what applies to the current project only: the default connection for its SQL (or Automatic, which uses the project's files and then the only connection), whether its configuration files are read to find the database, and, while some offers are turned down, a checkbox "Offer the N databases I turned down again" that takes effect when you apply the page.

Colors are under **Settings | Editor | Color Scheme | Lattice SQL**; **Schema names** sets the colors of tables, views, aliases and columns, and **SQL card** sets the card's background and its border (the effect colour). **Tools | Lattice: Restore the IDE's Built-in SQL Handling** switches off `.sql` handling in one step, with an undo in the notice it shows.

## Large files and projects

- In a file larger than 100 KB, completion and hover analyze the statement around the caret (up to the surrounding `;` at a line end, within about 50 KB each way), so a database dump stays as responsive as a small script. Highlighting is incremental and not affected.
- Completion and hover read the schema cache and never wait for the database. For a schema of 5,000 tables with 40 columns each, building the suggestions takes a few milliseconds; only the default schema is read ahead, with columns for up to 300 tables.
- Work is cancelled when you keep typing. While the IDE is indexing, highlighting, completion, hover and SQL in strings keep working; only what needs the indexes is skipped: `@Language` on a resolved method's parameters and the search for configuration files, which run after indexing.

## Turning it off

Lattice replaces the IDE's highlighting-only SQL file type for the `.sql` extension. The first time this happens in an IDE, a notice says so and offers **Turn off**. You can also:

- Clear **Handle .sql files** in the settings above. The IDE's own SQL file type is restored immediately, without a restart.
- Reassign `*.sql` yourself under **Settings | Editor | File Types**. Lattice does not override a mapping you changed by hand unless you change its setting.

## IDE support

Lattice's SQL editor needs IntelliJ IDEA 2025.1 or later (build 251+). SQL in Java and Kotlin strings needs the bundled Java and Kotlin plugins, which Lattice loads only when present; the Kotlin part reads Kotlin PSI only and works in both the K1 and K2 modes. Hover uses the platform's documentation target API, which JetBrains marks experimental: Plugin Verifier reports those uses and a future IDE release may require a small adaptation. See [compatibility](compatibility.md).

## The Database plugin

The Database plugin brings its own SQL support, and unified IntelliJ IDEA builds bundle it. What Lattice does depends on the edition. A one-time warning explains it, and your choice in the settings wins afterwards.

| Edition, with the Database plugin enabled | Lattice's SQL editor support | SQL cards and dry runs |
|---|---|---|
| IntelliJ IDEA Ultimate, including a trial | Off by default; a warning offers to turn it on, and you may notice conflicts if you do | Unavailable until you disable the Database plugin |
| Community edition (no Ultimate license) | On by default; a warning says you may notice conflicts and offers to turn it off | Available |

Lattice tells the editions apart by whether the IDE holds a license or a trial for the product, and follows a license that arrives or lapses while the IDE runs. Without an enabled Database plugin there is nothing to conflict with, so support is on with no warning.

The conflict known so far is in Java: strings marked with a `// language=SQL` comment, which is what the Treat this string as SQL fix writes, go to the Database plugin's SQL rather than Lattice's. `@Language("SQL")`, strings Lattice recognizes by the call they are passed to or by their text, `.sql` files and Kotlin strings passed the same fixture tests with both plugins active. These tests run without a license, so they do not exercise the plugin as a paid user sees it.

## Limits

- Run and Roll Back reports the number of rows affected, not the changed rows themselves. A whole SQL file cannot be sent or dry-run at once, and the actions work on one statement.
- Explain and Run and Roll Back run against the connection's default database; a statement that relies on another schema must qualify its names.
- Strings are found by what is written at the call site. Kotlin calls are matched by name only, because Kotlin PSI cannot resolve a call here; Java also honors `@Language` on a resolved method's parameters.
- R2DBC URLs, other databases and URLs assembled in code are not read, and a URL whose parts are all unresolved placeholders matches by type only.
- Validation is a tolerant scanner, not a full SQL parser: it finds the mistakes above, not every way a statement can be invalid for a particular server, and it can miss a mistake that sits behind something it cannot see through.
- A `StringBuilder` chain (`sb.append("select ").append(x)`) is not followed.
- An escape such as `\n` inside a Kotlin string appears in the SQL text as written, so a keyword right after it is not recognized by the highlighter or completion.
- The heuristic is strict on purpose: `select 1`, bare `delete from t` and similar are found only through a call, annotation or comment.

- Completion does not offer the columns of a derived table or common table expression, and suggests a composite foreign key as one equality per column.
- Hover does not describe columns of derived tables or common table expressions, and an unqualified column that exists in several tables of the statement shows the first one.
- Only the default schema is read ahead of time; another schema's tables appear after it is read (for example by opening it in the explorer).
- Highlighting is lexical. It does not check that tables, columns or syntax are valid.
- Word lists are curated, not exhaustive, and do not vary by server version.
- `/*! ... */` MySQL executable comments are shown as comments.
- Parentheses are not matched yet.
- The editor's structure view (PSI) is generic; only highlighting follows the dialect.
