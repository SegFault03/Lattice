package com.segfault03.ideadb.sql.inject;

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.lang.documentation.ide.IdeDocumentationTargetProvider;
import com.intellij.lang.injection.ConcatenationAwareInjector;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileTypes.PlainTextLanguage;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.ui.popup.ListPopupStepEx;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.StatusBar;
import com.intellij.openapi.wm.StatusBarWidget;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.impl.source.tree.injected.ConcatenationInjectorManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.PlatformTestUtil;
import com.segfault03.ideadb.sql.H2SqlFixtureTestCase;
import com.segfault03.ideadb.sql.binding.ChooseSqlConnectionAction;
import com.segfault03.ideadb.sql.binding.SqlConnectionWidgetFactory;
import com.segfault03.ideadb.sql.binding.SqlDialectResolver;
import com.segfault03.ideadb.sql.binding.SqlEditorRefresh;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import com.segfault03.ideadb.sql.doc.SqlDocumentationTarget;
import com.segfault03.ideadb.sql.coexist.UltimateDatabasePlugin;
import com.segfault03.ideadb.sql.lang.LatticeSqlLanguage;
import com.segfault03.ideadb.sql.settings.SqlEditorSettings;
import com.segfault03.ideadb.sql.binding.SqlBindingsState;
import com.segfault03.ideadb.sql.validate.LatticeSqlSyntaxInspection;
import com.segfault03.ideadb.sql.validate.LatticeSqlUnknownColumnInspection;
import com.segfault03.ideadb.sql.validate.LatticeSqlUnknownTableInspection;
import com.segfault03.ideadb.sql.validate.SqlDiagnostic;
import com.segfault03.ideadb.sql.validate.SqlValidation;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** SQL in Java strings, in a Java-enabled fixture: what gets injected, with what text, and that the editor features follow. */
public class SqlInjectionJavaFixtureTest extends H2SqlFixtureTestCase {
    @Override protected String[] schemaStatements() {
        return new String[] {
                "CREATE TABLE AUTHORS (ID INTEGER NOT NULL PRIMARY KEY, NAME VARCHAR(40))",
                "CREATE TABLE BOOKS (ID INTEGER NOT NULL PRIMARY KEY, TITLE VARCHAR(60), AUTHOR_ID INTEGER NOT NULL, "
                        + "FOREIGN KEY (AUTHOR_ID) REFERENCES AUTHORS (ID))"};
    }

    /**
     * The SQL text injected at the caret, or null when the caret is not in injected SQL. The fixture hands back the
     * injected file when the caret is inside an injection, as the IDE's own editor does.
     */
    private String injectedAtCaret(String source) {
        myFixture.configureByText("A.java", source);
        PsiFile file = myFixture.getFile();
        return file.getLanguage().isKindOf(LatticeSqlLanguage.INSTANCE) ? file.getText() : null;
    }

    private String inClass(String members) { return "import java.sql.*;\nclass A {\n" + members + "\n}"; }

    public void testAJdbcCallsStringIsSqlEvenWhenTheTextIsOdd() {
        assertEquals("select ? from dual", injectedAtCaret(inClass("void f(Connection c) throws Exception { c.prepareStatement(\"select ? from <caret>dual\"); }")));
        assertEquals("call do_it(?)", injectedAtCaret(inClass("void f(Connection c) throws Exception { c.prepareCall(\"call do_<caret>it(?)\"); }")));
    }

    /** The IDE's SQL support and SQL plugins inject through the same point; the first to take a string keeps it. */
    public void testAnotherInjectorOfTheSameStringDoesNotTakeItFromLattice() {
        ConcatenationAwareInjector other = (registrar, operands) -> {
            if (!(operands[0] instanceof PsiLanguageInjectionHost host)) return;
            registrar.startInjecting(PlainTextLanguage.INSTANCE)
                    .addPlace(null, null, host, ElementManipulators.getValueTextRange(host)).doneInjecting();
        };
        ConcatenationInjectorManager.EP_NAME.getPoint(getProject()).registerExtension(other, getTestRootDisposable());
        assertEquals("select name from users", injectedAtCaret(inClass(
                "void f(Connection c) throws Exception { c.prepareStatement(\"select name from us<caret>ers\"); }")));
    }

    public void testAStringThatLooksLikeSqlIsInjectedAnywhere() {
        assertEquals("select * from orders where id = ?", injectedAtCaret(inClass("String q = \"select * from ord<caret>ers where id = ?\";")));
    }

    public void testAPlainQueryHeldInAVariableOrConstantIsSqlWhenAJdbcCallTakesIt() {
        String query = "select name from us<caret>ers";
        assertEquals("select name from users", injectedAtCaret(inClass(
                "void f(Connection c) throws Exception { String q = \"" + query + "\"; c.prepareStatement(q); }")));
        assertEquals("select name from users", injectedAtCaret(inClass(
                "void f(Connection c) throws Exception { String q; q = \"select name \" + \"from us<caret>ers\"; c.prepareStatement(q.trim()); }")));
        assertEquals("select name from users", injectedAtCaret(inClass(
                "static final String Q = \"" + query + "\"; void f(Connection c) throws Exception { c.prepareStatement(Q); }")));
    }

    public void testAVariableThatNoJdbcCallTakesOrThatIsAppendedToGoesByItsText() {
        assertNull(injectedAtCaret(inClass("void f() { String q = \"select name from us<caret>ers\"; System.out.println(q); }")));
        assertNull(injectedAtCaret(inClass(
                "void f(Connection c, String t) throws Exception { String q = \"select name fr<caret>om \"; q += t; c.prepareStatement(q); }")));
    }

    public void testTrimmedAndConditionalArgumentsOfAJdbcCallAreSql() {
        assertEquals("select name from users", injectedAtCaret(inClass(
                "void f(Connection c) throws Exception { c.prepareStatement(\"select name from us<caret>ers\".trim()); }")));
        assertEquals("select name from users", injectedAtCaret(inClass(
                "void f(Connection c, boolean b) throws Exception { c.prepareStatement(b ? \"select name from us<caret>ers\" : \"select id from users\"); }")));
    }

    public void testProseIsLeftAlone() {
        assertNull(injectedAtCaret(inClass("String s = \"Select an item fr<caret>om the list\";")));
        assertNull(injectedAtCaret(inClass("void f() { System.out.println(\"Update the sett<caret>ings to apply your changes\"); }")));
    }

    public void testCommonMethodNamesNeedAStatementLookingString() {
        assertNull(injectedAtCaret(inClass("void f(Task t) { t.update(\"order<caret>s\"); }")));
        assertEquals("update orders set total = 1", injectedAtCaret(inClass("void f(Jdbc j) { j.update(\"update ord<caret>ers set total = 1\"); }")));
    }

    public void testAConcatenationIsOneInjectionWithPlaceholdersForTheUnknownParts() {
        String source = inClass("String f(String t, int id) { return \"select * from \" + t + \" where id = \" + id + \" and x = ?\"; }");
        assertEquals("select * from ? where id = ? and x = ?", injectedAtCaret(source.replace("\" where id", "\" wh<caret>ere id")));
        assertEquals("select * from ? where id = ? and x = ?", injectedAtCaret(source.replace("select * from", "sel<caret>ect * from")));
        assertEquals("select * from ? where id = ? and x = ?", injectedAtCaret(source.replace("and x = ?", "and <caret>x = ?")));
    }

    public void testAConcatenationOfOnlyLiteralsAcrossLines() {
        String text = injectedAtCaret(inClass("String q = \"select o.id \"\n + \" from orders o \"\n + \"where o.<caret>id = ?\";"));
        assertEquals("select o.id  from orders o where o.id = ?", text);
    }

    public void testATextBlock() {
        String text = injectedAtCaret(inClass("String q = \"\"\"\n    select o.<caret>id\n      from orders o\n    \"\"\";"));
        assertNotNull(text);
        assertTrue(text, text.contains("select o.id") && text.contains("from orders o"));
    }

    /** The Database plugin injects its own SQL into strings marked with a language comment, ahead of Lattice's: the conflict docs/SQL_EDITOR.md describes. */
    private static boolean databasePluginTakesMarkedStrings() {
        return UltimateDatabasePlugin.presence() != UltimateDatabasePlugin.Presence.ABSENT;
    }

    public void testALanguageAnnotationOrCommentMakesAnyStringSql() {
        if (databasePluginTakesMarkedStrings()) {
            assertEquals("anything goes here", injectedAtCaret(inClass("@Language(\"SQL\") String q = \"anything go<caret>es here\";")));
            assertNull(injectedAtCaret(inClass("// language=SQL\nString q = \"anything go<caret>es here\";")));
            assertNull(injectedAtCaret(inClass("void f() {\n  //language=PostgreSQL\n  String q = \"anything go<caret>es here\";\n}")));
            return;
        }
        assertEquals("anything goes here", injectedAtCaret(inClass("@Language(\"SQL\") String q = \"anything go<caret>es here\";")));
        assertEquals("anything goes here", injectedAtCaret(inClass("// language=SQL\nString q = \"anything go<caret>es here\";")));
        assertEquals("anything goes here", injectedAtCaret(inClass("void f() {\n  //language=PostgreSQL\n  String q = \"anything go<caret>es here\";\n}")));
        assertNull(injectedAtCaret(inClass("@Language(\"RegExp\") String q = \"anything go<caret>es here\";")));
    }

    public void testANotSqlCommentSuppressesEvenAKnownCall() {
        assertNull(injectedAtCaret(inClass("// lattice:not-sql\nString q = \"select * from ord<caret>ers where id = ?\";")));
        assertNull(injectedAtCaret(inClass("void f(Connection c) throws Exception {\n  // lattice:not-sql\n  c.prepareStatement(\"select ? from <caret>dual\");\n}")));
    }

    public void testANativeQueryAnnotationIsSql() {
        assertEquals("select * from orders where id = ?1", injectedAtCaret(inClass("@Query(value = \"select * from ord<caret>ers where id = ?1\", nativeQuery = true)\nvoid f() {}")));
        assertNull("A JPQL @Query is not SQL", injectedAtCaret(inClass("@Query(\"from Ord<caret>er where id = ?1\")\nvoid f() {}")));
    }

    public void testEachTierCanBeSwitchedOff() {
        var settings = SqlEditorSettings.getInstance();
        settings.setInjectContent(false);
        assertNull(injectedAtCaret(inClass("String q = \"select * from ord<caret>ers where id = ?\";")));
        assertNotNull("known calls still work", injectedAtCaret(inClass("void f(Jdbc j) { j.queryForList(\"select ? from <caret>dual\"); }")));
        settings.setInjectKnownCalls(false);
        assertNull(injectedAtCaret(inClass("void f(Jdbc j) { j.queryForList(\"select ? from <caret>dual2\"); }")));
        assertNotNull("explicit annotations still work", injectedAtCaret(inClass("@Language(\"SQL\") String q = \"x y <caret>z\";")));
        settings.setInjectExplicit(false);
        // a changed text, so the platform does not reuse the injection it computed under the previous settings
        assertNull(injectedAtCaret(inClass("@Language(\"SQL\") String q = \"x y <caret>zz\";")));
    }

    public void testTheWholeFeatureCanBeSwitchedOff() {
        SqlEditorSettings.getInstance().setInjection(false);
        assertNull(injectedAtCaret(inClass("String q = \"select * from ord<caret>ers where id = ?\";")));
    }

    public void testTheKnownCallListIsEditable() {
        SqlEditorSettings.getInstance().knownCalls("runSql");
        assertNotNull(injectedAtCaret(inClass("void f(Db d) { d.runSql(\"just <caret>some text\"); }")));
        assertNull(injectedAtCaret(inClass("void f(Connection c) throws Exception { c.prepareStatement(\"just <caret>some text\"); }")));
    }

    // ---- editor features inside the string -------------------------------------------------------------------------

    private List<String> completeIn(String source) {
        myFixture.configureByText("A.java", source);
        var items = myFixture.completeBasic();
        return items == null ? List.of() : Arrays.stream(items).map(item -> item.getLookupString()).toList();
    }

    public void testCompletionInsideAStringUsesTheProjectsConnection() {
        loadSchema();
        var columns = completeIn(inClass("void f(Connection c) throws Exception { c.prepareStatement(\"select b.<caret> from books b\"); }"));
        assertEquals(columns.toString(), List.of("AUTHOR_ID", "ID", "TITLE"), columns);
        var tables = completeIn(inClass("void f(Connection c) throws Exception { c.prepareStatement(\"select * from <caret>\"); }"));
        assertTrue(tables.toString(), tables.containsAll(List.of("AUTHORS", "BOOKS")));
    }

    public void testCompletionInAConcatenationSeesTablesFromEarlierLiterals() {
        loadSchema();
        var columns = completeIn(inClass("String f(int id) { return \"select b.<caret> \" + \" from books b where b.id = \" + id; }"));
        assertEquals(columns.toString(), List.of("AUTHOR_ID", "ID", "TITLE"), columns);
    }

    public void testHoverInsideAStringShowsTheTable() {
        loadSchema();
        myFixture.configureByText("A.java", inClass("String q = \"select * from <caret>books where id = ?\";"));
        // Quick Documentation hands the provider the injected editor and file, with the offset inside the injection.
        var targets = IdeDocumentationTargetProvider.getInstance(getProject())
                .documentationTargets(myFixture.getEditor(), myFixture.getFile(), myFixture.getCaretOffset());
        assertEquals(targets.toString(), 1, targets.size());
        String html = ((SqlDocumentationTarget) targets.get(0)).html();
        assertTrue(html, html.replaceAll("<[^>]*>", "").contains("PUBLIC.BOOKS"));
    }

    public void testTheJavaFilesBindingGivesTheInjectedSqlItsDialect() {
        myFixture.configureByText("A.java", inClass("String q = \"select * from <caret>books where id = ?\";"));
        var injected = myFixture.getFile();
        var virtual = injected.getVirtualFile();
        var hostFile = InjectedLanguageManager.getInstance(getProject()).getTopLevelFile(injected).getVirtualFile();
        assertEquals("the sole connection applies", SqlDialects.H2, SqlDialectResolver.resolve(getProject(), virtual));

        SqlBindingsState.getInstance(getProject()).bindFileToDialect(hostFile, SqlDialects.POSTGRESQL.id());
        assertEquals("a binding on the Java file applies to the SQL inside it", SqlDialects.POSTGRESQL, SqlDialectResolver.resolve(getProject(), virtual));
    }

    // ---- intentions ------------------------------------------------------------------------------------------------

    /** What the intention changed is in the source file, whose editor the fixture hides while the caret is inside SQL. */
    private Document hostDocument() {
        var top = InjectedLanguageManager.getInstance(getProject()).getTopLevelFile(myFixture.getFile());
        return PsiDocumentManager.getInstance(getProject()).getDocument(top);
    }

    private boolean isSqlNow(PsiFile top) {
        PsiDocumentManager.getInstance(getProject()).commitAllDocuments();
        // comments are injection hosts too; the string is the one that is not a comment
        var host = PsiTreeUtil.findChildrenOfType(top, PsiLanguageInjectionHost.class).stream()
                .filter(candidate -> !(candidate instanceof PsiComment)).findFirst().orElseThrow();
        var files = InjectedLanguageManager.getInstance(getProject()).getInjectedPsiFiles(host);
        return files != null && files.stream().anyMatch(pair -> pair.first.getLanguage().isKindOf(LatticeSqlLanguage.INSTANCE));
    }

    private IntentionAction intention(String name) {
        return myFixture.getAvailableIntentions().stream().filter(action -> action.getText().equals(name)).findFirst().orElse(null);
    }

    public void testTheNotSqlIntentionMarksAnInjectedStringAndTheStringStopsBeingSql() {
        myFixture.configureByText("A.java", inClass("void f() {\n    String q = \"select * from ord<caret>ers where id = ?\";\n}"));
        var action = intention("Do not treat this string as SQL");
        assertNotNull("offered inside SQL the plugin found by itself", action);
        assertNull("the opposite is not offered", intention("Treat this string as SQL"));
        var top = InjectedLanguageManager.getInstance(getProject()).getTopLevelFile(myFixture.getFile());
        var doc = hostDocument();
        myFixture.launchAction(action);
        String text = doc.getText();
        assertTrue(text, text.contains("    // lattice:not-sql\n    String q = \"select * from orders"));
        assertFalse("the string is no longer SQL", isSqlNow(top));
    }

    public void testTheAsSqlIntentionMarksAProseLikeStringAndTheStringBecomesSql() {
        myFixture.configureByText("A.java", inClass("void f() {\n    String q = \"anything go<caret>es here\";\n}"));
        assertNull(intention("Do not treat this string as SQL"));
        var action = intention("Treat this string as SQL");
        assertNotNull(action);
        var top = InjectedLanguageManager.getInstance(getProject()).getTopLevelFile(myFixture.getFile());
        var doc = hostDocument();
        myFixture.launchAction(action);
        assertTrue(doc.getText().contains("    // language=SQL\n    String q = \"anything goes here\""));
        assertEquals("the string is SQL now", !databasePluginTakesMarkedStrings(), isSqlNow(top));
    }

    public void testTheIntentionIsOfferedInAMultiLineCallAboveTheWholeStatement() {
        myFixture.configureByText("A.java", inClass("void f(Jdbc j) {\n    j.queryForList(\n        \"select * from ord<caret>ers where id = ?\",\n        1);\n}"));
        var doc = hostDocument();
        myFixture.launchAction(intention("Do not treat this string as SQL"));
        assertTrue(doc.getText().contains("    // lattice:not-sql\n    j.queryForList("));
    }

    public void testNoIntentionOutsideAString() {
        myFixture.configureByText("A.java", inClass("void <caret>f() {}"));
        assertNull(intention("Do not treat this string as SQL"));
        assertNull(intention("Treat this string as SQL"));
    }

    public void testTheFileConnectionActionIsOfferedInsideSqlStringsOnly() {
        var action = new ChooseSqlConnectionAction();
        myFixture.configureByText("A.java", inClass("String q = \"select * from <caret>books where id = ?\";"));
        assertTrue("inside a SQL string", myFixture.testAction(action).isEnabledAndVisible());
        myFixture.configureByText("B.java", inClass("String p = \"Select an item <caret>from the list\";"));
        assertFalse("inside a string that is not SQL", myFixture.testAction(action).isEnabledAndVisible());
    }

    public void testAskingWhetherAFileHostsSqlTakesItsOwnReadAction() throws Exception {
        myFixture.configureByText("A.java", inClass("String q = \"select * from books\";"));
        myFixture.doHighlighting();
        var file = myFixture.getFile().getVirtualFile();
        // The status bar asks from the EDT, which holds no read lock of its own; a pooled thread has none either.
        boolean hosts = com.intellij.openapi.application.ApplicationManager.getApplication()
                .executeOnPooledThread(() -> com.segfault03.ideadb.sql.binding.SqlInjectionHosts.hostsSql(getProject(), file)).get();
        assertTrue(hosts);
    }

    public void testTheStatusBarEntryShowsForASourceFileOnlyWhileItHostsSql() {
        var widget = new SqlConnectionWidgetFactory().createWidget(getProject());
        Disposer.register(getTestRootDisposable(), widget);
        var presentation = (StatusBarWidget.MultipleTextValuesPresentation) widget.getPresentation();

        myFixture.configureByText("Plain.java", inClass("String s = \"hello\";"));
        myFixture.doHighlighting();
        assertEquals("No SQL in the file, no entry", "", presentation.getSelectedValue());
        assertNull(presentation.getPopup());

        var host = myFixture.configureByText("A.java", inClass("void f(Connection c) throws Exception { c.prepareStatement(\"select * from books\"); }"));
        myFixture.doHighlighting();
        assertEquals("SQL: H2 \u00b7 fixture H2", presentation.getSelectedValue());
        assertNotNull(presentation.getTooltipText());

        // Choosing there binds the Java file, which is what injected SQL resolves through.
        var popup = (com.intellij.openapi.ui.popup.ListPopup) presentation.getPopup();
        assertNotNull(popup);
        try {
            @SuppressWarnings("unchecked") var step = (ListPopupStepEx<Object>) popup.getListStep();
            Object generic = step.getValues().stream().filter(row -> row.toString().equals("Generic SQL")).findFirst().orElseThrow();
            step.onChosen(generic, true);
            step.getFinalRunnable().run();
        } finally {
            popup.dispose();
        }
        assertEquals(SqlDialects.ANSI.id(), SqlBindingsState.getInstance(getProject()).fileBinding(host.getVirtualFile()).dialectId);
        assertEquals("SQL: Generic SQL", presentation.getSelectedValue());
    }

    public void testTheStatusBarEntryCanBeReadWithoutAReadLock() throws Exception {
        var widget = new SqlConnectionWidgetFactory().createWidget(getProject());
        Disposer.register(getTestRootDisposable(), widget);
        var presentation = (StatusBarWidget.MultipleTextValuesPresentation) widget.getPresentation();
        myFixture.configureByText("A.java", inClass("void f(Connection c) throws Exception { c.prepareStatement(\"select * from books\"); }"));
        myFixture.doHighlighting();
        // The status bar reads its widgets on the EDT without a read lock, as a pooled thread has none.
        var read = com.intellij.openapi.application.ApplicationManager.getApplication().executeOnPooledThread(
                () -> presentation.getSelectedValue() + "|" + presentation.getTooltipText());
        assertTrue(read.get(), read.get().startsWith("SQL: H2"));
    }

    /** The sequence in the IDE: the file is selected and the bar reads an empty entry; injections appear only after the daemon ran. */
    public void testTheStatusBarIsRefreshedWhenTheDaemonFinishesOverASourceFile() {
        var updates = new ArrayList<String>();
        var statusBar = (StatusBar) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {StatusBar.class}, (proxy, method, args) -> {
                    if (method.getName().equals("updateWidget") && args != null && args.length == 1 && args[0] instanceof String id) updates.add(id);
                    return method.getReturnType() == boolean.class ? Boolean.FALSE : null;
                });
        var factory = new SqlConnectionWidgetFactory();
        var widget = factory.createWidget(getProject());
        Disposer.register(getTestRootDisposable(), widget);
        widget.install(statusBar);
        var presentation = (StatusBarWidget.MultipleTextValuesPresentation) widget.getPresentation();

        myFixture.configureByText("A.java", inClass("void f(Connection c) throws Exception { c.prepareStatement(\"select * from books\"); }"));
        assertEquals("Just selected, nothing is injected yet, and the bar reads this", "", presentation.getSelectedValue());
        updates.clear();

        myFixture.doHighlighting();
        getProject().getMessageBus().syncPublisher(DaemonCodeAnalyzer.DAEMON_EVENT_TOPIC).daemonFinished();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();

        assertFalse("the daemon finishing asks the bar to read the entry again", updates.isEmpty());
        assertEquals(factory.getId(), updates.get(0));
        assertEquals("SQL: H2 \u00b7 fixture H2", presentation.getSelectedValue());

        updates.clear();
        getProject().getMessageBus().syncPublisher(DaemonCodeAnalyzer.DAEMON_EVENT_TOPIC).daemonFinished();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertTrue("and does not repeat it while nothing changed", updates.isEmpty());
    }

    public void testInjectionDoesNotNeedIndexesAndSurvivesIndexing() {
        DumbModeTestUtils.runInDumbModeSynchronously(getProject(), () -> {
            assertTrue(DumbService.isDumb(getProject()));
            // A call by name and a content match need no resolve; an assignment to a variable would, and must not throw.
            assertEquals("select ? from dual", injectedAtCaret(inClass("void f(Jdbc j) { j.queryForList(\"select ? from <caret>dual\"); }")));
            assertEquals("select * from orders where id = ?", injectedAtCaret(inClass("String q;\nvoid f() { q = \"select * from ord<caret>ers where id = ?\"; }")));
            assertNull(injectedAtCaret(inClass("String s = \"x y <caret>z\";")));
        });
    }

    // ---- validation inside strings -----------------------------------------------------------------------------------

    private List<String> problemsIn(String source) {
        myFixture.enableInspections(LatticeSqlSyntaxInspection.class,
                LatticeSqlUnknownTableInspection.class, LatticeSqlUnknownColumnInspection.class);
        myFixture.configureByText("A.java", source);
        return myFixture.doHighlighting().stream().filter(info -> info.getSeverity().compareTo(HighlightSeverity.WEAK_WARNING) >= 0)
                .map(info -> info.getDescription()).filter(d -> d != null && (d.startsWith("Unknown") || d.contains("expected") || d.startsWith("Unmatched") || d.startsWith("Unclosed"))).toList();
    }

    public void testASqlStringIsValidatedLikeAFile() {
        loadSchema();
        assertEquals(List.of(), problemsIn(inClass("String q = \"select a.name from authors a join books b on b.author_id = a.id where b.title = ?\";")));
        var found = problemsIn(inClass("String q = \"select * from authorz where id = ?\";"));
        assertEquals(found.toString(), 1, found.size());
        assertTrue(found.get(0), found.get(0).contains("authorz"));
        assertEquals(1, problemsIn(inClass("String q = \"select titel from books where id = ?\";")).size());
        assertEquals(1, problemsIn(inClass("String q = \"select * from books where\";")).size());
    }

    public void testAStringPassedToAJdbcCallInATryResourceIsValidated() {
        loadSchema();
        myFixture.enableInspections(LatticeSqlSyntaxInspection.class);
        myFixture.configureByText("A.java", inClass("void f(Connection c) throws SQLException {\n"
                + "  try (Statement s = c.createStatement();\n"
                + "       ResultSet r = s.executeQuery(\n"
                + "           \"SELECT name, COUNT(*) AS n FROM authors ORDER BY name GROUP BY name\")) {\n"
                + "  }\n}"));
        var found = myFixture.doHighlighting().stream().map(info -> info.getDescription())
                .filter(d -> d != null && d.contains("cannot come after")).toList();
        assertEquals(found.toString(), 1, found.size());
    }

    public void testEditingAStringRevalidatesIt() {
        loadSchema();
        myFixture.enableInspections(LatticeSqlSyntaxInspection.class);
        myFixture.configureByText("A.java", inClass("void f(Statement s) throws SQLException {\n"
                + "  s.executeQuery(\"SELECT name FROM authors GROUP BY name ORDER BY name\");\n}"));
        assertEquals(List.of(), clauseOrderProblems());
        // Move GROUP BY after ORDER BY by editing the Java file, as in the editor.
        Document document = myFixture.getEditor().getDocument();
        int group = document.getText().indexOf("GROUP BY name ");
        WriteCommandAction.runWriteCommandAction(getProject(), () -> document.deleteString(group, group + "GROUP BY name ".length()));
        PsiDocumentManager.getInstance(getProject()).commitAllDocuments();
        assertEquals(List.of(), clauseOrderProblems());
        int end = document.getText().indexOf("\");");
        WriteCommandAction.runWriteCommandAction(getProject(), () -> document.insertString(end, " GROUP BY name"));
        PsiDocumentManager.getInstance(getProject()).commitAllDocuments();
        assertEquals(document.getText(), 1, clauseOrderProblems().size());
    }

    private List<String> clauseOrderProblems() {
        return myFixture.doHighlighting().stream().map(info -> info.getDescription())
                .filter(d -> d != null && d.contains("cannot come after")).toList();
    }

    public void testAStringBuiltFromUnknownPartsIsNotJudged() {
        loadSchema();
        assertEquals(List.of(), problemsIn(inClass("String f(String cols) { return \"select \" + cols + \" from authorz where x = 1\"; }")));
        assertEquals(List.of(), problemsIn(inClass("String f(String t) { return \"select * from \" + t + \" where\"; }")));
        // joined literals only are one statement and are judged
        assertEquals(1, problemsIn(inClass("String q = \"select * \" + \"from authorz\";")).size());
    }

    public void testAStringWithAnEscapeIsNotJudged() {
        loadSchema();
        assertEquals(List.of(), problemsIn(inClass("String q = \"select *\\nfrom authorz\";")));
    }

    public void testThePreviewOfTheQuickFixShowsTheReplacementInAString() {
        loadSchema();
        myFixture.enableInspections(LatticeSqlUnknownColumnInspection.class);
        myFixture.configureByText("A.java", inClass("String q = \"select titel<caret> from books where id = ?\";"));
        myFixture.doHighlighting();
        var fix = myFixture.findSingleIntention("Replace with 'TITLE'");
        String preview = myFixture.getIntentionPreviewText(fix);
        assertEquals("select TITLE from books where id = ?", preview);
        myFixture.launchAction(fix);
        assertTrue(hostDocument().getText(), hostDocument().getText().contains("\"select TITLE from books where id = ?\""));
    }

    // ---- bindings and open source files ------------------------------------------------------------------------------

    private List<SqlDiagnostic> diagnosticsInInjected() {
        var top = myFixture.getFile();
        top = InjectedLanguageManager.getInstance(getProject()).getTopLevelFile(top);
        PsiDocumentManager.getInstance(getProject()).commitAllDocuments();
        var host = PsiTreeUtil.findChildrenOfType(top, PsiLanguageInjectionHost.class).stream()
                .filter(candidate -> !(candidate instanceof PsiComment)).findFirst().orElseThrow();
        var injected = InjectedLanguageManager.getInstance(getProject()).getInjectedPsiFiles(host).get(0).first;
        return SqlValidation.diagnostics((PsiFile) injected);
    }

    public void testChangingTheFilesBindingChangesTheValidationOfItsSqlWithoutEditingIt() {
        loadSchema();
        myFixture.configureByText("A.java", inClass("String q = \"select * from authorz where id = ?\";"));
        var hostFile = InjectedLanguageManager.getInstance(getProject()).getTopLevelFile(myFixture.getFile()).getVirtualFile();
        assertEquals("the sole connection judges the table", 1, diagnosticsInInjected().stream()
                .filter(d -> d.kind() == SqlDiagnostic.Kind.UNKNOWN_TABLE).count());

        SqlBindingsState.getInstance(getProject()).bindFileToDialect(hostFile, SqlDialects.POSTGRESQL.id());
        assertEquals("a dialect without a connection has no schema to judge by", 0, diagnosticsInInjected().stream()
                .filter(d -> d.kind() == SqlDiagnostic.Kind.UNKNOWN_TABLE).count());

        SqlBindingsState.getInstance(getProject()).bindFileToConnection(hostFile, h2.getId());
        assertEquals(1, diagnosticsInInjected().stream()
                .filter(d -> d.kind() == SqlDiagnostic.Kind.UNKNOWN_TABLE).count());
    }

    public void testRefreshingAllRestartsTheHighlightingOfOpenSourceFiles() {
        loadSchema();
        myFixture.enableInspections(LatticeSqlUnknownTableInspection.class);
        myFixture.configureByText("A.java", inClass("String q = \"select * from authorz where id = ?\";"));
        var hostFile = InjectedLanguageManager.getInstance(getProject()).getTopLevelFile(myFixture.getFile()).getVirtualFile();
        assertEquals(1, myFixture.doHighlighting().stream().filter(info -> info.getDescription() != null && info.getDescription().startsWith("Unknown table")).count());

        SqlBindingsState.getInstance(getProject()).bindFileToDialect(hostFile, SqlDialects.POSTGRESQL.id());
        SqlEditorRefresh.refreshAll(getProject());
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(0, myFixture.doHighlighting().stream().filter(info -> info.getDescription() != null && info.getDescription().startsWith("Unknown table")).count());
    }
}
