package com.segfault03.ideadb.grid;

import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.model.RowDefaults;
import com.segfault03.ideadb.service.DataService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Types;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GridModelTest {
    private static final List<ColumnMetadata> COLUMNS = List.of(
            new ColumnMetadata("id", "INTEGER", Types.INTEGER, 10, 0, false, true, true, null),
            new ColumnMetadata("name", "VARCHAR", Types.VARCHAR, 20, 0, true, false, false, null),
            new ColumnMetadata("price", "DECIMAL", Types.DECIMAL, 10, 2, true, false, false, null),
            new ColumnMetadata("status", "VARCHAR", Types.VARCHAR, 10, 0, false, false, false, "'new'"));

    private static GridModel loaded() {
        GridModel grid = new GridModel(DatabaseType.MYSQL, name -> COLUMNS.stream().filter(c -> c.getName().equals(name)).findFirst().orElse(null));
        grid.load(List.of("id", "name", "price", "status"), List.of("INTEGER", "VARCHAR", "DECIMAL", "VARCHAR"), List.of(
                Arrays.asList(1, "ada", new BigDecimal("1.50"), "new"),
                Arrays.asList(2, "bob", null, "new"),
                Arrays.asList(3, "cy", new BigDecimal("3.00"), "new")));
        return grid;
    }

    @Test
    void anEquivalentValueUnstagesTheCell() {
        GridModel grid = loaded();
        grid.edit(0, 2, new CellValue.Present("2"));
        assertTrue(grid.isModified(0, 2));
        grid.edit(0, 2, new CellValue.Present("1.5"));
        assertFalse(grid.isModified(0, 2), "1.5 stores the same DECIMAL as the loaded 1.50");
        assertFalse(grid.hasChanges());
    }

    @Test
    void stagedChangesStayOnTheirRowsWhenAnEarlierRowIsRemoved() {
        GridModel grid = loaded();
        grid.edit(2, 1, new CellValue.Present("cyd"));
        grid.edit(2, 2, new CellValue.Present("not a number"));
        int added = grid.addRow();
        grid.removeRows(List.of(0));
        assertEquals(new CellValue.Present("cyd"), grid.value(1, 1));
        assertTrue(grid.isModified(1, 1));
        assertEquals(List.of(1), grid.errors().stream().map(GridModel.CellError::row).distinct().toList());
        assertTrue(grid.isNew(added - 1));
    }

    @Test
    void commitPlanSkipsDefaultsAndKeysUpdatesByTheLoadedKey() {
        GridModel grid = loaded();
        grid.edit(1, 0, new CellValue.Present("20"));
        grid.edit(1, 1, CellValue.NULL);
        int row = grid.addRow();
        grid.edit(row, 1, new CellValue.Present("dee"));
        assertEquals(CellValue.DEFAULT, grid.value(row, 0), "auto-increment starts as DEFAULT");
        assertEquals(CellValue.DEFAULT, grid.value(row, 3), "a column with a default starts as DEFAULT");

        GridModel.CommitPlan plan = grid.commitPlan(List.of("id"));
        assertEquals(List.of(Arrays.asList("name", "price")), plan.inserts().stream().map(insert -> List.copyOf(insert.keySet())).toList());
        assertEquals("dee", plan.inserts().getFirst().get("name"));
        DataService.RowUpdate update = plan.updates().getFirst();
        assertEquals(Map.of("id", 2), update.originalKeys());
        assertEquals(20, update.changes().get("id"));
        assertTrue(update.changes().containsKey("name") && update.changes().get("name") == null);

        assertThrows(IllegalStateException.class, () -> grid.commitPlan(List.of()), "an UPDATE needs a primary key");
    }

    @Test
    void draftRoundTripRestoresEditsInsertsAndErrors() {
        GridModel grid = loaded();
        grid.edit(0, 1, new CellValue.Present("ada l"));
        grid.edit(1, 2, new CellValue.Present("oops"));
        int row = grid.addRow();
        grid.edit(row, 1, new CellValue.Present("eve"));
        var draft = grid.captureDraft();
        // Older drafts stored the automatic value as display text.
        draft.rows.get(row).cells.getFirst().kind = "java.lang.String";
        draft.rows.get(row).cells.getFirst().text = "(Auto)";

        GridModel restored = loaded();
        restored.restoreDraft(draft);
        assertEquals(grid.changeCount(), restored.changeCount());
        assertEquals(new CellValue.Present("ada l"), restored.value(0, 1));
        assertEquals(List.of(new GridModel.CellError(1, 2, grid.error(1, 2))), restored.errors());
        assertEquals(CellValue.DEFAULT, restored.value(row, 0));
        assertEquals(RowDefaults.Value.USE_DEFAULT, restored.currentRow(row).getFirst());
    }

    @Test
    void deletesWaitForCommitAndSendNoUpdate() {
        GridModel grid = loaded();
        grid.edit(0, 2, new CellValue.Present("not a number"));
        grid.edit(1, 1, new CellValue.Present("robert"));
        int added = grid.addRow();
        grid.markDeleted(List.of(0, added));
        assertEquals(3, grid.rowCount(), "a new row goes at once");
        assertTrue(grid.isDeleted(0));
        assertEquals(List.of(), grid.errors(), "a row to delete reports no error");
        assertEquals(1, grid.editCount());
        assertEquals(1, grid.deleteCount());
        GridModel.CommitPlan plan = grid.commitPlan(List.of("id"));
        assertEquals(List.of(Map.of("id", 1)), plan.deletes());
        assertEquals(List.of(Map.of("id", 2)), plan.updates().stream().map(DataService.RowUpdate::originalKeys).toList());
        assertThrows(IllegalStateException.class, () -> grid.commitPlan(List.of()), "a DELETE needs a primary key");
        grid.markCommitted();
        assertEquals(2, grid.rowCount());
        assertEquals(new CellValue.Present(2), grid.original(0, 0));
    }

    @Test
    void revertSelectedUnmarksRowsAndUnstagesOnlySelectedCells() {
        GridModel grid = loaded();
        grid.edit(0, 1, new CellValue.Present("ada l"));
        grid.edit(0, 3, new CellValue.Present("old"));
        grid.markDeleted(List.of(0));
        grid.revert(List.of(0), List.of(1));
        assertFalse(grid.isDeleted(0));
        assertFalse(grid.isModified(0, 1));
        assertTrue(grid.isModified(0, 3), "cells outside the selection keep their edits");
        int added = grid.addRow();
        grid.revert(List.of(added), List.of(0, 1, 2, 3));
        assertEquals(3, grid.rowCount(), "a new row with every column selected goes away");
    }

    @Test
    void deletionMarksSurviveADraft() {
        GridModel grid = loaded();
        grid.markDeleted(List.of(2));
        GridModel restored = loaded();
        restored.restoreDraft(grid.captureDraft());
        assertTrue(restored.isDeleted(2));
        assertEquals(1, restored.changeCount());
    }

    @Test
    void committedValuesBecomeTheBaseline() {
        GridModel grid = loaded();
        grid.edit(0, 1, new CellValue.Present("ada l"));
        grid.addRow();
        grid.markCommitted();
        assertFalse(grid.hasChanges());
        assertEquals(4, grid.rowCount());
        assertFalse(grid.isNew(3));
        assertEquals(new CellValue.Present("ada l"), grid.original(0, 1));
    }
}
