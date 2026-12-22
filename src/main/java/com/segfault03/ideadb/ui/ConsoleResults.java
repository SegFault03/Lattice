package com.segfault03.ideadb.ui;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.NonEmptyInputValidator;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.ui.components.JBPanelWithEmptyText;
import com.intellij.util.ui.UIUtil;
import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.QueryResult;

import javax.swing.*;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The console's results: a tab for each statement that returned rows, a Summary of a run with several statements, and
 * comparisons. Pinned results come first and stay; the others go when a run brings new ones.
 */
final class ConsoleResults extends JPanel {
    /** The console around the results. */
    interface Host {
        /** Shows the statement in the editor, if it is still there. */
        void reveal(ConsoleStatement statement);
        boolean canReveal(ConsoleStatement statement);
        void refuse(String title, String detail);
    }

    private static final String EMPTY = "empty", TABS = "tabs";

    private final Project project;
    private final ConnectionConfig config;
    private final Host host;
    private final CardLayout cards;
    // Native titles and icons: custom tab components do not follow the platform's tab painting.
    private final JTabbedPane tabs = new JTabbedPane();
    private final RunSummary summary = new RunSummary(this::openFromSummary);
    private final List<ResultPage> pages = new ArrayList<>();
    private final List<ComparisonPage> comparisons = new ArrayList<>();
    private List<ConsoleStatement> run = List.of();
    private boolean summaryShown;
    /** The tabs are changing by themselves, not by the user's choice. */
    private boolean adjusting;
    /** The user chose a tab since the run began, so its first result does not open by itself. */
    private boolean chosen;
    /** Tabs of the runs before are still there, until this one has something to put in their place. */
    private boolean replacing;
    private int pins;

    ConsoleResults(Project project, ConnectionConfig config, Host host) {
        super(new CardLayout());
        this.project = project;
        this.config = config;
        this.host = host;
        cards = (CardLayout) getLayout();
        JBPanelWithEmptyText empty = new JBPanelWithEmptyText();
        empty.withEmptyText("Run a query to see results");
        empty.setBackground(UIUtil.getTableBackground());
        add(empty, EMPTY);
        add(tabs, TABS);
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        tabs.getAccessibleContext().setAccessibleName("Query results");
        tabs.addChangeListener(event -> {
            if (adjusting) return;
            chosen = true;
            if (tabs.getSelectedComponent() instanceof ResultPage page) host.reveal(page.statement);
        });
        tabs.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent event) { menu(event); }
            @Override public void mouseReleased(MouseEvent event) { menu(event); }
            private void menu(MouseEvent event) {
                int tab = event.isPopupTrigger() ? tabs.indexAtLocation(event.getX(), event.getY()) : -1;
                if (tab >= 0) menuOf(tabs.getComponentAt(tab)).show(tabs, event.getX(), event.getY());
            }
        });
        for (KeyStroke key : new KeyStroke[]{KeyStroke.getKeyStroke(KeyEvent.VK_F10, InputEvent.SHIFT_DOWN_MASK), KeyStroke.getKeyStroke(KeyEvent.VK_CONTEXT_MENU, 0)})
            tabs.getInputMap(WHEN_FOCUSED).put(key, "lattice.tabMenu");
        tabs.getActionMap().put("lattice.tabMenu", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                if (tabs.getSelectedIndex() < 0) return;
                Rectangle tab = tabs.getBoundsAt(tabs.getSelectedIndex());
                menuOf(tabs.getSelectedComponent()).show(tabs, tab.x, tab.y + tab.height);
            }
        });
    }

    // ---- a run ----

    void start(List<ConsoleStatement> statements) {
        run = statements;
        chosen = false;
        replacing = true;
        if (statements.size() > 1) {
            clearLast();
            summary.show(statements);
            summary.setMessages("");
            summaryShown = true;
        }
        sync(summaryShown ? summary : null);
    }

    void running(int index) {
        run.get(index).state = ConsoleStatement.State.RUNNING;
        summary.refresh();
    }

    void succeeded(int index, QueryResult result) {
        clearLast();
        ConsoleStatement statement = run.get(index);
        statement.ended(result);
        boolean first = pages.stream().noneMatch(page -> run.contains(page.statement));
        ResultPage page = statement.hasRows() ? add(statement) : null;
        summary.refresh();
        // The first result opens as soon as it is there; the ones after it wait behind their tabs.
        sync(first && !chosen ? page : null);
    }

    /**
     * @param failed  the statement that failed or was cancelled, or -1
     * @param message what there is to read about the run; empty for nothing
     */
    void finished(int failed, QueryResult failure, String message) {
        if (failed >= 0) run.get(failed).ended(failure);
        for (ConsoleStatement statement : run) if (statement.state != ConsoleStatement.State.DONE) statement.state = ConsoleStatement.State.SKIPPED;
        boolean rows = pages.stream().anyMatch(page -> run.contains(page.statement));
        // A single statement has nothing to sum up; what it says, if anything, is a message. A failure leaves the last results.
        if (run.size() == 1) {
            summary.show(List.of());
            summaryShown = !message.isEmpty();
        }
        replacing = false;
        summary.setMessages(message);
        if (failed >= 0) summary.select(run.get(failed));
        sync(failed >= 0 || !rows ? summary : null);
    }

    /** Whether the results of the runs before are still shown. */
    boolean hasEarlierResults() { return pages.stream().anyMatch(page -> !run.contains(page.statement)); }

    /** The statement whose result is open, or null. */
    ConsoleStatement shownStatement() { return tabs.getSelectedComponent() instanceof ResultPage page ? page.statement : null; }

    List<ConsoleStatement> run() { return run; }

    /** Follows the caret: opens the statement's tab, or its line in the Summary when it has none. */
    void open(ConsoleStatement statement) {
        ResultPage page = page(statement);
        if (page == null && (!summaryShown || !summary.hasStatements())) return;
        chosen = true;
        if (page == null) summary.select(statement);
        sync(page == null ? summary : page);
    }

    private void openFromSummary(ConsoleStatement statement) {
        chosen = true;
        if (statement.hasRows()) sync(page(statement) == null ? add(statement) : page(statement));
        host.reveal(statement);
    }

    private ResultPage add(ConsoleStatement statement) {
        ResultPage page = new ResultPage(statement, config, new ResultPage.Host() {
            @Override public void togglePin(ResultPage page) { ConsoleResults.this.togglePin(page); }
            @Override public void chooseComparison(ResultPage page, JComponent button) {
                JPopupMenu menu = DatabaseUi.popupMenu();
                comparisonItems(page).forEach(menu::add);
                menu.show(button, 0, button.getHeight());
            }
            @Override public void refuse(String title, String detail) { host.refuse(title, detail); }
        });
        pages.add(page);
        return page;
    }

    private ResultPage page(ConsoleStatement statement) {
        return pages.stream().filter(page -> page.statement == statement).findFirst().orElse(null);
    }

    private void clearLast() {
        if (!replacing) return;
        replacing = false;
        pages.removeIf(page -> page.pin() == 0 && !run.contains(page.statement));
        comparisons.clear();
        summaryShown = false;
    }

    // ---- the tabs ----

    /** Brings the tabs in line: pinned, Summary, the run's results in order, those of the run before, comparisons. */
    private void sync(Component select) {
        List<Component> wanted = new ArrayList<>(pages.stream().filter(page -> page.pin() > 0).sorted(Comparator.comparingInt(ResultPage::pin)).toList());
        if (summaryShown) wanted.add(summary);
        pages.stream().filter(page -> page.pin() == 0).sorted(Comparator.comparing((ResultPage page) -> !run.contains(page.statement))
                .thenComparingInt(page -> page.statement.index)).forEach(wanted::add);
        wanted.addAll(comparisons);
        Component selected = select != null ? select : tabs.getSelectedComponent();
        adjusting = true;
        try {
            for (int i = tabs.getTabCount() - 1; i >= 0; i--) if (!wanted.contains(tabs.getComponentAt(i))) tabs.removeTabAt(i);
            for (int i = 0; i < wanted.size(); i++) {
                Component tab = wanted.get(i);
                if (i >= tabs.getTabCount() || tabs.getComponentAt(i) != tab) {
                    if (tabs.indexOfComponent(tab) >= 0) tabs.remove(tab);
                    tabs.insertTab("", null, tab, null, i);
                }
                String title = title(tab), full = name(tab);
                if (!title.equals(tabs.getTitleAt(i))) tabs.setTitleAt(i, title);
                tabs.setIconAt(i, icon(tab));
                tabs.setToolTipTextAt(i, StringUtil.escapeXmlEntities(full));
            }
            for (ResultPage page : pages) page.update(run.contains(page.statement), pages.size() > 1);
            if (wanted.contains(selected)) tabs.setSelectedComponent(selected);
            // The platform's layout keeps the size the open tab's place had before, so measure the new titles first.
            if (tabs.getLayout() instanceof BasicTabbedPaneUI.TabbedPaneLayout layout) layout.calculateLayoutInfo();
        } finally {
            adjusting = false;
        }
        cards.show(this, wanted.isEmpty() ? EMPTY : TABS);
    }

    private String name(Component tab) {
        return tab instanceof ResultPage page ? page.statement.name : tab instanceof ComparisonPage comparison ? "Compare: " + comparison.now.name
                : summary.hasStatements() ? "Summary" : "Messages";
    }

    private String title(Component tab) {
        String name = plain(StringUtil.shortenTextWithEllipsis(name(tab), 36, 0));
        return tab instanceof ResultPage page ? name + " (" + page.statement.count() + ")" : name;
    }

    private Icon icon(Component tab) {
        if (tab instanceof ResultPage page) return page.pin() > 0 ? AllIcons.General.PinSelected : null;
        if (tab instanceof ComparisonPage) return AllIcons.Actions.Diff;
        return summary.hasStatements() && run.stream().anyMatch(ConsoleStatement::failed) ? AllIcons.General.Error : null;
    }

    /** Swing reads a text that begins with a tag as HTML, and names come from comments in the SQL. */
    private static String plain(String name) { return name.startsWith("<") ? " " + name : name; }

    private void togglePin(ResultPage page) {
        page.setPin(page.pin() > 0 ? 0 : ++pins);
        sync(null);
    }

    private JPopupMenu menuOf(Component tab) {
        JPopupMenu menu = DatabaseUi.popupMenu();
        if (tab instanceof ResultPage page) {
            boolean pinned = page.pin() > 0;
            item(menu, pinned ? "Unpin" : "Pin", pinned ? AllIcons.General.PinSelected : AllIcons.General.Pin, () -> togglePin(page));
            JMenu with = DatabaseUi.submenu("Compare With");
            comparisonItems(page).forEach(with::add);
            with.setEnabled(with.getItemCount() > 0);
            menu.add(with);
            item(menu, "Go to Statement", null, () -> host.reveal(page.statement)).setEnabled(host.canReveal(page.statement));
            menu.addSeparator();
            item(menu, "Rename…", null, () -> rename(page));
        }
        if (tab != summary) item(menu, "Close", null, () -> close(tab));
        item(menu, "Close Others", null, () -> closeOthers(tab)).setEnabled(pages.stream().anyMatch(page -> page != tab && page.pin() == 0) || comparisons.stream().anyMatch(page -> page != tab));
        return menu;
    }

    private static JMenuItem item(JPopupMenu menu, String text, Icon icon, Runnable action) {
        JMenuItem item = new JMenuItem(text, icon);
        item.addActionListener(event -> action.run());
        menu.add(item);
        return item;
    }

    private void rename(ResultPage page) {
        String name = Messages.showInputDialog(project, "Name:", "Rename Result", null, page.statement.name, new NonEmptyInputValidator());
        if (name == null || name.isBlank()) return;
        page.statement.name = name.strip();
        summary.refresh();
        sync(null);
    }

    private void close(Component tab) {
        pages.remove(tab);
        comparisons.remove(tab);
        sync(null);
    }

    /** Pinned results stay, as pinned editor tabs do. */
    private void closeOthers(Component tab) {
        pages.removeIf(page -> page != tab && page.pin() == 0);
        comparisons.removeIf(page -> page != tab);
        sync(tab);
    }

    // ---- compare ----

    private List<JMenuItem> comparisonItems(ResultPage page) {
        List<JMenuItem> items = new ArrayList<>();
        for (Component tab : tabs.getComponents())
            if (tab instanceof ResultPage other && other != page) {
                boolean current = run.contains(other.statement);
                JMenuItem item = new JMenuItem(plain(other.statement.name) + (current ? "" : ", run at " + other.statement.time()), other.pin() > 0 ? AllIcons.General.PinSelected : null);
                item.addActionListener(event -> compare(page.statement, other.statement));
                items.add(item);
            }
        return items;
    }

    private void compare(ConsoleStatement one, ConsoleStatement other) {
        boolean oneFirst = one.ranAt().isBefore(other.ranAt()) || one.ranAt().equals(other.ranAt()) && one.index < other.index;
        ConsoleStatement before = oneFirst ? one : other, now = oneFirst ? other : one;
        ComparisonPage page = comparisons.stream().filter(open -> open.before == before && open.now == now).findFirst().orElse(null);
        if (page == null) {
            page = new ComparisonPage(before, now, run.contains(before) ? before.name + " and " + now.name
                    : "Run at " + before.time() + " and " + (run.contains(now) ? "now" : "at " + now.time()));
            comparisons.add(page);
        }
        chosen = true;
        sync(page);
    }
}
