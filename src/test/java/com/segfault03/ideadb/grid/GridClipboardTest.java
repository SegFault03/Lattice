package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.model.RowDefaults;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Types;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GridClipboardTest {
    private static final GridClipboard.Sql SQL = new GridClipboard.Sql() {
        @Override public String table() { return "`shop`.`customers`"; }
        @Override public String identifier(String name) { return "`" + name + "`"; }
        @Override public String literal(Object value, String type) { return value instanceof Number ? value.toString() : "'" + value.toString().replace("'", "''") + "'"; }
    };

    private static GridClipboard.Block block(List<List<Object>> rows) {
        return new GridClipboard.Block(List.of("id", "name", "email"), List.of("BIGINT", "VARCHAR", "VARCHAR"), rows);
    }

    @Test
    void spreadsheetTextQuotesOnlyWhatNeedsItAndRoundTrips() {
        GridClipboard.Block block = block(List.of(Arrays.asList(1002L, "Chen, \"Liam\"", null), Arrays.asList(1003L, "two\nlines", "a\tb"),
                Arrays.asList(1004L, "", "x")));
        assertEquals("1002,\"Chen, \"\"Liam\"\"\",\n1003,\"two\nlines\",a\tb\n1004,\"\",x\n", GridClipboard.format(GridClipboard.Format.CSV, block, false, SQL));
        String tsv = GridClipboard.format(GridClipboard.Format.TSV, block, true, SQL);
        assertEquals(List.of(List.of("id", "name", "email"), Arrays.asList("1002", "Chen, \"Liam\"", null), List.of("1003", "two\nlines", "a\tb"),
                List.of("1004", "", "x")), GridClipboard.parse(tsv), "NULL and the empty string paste back as they were copied");
    }

    @Test
    void markdownAndJsonKeepNullDistinctAndEscapeTheirSyntax() {
        GridClipboard.Block block = new GridClipboard.Block(List.of("id", "note", "balance"), List.of("BIGINT", "VARCHAR", "DECIMAL"),
                List.of(Arrays.asList(1L, "a|b\nc", new BigDecimal("1E+2")), Arrays.asList(2L, null, null)));
        assertEquals("""
                | id  | note      | balance |
                |-----|-----------|---------|
                | 1   | a\\|b<br>c | 100     |
                | 2   | NULL      | NULL    |
                """, GridClipboard.format(GridClipboard.Format.MARKDOWN, block, true, SQL));
        assertEquals("[\n  {\"id\": 1, \"note\": \"a|b\\nc\", \"balance\": 100},\n  {\"id\": 2, \"note\": null, \"balance\": null}\n]\n",
                GridClipboard.format(GridClipboard.Format.JSON, block, true, SQL));
        assertEquals("[\n  [1, \"a|b\\nc\", 100],\n  [2, null, null]\n]\n", GridClipboard.format(GridClipboard.Format.JSON, block, false, SQL));
    }

    @Test
    void sqlWritesKeywordsAndUpdatesMatchTheLoadedKey() {
        GridClipboard.Block inserts = block(List.of(Arrays.asList(RowDefaults.Value.USE_DEFAULT, "O'Neil", null)));
        assertEquals("INSERT INTO `shop`.`customers` (`id`, `name`, `email`) VALUES (DEFAULT, 'O''Neil', NULL);\n",
                GridClipboard.format(GridClipboard.Format.SQL_INSERT, inserts, false, SQL));
        Map<String, Object> key = new LinkedHashMap<>(Map.of("id", 1004L));
        GridClipboard.Block updates = new GridClipboard.Block(List.of("id", "email"), List.of("BIGINT", "VARCHAR"),
                List.of(Arrays.asList(2004L, null)), List.of(key), Map.of("id", "BIGINT"));
        assertEquals("UPDATE `shop`.`customers` SET `email` = NULL WHERE `id` = 1004;\n",
                GridClipboard.format(GridClipboard.Format.SQL_UPDATE, updates, true, SQL), "an edited key is matched by its loaded value");
        GridClipboard.Block keyOnly = new GridClipboard.Block(List.of("id"), List.of("BIGINT"), List.of(List.of(1L)), List.of(key), Map.of("id", "BIGINT"));
        assertThrows(IllegalArgumentException.class, () -> GridClipboard.format(GridClipboard.Format.SQL_UPDATE, keyOnly, true, SQL));
    }

    @Test
    void parseTellsTablesFromPlainText() {
        assertEquals(List.of(List.of("Smith, John")), GridClipboard.parse("Smith, John\n"), "one line with a comma is one value");
        assertEquals(List.of(List.of("a", "1"), List.of("b", "2")), GridClipboard.parse("a,1\r\nb,2\r\n"));
        assertEquals(List.of(List.of("a,1"), List.of("b")), GridClipboard.parse("a,1\nb"), "uneven CSV is one value per line");
    }

    @Test
    void pasteStagesFromTheAnchorAndCountsWhatDoesNotFit() {
        List<ColumnMetadata> columns = List.of(
                new ColumnMetadata("id", "BIGINT", Types.BIGINT, 19, 0, false, true, true, null),
                new ColumnMetadata("name", "VARCHAR", Types.VARCHAR, 20, 0, false, false, false, null),
                new ColumnMetadata("email", "VARCHAR", Types.VARCHAR, 40, 0, true, false, false, null),
                new ColumnMetadata("total", "DECIMAL", Types.DECIMAL, 10, 2, true, false, false, null, true));
        GridModel grid = new GridModel(DatabaseType.MYSQL, name -> columns.stream().filter(c -> c.getName().equals(name)).findFirst().orElse(null));
        grid.load(List.of("id", "name", "email", "total"), List.of("BIGINT", "VARCHAR", "VARCHAR", "DECIMAL"), List.of(
                Arrays.asList(1L, "ada", "ada@example.com", BigDecimal.ONE),
                Arrays.asList(2L, "bob", "bob@example.com", BigDecimal.TEN)));
        int[] changes = {0};
        GridTableModel model = new GridTableModel(grid, () -> true, () -> changes[0]++);
        GridTableModel.PasteResult result = model.paste(
                List.of(Arrays.asList(null, null, "9", "extra"), List.of("cy", "cy@example.com", "8"), List.of("dee", "dee@example.com")),
                new int[]{0, 1}, new int[]{1, 2, 3}, List.of());
        assertEquals(CellValue.NULL, grid.value(0, 2), "a missing field is NULL in a nullable column");
        assertEquals(new CellValue.Present(""), grid.value(0, 1), "and the empty string where NULL is not allowed");
        assertEquals(new CellValue.Present("cy"), grid.value(1, 1));
        assertEquals(4, result.cells().size());
        assertEquals(2, result.readOnly(), "the generated column is skipped");
        assertEquals(1, result.rowsPastEnd());
        assertEquals(1, result.cellsPastEnd());
        assertEquals(1, changes[0], "one notification for the whole paste");

        GridTableModel.PasteResult filled = model.paste(List.of(List.of("x@example.com")), new int[]{0}, new int[]{2},
                List.of(new int[]{0, 2}, new int[]{1, 2}));
        assertEquals(2, filled.cells().size(), "one value fills every selected cell");
        assertEquals(new CellValue.Present("x@example.com"), grid.value(1, 2));

        GridTableModel.PasteResult added = model.pasteAsNewRows(List.of(List.of("eve", "eve@example.com")), new int[]{1, 2});
        assertEquals(3, grid.rowCount());
        assertTrue(grid.isNew(2));
        assertEquals(new CellValue.Present("eve"), grid.value(2, 1));
        assertEquals(2, added.cells().size());
    }
}
