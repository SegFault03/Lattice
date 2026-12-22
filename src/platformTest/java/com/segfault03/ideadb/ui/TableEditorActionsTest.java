package com.segfault03.ideadb.ui;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.KeyboardShortcut;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.keymap.Keymap;
import com.intellij.openapi.keymap.KeymapManager;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.segfault03.ideadb.ui.TableEditorActions.Command;

import java.util.Arrays;

/** The toolbar falls back to unregistered actions, so a command missing from plugin.xml would only lose its shortcut silently. */
public class TableEditorActionsTest extends BasePlatformTestCase {
    public void testEveryCommandIsRegistered() {
        for (Command command : Command.values()) {
            AnAction action = ActionManager.getInstance().getAction(command.id);
            assertTrue(command + " is not registered in plugin.xml", action instanceof TableEditorActions.TableAction table && table.command == command);
            assertEquals(command.text, action.getTemplatePresentation().getText());
        }
    }

    public void testDefaultShortcuts() {
        Keymap windows = KeymapManager.getInstance().getKeymap(KeymapManager.DEFAULT_IDEA_KEYMAP);
        assertEquals("ctrl pressed ENTER", keys(windows, Command.COMMIT));
        assertEquals("ctrl pressed Y", keys(windows, Command.DELETE_ROWS));
        // Where macOS uses another key for the same IDE command, the table editor's default follows it.
        for (String name : new String[]{KeymapManager.MAC_OS_X_KEYMAP, KeymapManager.MAC_OS_X_10_5_PLUS_KEYMAP}) {
            Keymap mac = KeymapManager.getInstance().getKeymap(name);
            if (mac == null) continue;
            assertEquals("meta pressed ENTER", keys(mac, Command.COMMIT));
            assertEquals("meta pressed N", keys(mac, Command.ADD_ROW));
            assertEquals("meta pressed BACK_SPACE", keys(mac, Command.DELETE_ROWS));
            assertEquals("meta pressed R", keys(mac, Command.RELOAD));
        }
    }

    private static String keys(Keymap keymap, Command command) {
        return String.join(", ", Arrays.stream(keymap.getShortcuts(command.id)).filter(KeyboardShortcut.class::isInstance)
                .map((Shortcut shortcut) -> ((KeyboardShortcut) shortcut).getFirstKeyStroke().toString()).toList());
    }
}
