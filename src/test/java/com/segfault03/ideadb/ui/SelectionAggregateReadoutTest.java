package com.segfault03.ideadb.ui;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class SelectionAggregateReadoutTest {
    @BeforeAll static void enableSvgIcons() {
        com.intellij.ui.IconManager.Companion.activate(new com.intellij.ui.icons.CoreIconManager());
        com.intellij.openapi.util.IconLoader.activate();
    }

    @Test void showsFromTwoCellsAndLeavesOutRowsMarkedForDeletion() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTable table = new JTable(new DefaultTableModel(new Object[][]{{new BigDecimal("42.00")}, {new BigDecimal("118.50")}, {new BigDecimal("19.99")}}, new Object[]{"total"}));
            table.setCellSelectionEnabled(true);
            SelectionAggregateReadout readout = new SelectionAggregateReadout(table, row -> row == 1, (label, value) -> { });
            table.changeSelection(0, 0, false, false);
            readout.update();
            assertFalse(readout.isVisible(), "one cell needs no summary");
            table.changeSelection(1, 0, false, true);
            readout.update();
            assertFalse(readout.isVisible(), "the second cell is in a row marked for deletion");
            table.changeSelection(2, 0, false, true);
            readout.update();
            assertTrue(readout.isVisible());
            assertEquals("2 cells  ·  Sum 61.99", readout.getAccessibleContext().getAccessibleDescription());
        });
    }
}
