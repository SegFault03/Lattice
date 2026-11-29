package com.segfault03.ideadb.ui;

import com.intellij.ui.components.JBTextField;
import com.segfault03.ideadb.grid.GridModel;
import com.segfault03.ideadb.grid.GridTableModel;
import com.segfault03.ideadb.model.ColumnMetadata;
import com.segfault03.ideadb.model.DatabaseType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.awt.*;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RecordPanelTest {
    @BeforeAll static void enableSvgIcons() {
        com.intellij.ui.IconManager.Companion.activate(new com.intellij.ui.icons.CoreIconManager());
        com.intellij.openapi.util.IconLoader.activate();
    }

    private static List<JBTextField> fields(Container root) {
        List<JBTextField> found = new ArrayList<>();
        for (Component child : root.getComponents()) {
            if (child instanceof JBTextField field && field.getAccessibleContext().getAccessibleName() != null
                    && !field.getAccessibleContext().getAccessibleName().equals("Filter fields")) found.add(field);
            if (child instanceof Container container) found.addAll(fields(container));
        }
        return found;
    }

    @Test void recordStagesEditsFollowsSelectionAndFiltersFields() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            List<ColumnMetadata> columns = List.of(
                    new ColumnMetadata("id", "BIGINT", Types.BIGINT, 19, 0, false, true, true, null),
                    new ColumnMetadata("name", "VARCHAR", Types.VARCHAR, 40, 0, false, false, false, null),
                    new ColumnMetadata("email", "VARCHAR", Types.VARCHAR, 80, 0, true, false, false, null),
                    new ColumnMetadata("total", "DECIMAL", Types.DECIMAL, 10, 2, true, false, false, null, true));
            GridModel grid = new GridModel(DatabaseType.MYSQL, name -> columns.stream().filter(c -> c.getName().equals(name)).findFirst().orElse(null));
            grid.load(List.of("id", "name", "email", "total"), List.of("BIGINT", "VARCHAR", "VARCHAR", "DECIMAL"), List.of(
                    Arrays.asList(1L, "ada", "ada@example.com", null), Arrays.asList(2L, "bob", null, null)));
            GridTableModel model = new GridTableModel(grid, () -> true, () -> {});
            JTable table = new JTable(model);
            table.setRowSorter(new javax.swing.table.TableRowSorter<>(model));
            table.changeSelection(0, 1, false, false);
            RecordPanel record = new RecordPanel(table, model, (row, column) -> {}, () -> {});
            record.follow();

            List<JBTextField> shown = fields(record);
            assertEquals(List.of("id", "name", "email", "total"), shown.stream().map(f -> f.getAccessibleContext().getAccessibleName()).toList());
            assertFalse(shown.get(3).isEditable(), "a generated column is read-only, as in the grid");
            JBTextField name = shown.get(1);
            name.setText("ada lovelace");
            name.postActionEvent();
            assertTrue(grid.isModified(0, 1), "Enter stages the field like a grid edit");

            record.step(1);
            assertEquals(1, record.row(), "next record moves the grid selection and the record follows");
            JBTextField email = fields(record).get(2);
            assertEquals("", email.getText(), "NULL is an empty field with the NULL marker, not the text");
            assertEquals("NULL", email.getEmptyText().getText());

            SearchFilter.set(record, "mai");
            assertEquals(List.of("email"), fields(record).stream().map(f -> f.getAccessibleContext().getAccessibleName()).toList());
        });
    }

    /** Types into the record's field filter. */
    private static final class SearchFilter {
        static void set(RecordPanel record, String text) {
            try {
                java.lang.reflect.Field filter = RecordPanel.class.getDeclaredField("filter");
                filter.setAccessible(true);
                ((com.intellij.ui.SearchTextField) filter.get(record)).setText(text);
            } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
        }
    }
}
