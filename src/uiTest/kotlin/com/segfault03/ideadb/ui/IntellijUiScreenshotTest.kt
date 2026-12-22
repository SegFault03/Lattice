package com.segfault03.ideadb.ui

import com.intellij.driver.sdk.invokeAction
import com.intellij.driver.sdk.ui.ui
import com.intellij.driver.client.Driver
import com.intellij.driver.client.Remote
import com.intellij.driver.sdk.FileEditorManager
import com.intellij.driver.sdk.openFile
import com.intellij.driver.sdk.singleProject
import com.intellij.driver.model.OnDispatcher
import com.intellij.driver.sdk.ui.components.UiComponent.Companion.waitFound
import com.intellij.driver.sdk.ui.components.UiComponent
import com.intellij.driver.sdk.ui.components.common.IdeaFrameUI
import com.intellij.driver.sdk.ui.components.common.ideFrame
import com.intellij.driver.sdk.ui.components.elements.DialogUiComponent
import com.intellij.driver.sdk.ui.components.elements.JComboBoxUiComponent
import com.intellij.driver.sdk.ui.components.elements.JTableUiComponent
import com.intellij.driver.sdk.ui.components.elements.JTextFieldUI
import com.intellij.driver.sdk.ui.components.elements.JTextComponent
import com.intellij.driver.sdk.ui.components.elements.JListUiComponent
import com.intellij.driver.sdk.ui.components.elements.JTreeUiComponent
import com.intellij.driver.sdk.ui.components.elements.waitForNoOpenedDialogs
import com.intellij.driver.sdk.ui.remote.Window
import com.intellij.driver.sdk.waitForIndicators
import com.intellij.ide.starter.driver.engine.runIdeWithDriver
import com.intellij.ide.starter.ide.installer.ExistingIdeInstaller
import com.intellij.ide.starter.junit5.hyphenateWithClass
import com.intellij.ide.starter.models.IdeInfo
import com.intellij.ide.starter.models.TestCase
import com.intellij.ide.starter.plugins.PluginConfigurator
import com.intellij.ide.starter.project.LocalProjectInfo
import com.intellij.ide.starter.runner.CurrentTestMethod
import com.intellij.ide.starter.runner.Starter
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import com.intellij.driver.sdk.ui.components.elements.JLabelUiComponent
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.Rectangle
import java.awt.Point
import java.awt.Robot
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.writeText
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class IntellijUiScreenshotTest {
    private var repaintIdeBeforeCapture: (() -> Unit)? = null

    @Test
    fun captureLatticeToolWindowFromRealIde() {
        val projectDirectory = Path.of(System.getProperty("user.dir"), "build", "ui-test-project")
        Files.createDirectories(projectDirectory)
        projectDirectory.resolve(".idea").toFile().deleteRecursively()
        projectDirectory.resolve("README.md").writeText("Temporary project opened for the Lattice IDE UI screenshot test.\n")
        projectDirectory.resolve("pom.xml").writeText("""
            <project xmlns="http://maven.apache.org/POM/4.0.0">
              <modelVersion>4.0.0</modelVersion>
              <groupId>example</groupId><artifactId>lattice-ui-test</artifactId><version>1.0.0</version>
              <properties><mysql.version>8.4.0</mysql.version><hsqldb.version>2.7.2</hsqldb.version></properties>
              <dependencies>
                <dependency><groupId>com.mysql</groupId><artifactId>mysql-connector-j</artifactId><version>${'$'}{mysql.version}</version></dependency>
                <dependency><groupId>org.hsqldb</groupId><artifactId>hsqldb</artifactId><version>${'$'}{hsqldb.version}</version></dependency>
              </dependencies>
            </project>
        """.trimIndent())

        val screenshotsDirectory = Path.of(requireNotNull(System.getProperty("ui.screenshot.dir")))
        val review = System.getProperty("ui.review.enabled").toBoolean()
        val styleOnly = System.getProperty("ui.style.only").toBoolean()
        val sourceFilterOnly = System.getProperty("ui.sourceFilter.only").toBoolean()
        val explorerSearchOnly = System.getProperty("ui.explorerSearch.only").toBoolean()
        val homeOnly = System.getProperty("ui.home.only").toBoolean()
        val alterTableOnly = System.getProperty("ui.alterTable.only").toBoolean()
        val createTableOnly = System.getProperty("ui.createTable.only").toBoolean()
        val cellDetailsOnly = System.getProperty("ui.cellDetails.only").toBoolean()
        val sqlEditorOnly = System.getProperty("ui.sqlEditor.only").toBoolean()
        val sqlScriptOnly = System.getProperty("ui.sqlScript.only").toBoolean()
        val gridNavigationOnly = System.getProperty("ui.gridNavigation.only").toBoolean()
        val columnLayoutOnly = System.getProperty("ui.columnLayout.only").toBoolean()
        val columnLayoutResults = mutableListOf<String>()
        val valueEditorsOnly = System.getProperty("ui.valueEditors.only").toBoolean()
        val valueEditorResults = mutableListOf<String>()
        var columnLayoutSnapshot: ColumnLayoutSnapshot? = null
        val postgresPort = Integer.getInteger("ui.postgres.port", 0)
        val postgres = postgresPort > 0
        val h2 = System.getProperty("ui.h2.enabled", "false").toBoolean()
        check(!h2 || !postgres) { "Choose only one database fixture" }
        val postgresPassword = System.getProperty("ui.postgres.password", "lattice-test")
        val peopleSql = if (postgres) "\"public\".\"LATTICE_PEOPLE\"" else if (h2) "\"PUBLIC\".\"LATTICE_PEOPLE\"" else "PUBLIC.LATTICE_PEOPLE"
        val themeId = System.getProperty("ui.theme.id", "ExperimentalDark")
        var downloadedButtonEnabledAfterModeSwitch: Boolean? = null
        screenshotsDirectory.toFile().deleteRecursively()
        Files.createDirectories(screenshotsDirectory)
        val mavenRepository = Path.of(requireNotNull(System.getProperty("ui.maven.repository"))).toAbsolutePath()
        check(Files.isRegularFile(mavenRepository.resolve("org/hsqldb/hsqldb/2.7.2/hsqldb-2.7.2.jar"))) {
            "Expected the HSQLDB Maven fixture in $mavenRepository"
        }
        check(listOf("9.0.0", "8.4.0", "8.0.33").all { version ->
            Files.isRegularFile(mavenRepository.resolve("com/mysql/mysql-connector-j/$version/mysql-connector-j-$version.jar"))
        }) { "Expected the MySQL Connector/J Maven fixtures in $mavenRepository" }
        Files.createDirectories(projectDirectory.resolve(".idea"))
        projectDirectory.resolve(".idea/.name").writeText("lattice-ui-test")
        // JDBC dependencies are supplied locally. Resolving Maven build plugins
        // over the network can otherwise keep startup indicators busy for minutes.
        projectDirectory.resolve(".idea/workspace.xml").writeText("""
            <project version="4"><component name="MavenImportPreferences">
              <option name="generalSettings"><MavenGeneralSettings>
                <option name="workOffline" value="true"/>
                <option name="localRepository" value="${mavenRepository.toString().replace("&", "&amp;").replace("\"", "&quot;")}"/>
              </MavenGeneralSettings></option>
            </component></project>
        """.trimIndent())

        val ideHome = Path.of(requireNotNull(System.getProperty("ui.ide.home")))
        val productCode = System.getProperty("ui.ide.product", "IC")
        // Named arguments, because Starter's product catalog and this constructor differ between the IDE targets.
        val ideInfo = IdeInfo(
            productCode = productCode,
            platformPrefix = if (productCode == "IU") "idea" else "Idea",
            executableFileName = "idea",
            qodanaProductCode = if (productCode == "IU") "QDJVM" else "QDJVMC",
            fullName = if (productCode == "IU") "IDEA" else "IDEA Community",
            buildNumber = requireNotNull(System.getProperty("ui.ide.build")),
            version = requireNotNull(System.getProperty("ui.ide.version")),
            getInstaller = { ExistingIdeInstaller(ideHome) },
        )

        val testContext = Starter.newContext(
            CurrentTestMethod.hyphenateWithClass(),
            TestCase(ideInfo, LocalProjectInfo(projectDirectory)),
        )
        // Windows' native idea64 launcher does not consume JDK_JAVA_OPTIONS.
        // Keep the IDE and the Driver/Robot test JVM in the same coordinate space.
        testContext.applyVMOptionsPatch {
            addSystemProperty("sun.java2d.uiScale", "1.0")
            addSystemProperty("ide.ui.scale", System.getProperty("ui.scale", "1.0"))
        }
        // Starter keeps the test IDE's config between runs. Reset only this test plugin's
        // saved connections so every run begins at the same real empty-state screen.
        Files.deleteIfExists(testContext.paths.configDir.resolve("options/LatticeSettings.xml"))
        Files.createDirectories(testContext.paths.configDir.resolve("options"))
        // Starter's first-session marker triggers config migration and automatic trial
        // plugin reloads in unified IDEA. Use a normal initialized test profile.
        Files.deleteIfExists(testContext.paths.configDir.resolve("migrate.config"))
        testContext.paths.configDir.resolve("options/ide.general.xml").writeText(
            """<application><component name="GeneralSettings"><option name="showTipsOnStartup" value="false"/></component></application>""",
        )
        // IDEA's own ProxySelector supersedes JVM proxy flags. Configure the real
        // HTTP Proxy settings in this isolated profile, preserving cloud routing.
        val proxyAddress = System.getenv("HTTPS_PROXY") ?: System.getenv("HTTP_PROXY")
        val downloadFixture = if (!sourceFilterOnly && !explorerSearchOnly && !homeOnly && !alterTableOnly && !createTableOnly && !sqlEditorOnly && !sqlScriptOnly && !postgres && !System.getProperty("ui.skip.remote.downloads", "false").toBoolean())
            DriverDownloadUiFixture(proxyAddress) else null
        try {
        val configuredProxy = downloadFixture?.let { "http://127.0.0.1:${it.port}" } ?: proxyAddress
        if (!configuredProxy.isNullOrBlank()) {
            val proxy = java.net.URI.create(configuredProxy)
            testContext.paths.configDir.resolve("options/proxy.settings.xml").writeText("""
                <application><component name="HttpConfigurable">
                  <option name="USE_HTTP_PROXY" value="true"/>
                  <option name="PROXY_HOST" value="${proxy.host}"/>
                  <option name="PROXY_PORT" value="${if (proxy.port < 0) 80 else proxy.port}"/>
                  <option name="PROXY_EXCEPTIONS" value="localhost,127.0.0.1"/>
                </component></application>
            """.trimIndent())
        } else Files.deleteIfExists(testContext.paths.configDir.resolve("options/proxy.settings.xml"))
        if (downloadFixture != null) testContext.applyVMOptionsPatch {
            addSystemProperty("https.proxyHost", "127.0.0.1")
            addSystemProperty("https.proxyPort", downloadFixture.port.toString())
            addSystemProperty("http.proxyHost", "127.0.0.1")
            addSystemProperty("http.proxyPort", downloadFixture.port.toString())
        }
        testContext.paths.configDir.resolve("options/laf.xml").writeText(
            """<application><component name="LafManager" autodetect="false"><laf themeId="$themeId"/></component></application>""",
        )
        // The focused theme pass uses a real embedded DB. Delayed network probes
        // and schema/export flows belong to the complete functional review.
        val displayBounds = Rectangle(Toolkit.getDefaultToolkit().screenSize)
        assertTrue(displayBounds.width >= 1440 && displayBounds.height >= 800,
            "Real IDE UI capture requires a display of at least 1440x800; found ${displayBounds.width}x${displayBounds.height}")
        val normalWidth = minOf(1400, displayBounds.width - 40)
        val normalHeight = minOf(1000, displayBounds.height - 80)
        val narrowWidth = minOf(1000, displayBounds.width - 40)
        val narrowHeight = minOf(800, displayBounds.height - 80)
        val mediumHeight = minOf(900, displayBounds.height - 80)
        val wideWidth = minOf(1900, displayBounds.width - 20)
        val wideHeight = minOf(1000, displayBounds.height - 80)
        val jdbcFixture = if (review && !styleOnly) JdbcUiFixture(postgresPort, postgresPassword, h2) else null
        if (alterTableOnly) {
            check(jdbcFixture != null && !postgres && !h2) { "The focused inspector scenario owns its HSQLDB fixture; enable ui.review.enabled" }
            java.sql.DriverManager.getConnection(jdbcFixture.jdbcUrl,"SA","").use { conn ->
                conn.createStatement().use { statement ->
                    statement.execute("CREATE TABLE \"customers\" (\"id\" BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, \"name\" VARCHAR(120) NOT NULL, \"email\" VARCHAR(180), \"status\" VARCHAR(20) DEFAULT 'active', \"balance\" DECIMAL(10,2) DEFAULT 0)")
                    statement.execute("INSERT INTO \"customers\"(\"name\",\"email\") VALUES('Ada Lovelace','ada@example.com')")
                }
            }
        }
        if (sqlScriptOnly) {
            check(jdbcFixture != null && !postgres && !h2) { "The focused SQL script scenario owns its HSQLDB fixture; enable ui.review.enabled" }
            java.sql.DriverManager.getConnection(jdbcFixture.jdbcUrl,"SA","").use { conn ->
                conn.createStatement().use { statement ->
                    statement.execute("CREATE TABLE CUSTOMERS (ID INT PRIMARY KEY, EMAIL VARCHAR(120), TIER VARCHAR(10), LIFETIME_SPEND DECIMAL(10,2))")
                    statement.execute("CREATE TABLE ORDERS (ID INT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, CUSTOMER_ID INT, TOTAL DECIMAL(10,2), STATUS VARCHAR(20))")
                    statement.execute("INSERT INTO CUSTOMERS VALUES (1, 'ada@example.com', 'basic', 6200), (2, 'grace@example.com', 'basic', 1800)")
                }
            }
            Files.createDirectories(projectDirectory.resolve("db"))
            projectDirectory.resolve(SQL_SCRIPT_FILE).writeText(SQL_SCRIPT_TEXT)
        }
        if (sqlEditorOnly) {
            check(jdbcFixture != null && !postgres && !h2) { "The focused SQL editor scenario owns its HSQLDB fixture; enable ui.review.enabled" }
            java.sql.DriverManager.getConnection(jdbcFixture.jdbcUrl,"SA","").use { conn ->
                conn.createStatement().use { statement ->
                    statement.execute("CREATE TABLE ORDERS (ID INT PRIMARY KEY, STATUS VARCHAR(20), CUSTOMER_ID INT)")
                    statement.execute("INSERT INTO ORDERS VALUES (1, 'new', 42), (2, 'new', 7)")
                }
            }
            projectDirectory.resolve(SQL_EDITOR_FILE).writeText(SQL_EDITOR_TEXT)
            // In a source root: the IDE runs no highlighting passes, cards included, on Java files outside one.
            Files.createDirectories(projectDirectory.resolve(SQL_CARDS_FILE).parent)
            projectDirectory.resolve(SQL_CARDS_FILE).writeText(SQL_CARDS_TEXT)
            // With a project JDK java.sql resolves, and the IDE's own SQL support then claims the same strings as Lattice.
            val jdkHome = System.getProperty("java.home").replace('\\', '/')
            projectDirectory.resolve("pom.xml").let { pom ->
                pom.writeText(Files.readString(pom).replace("<properties>", "<properties><maven.compiler.release>21</maven.compiler.release>"))
            }
            projectDirectory.resolve(".idea/misc.xml").writeText("""
                <project version="4">
                  <component name="ProjectRootManager" version="2" languageLevel="JDK_21" project-jdk-name="lattice-ui-21" project-jdk-type="JavaSDK"/>
                </project>
            """.trimIndent())
            testContext.paths.configDir.resolve("options/jdk.table.xml").writeText("""
                <application><component name="ProjectJdkTable"><jdk version="2">
                  <name value="lattice-ui-21"/><type value="JavaSDK"/><version value="java version &quot;21&quot;"/>
                  <homePath value="$jdkHome"/>
                  <roots>
                    <annotationsPath><root type="composite"/></annotationsPath>
                    <classPath><root type="composite">
                      <root url="jrt://$jdkHome!/java.base" type="simple"/>
                      <root url="jrt://$jdkHome!/java.logging" type="simple"/>
                      <root url="jrt://$jdkHome!/java.sql" type="simple"/>
                    </root></classPath>
                    <javadocPath><root type="composite"/></javadocPath>
                    <sourcePath><root type="composite"/></sourcePath>
                  </roots>
                  <additional/>
                </jdk></component></application>
            """.trimIndent())
        }
        // The profile is kept between runs; the other scenarios run without a JDK.
        if (!sqlEditorOnly) Files.deleteIfExists(testContext.paths.configDir.resolve("options/jdk.table.xml"))
        if (gridNavigationOnly) {
            check(jdbcFixture != null && !postgres && !h2) { "The focused grid navigation scenario owns its HSQLDB fixture; enable ui.review.enabled" }
            seedGridNavigationFixture(jdbcFixture.jdbcUrl)
        }
        if (columnLayoutOnly) {
            check(jdbcFixture != null && !postgres && !h2) { "The focused column layout scenario owns its HSQLDB fixture; enable ui.review.enabled" }
            seedColumnLayoutFixture(jdbcFixture.jdbcUrl)
        }
        if (valueEditorsOnly) {
            check(jdbcFixture != null && !postgres && !h2) { "The focused value editor scenario owns its HSQLDB fixture; enable ui.review.enabled" }
            seedValueEditorFixture(jdbcFixture.jdbcUrl)
        }
        try {
        testContext.apply {
            PluginConfigurator(this).installPluginFromPath(
                Path.of(requireNotNull(System.getProperty("path.to.build.plugin"))),
            )
        }.runIdeWithDriver().useDriverAndCloseIde {
            waitForIndicators(5.minutes)
            val laf = service(LiveLafManager::class)
            // Newer IDEs migrate saved classic IDs to Islands on startup. Select the
            // requested installed theme explicitly and verify what actually rendered.
            if (laf.getCurrentUIThemeLookAndFeel().getId() != themeId) {
                withContext(OnDispatcher.EDT) {
                    laf.setCurrentLookAndFeel(laf.findLaf(themeId), true)
                    laf.updateUI()
                }
            }
            val actualTheme = laf.getCurrentUIThemeLookAndFeel()
            check(actualTheme.getId() == themeId) { "Requested $themeId, running ${actualTheme.getId()}" }
            val availableThemes = laf.getInstalledLookAndFeels().map { it.getName() }
            println("Actual IDE theme: ${actualTheme.getName()} ($themeId); available: $availableThemes")
            val retainedHsqlFixture = testContext.paths.systemDir
                .resolve("lattice/jdbc/hsqldb/hsqldb-2.7.3-jdk8.jar")
            Files.createDirectories(retainedHsqlFixture.parent)
            Files.copy(
                if (review) mavenRepository.resolve("org/hsqldb/hsqldb/2.7.3/hsqldb-2.7.3-jdk8.jar")
                else Path.of(System.getProperty("lattice.test.drivers"), "hsqldb-2.7.4.jar"),
                retainedHsqlFixture,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
            ideFrame {
                waitForNoOpenedDialogs()
            }

            ideFrame {
                invokeAction("com.segfault03.lattice.open")
                resize(normalWidth, normalHeight)
                toFront()
            }

            // The first IDE run raises environment notices over the real tool window.
            // Dismiss the nonmodal "Don't show again" notices through Driver so they
            // don't cover the component screenshot.
            repeat(3) {
                var dismissNotice: UiComponent? = null
                ideFrame {
                    dismissNotice = xx { byVisibleText("Don't show again") }.list().firstOrNull()
                }
                val notice = dismissNotice ?: return@repeat
                notice.click()
                Thread.sleep(250)
            }

            lateinit var pluginRoot: UiComponent
            ideFrame {
                pluginRoot = x { byJavaClass("com.segfault03.ideadb.ui.DatabaseMainPanel") }.waitFound()
            }
            // The first-run explorer has one link per data source; measure the first.
            lateinit var jetBrainsActionLink: UiComponent
            waitUntil("first-run data source links") {
                pluginRoot.xx { byJavaClass("com.intellij.ui.components.ActionLink") }.list().firstOrNull()
                    ?.also { jetBrainsActionLink = it } != null
            }
            val jetBrainsActionLinkBounds = Rectangle(jetBrainsActionLink.component.getBounds())

            Thread.sleep(1000)

            var ideFrameBounds = Rectangle()
            ideFrame { ideFrameBounds = component.getBounds() }
            val rootLocation = pluginRoot.component.getLocationOnScreen()
            val rootBounds = Rectangle(rootLocation.x, rootLocation.y, pluginRoot.component.width, pluginRoot.component.height)
            assertTrue(rootBounds.width > 0 && rootBounds.height > 0, "Lattice tool-window root must have a visible size")
            assertTrue(displayBounds.contains(rootBounds), "Lattice tool-window root must be inside the virtual display")
            assertTrue(jetBrainsActionLink.component.width > 0, "Expected the production ActionLink inside DatabaseMainPanel")

            val robot = Robot()
            savePng(screenshotsDirectory.resolve("full-ide.png"), robot.createScreenCapture(displayBounds))

            lateinit var frame: IdeaFrameUI
            ideFrame { frame = this }
            // Closing dialogs can leave IDE chrome unpainted under Xvfb, particularly
            // in legacy/high-contrast themes. Paint the live root before desktop capture.
            repaintIdeBeforeCapture = {
                withContext(OnDispatcher.EDT) {
                    // Environment notices arrive asynchronously and can cover the
                    // footer. Dismiss their balloons, not production status/dialogs.
                    cast(frame.component, LiveIdeFrame::class).getBalloonLayout()?.closeAll()
                    val root = cast(frame.component, LiveFrame::class).getRootPane()
                    root.paintImmediately(0, 0, frame.component.width, frame.component.height)
                }
            }
            if (createTableOnly) {
                check(jdbcFixture != null && !postgres && !h2) { "The focused Composer scenario owns its HSQLDB fixture; enable ui.review.enabled" }
                verifyCreateComposer(frame, pluginRoot, jdbcFixture, screenshotsDirectory)
                screenshotsDirectory.resolve("runtime-evidence.txt").writeText("""
                    Running IDE: ${actualTheme.getName()} ($themeId)
                    Production Column Composer loaded in the installed Lattice plugin.
                    Owned HSQLDB fixture; CREATE SQL, column order, identity, primary key, precision, defaults and inserted data verified using JDBC.
                    Checked hidden invalid drafts, filtering, duplicate names, add/remove/reorder, discard handling, busy animation and database failure with retry.
                    Captures are actual desktop pixels; create-composer-dialog.png is a crop of the live modal.
                """.trimIndent())
                return@useDriverAndCloseIde
            }
            if (sqlScriptOnly) {
                verifySqlScriptDialog(frame, pluginRoot, requireNotNull(jdbcFixture), projectDirectory.resolve(SQL_SCRIPT_FILE), screenshotsDirectory)
                screenshotsDirectory.resolve("runtime-evidence.txt").writeText("""
                    Running IDE: ${actualTheme.getName()} ($themeId)
                    Execute SQL Script dialog from the installed plugin, opened from the explorer's schema context menu on an owned HSQLDB server fixture.
                    The offline check reported the misspelled column before running; Execute asked to confirm, ran three statements, failed on the fourth with the server's error and skipped the fifth.
                    JDBC confirmed COUPONS holds two rows and one customer was upgraded; the failed INSERT added no orders. A second run in one transaction rolled every statement back.
                    Captures are actual desktop pixels; sql-script-*.png are crops of the live modal.
                """.trimIndent())
                return@useDriverAndCloseIde
            }
            if (sqlEditorOnly) {
                verifySqlEditorRunActions(frame, pluginRoot, requireNotNull(jdbcFixture), screenshotsDirectory)
                verifySqlCards(frame, screenshotsDirectory)
                screenshotsDirectory.resolve("runtime-evidence.txt").writeText("""
                    Running IDE: ${actualTheme.getName()} ($themeId)
                    Lattice SQL editor actions in the installed plugin, on a project .sql file bound to an owned HSQLDB server fixture.
                    The status icon in the inspection widget reported the SQL as checked against the fixture connection, and its details offered Reload Schema. Send to Console appended the SQL as written to the console without running it; Explain lifted the card with fields in place of :status and :customer, on their own lines.
                    Explain Statement opened the Dry Run tab with HSQLDB's plan (values written in, as HSQLDB rejects bound EXPLAIN parameters).
                    Run and Roll Back asked for confirmation, reported one row and Rolled back; JDBC confirmed ORDERS was unchanged.
                    CREATE TABLE was refused before any connection.
                    SQL cards were painted behind both SQL strings of a Java file. Hovering the UPDATE card showed Run and Roll Back, enabled, which lifted the text block card with a field in place of its ?; hovering the SELECT card showed Run instead, and Run ran the query in the console. Captures are actual desktop pixels.
                """.trimIndent())
                return@useDriverAndCloseIde
            }
            if (alterTableOnly) {
                verifyAlterInspector(frame, pluginRoot, requireNotNull(jdbcFixture), screenshotsDirectory)
                screenshotsDirectory.resolve("runtime-evidence.txt").writeText("""
                    Running IDE: ${actualTheme.getName()} ($themeId)
                    Production Column Inspector loaded in the installed Lattice plugin.
                    Real HSQLDB fixture; a mixed batch combines add, modify, rename column, drop and rename table, verified with JDBC metadata.
                    Checked retained drafts, invalid hidden input, filtering, full SQL preview, busy animation, partial-success recovery, retry and destructive confirmation.
                    Captures are actual desktop pixels; alter-inspector-dialog.png is a crop of the live modal.
                """.trimIndent())
                return@useDriverAndCloseIde
            }
            if (homeOnly) {
                fun crop(component: UiComponent, name: String) {
                    robot.mouseMove(10, 10); repaintIdeBeforeCapture?.invoke(); Thread.sleep(600)
                    val point = component.component.getLocationOnScreen()
                    savePng(screenshotsDirectory.resolve(name), robot.createScreenCapture(
                        Rectangle(point.x, point.y, component.component.width, component.component.height)))
                }
                fun connectionRow(tree: JTreeUiComponent, name: String): Int {
                    var row: Int? = null
                    waitUntil("connection row $name") {
                        row = tree.collectExpandedPaths().firstOrNull { it.path.size == 3 && it.path[2].startsWith(name) }?.row
                        row != null
                    }
                    return requireNotNull(row)
                }
                // First run: the explorer itself is home, with one link per data source.
                waitUntil("first-run explorer") { pluginRoot.hasSubtext("No connections yet") }
                crop(pluginRoot, "home-first-run.png")
                openConnectionMenu(pluginRoot, frame, "HSQLDB…")
                frame.x(DialogUiComponent::class.java) { byTitle("New connection") }.waitFound().also { dialog ->
                    dialog.x(JComboBoxUiComponent::class.java) {
                        and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"), byAccessibleName("Mode:"))
                    }.waitFound().selectItem("In-Memory (mem)")
                    for ((name, value) in listOf("Name:" to "Local development", "Database name:" to "lattice_home", "User:" to "SA")) {
                        dialog.x(JTextFieldUI::class.java) {
                            and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"), byAccessibleName(name))
                        }.waitFound().text = value
                    }
                    dialog.pressButton("Add connection")
                }
                ideFrame { waitForNoOpenedDialogs() }
                val tree = pluginRoot.x(JTreeUiComponent::class.java) { byJavaClass("com.intellij.ui.treeStructure.Tree") }.waitFound()
                val schema = arrayOf("Data Sources", "HSQLDB", "Local development", "PUBLIC")
                expandExplorerPath(tree, schema.take(3).joinToString(tree.fixture.separator()))
                waitUntil("home fixture schema connected") { tree.pathExists(*schema) }
                expandExplorerPath(tree, schema.joinToString(tree.fixture.separator()))
                waitUntil("home fixture tables loaded") { tree.pathExists(*(schema + "Tables (0)")) }
                val tables = listOf("HOME_CUSTOMERS", "HOME_ORDERS")
                for ((index, name) in tables.withIndex()) {
                    rightClickExplorerPath(tree, schema.joinToString(tree.fixture.separator()))
                    frame.x { byVisibleText("Create table…") }.waitFound().click()
                    frame.x(DialogUiComponent::class.java) { byTitle("Create table in PUBLIC") }.waitFound().also { dialog ->
                        inspectorInput(dialog, "Table name").text = name
                        addScenarioColumns(dialog)
                        dialog.x { byAccessibleName("Create new table") }.waitFound().click()
                    }
                    ideFrame { waitForNoOpenedDialogs() }
                    waitUntil("$name in the explorer") { tree.pathExists(*(schema + "Tables (${index + 1})")) }
                }
                // Opening tables and a console fills the Recent section, newest first.
                val tablesFolder = (schema + "Tables (2)").joinToString(tree.fixture.separator())
                expandExplorerPath(tree, tablesFolder)
                for (name in tables) {
                    rightClickExplorerPath(tree, tablesFolder + tree.fixture.separator() + name)
                    frame.x { byVisibleText("Open data editor") }.waitFound().click()
                    waitUntil("$name editor open") { frame.xx { byJavaClass("com.segfault03.ideadb.ui.DatabaseTable") }.list().isNotEmpty() }
                }
                rightClickExplorerPath(tree, schema.joinToString(tree.fixture.separator()))
                frame.x { byVisibleText("Open SQL console") }.waitFound().click()
                val recent = pluginRoot.x { byAccessibleName("Recent tables and consoles") }.waitFound()
                waitUntil("three recent items") { cast(recent.component, LiveList::class).getModel().getSize() == 3 }
                // A server that is not running: the failed open is the only status Lattice shows without contacting anyone.
                openConnectionMenu(pluginRoot, frame, "MySQL…")
                frame.x(DialogUiComponent::class.java) { byTitle("New connection") }.waitFound().also { dialog ->
                    fillNewConnection(dialog, "Analytics offline", user = "root")
                    dialog.pressButton("Add connection")
                }
                ideFrame { waitForNoOpenedDialogs() }
                expandExplorerPath(tree, listOf("Data Sources", "MySQL", "Analytics offline").joinToString(tree.fixture.separator()))
                waitUntil("failed open shown", 60_000) {
                    tree.collectExpandedPaths().any { it.path.last().startsWith("Connection failed") }
                }
                // The failure is reported in the explorer's banner, never in a modal.
                // The banner wraps its message, so look for the component and its recovery link rather than the full sentence.
                waitUntil("unreachable banner") {
                    pluginRoot.xx { byJavaClass("com.intellij.ui.InlineBanner") }.list().any { it.hasSubtext("Analytics offline") && it.hasSubtext("Retry") }
                }
                check(frame.xx(DialogUiComponent::class.java) { byTitle("Connection Error") }.list().isEmpty()) { "A failed open must not raise a modal" }
                crop(pluginRoot, "home-banner.png")
                ideFrame { waitForNoOpenedDialogs() }
                for ((name, environment) in listOf("Local development" to "Staging", "Analytics offline" to "Production")) {
                    tree.fixture.clickRow(connectionRow(tree, name))
                    pluginRoot.x { byAccessibleName("Edit connection…") }.waitFound().click()
                    frame.x(DialogUiComponent::class.java) { byTitle("Edit connection") }.waitFound().also { dialog ->
                        dialog.x(JComboBoxUiComponent::class.java) {
                            and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"), byAccessibleName("Environment:"))
                        }.waitFound().selectItem(environment)
                        dialog.pressButton("Save")
                    }
                    ideFrame { waitForNoOpenedDialogs() }
                }
                waitUntil("tagged rows") {
                    val rows = tree.collectExpandedPaths().filter { it.path.size == 3 }.map { it.path[2] }
                    rows.any { it.contains("staging") } && rows.any { it.contains("Unreachable") && it.contains("production") }
                }
                crop(pluginRoot, "home-recent.png")
                captureScreen(screenshotsDirectory.resolve("home-full-ide.png"))

                // Search Everywhere: the Lattice tab, first with an empty query, then with one.
                ideFrame { invokeAction("SearchEverywhere", now = false) }
                val searchEverywhere = ui.x { byJavaClass("com.intellij.ide.actions.searcheverywhere.SearchEverywhereUI") }.waitFound()
                searchEverywhere.x { byVisibleText("Lattice") }.waitFound().click()
                Thread.sleep(1500)
                crop(searchEverywhere, "home-search-everywhere-empty.png")
                val field = searchEverywhere.xx(JTextFieldUI::class.java) { byType("javax.swing.JTextField") }.list().first { it.component.isShowing() }
                field.text = "home"
                waitUntil("Lattice tab results") { searchEverywhere.hasSubtext("HOME_ORDERS") || searchEverywhere.hasSubtext("PUBLIC.HOME_ORDERS") }
                Thread.sleep(800)
                crop(searchEverywhere, "home-search-everywhere-query.png")
                field.text = "analytics"
                Thread.sleep(1500)
                crop(searchEverywhere, "home-search-everywhere-connection.png")
                pressEscape()
                screenshotsDirectory.resolve("runtime-evidence.txt").writeText("""
                    Running IDE: ${actualTheme.getName()} ($themeId)
                    Explorer home in the installed plugin: first-run links; an in-memory HSQLDB connection with two tables opened and a console, listed in Recent;
                    a MySQL connection to a server that is not running, shown as Unreachable with an explorer banner (Retry, Edit connection, Details) and no modal; environments set through Edit connection.
                    Search Everywhere's Lattice tab with an empty query, "home" and "analytics". Captures are actual desktop pixels; home-*.png crops of the tool window and the popup.
                """.trimIndent())
                return@useDriverAndCloseIde
            }
            if (explorerSearchOnly) {
                openConnectionMenu(pluginRoot, frame, "HSQLDB…")
                frame.x(DialogUiComponent::class.java) { byTitle("New connection") }.waitFound().also { dialog ->
                    dialog.x(JComboBoxUiComponent::class.java) {
                        and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"), byAccessibleName("Mode:"))
                    }.waitFound().selectItem("In-Memory (mem)")
                    for ((name, value) in listOf("Name:" to "Lattice search demo", "Database name:" to "lattice_search_demo", "User:" to "SA")) {
                        dialog.x(JTextFieldUI::class.java) {
                            and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"), byAccessibleName(name))
                        }.waitFound().text = value
                    }
                    dialog.pressButton("Add connection")
                }
                ideFrame { waitForNoOpenedDialogs() }
                openConnectionMenu(pluginRoot, frame, "MySQL…")
                frame.x(DialogUiComponent::class.java) { byTitle("New connection") }.waitFound().also { dialog ->
                    fillNewConnection(dialog, "Analytics offline", user = "root")
                    dialog.pressButton("Add connection")
                }
                ideFrame { waitForNoOpenedDialogs() }
                val tree = pluginRoot.x(JTreeUiComponent::class.java) { byJavaClass("com.intellij.ui.treeStructure.Tree") }.waitFound()
                val schema = arrayOf("Data Sources", "HSQLDB", "Lattice search demo", "PUBLIC")
                expandExplorerPath(tree, schema.take(3).joinToString(tree.fixture.separator()))
                waitUntil("search fixture schema connected") { tree.pathExists(*schema) }
                expandExplorerPath(tree, schema.joinToString(tree.fixture.separator()))
                waitUntil("search fixture tables loaded") { tree.pathExists(*(schema + "Tables (0)")) }
                for (name in listOf("SEARCH_CUSTOMERS", "SEARCH_ORDERS")) {
                    rightClickExplorerPath(tree, schema.joinToString(tree.fixture.separator()))
                    frame.x { byVisibleText("Create table…") }.waitFound().click()
                    frame.x(DialogUiComponent::class.java) { byTitle("Create table in PUBLIC") }.waitFound().also { dialog ->
                        inspectorInput(dialog, "Table name").text = name
                        addScenarioColumns(dialog)
                        dialog.x { byAccessibleName("Create new table") }.waitFound().click()
                    }
                    ideFrame { waitForNoOpenedDialogs() }
                    waitUntil("$name in the explorer") { tree.pathExists(*(schema + "Tables (${if (name == "SEARCH_CUSTOMERS") 1 else 2})")) }
                }
                val initialRows = withContext(OnDispatcher.EDT) { cast(tree.component, LiveTree::class).getRowCount() }
                pluginRoot.x { byAccessibleName("Search explorer") }.waitFound().click()
                val drawer = pluginRoot.x { byJavaClass("com.segfault03.ideadb.ui.DatabaseExplorerSearchBar") }.waitFound()
                val search = drawer.x(JTextFieldUI::class.java) { byAccessibleName("Search explorer names") }.waitFound()
                val counter = drawer.x { byAccessibleName("Explorer search results") }.waitFound()
                fun waitForMatches(count: Int) = waitUntil("$count explorer search matches") {
                    val icon = cast(counter.component, LiveLabel::class).getIcon()
                    val loading = icon != null && cast(icon, LiveObject::class).getClass().getName().contains("AnimatedIcon")
                    !loading && cast(tree.component, LiveTree::class).getClientProperty("lattice.explorer.search.matches")?.size() == count
                }
                fun openSearchFilters(): UiComponent {
                    drawer.x { byAccessibleName("Search name filters") }.waitFound().click()
                    return ui.x { byAccessibleName("Explorer search filters") }.waitFound()
                }
                fun choose(popup: UiComponent, name: String) = popup.x {
                    and(byType("javax.swing.JCheckBox"), byAccessibleName(name))
                }.waitFound().click()
                search.text = "created_at"
                waitForMatches(2) // Both column folders were still unexpanded when the search began.
                captureScreen(screenshotsDirectory.resolve("explorer-search-all-narrow.png"))
                var popup = openSearchFilters()
                choose(popup, "Tables")
                waitForMatches(0)
                choose(popup, "Keys / columns")
                waitForMatches(2)
                captureScreen(screenshotsDirectory.resolve("explorer-search-multiple-filters.png"))
                pressEscape()
                search.text = "search_"
                waitForMatches(2)
                popup = openSearchFilters()
                choose(popup, "All")
                choose(popup, "Schemas")
                pressEscape()
                search.text = "PUBLIC"
                waitForMatches(1)
                popup = openSearchFilters()
                choose(popup, "Data sources")
                pressEscape()
                search.text = "Analytics"
                waitForMatches(0)
                ideFrame { waitForNoOpenedDialogs() }
                search.text = "Lattice"
                waitForMatches(1)
                popup = openSearchFilters()
                choose(popup, "All")
                pressEscape()
                search.text = ""
                waitForMatches(0)
                check(withContext(OnDispatcher.EDT) { cast(tree.component, LiveTree::class).getRowCount() } == initialRows) {
                    "Clearing search must restore the prior tree expansion"
                }
                search.text = "created_at"
                waitForMatches(2)
                withContext(OnDispatcher.EDT) { cast(frame.component, Window::class).setBounds(10, 40, wideWidth, normalHeight) }
                Thread.sleep(400)
                val origin = pluginRoot.component.getLocationOnScreen()
                val dragX = origin.x - 2
                val dragY = origin.y + pluginRoot.component.height / 2
                val targetX = dragX - (1050 - pluginRoot.component.width)
                robot.mouseMove(dragX, dragY)
                robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
                repeat(12) { step -> robot.mouseMove(dragX + (targetX - dragX) * (step + 1) / 12, dragY); Thread.sleep(25) }
                robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
                waitUntil("inline search drawer") {
                    val toolbar = pluginRoot.x { byAccessibleName("Explorer actions") }.waitFound()
                    drawer.component.getLocationOnScreen().y == toolbar.component.getLocationOnScreen().y
                }
                captureScreen(screenshotsDirectory.resolve("explorer-search-wide-inline.png"))
                rightClickExplorerPath(tree, schema.joinToString(tree.fixture.separator()))
                val viewBeforeRefresh = tree.collectExpandedPaths().map { it.path }
                frame.x { byVisibleText("Refresh tables") }.waitFound().click()
                val status = cast(pluginRoot.x { byAccessibleName("Database explorer status") }.waitFound().component, LiveLabel::class)
                waitUntil("search refresh complete") { status.getText().startsWith("Loaded ") }
                waitForMatches(2)
                check(tree.collectExpandedPaths().map { it.path } == viewBeforeRefresh) {
                    "Refreshing with active search must preserve the visible explorer branches"
                }
                drawer.x { byAccessibleName("Close explorer search") }.waitFound().click()
                waitUntil("search drawer closed") {
                    pluginRoot.xx { byJavaClass("com.segfault03.ideadb.ui.DatabaseExplorerSearchBar") }.list().isEmpty()
                }
                println("Explorer search: connected sources only; unexpanded columns; all and multiple filters; all matches highlighted; expansion restored; narrow and inline layouts")
                return@useDriverAndCloseIde
            }
            if (sourceFilterOnly) {
                fun openPicker(): UiComponent {
                    pluginRoot.x { byAccessibleName("View only…") }.waitFound().click()
                    return ui.x { byJavaClass("com.segfault03.ideadb.ui.DatabaseSourceFilterPopup") }.waitFound()
                }
                fun checkbox(picker: UiComponent, name: String) = picker.x {
                    and(byType("javax.swing.JCheckBox"), byAccessibleName(name))
                }.waitFound()
                for ((type, name, user, database) in listOf(
                    listOf("HSQLDB", "Scratch database", "SA", "scratch"),
                    listOf("MySQL", "Analytics server", "root", null),
                    listOf("PostgreSQL", "Reporting cluster", "postgres", "reporting"),
                )) {
                    openConnectionMenu(pluginRoot, frame, "$type…")
                    frame.x(DialogUiComponent::class.java) { byTitle("New connection") }.waitFound().also { dialog ->
                        fillNewConnection(dialog, name!!, user!!, database)
                        dialog.pressButton("Add connection")
                    }
                    ideFrame { waitForNoOpenedDialogs() }
                    if (type == "MySQL") {
                        val emptyPicker = openPicker()
                        checkbox(emptyPicker, "All data sources").click()
                        checkbox(emptyPicker, "PostgreSQL").click()
                        emptyPicker.x { byVisibleText("Apply") }.waitFound().click()
                        pluginRoot.x { byVisibleText("No connections match this view") }.waitFound()
                        captureScreen(screenshotsDirectory.resolve("view-only-empty.png"))
                        pluginRoot.x { byVisibleText("Show all data sources") }.waitFound().click()
                    }
                }
                val tree = pluginRoot.x(JTreeUiComponent::class.java) {
                    byJavaClass("com.intellij.ui.treeStructure.Tree")
                }.waitFound()
                fun waitForRows(count: Int) = waitUntil("filtered explorer has $count rows") {
                    withContext(OnDispatcher.EDT) { cast(tree.component, LiveTree::class).getRowCount() == count }
                }
                waitForRows(7)
                captureScreen(screenshotsDirectory.resolve("view-only-all.png"))
                var picker = openPicker()
                check(cast(checkbox(picker, "All data sources").component, LiveSourceChoice::class).isSelected())
                captureScreen(screenshotsDirectory.resolve("view-only-picker.png"))
                checkbox(picker, "All data sources").click()
                check(!picker.x { byVisibleText("Apply") }.waitFound().component.isEnabled())
                checkbox(picker, "MySQL").click()
                captureScreen(screenshotsDirectory.resolve("view-only-picker-mysql.png"))
                picker.x { byVisibleText("Apply") }.waitFound().click()
                waitForRows(3)
                check(tree.pathExists("Data Sources", "MySQL"))
                captureScreen(screenshotsDirectory.resolve("view-only-mysql.png"))
                picker = openPicker()
                checkbox(picker, "HSQLDB").click()
                picker.x { byVisibleText("Apply") }.waitFound().click()
                waitForRows(5)
                check(tree.pathExists("Data Sources", "HSQLDB") && tree.pathExists("Data Sources", "MySQL"))
                captureScreen(screenshotsDirectory.resolve("view-only-multiple.png"))
                picker = openPicker()
                checkbox(picker, "All data sources").click()
                picker.x { byVisibleText("Cancel") }.waitFound().click()
                waitForRows(5)
                picker = openPicker()
                checkbox(picker, "All data sources").click()
                picker.x { byVisibleText("Apply") }.waitFound().click()
                waitForRows(7)
                check(tree.pathExists("Data Sources", "PostgreSQL"))
                captureScreen(screenshotsDirectory.resolve("view-only-all-restored.png"))
                println("Source filter: no-match recovery, new source included by All, empty draft disabled, one type, multiple types, Cancel and All restored")
                return@useDriverAndCloseIde
            }
            if (cellDetailsOnly || gridNavigationOnly || columnLayoutOnly || valueEditorsOnly) {
                // The full provider case owns driver discovery/download interactions.
                // This case only needs a real connection for editing and recovery.
                openConnectionMenu(pluginRoot, frame, "HSQLDB…")
                frame.x(DialogUiComponent::class.java) { byTitle("New connection") }.waitFound().also { dialog ->
                    inspectorInput(dialog, "Name:").text = "Lattice UI demo"
                    dialog.x { byVisibleText("Driver options") }.waitFound().click()
                    dialog.x(JComboBoxUiComponent::class.java) {
                        and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"), byAccessibleName("Available driver"))
                    }.waitFound().selectItem("2.7.4 · Bundled")
                    dialog.x { byVisibleText("JDBC URL") }.waitFound().click()
                    inspectorInput(dialog, "JDBC URL:").text = requireNotNull(jdbcFixture).jdbcUrl
                    inspectorInput(dialog, "User:").text = "SA"
                    waitUntil("Inspector fixture connection ready") {
                        dialog.x { byVisibleText("Add connection") }.waitFound().component.isEnabled()
                    }
                    dialog.pressButton("Add connection")
                }
                frame.waitForNoOpenedDialogs()
            } else {
                openConnectionMenu(pluginRoot, frame, "MySQL…")

                val mysqlDialog = frame.x(DialogUiComponent::class.java) {
                    byTitle("New connection")
                }.waitFound()
                mysqlDialog.x {
                    byVisibleText("8.4.0 · Local Maven")
                }.waitFound()
                assertDriverSummary(mysqlDialog, "8.4.0 · Local Maven")
                if (review) {
                    captureScreen(screenshotsDirectory.resolve("mysql-standard.png"))
                    mysqlDialog.x { byVisibleText("JDBC URL") }.waitFound().click()
                    captureScreen(screenshotsDirectory.resolve("mysql-jdbc-url.png"))
                    mysqlDialog.x { byVisibleText("Standard") }.waitFound().click()
                }
                mysqlDialog.x { byVisibleText("Driver options") }.waitFound().click()
                val mysqlAvailableDriverCombo = mysqlDialog.x(JComboBoxUiComponent::class.java) {
                    and(
                        byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"),
                        byAccessibleName("Available driver"),
                    )
                }.waitFound()
                clickComboArrow(mysqlAvailableDriverCombo)
                Thread.sleep(300)
                val mysqlAvailableDriverLabels = mysqlAvailableDriverCombo.listValues()
                println("Available MySQL driver entries: ${mysqlAvailableDriverLabels.joinToString()}")
                check(mysqlAvailableDriverLabels.containsAll(listOf(
                    "26.10.0 · Bundled", "9.0.0 · Local Maven", "8.4.0 · Local Maven", "8.0.33 · Local Maven",
                ))) { "Expected bundled and Maven-discovered MySQL releases: $mysqlAvailableDriverLabels" }
                captureScreen(screenshotsDirectory.resolve("mysql-connection-dialog-available-driver-list.png"))
                pressEscape()
                assertDataSourcePicker(mysqlDialog)
                mysqlDialog.x { byAccessibleName("HSQLDB") }.waitFound().click()
                assertDriverSummary(mysqlDialog, "2.7.2 · Local Maven")
                captureScreen(screenshotsDirectory.resolve("driver-type-switch-hsql-project-default.png"))
                mysqlDialog.x { byAccessibleName("MySQL") }.waitFound().click()
                assertDriverSummary(mysqlDialog, "8.4.0 · Local Maven")
                mysqlAvailableDriverCombo.selectItem("26.10.0 · Bundled")
                mysqlDialog.x { byAccessibleName("HSQLDB") }.waitFound().click()
                assertDriverSummary(mysqlDialog, "2.7.2 · Local Maven")
                mysqlDialog.x { byAccessibleName("MySQL") }.waitFound().click()
                assertDriverSummary(mysqlDialog, "26.10.0 · Bundled")
                captureScreen(screenshotsDirectory.resolve("driver-type-switch-mysql-manual-choice.png"))
                mysqlAvailableDriverCombo.selectItem("8.4.0 · Local Maven")
                if (review) {
                    mysqlAvailableDriverCombo.selectItem("26.10.0 · Bundled")
                    assertDriverSummary(mysqlDialog, "26.10.0 · Bundled")
                    captureScreen(screenshotsDirectory.resolve("mysql-driver-summary-bundled.png"))
                    mysqlAvailableDriverCombo.selectItem("8.4.0 · Local Maven")
                }

                if (!postgres && !h2 && !System.getProperty("ui.skip.remote.downloads", "false").toBoolean()) {
                    val mysqlDriverSourceCombo = mysqlDialog.x(JComboBoxUiComponent::class.java) {
                        and(
                            byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"),
                            byAccessibleName("Source:"),
                        )
                    }.waitFound()
                    mysqlDriverSourceCombo.selectItem("Download a version")
                    val mysqlDriverVersionCombo = mysqlDialog.x(JComboBoxUiComponent::class.java) {
                        and(
                            byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"),
                            byAccessibleName("Driver version"),
                        )
                    }.waitFound()
                    Thread.sleep(300)
                    clickComboArrow(mysqlDriverVersionCombo)
                    Thread.sleep(300)
                    val mysqlDownloadVersions = mysqlDriverVersionCombo.listValues()
                    println("MySQL download-version entries: ${mysqlDownloadVersions.joinToString()}")
                    check(mysqlDownloadVersions.containsAll(listOf(
                        "9.0.0 · Local Maven", "8.4.0 · Local Maven", "8.0.33 · Local Maven",
                    ))) { "Expected Maven-discovered MySQL releases in the download-version list: $mysqlDownloadVersions" }
                    captureScreen(screenshotsDirectory.resolve("mysql-connection-dialog-download-version-list.png"))
                    pressEscape()
                    clickComboArrow(mysqlDriverVersionCombo)
                    selectNextComboPopupRow()
                    waitUntil("discovered MySQL driver cannot be downloaded again") {
                        !mysqlDialog.x { byVisibleText("Download") }.waitFound().component.isEnabled()
                    }
                    val mysqlProgressVersion = "5.1.49"
                    mysqlDriverVersionCombo.selectItem(mysqlProgressVersion)
                    assertDriverSummary(mysqlDialog, "5.1.49 · Not downloaded")
                    val mysqlDownloadButton = mysqlDialog.x { byVisibleText("Download") }.waitFound()
                    waitUntil("MySQL version $mysqlProgressVersion can be downloaded") {
                        mysqlDownloadButton.component.isEnabled()
                    }
                    val downloadGate = requireNotNull(downloadFixture)
                    downloadGate.pauseResponses()
                    try {
                        mysqlDownloadButton.click()
                        downloadGate.awaitBlockedResponse()
                        val mysqlProgressBar = mysqlDialog.x(UiComponent::class.java) {
                            byAccessibleName("Driver download progress")
                        }.waitFound()
                        assertTrue(mysqlProgressBar.component.isShowing(), "The progress bar should appear during a driver download")
                        assertTrue(!mysqlDownloadButton.component.isEnabled(), "Download should be disabled during the transfer")
                        assertTrue(!mysqlDriverVersionCombo.component.isEnabled(), "The version selector should be disabled during the transfer")
                        assertTrue(
                            mysqlProgressBar.component.width == mysqlDriverVersionCombo.component.width,
                            "The progress bar should match the driver version selector width",
                        )
                        captureScreen(screenshotsDirectory.resolve("mysql-driver-download-progress.png"), settleMillis = 0)
                    } finally { downloadGate.resumeResponses() }
                    waitUntil("MySQL driver download and verification") {
                        mysqlDialog.hasSubtext("Downloaded and ready")
                    }
                    check(!mysqlDownloadButton.component.isEnabled()) {
                        "A successfully downloaded driver should not be offered for download again"
                    }
                    if (review) {
                        assertDriverSummary(mysqlDialog, "5.1.49 · Downloaded")
                        captureScreen(screenshotsDirectory.resolve("mysql-driver-downloaded.png"))
                        mysqlDriverSourceCombo.selectItem("Available drivers")
                        mysqlAvailableDriverCombo.selectItem("5.1.49 · Downloaded")
                        assertDriverSummary(mysqlDialog, "5.1.49 · Downloaded")
                        captureScreen(screenshotsDirectory.resolve("mysql-driver-summary-retained.png"))
                        mysqlDriverSourceCombo.selectItem("Download a version")
                        mysqlDialog.x { byVisibleText("JDBC URL") }.waitFound().click()
                        mysqlDialog.x(JTextFieldUI::class.java) {
                            and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"), byAccessibleName("JDBC URL:"))
                        }.waitFound().text =
                            "jdbc:mysql://127.0.0.1:1/ui_review?connectTimeout=1000"
                        val failureTest = mysqlDialog.x { byVisibleText("Test connection") }.waitFound()
                        waitUntil("downloaded driver ready for connection testing") { failureTest.component.isEnabled() }
                        // Switching to JDBC URL resizes the modal. Xvfb can lose Robot
                        // clicks at its old coordinates; dispatch the real button action
                        // on the IDE EDT and still require the backend's failure, now in the dialog's banner.
                        withContext(OnDispatcher.EDT) { cast(failureTest.component, LiveToolbarButton::class).doClick() }
                        waitUntil("failed connection status from the downloaded driver") {
                            mysqlDialog.hasSubtext("Settings kept · Edit them and test again")
                        }
                        waitUntil("connection failure banner") {
                            mysqlDialog.xx { byJavaClass("com.intellij.ui.InlineBanner") }.list().any { it.hasSubtext("Connection failed") && it.hasSubtext("Test again") }
                        }
                        captureScreen(screenshotsDirectory.resolve("mysql-connection-failure.png"))
                        downloadedButtonEnabledAfterModeSwitch = mysqlDownloadButton.component.isEnabled()
                        check(downloadedButtonEnabledAfterModeSwitch == false) {
                            "A retained driver must remain unavailable for download after a failed connection test"
                        }
                        check(mysqlDialog.x { byVisibleText("More versions") }.waitFound().component.isEnabled()) {
                            "More versions must unlock after connection testing"
                        }
                    }
                }
                mysqlDialog.pressButton("Cancel")
                ideFrame { waitForNoOpenedDialogs() }
                waitForIndicators(2.minutes)

                openConnectionMenu(pluginRoot, frame, "HSQLDB…")

                val connectionDialog = frame.x(DialogUiComponent::class.java) {
                    byTitle("New connection")
                }.waitFound()
                connectionDialog.x {
                    byVisibleText("2.7.2 · Local Maven")
                }.waitFound()
                assertDriverSummary(connectionDialog, "2.7.2 · Local Maven")
                Thread.sleep(750)
                captureScreen(screenshotsDirectory.resolve("connection-dialog-default-driver.png"))
                val modeCombo = connectionDialog.x(JComboBoxUiComponent::class.java) {
                    and(
                        byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"),
                        byAccessibleName("Mode:"),
                    )
                }.waitFound()
                if (review) {
                    modeCombo.selectItem("Embedded File (file)")
                    captureScreen(screenshotsDirectory.resolve("hsql-file.png"))
                    modeCombo.selectItem("Remote Server")
                    captureScreen(screenshotsDirectory.resolve("hsql-server.png"))
                }
                modeCombo.selectItem("In-Memory (mem)")
                connectionDialog.x(JTextFieldUI::class.java) {
                    and(
                        byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"),
                        byAccessibleName("Name:"),
                    )
                }.waitFound().text = "Lattice UI demo"
                connectionDialog.x(JTextFieldUI::class.java) {
                    and(
                        byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"),
                        byAccessibleName("Database name:"),
                    )
                }.waitFound().text = "lattice_ui_demo"
                connectionDialog.x(JTextFieldUI::class.java) {
                    and(
                        byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"),
                        byAccessibleName("User:"),
                    )
                }.waitFound().text = "SA"
                captureScreen(screenshotsDirectory.resolve("connection-dialog.png"))

                connectionDialog.x { byVisibleText("Driver options") }.waitFound().click()
                val availableDriverCombo = connectionDialog.x(JComboBoxUiComponent::class.java) {
                    and(
                        byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"),
                        byAccessibleName("Available driver"),
                    )
                }.waitFound()
                clickComboArrow(availableDriverCombo)
                Thread.sleep(300)
                val availableDriverLabels = availableDriverCombo.listValues()
                println("Available driver entries: ${availableDriverLabels.joinToString()}")
                check(availableDriverLabels.containsAll(listOf(
                    "2.7.4 · Bundled", "2.7.3-jdk8 · Downloaded", "2.7.2 · Local Maven", "2.6.1-jdk8 · Local Maven", "2.4.1 · Local Maven",
                ))) { "Expected bundled, downloaded, and Maven-discovered releases in the available-driver list: $availableDriverLabels" }
                captureScreen(screenshotsDirectory.resolve("connection-dialog-available-driver-list.png"))
                pressEscape()

                val driverSourceCombo = connectionDialog.x(JComboBoxUiComponent::class.java) {
                    and(
                        byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"),
                        byAccessibleName("Source:"),
                    )
                }.waitFound()
                if (review) {
                    driverSourceCombo.selectItem("Local JAR")
                    captureScreen(screenshotsDirectory.resolve("driver-local-jar.png"))
                    val localJar = connectionDialog.x { byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputBrowseField") }.waitFound()
                    localJar.x(JTextFieldUI::class.java) { byType("javax.swing.JTextField") }.waitFound().text =
                        mavenRepository.resolve("org/hsqldb/hsqldb/2.7.2/hsqldb-2.7.2.jar").toString()
                    assertDriverSummary(connectionDialog, "2.7.2 · Local JAR")
                    captureScreen(screenshotsDirectory.resolve("driver-local-jar-selected.png"))
                }
                driverSourceCombo.selectItem("Download a version")
                val driverVersionCombo = connectionDialog.x(JComboBoxUiComponent::class.java) {
                    and(
                        byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"),
                        byAccessibleName("Driver version"),
                    )
                }.waitFound()
                Thread.sleep(500)
                clickComboArrow(driverVersionCombo)
                Thread.sleep(300)
                val downloadVersions = driverVersionCombo.listValues()
                println("Download-version entries: ${downloadVersions.joinToString()}")
                check(downloadVersions.containsAll(listOf(
                    "2.7.2 · Local Maven", "2.6.1-jdk8 · Local Maven", "2.4.1 · Local Maven",
                ))) {
                    "Expected Maven-discovered releases in the download-version list: $downloadVersions"
                }
                captureScreen(screenshotsDirectory.resolve("connection-dialog-download-version-list.png"))
                pressEscape()
                clickComboArrow(driverVersionCombo)
                Thread.sleep(200)
                selectNextComboPopupRow()
                assertDriverSummary(connectionDialog, "2.7.3-jdk8 · Downloaded")
                val downloadButton = connectionDialog.x { byVisibleText("Download") }.waitFound()
                waitUntil("Download disabled for an already downloaded driver") {
                    !downloadButton.component.isEnabled()
                }
                connectionDialog.x { byVisibleText("Downloaded and ready") }.waitFound()
                captureScreen(screenshotsDirectory.resolve("connection-dialog-download-driver-full.png"))
                if (System.getProperty("ui.inputs.only").toBoolean()) {
                    pressEscape() // Close any popup before the focused input capture.
                    captureScreen(screenshotsDirectory.resolve("inputs-aligned.png"))
                    Files.writeString(screenshotsDirectory.resolve("runtime-evidence.txt"), buildString {
                        appendLine("IDE target: IntelliJ IDEA Community ${System.getProperty("ui.ide.version")} (${System.getProperty("ui.ide.build")})")
                        appendLine("UI driver: JetBrains Starter and Driver; production ConnectionDialog / DatabaseInputs")
                        appendLine("Actual IDE theme: ${actualTheme.getName()} (${actualTheme.getId()})")
                        appendLine("Production root Swing class: com.segfault03.ideadb.ui.DatabaseMainPanel")
                        appendLine("IDE JBR release: ${Files.readString(ideHome.resolve("jbr/release")).lineSequence().filter { it.startsWith("JAVA_VERSION=") || it.startsWith("IMPLEMENTOR=") }.joinToString(", ")}")
                        appendLine("Scope: input/driver dialogs only; table and query flows run in the full scenario")
                    })
                    return@useDriverAndCloseIde
                }
                selectComboItemWithKeyboard(driverSourceCombo, "Available drivers")
                waitUntil("available driver card is showing after switching source") {
                    availableDriverCombo.component.isShowing()
                }
                availableDriverCombo.selectItem("2.7.3-jdk8 · Downloaded")
                assertDriverSummary(connectionDialog, "2.7.3-jdk8 · Downloaded")

                if (h2) {
                    connectionDialog.x { byAccessibleName("H2") }.waitFound().click()
                    availableDriverCombo.selectItem("2.5.252 · Bundled")
                    assertDriverSummary(connectionDialog, "2.5.252 · Bundled")
                    val mode = connectionDialog.x(JComboBoxUiComponent::class.java) { and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"), byAccessibleName("Mode:")) }.waitFound()
                    mode.selectItem("In-Memory (mem)")
                    val h2MemoryName = connectionDialog.x(JTextFieldUI::class.java) { and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"), byAccessibleName("Database name:")) }.waitFound()
                    h2MemoryName.text = ""
                    check(!connectionDialog.x { byVisibleText("Test connection") }.waitFound().component.isEnabled()) { "H2 memory mode requires a database name" }
                    h2MemoryName.text = "lattice_h2_ui"
                    check(connectionDialog.x { byVisibleText("Test connection") }.waitFound().component.isEnabled())
                    captureScreen(screenshotsDirectory.resolve("h2-memory-form.png"))
                    mode.selectItem("Embedded File (file)")
                    captureScreen(screenshotsDirectory.resolve("h2-file-form.png"))
                    mode.selectItem("Remote Server")
                    val h2Port = connectionDialog.x(JTextFieldUI::class.java) { and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"), byAccessibleName("Port:")) }.waitFound()
                    check(h2Port.text == "9092") { "H2 must use its own default TCP port, got ${h2Port.text}" }
                    h2Port.text = "0"
                    check(!connectionDialog.x { byVisibleText("Test connection") }.waitFound().component.isEnabled())
                    h2Port.text = "9092"
                    captureScreen(screenshotsDirectory.resolve("h2-server-form.png"))
                    captureScreen(screenshotsDirectory.resolve("h2-driver-selection.png"))
                }
                if (postgres) {
                    connectionDialog.x { byAccessibleName("PostgreSQL") }.waitFound().click()
                    availableDriverCombo.selectItem("42.7.14 · Bundled")
                    assertDriverSummary(connectionDialog, "42.7.14 · Bundled")
                    captureScreen(screenshotsDirectory.resolve("postgresql-driver-selection.png"))
                }

                if (jdbcFixture != null) {
                    connectionDialog.x { byVisibleText("JDBC URL") }.waitFound().click()
                    connectionDialog.x(JTextFieldUI::class.java) {
                        and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"), byAccessibleName("JDBC URL:"))
                    }.waitFound().text = jdbcFixture.jdbcUrl
                    connectionDialog.x(JTextFieldUI::class.java) {
                        and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"), byAccessibleName("User:"))
                    }.waitFound().text = if (h2) "sa" else if (postgres) "postgres" else "SA"
                    if (postgres) connectionDialog.x(JTextFieldUI::class.java) {
                        and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputPasswordField"), byAccessibleName("Password:"))
                    }.waitFound().text = postgresPassword
                    captureBusyState(jdbcFixture, connectionDialog, "Testing connection…", "connection-testing.png", screenshotsDirectory) {
                        connectionDialog.x { byVisibleText("Test connection") }.waitFound().click()
                    }
                } else connectionDialog.x { byVisibleText("Test connection") }.waitFound().click()
                waitUntil("successful database connection test") {
                    connectionDialog.hasSubtext(if (h2) "Connected · H2" else if (postgres) "Connected · PostgreSQL" else "Connected · HSQL Database Engine")
                }
                Thread.sleep(500)
                captureScreen(screenshotsDirectory.resolve("connection-tested.png"))
                connectionDialog.pressButton("Add connection")
                ideFrame {
                    waitForNoOpenedDialogs()
                }

            }

            lateinit var databaseTree: JTreeUiComponent
            ideFrame {
                databaseTree = x(JTreeUiComponent::class.java) {
                    byJavaClass("com.intellij.ui.treeStructure.Tree")
                }.waitFound()
            }
            val connectionPath = arrayOf("Data Sources", if (h2) "H2" else if (postgres) "PostgreSQL" else "HSQLDB", "Lattice UI demo")
            expandExplorerPath(databaseTree, connectionPath.take(2).joinToString(databaseTree.fixture.separator()))
            val connectionRow = explorerRow(databaseTree, connectionPath.toList())
            if (jdbcFixture != null) {
                captureBusyState(jdbcFixture, pluginRoot, "Connecting to database…", "explorer-connecting.png", screenshotsDirectory) {
                    withContext(OnDispatcher.EDT) { cast(databaseTree.component, LiveTree::class).expandRow(connectionRow) }
                }
            } else expandExplorerPath(databaseTree, connectionPath.joinToString(databaseTree.fixture.separator()))
            val schemaName = if (postgres) "public" else "PUBLIC"
            val publicSchemaPath = connectionPath + schemaName
            waitUntil("connected schema in the explorer") {
                databaseTree.pathExists(*publicSchemaPath)
            }
            captureScreen(screenshotsDirectory.resolve("connected-explorer.png"))
            if (gridNavigationOnly) {
                runGridNavigationScenario(frame, databaseTree, publicSchemaPath, screenshotsDirectory, displayBounds,
                    requireNotNull(jdbcFixture).jdbcUrl)
                return@useDriverAndCloseIde
            }
            if (valueEditorsOnly) {
                ValueEditorRun(this, frame, databaseTree, publicSchemaPath, screenshotsDirectory, projectDirectory,
                    requireNotNull(jdbcFixture).jdbcUrl, valueEditorResults).run(displayBounds)
                return@useDriverAndCloseIde
            }
            if (columnLayoutOnly) {
                columnLayoutSnapshot = ColumnLayoutRun(this, frame, databaseTree, publicSchemaPath, screenshotsDirectory, columnLayoutResults)
                    .runBeforeRestart(displayBounds)
                return@useDriverAndCloseIde
            }
            if (!cellDetailsOnly) assertExplorerOverflow(pluginRoot, frame, screenshotsDirectory)
            if (!cellDetailsOnly) {
                // Keep a saved but unconnected MySQL source beside the live HSQLDB fixture
                // so the actual IDE capture exercises more than one source-type section.
                openConnectionMenu(pluginRoot, frame, "MySQL…")
                frame.x(DialogUiComponent::class.java) { byTitle("New connection") }.waitFound().also { mysqlDialog ->
                    fillNewConnection(mysqlDialog, "Analytics server", user = "root")
                    mysqlDialog.pressButton("Add connection")
                }
                ideFrame { waitForNoOpenedDialogs() }
                waitUntil("MySQL section alongside the live HSQLDB section") {
                    databaseTree.pathExists("Data Sources", "MySQL")
                }
                expandExplorerPath(databaseTree, connectionPath.joinToString(databaseTree.fixture.separator()))
                waitUntil("HSQLDB connection restored after adding the second source type") {
                    databaseTree.pathExists(*publicSchemaPath)
                }
                captureScreen(screenshotsDirectory.resolve("data-source-groups-open.png"))
                if (review && !styleOnly) {
                    rightClickExplorerPath(databaseTree, connectionPath.joinToString(databaseTree.fixture.separator()))
                    captureScreen(screenshotsDirectory.resolve("connection-context-menu.png"))
                    frame.x { byVisibleText("Edit connection…") }.waitFound().click()
                    frame.x(DialogUiComponent::class.java) { byTitle("Edit connection") }.waitFound().also {
                        assertDriverSummary(it, if (h2) "2.5.252 · Bundled" else if (postgres) "42.7.14 · Bundled" else "2.7.3-jdk8 · Downloaded")
                        captureScreen(screenshotsDirectory.resolve("edit-connection.png"))
                        it.pressButton("Cancel")
                    }
                    // The HSQL scenario exercises removal of a retained explicit driver.
                    if (!postgres && !h2) {
                        val missingDriverFiles = listOf(retainedHsqlFixture,
                            mavenRepository.resolve("org/hsqldb/hsqldb/2.7.3/hsqldb-2.7.3-jdk8.jar"))
                        val backups = mutableListOf<Pair<Path, Path>>()
                        try {
                            for (jar in missingDriverFiles) {
                                val backup = jar.resolveSibling(jar.fileName.toString() + ".ui-test-backup")
                                Files.move(jar, backup, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                                backups.add(jar to backup)
                            }
                            rightClickExplorerPath(databaseTree, connectionPath.joinToString(databaseTree.fixture.separator()))
                            frame.x { byVisibleText("Edit connection…") }.waitFound().click()
                            frame.x(DialogUiComponent::class.java) { byTitle("Edit connection") }.waitFound().also {
                                assertDriverSummary(it, "2.7.3-jdk8 · Unavailable")
                                check(!it.x { byVisibleText("Test connection") }.waitFound().component.isEnabled())
                                val save = it.x { byVisibleText("Save") }.waitFound()
                                if (save.component.isEnabled()) save.click()
                                check(it.component.isShowing()) { "Saving an unavailable explicit driver must keep the dialog open" }
                                captureScreen(screenshotsDirectory.resolve("edit-connection-unavailable-driver.png"))
                                it.pressButton("Cancel")
                            }
                        } finally {
                            backups.asReversed().forEach { (jar, backup) ->
                                Files.move(backup, jar, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                            }
                        }
                    }
                    rightClickExplorerPath(databaseTree, connectionPath.joinToString(databaseTree.fixture.separator()))
                    frame.x { byVisibleText("Create schema…") }.waitFound().click()
                    frame.x(DialogUiComponent::class.java) { byTitle("Create schema") }.waitFound().also {
                        captureScreen(screenshotsDirectory.resolve("create-schema.png"))
                        it.x(JTextFieldUI::class.java) { byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField") }.waitFound().text = "invalid-name"
                        Thread.sleep(600)
                        captureScreen(screenshotsDirectory.resolve("create-schema-invalid.png"))
                        it.pressButton("Cancel")
                    }
                    rightClickExplorerPath(databaseTree, connectionPath.joinToString(databaseTree.fixture.separator()))
                    frame.x { byVisibleText("Create schema…") }.waitFound().click()
                    val schemaDialog = frame.x(DialogUiComponent::class.java) { byTitle("Create schema") }.waitFound()
                    schemaDialog.x(JTextFieldUI::class.java) { byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField") }.waitFound().text = "UI_REVIEW_SCHEMA"
                    captureBusyState(requireNotNull(jdbcFixture), pluginRoot, "Creating schema…", "explorer-creating-schema.png", screenshotsDirectory) {
                        schemaDialog.pressButton("Create schema")
                    }
                    val createdSchemaPath = connectionPath + "UI_REVIEW_SCHEMA"
                    waitUntil("created schema is visible") { databaseTree.pathExists(*createdSchemaPath) }
                    rightClickExplorerPath(databaseTree, createdSchemaPath.joinToString(databaseTree.fixture.separator()))
                    frame.x { byVisibleText("Drop schema…") }.waitFound().click()
                    val dropSchema = frame.x(DialogUiComponent::class.java) { byTitle("Drop schema") }.waitFound()
                    captureBusyState(jdbcFixture, pluginRoot, "Dropping schema…", "explorer-dropping-schema.png", screenshotsDirectory) {
                        dropSchema.pressButton("Drop schema")
                    }
                    waitUntil("dropped schema removed from explorer") { !databaseTree.pathExists(*createdSchemaPath) && databaseTree.pathExists(*publicSchemaPath) }
                }

            }
            val publicSchemaPathText = publicSchemaPath.joinToString(databaseTree.fixture.separator())
            expandExplorerPath(databaseTree, publicSchemaPathText)
            val tablesPath = publicSchemaPath + "Tables (0)"
            waitUntil("empty Tables folder") { databaseTree.pathExists(*tablesPath) }
            if (jdbcFixture != null) {
                // Path lookup can already expand the schema; Refresh always starts a real metadata read.
                rightClickExplorerPath(databaseTree, publicSchemaPathText)
                captureBusyState(jdbcFixture, pluginRoot, "Loading tables…", "explorer-loading-tables.png", screenshotsDirectory) {
                    frame.x { byVisibleText("Refresh tables") }.waitFound().click()
                }
                waitUntil("refreshed Tables folder") { databaseTree.pathExists(*tablesPath) }
            }
            rightClickExplorerPath(databaseTree, publicSchemaPathText)
            frame.x { byVisibleText("Create table…") }.waitFound().click()

            val createTableDialog = frame.x(DialogUiComponent::class.java) {
                byTitle("Create table in $schemaName")
            }.waitFound()
            inspectorInput(createTableDialog, "Table name").text = "LATTICE_PEOPLE"
            addScenarioColumns(createTableDialog)
            Thread.sleep(500)
            assertCreateTableLayout(createTableDialog)
            captureScreen(screenshotsDirectory.resolve("create-table-dialog.png"))
            if (jdbcFixture != null) captureBusyState(jdbcFixture, createTableDialog, "Creating table…", "explorer-creating-table.png", screenshotsDirectory) {
                createTableDialog.x { byAccessibleName("Create new table") }.waitFound().click()
            } else createTableDialog.x { byAccessibleName("Create new table") }.waitFound().click()
            ideFrame {
                waitForNoOpenedDialogs()
            }

            if (cellDetailsOnly) {
                java.sql.DriverManager.getConnection(requireNotNull(jdbcFixture).jdbcUrl, "SA", "").use { conn ->
                    conn.createStatement().use { statement ->
                        statement.execute("ALTER TABLE PUBLIC.LATTICE_PEOPLE ADD COLUMN \"email\" VARCHAR(180)")
                        statement.execute("ALTER TABLE PUBLIC.LATTICE_PEOPLE ADD COLUMN \"status\" VARCHAR(20) DEFAULT 'active'")
                        statement.execute("ALTER TABLE PUBLIC.LATTICE_PEOPLE ADD COLUMN \"balance\" DECIMAL(10,2) DEFAULT 0")
                    }
                    val names = listOf("Amelia Brooks", "Liam Chen", "Sofia Patel", "Noah Williams", "Olivia Reyes",
                        "Ethan Kim", "Isabella Rossi", "Lucas Martin", "Mia Thompson", "Aiden Davis",
                        "Charlotte Wilson", "Leo Garcia")
                    conn.prepareStatement("INSERT INTO PUBLIC.LATTICE_PEOPLE (\"name\", \"created_at\", \"email\", \"status\", \"balance\") VALUES (?, ?, ?, ?, ?)").use { insert ->
                        names.forEachIndexed { index, name ->
                            insert.setString(1, name)
                            insert.setTimestamp(2, java.sql.Timestamp.valueOf("2026-10-${(index + 1).toString().padStart(2, '0')} 10:30:00"))
                            insert.setString(3, name.lowercase().replace(" ", ".") + "@example.com")
                            insert.setString(4, if (index == 4 || index == 8) "inactive" else "active")
                            insert.setBigDecimal(5, java.math.BigDecimal.valueOf(if (index % 3 == 0) 240.50 else 0.0))
                            insert.addBatch()
                        }
                        insert.executeBatch()
                    }
                }
            }

            val peoplePath = publicSchemaPath + "Tables (1)" + "LATTICE_PEOPLE"
            waitUntil("created LATTICE_PEOPLE table in the explorer") {
                databaseTree.pathExists(*peoplePath)
            }
            rightClickExplorerPath(databaseTree, peoplePath.joinToString(databaseTree.fixture.separator()))
            frame.x { byVisibleText("Open data editor") }.waitFound().click()

            // Keep the normal editor flow independent of remembered IDE sidebars.
            // The focused inspector normalizes its own viewport below.
            if (!cellDetailsOnly) ideFrame { invokeAction("HideAllWindows") }
            lateinit var tableEditor: UiComponent
            tableEditor = frame.x { byJavaClass("com.segfault03.ideadb.ui.TableDataEditorPanel") }.waitFound()
            val dataGrid = tableEditor.x(JTableUiComponent::class.java) {
                byJavaClass("com.segfault03.ideadb.ui.DatabaseTable")
            }.waitFound()
            val commitButton = tableEditor.x { byAccessibleName("Commit") }.waitFound()
            val revertButton = tableEditor.x { byAccessibleName("Revert All") }.waitFound()
            if (!cellDetailsOnly) {
            waitUntil("empty table data loaded") { tableEditor.hasSubtext("0 rows") }
            check(dataGrid.rowCount() == 0) { "New LATTICE_PEOPLE table should start empty" }
            captureScreen(screenshotsDirectory.resolve("table-editor-empty.png"))
            if (review) {
                val filterReviewWidth = twoRowFilterWindowWidth(frame, tableEditor)
                check(filterReviewWidth <= displayBounds.width - 40) { "Display cannot fit the two-row filter review: $filterReviewWidth" }
                frame.resize(filterReviewWidth, mediumHeight)
                captureScreen(screenshotsDirectory.resolve("table-medium-filters-initial.png"))
                frame.resize(normalWidth, normalHeight)
            }

            tableEditor.x { byAccessibleName("Add Row") }.waitFound().click()
            waitUntil("empty insert row validates required fields") {
                dataGrid.rowCount() == 1 && tableEditor.hasSubtext("1 invalid cell") && !commitButton.component.isEnabled()
            }
            assertTrue(revertButton.component.isEnabled(), "An invalid empty row should remain revertible")
            check(tableEditor.hasSubtext("cannot be NULL")) { "The required-column reason must be visible inline" }
            val emptyRowValues = dataGrid.content().values.single().values
            println("Empty new-row cell values: ${emptyRowValues.joinToString()}")
            captureScreen(screenshotsDirectory.resolve("table-add-empty-row.png"))

            replaceCellValue(dataGrid, row = 0, column = 1, value = "Ada Lovelace")
            waitUntil("valid required value enables insert") {
                commitButton.component.isEnabled() && !tableEditor.hasSubtext("invalid cell")
            }
            captureScreen(screenshotsDirectory.resolve("table-add-row-valid.png"))

            if (jdbcFixture != null) captureBusyState(jdbcFixture, tableEditor, "Committing changes…", "table-committing.png", screenshotsDirectory) {
                commitButton.click()
            } else commitButton.click()
            waitUntil("committed row reload") {
                dataGrid.rowCount() == 1 && tableEditor.hasSubtext("1 row ·")
            }
            check(dataGrid.content().values.any { row -> row.values.any { "Ada" in it } }) {
                "Committed row should be visible in the live data grid"
            }
            if (jdbcFixture != null && !cellDetailsOnly) {
                dataGrid.clickCell(0, 1)
                tableEditor.x { byAccessibleName("Delete Rows") }.waitFound().click()
                // Delete marks the row; it stays visible until Commit, which confirms once.
                waitUntil("row marked for deletion") { dataGrid.rowCount() == 1 && tableEditor.hasSubtext("1 row to delete") && commitButton.component.isEnabled() }
                captureScreen(screenshotsDirectory.resolve("table-delete-marked.png"))
                commitButton.click()
                val confirm = frame.x(DialogUiComponent::class.java) { byTitle("Commit changes") }.waitFound()
                check(confirm.hasSubtext("Delete 1 row from")) { "The commit confirmation must name the deletion" }
                captureBusyState(jdbcFixture, tableEditor, "Committing changes…", "table-deleting-rows.png", screenshotsDirectory) {
                    confirm.pressButton("Delete 1 row")
                }
                waitUntil("saved row deleted and refreshed from the database") { dataGrid.rowCount() == 0 && tableEditor.hasSubtext("0 rows ·") }
                captureScreen(screenshotsDirectory.resolve("table-deleted-empty.png"))
                tableEditor.x { byAccessibleName("Add Row") }.waitFound().click()
                replaceCellValue(dataGrid, 0, 1, "Ada Lovelace")
                commitButton.click()
                waitUntil("replacement saved row loaded") { dataGrid.rowCount() == 1 && tableEditor.hasSubtext("1 row ·") }
            }
            }

            if (cellDetailsOnly) {
                check(review && jdbcFixture != null) { "The focused Value Workspace capture requires the real IDE review and its owned HSQLDB fixture" }
                waitUntil("populated Value Workspace fixture") { dataGrid.rowCount() == 12 }
                val firstId = tableCellText(dataGrid, 0, 0)
                withContext(OnDispatcher.EDT) {
                    cast(frame.component, Window::class).setBounds(16, 32, displayBounds.width - 32, displayBounds.height - 64)
                }
                ideFrame { invokeAction("HideAllWindows") }
                dataGrid.clickCell(0, 3)
                tableEditor.x { byAccessibleName("Inspect") }.waitFound().click()
                val details = tableEditor.x { byJavaClass("com.segfault03.ideadb.ui.CellDetailsPanel") }.waitFound()
                waitUntil("email inspector shows its value and cell coordinates") {
                    details.hasSubtext("amelia.brooks@example.com") &&
                        details.hasSubtext("Row 1") && details.hasSubtext("Column 4")
                }
                captureScreen(screenshotsDirectory.resolve("value-workspace.png"))
                check(details.xx { byAccessibleName("Pin cell details") }.list().isEmpty()) {
                    "The value inspector must not expose a pin action"
                }
                dataGrid.clickCell(0, 0)
                waitUntil("cell details follow the selected ID cell") {
                    details.hasSubtext(firstId) && details.hasSubtext("Column 1")
                }
                captureScreen(screenshotsDirectory.resolve("value-workspace-selection-following.png"))

                val headerPoint = withContext(OnDispatcher.EDT) {
                    val table = cast(dataGrid.component, LiveTableEditor::class)
                    val header = table.getTableHeader()
                    val location = header.getLocationOnScreen()
                    val x = (0 until 3).sumOf { table.getColumnModel().getColumn(it).getWidth() }
                    Point(location.x + x + table.getColumnModel().getColumn(3).getWidth() / 2,
                        location.y + header.getHeight() / 2)
                }
                Robot().also { robot ->
                    robot.mouseMove(headerPoint.x, headerPoint.y)
                    robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
                    robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
                    robot.waitForIdle()
                }
                waitUntil("column header opens its schema details") {
                    details.hasSubtext("Column 4") && details.hasSubtext("Structure")
                }
                captureScreen(screenshotsDirectory.resolve("value-workspace-header-details.png"))
                val headerDetailsVerified = details.hasSubtext("Column 4") && details.hasSubtext("Structure")
                dataGrid.clickCell(0, 0)
                waitUntil("selecting a cell returns the inspector to that cell") {
                    details.hasSubtext(firstId) && details.hasSubtext("Column 1")
                }
                captureScreen(screenshotsDirectory.resolve("value-workspace-header-selection-following.png"))

                // Header sort: the arrow at a header's trailing edge sorts through ORDER BY; the middle (above) still selects.
                fun headerPoint(name: String, trailing: Boolean) = withContext(OnDispatcher.EDT) {
                    val table = cast(dataGrid.component, LiveTableEditor::class)
                    val header = table.getTableHeader()
                    val columns = table.getColumnModel()
                    val index = (0 until columns.getColumnCount()).first { columns.getColumn(it).getHeaderValue() == name }
                    val left = (0 until index).sumOf { columns.getColumn(it).getWidth() }
                    val width = columns.getColumn(index).getWidth()
                    val location = header.getLocationOnScreen()
                    Pair(index, Point(location.x + left + if (trailing) width - 16 else width / 2, location.y + header.getHeight() / 2))
                }
                fun press(point: Point, button: Int) = Robot().also { robot ->
                    robot.mouseMove(point.x, point.y)
                    robot.mousePress(button)
                    robot.mouseRelease(button)
                    robot.waitForIdle()
                }
                fun firstName(direction: String) = java.sql.DriverManager.getConnection(requireNotNull(jdbcFixture).jdbcUrl, "SA", "").use { conn ->
                    conn.createStatement().use { it.executeQuery("SELECT \"name\" FROM PUBLIC.LATTICE_PEOPLE ORDER BY \"name\" $direction LIMIT 1").use { rows -> rows.next(); rows.getString(1) } }
                }
                val (nameIndex, nameArrow) = headerPoint("name", true)
                press(nameArrow, InputEvent.BUTTON1_DOWN_MASK)
                waitUntil("header arrow sorts ascending") { tableEditor.hasSubtext("Sorted by name") && tableCellText(dataGrid, 0, nameIndex) == firstName("ASC") }
                captureScreen(screenshotsDirectory.resolve("table-sorted-name.png"))
                press(nameArrow, InputEvent.BUTTON1_DOWN_MASK)
                waitUntil("second click sorts descending") { tableCellText(dataGrid, 0, nameIndex) == firstName("DESC") }
                press(headerPoint("status", false).second, InputEvent.BUTTON3_DOWN_MASK)
                frame.x { byVisibleText("Add to Sort") }.waitFound().click()
                waitUntil("header menu adds a sort level") { tableEditor.hasSubtext("Sorted by name, status") }
                captureScreen(screenshotsDirectory.resolve("table-sorted-multi.png"))
                press(headerPoint("name", false).second, InputEvent.BUTTON3_DOWN_MASK)
                frame.x { byVisibleText("Clear Sort") }.waitFound().click()
                waitUntil("Clear Sort returns to key order") { !tableEditor.hasSubtext("Sorted by") && tableEditor.hasSubtext("rows ·") }

                // Whole-row selection from the gutter, then a staged bulk delete that Revert undoes.
                fun gutterPoint(row: Int) = withContext(OnDispatcher.EDT) {
                    val header = cast(dataGrid.component, LiveTableEditor::class).getTableHeader()
                    val location = header.getLocationOnScreen()
                    Point(location.x - 14, location.y + header.getHeight() + row * 28 + 14)
                }
                press(gutterPoint(2), InputEvent.BUTTON1_DOWN_MASK)
                Robot().also { robot ->
                    robot.keyPress(java.awt.event.KeyEvent.VK_SHIFT)
                    robot.mouseMove(gutterPoint(4).x, gutterPoint(4).y)
                    robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
                    robot.keyRelease(java.awt.event.KeyEvent.VK_SHIFT)
                    robot.waitForIdle()
                }
                waitUntil("gutter selects three whole rows") { tableEditor.hasSubtext("3 rows selected") }
                captureScreen(screenshotsDirectory.resolve("table-gutter-selection.png"))
                tableEditor.x { byAccessibleName("Delete Rows") }.waitFound().click()
                waitUntil("three rows marked for deletion") { tableEditor.hasSubtext("3 rows to delete") && dataGrid.rowCount() == 12 }
                captureScreen(screenshotsDirectory.resolve("table-bulk-delete-marked.png"))
                tableEditor.x { byAccessibleName("Revert All") }.waitFound().click()
                waitUntil("Revert clears the deletion marks") { !tableEditor.hasSubtext("to delete") && tableEditor.hasSubtext("rows ·") }

                dataGrid.clickCell(0, 3)
                waitUntil("Amelia email details reopened") { details.hasSubtext("amelia.brooks@example.com") }
                val oppositeThemes = if (themeId.contains("Dark", true) || themeId == "Darcula")
                    listOf("Islands Light", "ExperimentalLight", "IntelliJ", "JetBrainsLightTheme")
                    else listOf("Islands Dark", "ExperimentalDark", "Darcula")
                val alternateTheme = oppositeThemes.firstOrNull { candidate ->
                    laf.getInstalledLookAndFeels().any { it.getName() == candidate }
                }
                check(alternateTheme != null) { "The inspector scenario requires an opposite light/dark theme" }
                run {
                    withContext(OnDispatcher.EDT) {
                        laf.setCurrentLookAndFeel(laf.findLaf(alternateTheme), true)
                        laf.updateUI()
                    }
                    waitUntil("IDE applies $alternateTheme") { laf.getCurrentUIThemeLookAndFeel().getId() == alternateTheme }
                    captureScreen(screenshotsDirectory.resolve("value-workspace-opposite-theme.png"))
                    val themedHeaderPoint = withContext(OnDispatcher.EDT) {
                        val table = cast(dataGrid.component, LiveTableEditor::class)
                        val header = table.getTableHeader()
                        val location = header.getLocationOnScreen()
                        val x = (0 until 3).sumOf { table.getColumnModel().getColumn(it).getWidth() }
                        Point(location.x + x + table.getColumnModel().getColumn(3).getWidth() / 2,
                            location.y + header.getHeight() / 2)
                    }
                    Robot().also { themedRobot ->
                        themedRobot.mouseMove(themedHeaderPoint.x, themedHeaderPoint.y)
                        themedRobot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
                        themedRobot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
                        themedRobot.waitForIdle()
                    }
                    waitUntil("opposite theme shows column structure") {
                        details.hasSubtext("Column 4") && details.hasSubtext("Structure")
                    }
                    captureScreen(screenshotsDirectory.resolve("value-workspace-header-opposite-theme.png"))
                    withContext(OnDispatcher.EDT) {
                        laf.setCurrentLookAndFeel(laf.findLaf(themeId), true)
                        laf.updateUI()
                    }
                    waitUntil("IDE restores $themeId") { laf.getCurrentUIThemeLookAndFeel().getId() == themeId }
                    dataGrid.clickCell(0, 3)
                    waitUntil("cell workspace returns after restoring theme") { details.hasSubtext("amelia.brooks@example.com") }
                    captureScreen(screenshotsDirectory.resolve("value-workspace-restored-theme.png"))
                }

                val valueArea = details.x { byAccessibleName("Cell value") }.waitFound()
                val valuePoint = valueArea.component.getLocationOnScreen()
                val robot = Robot()
                robot.mouseMove(valuePoint.x + valueArea.component.width / 2, valuePoint.y + valueArea.component.height / 2)
                repeat(2) {
                    robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
                    robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
                    if (it == 0) Thread.sleep(100)
                }
                robot.waitForIdle()
                waitUntil("double-clicking the value area enters edit mode") {
                    details.x { byAccessibleName("Stage this value; Commit saves it to the database") }.waitFound().component.isShowing()
                }
                captureScreen(screenshotsDirectory.resolve("value-workspace-editing.png"))

                details.x { byAccessibleName("Cancel") }.waitFound().click()
                val closeDetails = details.x { byAccessibleName("Close details panel") }.waitFound()
                closeDetails.moveMouse(Point(closeDetails.component.width / 2, closeDetails.component.height / 2))
                captureScreen(screenshotsDirectory.resolve("value-workspace-close-hover.png"))
                val liveDetails = details.component
                closeDetails.click()
                waitUntil("close control removes the inspector from the editor") { !liveDetails.isShowing() }
                val closedHeaderPoint = withContext(OnDispatcher.EDT) {
                    val table = cast(dataGrid.component, LiveTableEditor::class)
                    val header = table.getTableHeader()
                    val location = header.getLocationOnScreen()
                    val x = (0 until 3).sumOf { table.getColumnModel().getColumn(it).getWidth() }
                    Point(location.x + x + table.getColumnModel().getColumn(3).getWidth() / 2,
                        location.y + header.getHeight() / 2)
                }
                Robot().also { closedRobot ->
                    closedRobot.mouseMove(closedHeaderPoint.x, closedHeaderPoint.y)
                    closedRobot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
                    closedRobot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
                    closedRobot.waitForIdle()
                }
                check(!liveDetails.isShowing()) {
                    "Clicking a column header with Inspect off must leave the inspector closed"
                }
                dataGrid.clickCell(0, 3)
                check(!liveDetails.isShowing()) {
                    "Ordinary cell selection must leave the inspector closed"
                }
                tableEditor.x { byAccessibleName("Inspect") }.waitFound().click()
                waitUntil("Inspect explicitly reopens the inspector after closing it") {
                    details.component.isShowing() && details.hasSubtext("Row 1") && details.hasSubtext("Column 4")
                }

                val inspectorReviewScale = System.getProperty("ui.scale", "1.0").toDouble()

                Files.writeString(screenshotsDirectory.resolve("runtime-evidence.txt"), buildString {
                    appendLine("Focused native Value Workspace capture")
                    appendLine("IDE: ${System.getProperty("ui.ide.version")} (${System.getProperty("ui.ide.build")})")
                    appendLine("Requested theme: $themeId")
                    appendLine("UI scale: $inspectorReviewScale; display: ${displayBounds.width}x${displayBounds.height}")
                    appendLine("IDE Java runtime: ${utility(LiveJavaSystem::class).getProperty("java.runtime.version")}")
                    appendLine("Cell and column inspection, selection following and editing: verified")
                    appendLine("Loaded cell: ${tableCellText(dataGrid, 0, 3)}")
                    appendLine("Inspector pin action: absent")
                    appendLine("Column header details: $headerDetailsVerified")
                    appendLine("Double-click edit mode: verified")
                    appendLine("Close and reopen controls: verified")
                    appendLine("Opposite theme switch: $alternateTheme")
                })
                // Rebuild explorer metadata between closing and reopening, so recovery
                // cannot rely on the original editor's populated TableMetadata object.
                val recoveryPath = peoplePath
                ideFrame { invokeAction("com.segfault03.lattice.open") }
                rightClickExplorerPath(databaseTree, recoveryPath.joinToString(databaseTree.fixture.separator()))
                frame.x { byVisibleText("Open data editor") }.waitFound().click()
                ideFrame { invokeAction("HideAllWindows") }
                val recoveryEditor = frame.x { byJavaClass("com.segfault03.ideadb.ui.TableDataEditorPanel") }.waitFound()
                val recoveryDetails = recoveryEditor.x { byJavaClass("com.segfault03.ideadb.ui.CellDetailsPanel") }.waitFound()
                recoveryDetails.x { byVisibleText("Edit value") }.waitFound().click()
                val recoveredText = "unconfirmed-recovery@example.com"
                withContext(OnDispatcher.EDT) {
                    cast(recoveryDetails.x { byAccessibleName("Cell value") }.waitFound().component, JTextComponent::class).setText(recoveredText)
                }
                val closingComponent = recoveryEditor.component
                ideFrame { invokeAction("CloseContent") }
                waitUntil("table editor closes with an unconfirmed inspector draft") { !closingComponent.isShowing() }
                ideFrame { invokeAction("com.segfault03.lattice.open") }
                val refreshedExplorerStatus = cast(frame.x { byAccessibleName("Database explorer status") }.waitFound().component, LiveLabel::class)
                rightClickExplorerPath(databaseTree, publicSchemaPathText)
                frame.x { byVisibleText("Refresh tables") }.waitFound().click()
                waitUntil("fresh table metadata available after closing the editor") {
                    databaseTree.component.isEnabled() && refreshedExplorerStatus.getText().startsWith("Loaded ") &&
                        databaseTree.pathExists(*recoveryPath)
                }
                rightClickExplorerPath(databaseTree, recoveryPath.joinToString(databaseTree.fixture.separator()))
                frame.x { byVisibleText("Open data editor") }.waitFound().click()
                ideFrame { invokeAction("HideAllWindows") }
                val reopened = frame.x { byJavaClass("com.segfault03.ideadb.ui.TableDataEditorPanel") }.waitFound()
                val recoveredDetails = reopened.x { byJavaClass("com.segfault03.ideadb.ui.CellDetailsPanel") }.waitFound()
                waitUntil("unconfirmed inspector text restored and stage enabled after metadata") {
                    reopened.hasSubtext("Draft restored") && recoveredDetails.hasSubtext(recoveredText) &&
                        recoveredDetails.x { byAccessibleName("Stage this value; Commit saves it to the database") }.waitFound().component.isEnabled()
                }
                check(!reopened.x { byAccessibleName("Commit") }.waitFound().component.isEnabled()) {
                    "Recovery must not silently stage an unconfirmed value"
                }
                captureScreen(screenshotsDirectory.resolve("inspector-recovered-draft.png"))
                val recoveredValue = cast(recoveredDetails.x { byAccessibleName("Cell value") }.waitFound().component, JTextComponent::class)
                withContext(OnDispatcher.EDT) {
                    cast(recoveredDetails.x { byAccessibleName("Cancel") }.waitFound().component, LiveToolbarButton::class).doClick()
                }
                waitUntil("Cancel restores the original value after draft recovery") { recoveredValue.getText() == "amelia.brooks@example.com" }
                Files.writeString(screenshotsDirectory.resolve("runtime-evidence.txt"),
                    "Inspector-only draft close/reopen with refreshed metadata: verified; recovery remains unstaged\n",
                    java.nio.file.StandardOpenOption.APPEND)
                println("Focused native Value Workspace flow completed")
                return@useDriverAndCloseIde
            }

            val initialId = tableCellText(dataGrid, row = 0, column = 0).toLong()
            if (jdbcFixture != null) {
                tableEditor.x { byAccessibleName("Add Row") }.waitFound().click()
                replaceCellValue(dataGrid, 1, 1, "Duplicate key fixture")
                replaceCellValue(dataGrid, 1, 0, initialId.toString())
                waitUntil("duplicate key is type-valid before the database check") { commitButton.component.isEnabled() }
                captureBusyState(jdbcFixture, tableEditor, "Committing changes…", "table-commit-failure-busy.png", screenshotsDirectory) {
                    commitButton.click()
                }
                waitUntil("commit failure banner") {
                    tableEditor.xx { byJavaClass("com.intellij.ui.InlineBanner") }.list().any { it.hasSubtext("Commit failed") }
                }
                check(frame.xx(DialogUiComponent::class.java) { byTitle("Commit Error") }.list().isEmpty()) { "A failed commit must not raise a modal" }
                captureScreen(screenshotsDirectory.resolve("table-commit-failure.png"))
                check(tableEditor.hasSubtext("Commit failed · Pending edits kept") && commitButton.component.isEnabled() && revertButton.component.isEnabled())
                captureScreen(screenshotsDirectory.resolve("table-commit-failure-recovered.png"))
                revertButton.click()
                waitUntil("failed insert reverted without losing saved row") { dataGrid.rowCount() == 1 && !revertButton.component.isEnabled() }
            }
            openCellEditor(dataGrid, 0, 0)
            captureScreen(screenshotsDirectory.resolve("table-integer-cell-editing.png"))
            dataGrid.keyboard { enter() }
            waitUntil("opening and closing an unchanged integer cell stays clean") {
                !commitButton.component.isEnabled() && !tableEditor.hasSubtext("invalid cell")
            }
            assertTrue(!revertButton.component.isEnabled(), "An unchanged cell should not enable Revert")
            captureScreen(screenshotsDirectory.resolve("table-edit-unchanged-value.png"))
            openCellEditor(dataGrid, 0, 1)
            captureScreen(screenshotsDirectory.resolve("table-text-cell-editing.png"))
            dataGrid.keyboard { enter() }

            replaceCellValue(dataGrid, row = 0, column = 0, value = "not-an-integer")
            waitUntil("invalid integer is marked and blocks commit") {
                tableEditor.hasSubtext("1 invalid cell") && !commitButton.component.isEnabled()
            }
            captureScreen(screenshotsDirectory.resolve("table-edit-invalid-integer.png"))
            check(tableEditor.hasSubtext("Invalid INTEGER value")) { "The selected cell's precise type error must be visible" }
            if (review) {
                replaceCellValue(dataGrid, 0, 1, "x".repeat(256))
                waitUntil("both invalid cells reported") { tableEditor.hasSubtext("2 invalid cells") }
                dataGrid.clickCell(0, 0)
                waitUntil("integer detail follows selection") { tableEditor.hasSubtext("Invalid INTEGER value") }
                dataGrid.clickCell(0, 1)
                waitUntil("text detail follows selection") { tableEditor.hasSubtext("Text exceeds 255 characters") }
                captureScreen(screenshotsDirectory.resolve("table-selected-cell-error.png"))
                replaceCellValue(dataGrid, 0, 1, "Ada Lovelace")
            }

            replaceCellValue(dataGrid, row = 0, column = 0, value = initialId.toString())
            waitUntil("restoring the original integer clears invalid and pending state") {
                !tableEditor.hasSubtext("invalid cell") && !commitButton.component.isEnabled()
            }
            assertTrue(!revertButton.component.isEnabled(), "Restoring the original value should leave no pending edit")
            captureScreen(screenshotsDirectory.resolve("table-edit-restored-original.png"))

            val changedId = initialId + 1
            replaceCellValue(dataGrid, row = 0, column = 0, value = changedId.toString())
            waitUntil("valid changed integer is marked pending and enables commit") {
                tableEditor.hasSubtext("1 pending change") && commitButton.component.isEnabled()
            }
            captureScreen(screenshotsDirectory.resolve("table-edit-pending.png"))
            tableEditor.x { byAccessibleName("More") }.waitFound().click()
            captureScreen(screenshotsDirectory.resolve("table-options-theme.png"))
            pressEscape()
            tableEditor.x { byAccessibleName("Refresh") }.waitFound().click()
            captureScreen(screenshotsDirectory.resolve("table-auto-refresh-options.png"))
            pressEscape()
            if (styleOnly) {
                tableEditor.x { byAccessibleName("Export") }.waitFound().click()
                captureScreen(screenshotsDirectory.resolve("table-export-menu.png"))
                openSubmenu("Current page (includes pending edits)", "SQL…")
                captureScreen(screenshotsDirectory.resolve("table-export-sql-submenu.png"))
                pressEscape()
                pressEscape()
                frame.resize(narrowWidth, narrowHeight)
                openToolbarOverflow(tableEditor, "Table actions").also {
                    captureScreen(screenshotsDirectory.resolve("table-narrow-toolbar-expanded-pending.png"))
                    closeToolbarOverflow(it)
                }
                frame.resize(normalWidth, normalHeight)
                rightClickExplorerPath(databaseTree, peoplePath.joinToString(databaseTree.fixture.separator()))
                frame.x { byVisibleText("Open in SQL console") }.waitFound().click()
                val console = frame.x { byJavaClass("com.segfault03.ideadb.ui.SqlQueryConsolePanel") }.waitFound()
                waitUntil("console database picker ready") { console.x { byVisibleText("Run") }.waitFound().component.isEnabled() }
                captureScreen(screenshotsDirectory.resolve("sql-console-ready.png"))
                val reviewedLightThemes = mutableListOf(themeId)
                // Reuse the live table and console to check every bundled light
                // palette without repeating IDE startup and database setup.
                if (System.getProperty("ui.style.lightThemes").toBoolean()) {
                    for (lightTheme in listOf("ExperimentalLight", "ExperimentalLightWithLightHeader",
                        "IntelliJ", "JetBrainsLightTheme", "Islands Light").filter {
                        it != themeId && (it != "Islands Light" || "Islands Light" in availableThemes)
                    }) {
                        withContext(OnDispatcher.EDT) {
                            laf.setCurrentLookAndFeel(laf.findLaf(lightTheme), true)
                            laf.updateUI()
                        }
                        check(laf.getCurrentUIThemeLookAndFeel().getId() == lightTheme)
                        val themeDirectory = screenshotsDirectory.resolve(lightTheme)
                        Files.createDirectories(themeDirectory)
                        captureScreen(themeDirectory.resolve("sql-console-ready.png"))
                        rightClickExplorerPath(databaseTree, peoplePath.joinToString(databaseTree.fixture.separator()))
                        frame.x { byVisibleText("Open data editor") }.waitFound().click()
                        captureScreen(themeDirectory.resolve("table-filters.png"))
                        tableEditor.x { byAccessibleName("Export") }.waitFound().click()
                        openSubmenu("Current page (includes pending edits)", "SQL…")
                        captureScreen(themeDirectory.resolve("table-export-sql-submenu.png"))
                        pressEscape()
                        pressEscape()
                        rightClickExplorerPath(databaseTree, peoplePath.joinToString(databaseTree.fixture.separator()))
                        frame.x { byVisibleText("Open in SQL console") }.waitFound().click()
                        reviewedLightThemes.add(lightTheme)
                    }
                }
                Files.writeString(screenshotsDirectory.resolve("runtime-evidence.txt"), buildString {
                    appendLine("IDE target: IntelliJ IDEA $productCode ${System.getProperty("ui.ide.version")} (${System.getProperty("ui.ide.build")})")
                    appendLine("Actual IDE theme: ${actualTheme.getName()} (${actualTheme.getId()})")
                    appendLine("Available IDE themes: $availableThemes")
                    appendLine("Light theme palettes reviewed: $reviewedLightThemes")
                    appendLine("UI driver: JetBrains Starter and Driver; real production DatabaseMainPanel, TableDataEditorPanel, DatabaseTable and JTable editors")
                    appendLine("IDE JBR release: ${Files.readString(ideHome.resolve("jbr/release")).lineSequence().filter { it.startsWith("JAVA_VERSION=") || it.startsWith("IMPLEMENTOR=") }.joinToString(", ")}")
                    appendLine("IDE display: ${displayBounds.width}x${displayBounds.height}; scale 1")
                    appendLine("Verified: six explorer actions in native hover overflow and working Add Connection invoker; failed connection status; valid/invalid/unchanged table edits; text and integer editing; accessible overflow actions; working normal and overflow toolbar actions")
                    appendLine("Scope: focused UI regressions including SQL export submenu palette, table filters and console layout; the default review continues through commit, export, alter-table and SQL flows")
                })
                println("Focused real IDE UI regression review passed: $themeId")
                return@useDriverAndCloseIde
            }

            commitButton.click()
            waitUntil("valid integer change is committed and reloaded") {
                dataGrid.rowCount() == 1 && tableEditor.hasSubtext("1 row ·") && tableCellText(dataGrid, 0, 0).toLongOrNull() == changedId
            }
            check(dataGrid.content().values.any { row -> row.values.any { "Ada" in it } }) {
                "Committing the integer edit should preserve the other row values"
            }
            captureScreen(screenshotsDirectory.resolve("table-edit-committed.png"))
            val commitSize = "${commitButton.component.width}x${commitButton.component.height}"
            val revertSize = "${revertButton.component.width}x${revertButton.component.height}"

            if (review) {
                captureScreen(screenshotsDirectory.resolve("table-null-unselected.png"))
                ideFrame { invokeAction("com.segfault03.lattice.open") }
                val pathText = peoplePath.joinToString(databaseTree.fixture.separator())
                dataGrid.rightClickCell(0, 1)
                captureScreen(screenshotsDirectory.resolve("table-cell-context-menu.png"))
                check(!frame.x { byVisibleText("Set to NULL") }.waitFound().component.isEnabled())
                pressEscape()
                replaceCellValue(dataGrid, 0, 1, "NULL")
                waitUntil("literal NULL string is a valid text edit") { commitButton.component.isEnabled() }
                captureScreen(screenshotsDirectory.resolve("table-literal-null.png"))
                revertButton.click()
                waitUntil("NULL reverted") { tableCellText(dataGrid, 0, 1) == "Ada Lovelace" }
                val existingRowDefault = findAfterOpeningMenu({ dataGrid.rightClickCell(0, 2) }) {
                    frame.x { byVisibleText("Use database default") }.waitFound()
                }
                check(!existingRowDefault.component.isEnabled())
                captureScreen(screenshotsDirectory.resolve("table-existing-default-disabled.png"))
                pressEscape()
                tableEditor.x { byAccessibleName("Add Row") }.waitFound().click()
                waitUntil("review default row added") { dataGrid.rowCount() == 2 }
                replaceCellValue(dataGrid, 1, 1, "Review defaults")
                replaceCellValue(dataGrid, 1, 0, "99")
                findAfterOpeningMenu({ dataGrid.rightClickCell(1, 0) }) {
                    frame.x { byVisibleText("Use database default") }.waitFound()
                }.click()
                waitUntil("auto default restored") { tableCellText(dataGrid, 1, 0) == "(Auto)" }
                captureScreen(screenshotsDirectory.resolve("table-use-default.png"))
                revertButton.click()
                waitUntil("default row reverted") { dataGrid.rowCount() == 1 }
                replaceCellValue(dataGrid, 0, 1, "Grace Hopper")
                waitUntil("review edit pending") { commitButton.component.isEnabled() }
                revertButton.click()
                waitUntil("Revert restores persisted row") { tableCellText(dataGrid, 0, 1) == "Ada Lovelace" }
                captureScreen(screenshotsDirectory.resolve("table-reverted.png"))
                captureBusyState(requireNotNull(jdbcFixture), tableEditor, "Loading table data…", "table-loading-data.png", screenshotsDirectory) {
                    tableEditor.x { byAccessibleName("Refresh") }.waitFound().click()
                    chooseMenuItem("Reload Page")
                }
                waitUntil("refresh completed and actions restored") { tableEditor.x { byAccessibleName("Refresh") }.waitFound().component.isEnabled() }
                val applyButton = tableEditor.x { byAccessibleName("Apply filter and sort") }.waitFound()
                check(!applyButton.component.isEnabled()) { "Empty clauses must disable Apply" }
                check(!tableEditor.x { byAccessibleName("Clear WHERE and ORDER BY clauses") }.waitFound().component.isEnabled())
                setWhereClause(tableEditor, "1 = 1")
                applyButton.click()
                waitUntil("Apply completed") { applyButton.component.isEnabled() }
                captureScreen(screenshotsDirectory.resolve("table-action-focus-after-click.png"))
                tableEditor.x { byAccessibleName("More") }.waitFound().click()
                captureBusyState(jdbcFixture, tableEditor, "Counting saved rows…", "table-counting-rows.png", screenshotsDirectory) {
                    chooseMenuItem("Count Rows")
                }
                waitUntil("row count completed") { tableEditor.hasSubtext("1 saved row matches the filter") }
                setWhereClause(tableEditor, "\"id\" = -999")
                tableEditor.x { byVisibleText("Apply") }.waitFound().click()
                waitUntil("empty filter result") { dataGrid.rowCount() == 0 }
                captureScreen(screenshotsDirectory.resolve("table-filter-empty.png"))
                setWhereClause(tableEditor, "invalid_column = 1")
                tableEditor.x { byVisibleText("Apply") }.waitFound().click()
                waitUntil("filter error banner") {
                    tableEditor.xx { byJavaClass("com.intellij.ui.InlineBanner") }.list().any { it.hasSubtext("Could not load data") && it.hasSubtext("Clear filter") }
                }
                check(frame.xx(DialogUiComponent::class.java) { byTitle("Data Fetch Error") }.list().isEmpty()) { "A failed filter must not raise a modal" }
                captureScreen(screenshotsDirectory.resolve("table-filter-error.png"))
                tableEditor.x { byAccessibleName("Clear WHERE and ORDER BY clauses") }.waitFound().click()
                check(!tableEditor.x { byAccessibleName("Clear WHERE and ORDER BY clauses") }.waitFound().component.isEnabled())
                check(applyButton.component.isEnabled()) { "Clearing an applied filter must allow resetting the data" }
                tableEditor.x { byVisibleText("Apply") }.waitFound().click()
                waitUntil("filter reset") { dataGrid.rowCount() == 1 }
                rightClickExplorerPath(databaseTree, pathText)
                pressEscape()
                captureBusyState(jdbcFixture, pluginRoot, "Loading columns…", "explorer-loading-columns.png", screenshotsDirectory) {
                    pluginRoot.x { byAccessibleName("Refresh") }.waitFound().click()
                }
                waitUntil("column metadata loaded") { pluginRoot.hasSubtext("Loaded columns") }
                rightClickExplorerPath(databaseTree, pathText)
                captureScreen(screenshotsDirectory.resolve("table-context-menu.png"))
                frame.x { byVisibleText("Alter table…") }.waitFound().click()
                val alter = frame.x(DialogUiComponent::class.java) { byTitle("Edit table: LATTICE_PEOPLE") }.waitFound()
                assertInspectorLayout(alter)
                captureScreen(screenshotsDirectory.resolve("alter-modify.png"))
                alter.x { byAccessibleName("Add column") }.waitFound().click()
                captureScreen(screenshotsDirectory.resolve("alter-add.png"))
                inspectorInput(alter, "Column name").text = "name"
                check(!alter.x { byAccessibleName("Apply table changes") }.waitFound().component.isEnabled())
                captureScreen(screenshotsDirectory.resolve("alter-validation.png"))
                alter.x { byAccessibleName("Drop column") }.waitFound().click() // Remove the invalid new draft.
                selectInspectorColumn(alter, 0)
                alter.x { byAccessibleName("Rename column") }.waitFound().click()
                captureScreen(screenshotsDirectory.resolve("alter-rename-column.png"))
                selectInspectorColumn(alter, 0)
                alter.x { byAccessibleName("Drop column") }.waitFound().click()
                waitUntil("drop preview ready") { alter.x { byAccessibleName("Apply table changes") }.waitFound().component.isEnabled() }
                alter.x { byAccessibleName("Apply table changes") }.waitFound().click()
                frame.x(DialogUiComponent::class.java) { byTitle("Drop column") }.waitFound().also {
                    captureScreen(screenshotsDirectory.resolve("drop-column-confirmation.png")); it.pressButton("Cancel")
                }
                alter.x { byAccessibleName("Restore column") }.waitFound().click()
                alter.x { byAccessibleName("Rename table") }.waitFound().click()
                captureScreen(screenshotsDirectory.resolve("alter-rename-table.png"))
                alter.pressButton("Close")
                rightClickExplorerPath(databaseTree, pathText)
                frame.x { byVisibleText("Drop table…") }.waitFound().click()
                frame.x(DialogUiComponent::class.java) { byTitle("Drop table") }.waitFound().also {
                    captureScreen(screenshotsDirectory.resolve("drop-table-confirmation.png"))
                    it.pressButton("Cancel")
                }
                rightClickExplorerPath(databaseTree, publicSchemaPathText)
                frame.x { byVisibleText("Drop schema…") }.waitFound().click()
                frame.x(DialogUiComponent::class.java) { byTitle("Drop schema") }.waitFound().also {
                    captureScreen(screenshotsDirectory.resolve("drop-schema-confirmation.png"))
                    it.pressButton("Cancel")
                }
                tableEditor.x { byAccessibleName("Export") }.waitFound().click()
                captureScreen(screenshotsDirectory.resolve("table-export-menu.png"))
                openSubmenu("All persisted rows (current filter)", "CSV…")
                chooseMenuItem("CSV…")
                var exportFile = screenshotsDirectory.resolve("persisted-rows.csv").toAbsolutePath()
                val windowsFileChooser = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
                val saveExport = if (windowsFileChooser) {
                    pasteNativeFileChooserPath(exportFile.toString())
                    null
                } else {
                    frame.x(DialogUiComponent::class.java) { byTitle("Export All Persisted Rows") }.waitFound().also { dialog ->
                        exportFile = nameSaveTarget(dialog, exportFile, "csv", projectDirectory)
                    }
                }
                captureScreen(screenshotsDirectory.resolve("table-export-file-chooser.png"))
                captureBusyState(jdbcFixture, tableEditor, "Exporting persisted rows…", "table-exporting-rows.png", screenshotsDirectory) {
                    if (windowsFileChooser) acceptNativeFileChooser()
                    else requireNotNull(saveExport).pressButton("OK")
                }
                waitUntil("export finished") { tableEditor.hasSubtext("to ${exportFile.fileName}") }
                check(Files.readString(exportFile).contains("Ada Lovelace")) { "Real persisted-row export must contain the saved database value" }
                captureScreen(screenshotsDirectory.resolve("table-export-complete.png"))
                if (postgres || h2) for (format in listOf("JSON", "SQL")) {
                    tableEditor.x { byAccessibleName("Export") }.waitFound().click()
                    openSubmenu("All persisted rows (current filter)", "CSV…")
                    chooseMenuItem("$format…")
                    val save = frame.x(DialogUiComponent::class.java) { byTitle("Export All Persisted Rows") }.waitFound()
                    val exported = nameSaveTarget(
                        save, screenshotsDirectory.resolve("persisted-rows.${format.lowercase()}").toAbsolutePath(), format.lowercase(), projectDirectory)
                    save.pressButton("OK")
                    waitUntil("export finished") { tableEditor.hasSubtext("to ${exported.fileName}") }
                    val text = Files.readString(exported)
                    check(text.contains("Ada Lovelace")) { "$format persisted export lost its saved value" }
                    if (format == "SQL") check(text.contains("INSERT INTO $peopleSql")) { "SQL export used an unexpected target: $text" }
                    if (format == "JSON") check(text.trimStart().startsWith("["))
                    captureScreen(screenshotsDirectory.resolve("${if (h2) "h2" else "postgresql"}-export-${format.lowercase()}.png"))
                }
                tableEditor.x { byAccessibleName("More") }.waitFound().click()
                captureBusyState(jdbcFixture, tableEditor, "Loading CREATE TABLE statement…", "table-loading-ddl.png", screenshotsDirectory) {
                    chooseMenuItem("View CREATE TABLE…")
                }
                frame.x(DialogUiComponent::class.java) { byTitle("CREATE TABLE DDL - LATTICE_PEOPLE") }.waitFound().also {
                    captureScreen(screenshotsDirectory.resolve("table-ddl-dialog.png"))
                    it.pressButton("Close")
                }
                tableEditor.x { byAccessibleName("More") }.waitFound().click()
                captureScreen(screenshotsDirectory.resolve("table-options-menu.png"))
                chooseMenuItem("Truncate Table…")
                frame.x(DialogUiComponent::class.java) { byTitle("Truncate table") }.waitFound().also {
                    captureScreen(screenshotsDirectory.resolve("truncate-confirmation.png"))
                    it.pressButton("Cancel")
                }
                dataGrid.clickCell(0, 1)
                tableEditor.x { byAccessibleName("Delete Rows") }.waitFound().click()
                tableEditor.x { byAccessibleName("Commit") }.waitFound().click()
                frame.x(DialogUiComponent::class.java) { byTitle("Commit changes") }.waitFound().also {
                    captureScreen(screenshotsDirectory.resolve("delete-rows-confirmation.png"))
                    it.pressButton("Cancel")
                }
                check(tableEditor.hasSubtext("1 row to delete")) { "Cancelling the commit must keep the row marked" }
                tableEditor.x { byAccessibleName("Revert All") }.waitFound().click()
                waitUntil("deletion mark reverted") { !tableEditor.hasSubtext("to delete") }
                frame.resize(narrowWidth, narrowHeight)
                assertEditorControlsVisible(tableEditor, "minimum-width table")
                frame.resize(normalWidth, normalHeight)
                rightClickExplorerPath(databaseTree, pathText)
                jdbcFixture.pauseResponses()
                frame.x { byVisibleText("Open in SQL console") }.waitFound().click()
                val console = frame.x { byJavaClass("com.segfault03.ideadb.ui.SqlQueryConsolePanel") }.waitFound()
                try {
                    waitUntil("console opens immediately with loading feedback") { console.hasSubtext("Connecting · Loading databases…") }
                    jdbcFixture.awaitBlockedResponse()
                    check(!console.x { byVisibleText("Run") }.waitFound().component.isEnabled())
                    captureScreen(screenshotsDirectory.resolve("sql-console-loading-databases.png"))
                } finally { jdbcFixture.resumeResponses() }
                waitUntil("console database picker ready") { console.x { byVisibleText("Run") }.waitFound().component.isEnabled() }
                val query = console.xx { byType("com.intellij.ui.EditorTextField") }.list().first()
                val queryText = cast(query.component, LiveEditorTextField::class)
                captureScreen(screenshotsDirectory.resolve("sql-console-ready.png"))
                val runQuery = console.x { byVisibleText("Run") }.waitFound()
                val stopQuery = console.x { byVisibleText("Stop") }.waitFound()
                withContext(OnDispatcher.EDT) { queryText.setText("-- Write your query\n") }
                check(!runQuery.component.isEnabled()) { "Comment-only SQL must disable Run" }
                console.x { byAccessibleName("Clear query text") }.waitFound().click()
                check(!runQuery.component.isEnabled())
                check(!console.x { byAccessibleName("Clear query text") }.waitFound().component.isEnabled())
                // Bounded real HSQLDB work also exercises cancellation with no prior results.
                val tenValues = "(VALUES(0),(1),(2),(3),(4),(5),(6),(7),(8),(9))"
                val cancellationSql = if (h2) "SELECT SUM(SIN(X)) FROM SYSTEM_RANGE(1,1000000000)" else if (postgres) "SELECT pg_sleep(20)" else "SELECT COUNT(*) FROM INFORMATION_SCHEMA.SYSTEM_COLUMNS A CROSS JOIN INFORMATION_SCHEMA.SYSTEM_COLUMNS B CROSS JOIN $tenValues C(n) CROSS JOIN $tenValues D(n)"
                withContext(OnDispatcher.EDT) { queryText.setText(cancellationSql) }
                runQuery.click()
                waitUntil("first SQL query running") { stopQuery.component.isEnabled() }
                stopQuery.click()
                waitUntil("first query cancellation completes") { runQuery.component.isEnabled() }
                assertQueryOutcome(console, cancelled = true)
                captureScreen(screenshotsDirectory.resolve("sql-console-cancelled-empty.png"))
                val initialTabs = cast(console.x { byJavaClass("javax.swing.JTabbedPane") }.waitFound().component, LiveTabs::class)
                check(tabTitles(initialTabs) == listOf("Messages")) { "Cancelling the first query must not invent results" }
                withContext(OnDispatcher.EDT) { queryText.setText("SELECT * FROM $peopleSql") }
                console.x { byVisibleText("Run") }.waitFound().click()
                waitUntil("SQL SELECT completed") { console.hasSubtext("1 row ·") }
                captureScreen(screenshotsDirectory.resolve("sql-console-results.png"))
                captureScreen(screenshotsDirectory.resolve("sql-console-null-unselected.png"))
                withContext(OnDispatcher.EDT) { queryText.setText("SELECT * FROM $peopleSql UNION ALL SELECT * FROM $peopleSql") }
                console.x { byVisibleText("Run") }.waitFound().click()
                waitUntil("plural SQL row count") { console.hasSubtext("2 rows ·") }
                captureScreen(screenshotsDirectory.resolve("sql-console-multiple-rows.png"))
                withContext(OnDispatcher.EDT) { queryText.setText("SELECT * FROM $peopleSql WHERE \"id\" = -999") }
                console.x { byVisibleText("Run") }.waitFound().click()
                waitUntil("empty SQL result") { console.hasSubtext("0 rows") }
                captureScreen(screenshotsDirectory.resolve("sql-console-empty-results.png"))
                withContext(OnDispatcher.EDT) { queryText.setText("UPDATE $peopleSql SET \"name\" = 'Ada Lovelace' WHERE \"id\" = -999") }
                console.x { byVisibleText("Run") }.waitFound().click()
                waitUntil("zero affected rows") { console.hasSubtext("0 rows affected ·") }
                captureScreen(screenshotsDirectory.resolve("sql-console-update-zero.png"))
                withContext(OnDispatcher.EDT) { queryText.setText("UPDATE $peopleSql SET \"name\" = 'Ada Lovelace' WHERE \"id\" = $changedId") }
                console.x { byVisibleText("Run") }.waitFound().click()
                waitUntil("SQL update completed") { console.hasSubtext("1 row affected ·") }
                captureScreen(screenshotsDirectory.resolve("sql-console-update.png"))
                withContext(OnDispatcher.EDT) { queryText.setText("SELECT * FROM $peopleSql") }
                console.x { byVisibleText("Run") }.waitFound().click()
                waitUntil("results restored before cancellation/error review") { console.hasSubtext("1 row ·") }
                // Bounded real database work lasts a few seconds. An unbounded four-way
                // system-catalog aggregate exposed slow HSQLDB cancellation; its evidence
                // is retained separately rather than making every theme run hang.
                withContext(OnDispatcher.EDT) {
                    queryText.setText(cancellationSql)
                }
                runQuery.click()
                waitUntil("long SQL running") { stopQuery.component.isEnabled() }
                captureScreen(screenshotsDirectory.resolve("sql-console-running.png"), settleMillis = 0)
                val cancellationStart = System.nanoTime()
                if (postgres || h2) jdbcFixture.pauseResponses()
                stopQuery.click()
                waitUntil("immediate cancellation feedback", timeoutMillis = 2000) { console.hasSubtext("Cancelling query…") }
                println("P2 cancellation feedback after ${(System.nanoTime() - cancellationStart) / 1_000_000} ms")
                check(!runQuery.component.isEnabled() && !stopQuery.component.isEnabled()) { "A cancelling query must block Run and repeated Stop" }
                captureScreen(screenshotsDirectory.resolve("sql-console-cancelling.png"), settleMillis = 0)
                if (postgres || h2) jdbcFixture.resumeResponses()
                waitUntil("SQL cancellation completes") { runQuery.component.isEnabled() }
                assertQueryOutcome(console, cancelled = true)
                captureScreen(screenshotsDirectory.resolve("sql-console-cancelled.png"))
                val previousTabs = cast(console.x { byJavaClass("javax.swing.JTabbedPane") }.waitFound().component, LiveTabs::class)
                check(tabTitles(previousTabs).let { it.size == 2 && it.first() == "Messages" && it.last().endsWith("(1)") }) { "Cancellation must retain previous results" }
                withContext(OnDispatcher.EDT) { queryText.setText("SELECT * FROM $peopleSql") }
                runQuery.click()
                waitUntil("session usable after cancellation") { runQuery.component.isEnabled() && console.hasSubtext("1 row ·") }
                withContext(OnDispatcher.EDT) { queryText.setText("SELECT * FROM TABLE_THAT_DOES_NOT_EXIST") }
                console.x { byVisibleText("Run") }.waitFound().click()
                waitUntil("SQL error displayed") { console.hasSubtext("Query failed") }
                assertQueryOutcome(console, cancelled = false)
                captureScreen(screenshotsDirectory.resolve("sql-console-error.png"))
                val tabs = cast(console.x { byJavaClass("javax.swing.JTabbedPane") }.waitFound().component, LiveTabs::class)
                withContext(OnDispatcher.EDT) { tabs.setSelectedIndex(0) }
                captureScreen(screenshotsDirectory.resolve("sql-console-messages.png"))
                withContext(OnDispatcher.EDT) { tabs.setSelectedIndex(1) }
                captureScreen(screenshotsDirectory.resolve("sql-console-results-after-error.png"))
                frame.resize(narrowWidth, narrowHeight)
                assertEditorControlsVisible(console, "minimum-width SQL console")
                frame.resize(normalWidth, normalHeight)
                rightClickExplorerPath(databaseTree, connectionPath.joinToString(databaseTree.fixture.separator()))
                frame.x { byVisibleText("Remove connection") }.waitFound().click()
                frame.x(DialogUiComponent::class.java) { byTitle("Remove connection") }.waitFound().also {
                    captureScreen(screenshotsDirectory.resolve("remove-connection-confirmation.png"))
                    it.pressButton("Cancel")
                }
                rightClickExplorerPath(databaseTree, connectionPath.joinToString(databaseTree.fixture.separator()))
                frame.x { byVisibleText("Disconnect") }.waitFound().click()
                captureScreen(screenshotsDirectory.resolve("disconnected-explorer.png"))
            }

            val evidence = buildString {
                appendLine("IDE target: IntelliJ IDEA $productCode ${System.getProperty("ui.ide.version")} (${System.getProperty("ui.ide.build")})")
                appendLine("UI driver: JetBrains Starter and Driver")
                appendLine("Actual IDE theme: ${actualTheme.getName()} (${actualTheme.getId()})")
                appendLine("Available IDE themes: $availableThemes")
                appendLine("Commit button size: $commitSize; Revert button size: $revertSize")
                if (downloadedButtonEnabledAfterModeSwitch != null)
                    appendLine("Review observation: downloaded MySQL Download button enabled after JDBC URL / failed test = $downloadedButtonEnabledAfterModeSwitch")
                appendLine("Configured Maven local repository fixture: $mavenRepository")
                appendLine("Project POM default drivers: MySQL 8.4.0, HSQLDB 2.7.2")
                appendLine("Discovered MySQL Connector/J releases: 9.0.0, 8.4.0, 8.0.33")
                appendLine("Discovered HSQLDB releases: 2.7.2, 2.6.1-jdk8, 2.4.1")
                if (!postgres && !h2 && !System.getProperty("ui.skip.remote.downloads", "false").toBoolean())
                    appendLine("Driver download flow: MySQL 5.1.49 downloaded from Maven Central; progress bar displayed and download controls were disabled during transfer")
                if (h2) {
                    appendLine("H2 driver selection: 2.5.252 · BUNDLED; memory/file/server forms inspected")
                    appendLine("H2 TCP fixture: production connection test, schema/table DDL, grid validation/commit/revert, CSV/JSON/SQL exports, query cancellation and session recovery verified")
                }
                if (postgres) {
                    appendLine("PostgreSQL driver selection: 42.7.14 · BUNDLED in the production connection dialog")
                    appendLine("Persisted exports: CSV, JSON and SQL files saved and inspected for the committed value")
                    appendLine("SQL console: SELECT/update/error outcomes, empty/retained-result cancellation and session recovery verified")
                }
                appendLine("IDE display: ${displayBounds.width}x${displayBounds.height}")
                appendLine("IDE frame bounds: $ideFrameBounds")
                appendLine("Production root Swing class: com.segfault03.ideadb.ui.DatabaseMainPanel")
                appendLine("Production root bounds: $rootBounds")
                appendLine("JetBrains child Swing class: com.intellij.ui.components.ActionLink")
                appendLine("JetBrains ActionLink child bounds in the first-run explorer: $jetBrainsActionLinkBounds")
                appendLine("IDE JBR release: ${Files.readString(ideHome.resolve("jbr/release")).lineSequence().filter { it.startsWith("JAVA_VERSION=") || it.startsWith("IMPLEMENTOR=") }.joinToString(", ")}")
                appendLine("Test worker JVM: ${System.getProperty("java.version")} (${System.getProperty("java.vendor")})")
                appendLine("Connection flow: ${if (h2) "H2 TCP server / H2 2.5.252" else if (postgres) "PostgreSQL server $postgresPort / pgJDBC 42.7.14" else "HSQLDB in-memory server"}; live test connection succeeded")
                appendLine("Table insert validation: empty row displayed its auto ID and nullable timestamp defaults, marked its missing required name invalid, and kept Commit disabled until the name was supplied")
                appendLine("Table edit validation: unchanged integer stayed clean; invalid integer was highlighted and blocked Commit; restoring the original stayed clean; a valid changed integer committed and reloaded")
                appendLine("Table flow: created LATTICE_PEOPLE through the production dialog, inserted Ada Lovelace, and edited its ID through the production data grid")
                appendLine("Table editor production Swing class: com.segfault03.ideadb.ui.TableDataEditorPanel")
                appendLine("Database grid production Swing class: com.segfault03.ideadb.ui.DatabaseTable")
            }
            Files.writeString(screenshotsDirectory.resolve("runtime-evidence.txt"), evidence)
            println(evidence)
            println("Saved real IDE screenshots to $screenshotsDirectory")
        }
        if (columnLayoutOnly) {
            // 3.10 #8: a second start of the same IDE profile and project must bring the saved layout back.
            val expected = columnLayoutSnapshot
            if (expected == null) columnLayoutResults += "NOT RUN 3.10.8b Layout after an IDE restart: the first run saved no layout"
            else testContext.runIdeWithDriver().useDriverAndCloseIde {
                waitForIndicators(5.minutes)
                ideFrame { waitForNoOpenedDialogs() }
                ideFrame {
                    invokeAction("com.segfault03.lattice.open")
                    toFront()
                }
                lateinit var frame: IdeaFrameUI
                ideFrame { frame = this }
                repaintIdeBeforeCapture = {
                    withContext(OnDispatcher.EDT) {
                        cast(frame.component, LiveIdeFrame::class).getBalloonLayout()?.closeAll()
                        val root = cast(frame.component, LiveFrame::class).getRootPane()
                        root.paintImmediately(0, 0, frame.component.width, frame.component.height)
                    }
                }
                val tree = frame.x(JTreeUiComponent::class.java) { byJavaClass("com.intellij.ui.treeStructure.Tree") }.waitFound()
                val connectionPath = arrayOf("Data Sources", "HSQLDB", "Lattice UI demo")
                expandExplorerPath(tree, connectionPath.joinToString(tree.fixture.separator()))
                waitUntil("connected schema after the restart", 60_000) { tree.pathExists(*(connectionPath + "PUBLIC")) }
                ColumnLayoutRun(this, frame, tree, connectionPath + "PUBLIC", screenshotsDirectory, columnLayoutResults)
                    .runAfterRestart(expected, displayBounds)
            }
            columnLayoutResults += "NOT RUN 3.10.13 font scale 2.0: the harness scales components, not fonts; run the dark theme with -Theme ExperimentalDark"
            Files.writeString(screenshotsDirectory.resolve("column-layout-results.txt"), buildString {
                appendLine("Focused real-IDE run: column hide, reorder and pin (3.10)")
                appendLine("IDE: ${System.getProperty("ui.ide.version")} (${System.getProperty("ui.ide.build")}); theme $themeId; UI scale ${System.getProperty("ui.scale", "1.0")}")
                appendLine("OS: ${System.getProperty("os.name")} ${System.getProperty("os.version")}; display ${displayBounds.width}x${displayBounds.height}")
                columnLayoutResults.forEach(::appendLine)
            })
            val failed = columnLayoutResults.filter { it.startsWith("FAIL") }
            check(failed.isEmpty()) { "${failed.size} column layout steps failed:\n" + failed.joinToString("\n") }
        }
        if (valueEditorsOnly) {
            Files.writeString(screenshotsDirectory.resolve("value-editors-results.txt"), buildString {
                appendLine("Focused real-IDE run: value editors (3.11)")
                appendLine("IDE: ${System.getProperty("ui.ide.version")} (${System.getProperty("ui.ide.build")}); theme $themeId; UI scale ${System.getProperty("ui.scale", "1.0")}")
                appendLine("OS: ${System.getProperty("os.name")} ${System.getProperty("os.version")}; display ${displayBounds.width}x${displayBounds.height}")
                valueEditorResults.forEach(::appendLine)
            })
            val failed = valueEditorResults.filter { it.startsWith("FAIL") }
            check(failed.isEmpty()) { "${failed.size} value editor steps failed:\n" + failed.joinToString("\n") }
        }
        } finally { jdbcFixture?.close() }
        } finally { downloadFixture?.close() }
    }

    private fun assertDataSourcePicker(dialog: UiComponent) {
        for ((source, port) in listOf("PostgreSQL" to "5432", "H2" to "9092", "HSQLDB" to "9001", "MySQL" to "3306")) {
            val choice = dialog.x { byAccessibleName(source) }.waitFound()
            choice.click()
            check(dialog.driver.cast(choice.component, LiveSourceChoice::class).isSelected())
            if (source == "H2") dialog.x(JComboBoxUiComponent::class.java) {
                and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"), byAccessibleName("Mode:"))
            }.waitFound().selectItem("Remote Server")
            val field = dialog.x(JTextFieldUI::class.java) {
                and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"), byAccessibleName("Port:"))
            }.waitFound()
            check(field.text == port) { "$source must select its default port $port" }
        }
        println("Source switching and MySQL/HSQLDB/PostgreSQL/H2 ports verified")
    }

    /** Unlike pathExists, collecting visible rows does not expand nodes or start JDBC reads. */
    private fun explorerRow(tree: JTreeUiComponent, path: List<String>): Int {
        var row: Int? = null
        waitUntil("explorer path available: ${path.joinToString(" / ")}") {
            row = tree.collectExpandedPaths().singleOrNull { it.path == path }?.row
            row != null
        }
        return requireNotNull(row)
    }

    /** Refresh keeps branches collapsed: reveal each parent before native fixture interaction. */
    private fun expandExplorerPath(tree: JTreeUiComponent, path: String) {
        val separator = tree.fixture.separator()
        val names = path.split(separator)
        for (depth in 1..names.size) {
            val row = explorerRow(tree, names.take(depth))
            tree.driver.withContext(OnDispatcher.EDT) { cast(tree.component, LiveTree::class).expandRow(row) }
        }
    }

    private fun rightClickExplorerPath(tree: JTreeUiComponent, path: String) {
        val separator = tree.fixture.separator()
        expandExplorerPath(tree, path.substringBeforeLast(separator, path))
        tree.fixture.rightClickRow(explorerRow(tree, path.split(separator)))
    }

    private fun captureBusyState(fixture: JdbcUiFixture, root: UiComponent, message: String, filename: String,
                                 directory: Path, action: () -> Unit) {
        fixture.pauseResponses()
        try {
            action()
            waitUntil("visible busy feedback: $message") { root.hasSubtext(message) }
            fixture.awaitBlockedResponse()
            // IDEA's optional plugin recommendation can cover the status bar.
            root.driver.ui.xx { byVisibleText("Don't suggest again") }.list()
                .filter { it.component.isShowing() }.forEach { it.click() }
            if (message in listOf("Committing changes…", "Loading table data…", "Counting saved rows…", "Exporting persisted rows…", "Loading CREATE TABLE statement…")) {
                for (name in listOf("Refresh", "Add Row", "Delete Rows", "Commit", "Revert All", "Apply filter and sort")) {
                    check(!root.x { byAccessibleName(name) }.waitFound().component.isEnabled()) { "$name must be disabled during $message" }
                }
                val grid = root.x { byJavaClass("com.segfault03.ideadb.ui.DatabaseTable") }.waitFound()
                check(!grid.component.isEnabled())
            }
            captureScreen(directory.resolve(filename))
        } finally { fixture.resumeResponses() }
    }

    private fun savePng(path: Path, image: BufferedImage) {
        check(ImageIO.write(image, "png", path.toFile())) { "No PNG ImageIO writer available" }
    }

    private fun assertTableDialogText(dialog: UiComponent) {
        val labels = listOf("Table dialog title", "Table database engine", "Table SQL preview title")
            .map { dialog.x { byAccessibleName(it) }.waitFound() }
        val actions = dialog.xx { or(byJavaClass("com.segfault03.ideadb.ui.DatabaseUi\$ActionButton"), byJavaClass("com.segfault03.ideadb.ui.DatabaseUi\$DialogButton")) }.list()
        val footer = dialog.x { byAccessibleName("Table dialog actions") }.waitFound()
        val footerButtons = footer.xx { or(byJavaClass("javax.swing.JButton"), byJavaClass("com.segfault03.ideadb.ui.DatabaseUi\$DialogButton")) }.list()
        check(footerButtons.size == 2)
        check(actions.isNotEmpty())
        dialog.driver.withContext(OnDispatcher.EDT) {
            check(utility(LiveUiScale::class).scale(100f) == (System.getProperty("ui.scale", "1.0").toFloat() * 100)) { "IDE did not apply the requested UI scale" }
            for (label in labels) {
                val text = cast(label.component, LiveLabel::class)
                val live = cast(label.component, LiveSwingComponent::class)
                val available = new(LiveDimension::class, label.component.width, label.component.height)
                utility(LiveInsetsMath::class).removeFrom(available, live.getInsets())
                val icon = text.getIcon()
                val needed = live.getFontMetrics(live.getFont()).stringWidth(text.getText()) +
                    (icon?.getIconWidth() ?: 0) + (if (icon != null) text.getIconTextGap() else 0)
                check(available.getWidth() >= needed) { "Clipped label: ${text.getText()} (${label.component.width} < $needed)" }
            }
            for (action in actions) {
                val button = cast(action.component, LiveToolbarButton::class)
                val live = cast(action.component, LiveSwingComponent::class)
                if (!live.isShowing() || button.getText().isEmpty()) continue
                val available = new(LiveDimension::class, action.component.width, action.component.height)
                utility(LiveInsetsMath::class).removeFrom(available, live.getInsets())
                utility(LiveInsetsMath::class).removeFrom(available, button.getMargin())
                val icon = button.getIcon()
                val needed = live.getFontMetrics(live.getFont()).stringWidth(button.getText()) +
                    (icon?.getIconWidth() ?: 0) + (if (icon != null) button.getIconTextGap() else 0)
                check(available.getWidth() >= needed) { "Clipped action: ${button.getText()} (${action.component.width} < $needed)" }
                if (button.getText() in listOf("Drop column", "Restore column", "Remove column", "Rename", "Revert")) {
                    val nativeSize=button.getUI().getPreferredSize(live)
                    check(action.component.width>=nativeSize.getWidth() && action.component.height>=nativeSize.getHeight()) { "Inspector action bypassed native text padding: ${button.getText()}" }
                }
                if (button.getText() in listOf("Apply changes", "Apply all changes", "Create table")) {
                    val nativeSize = button.getUI().getPreferredSize(live)
                    check(action.component.width >= nativeSize.getWidth()) { "Footer button bypassed the native UI's preferred width" }
                    check(action.component.height >= nativeSize.getHeight()) { "Footer button bypassed the native UI's preferred height" }
                    println("Native footer sizing: ${button.getText()}, enabled=${action.component.isEnabled()}, default=${button.isDefaultButton()}, actual=${action.component.width}x${action.component.height}, preferred=${nativeSize.getWidth()}x${nativeSize.getHeight()}")
                }
            }
        }
        println("Table dialog: complete title, source, SQL caption and action labels fit at UI scale ${System.getProperty("ui.scale", "1.0")}")
    }

    private fun assertInspectorViewport(dialog: UiComponent) {
        val inspector=dialog.x { byAccessibleName("Table column inspector scroll pane") }.waitFound()
        dialog.driver.withContext(OnDispatcher.EDT) {
            val scroll=cast(inspector.component,LiveInspectorScroll::class)
            val viewport=scroll.getViewport()
            val minimum=viewport.getView().getMinimumSize().getHeight()
            val available=viewport.getExtentSize().getHeight()
            check(!scroll.getVerticalScrollBar().isVisible()) { "Unnecessary inspector scrollbar: readable minimum=$minimum, viewport=$available" }
        }
    }

    private fun auditTableDialog(dialog: UiComponent, directory: Path, prefix: String, create: Boolean) {
        if (!System.getProperty("ui.dialog.audit", "false").toBoolean()) return
        val panel=dialog.x { byJavaClass(if(create) "com.segfault03.ideadb.dialog.CreateTablePanel" else "com.segfault03.ideadb.dialog.AlterTablePanel") }.waitFound()
        val original=dialog.component.getBounds()
        val overhead=original.width-panel.component.width
        val scale=System.getProperty("ui.scale", "1.0").toDouble()
        val laf=dialog.driver.service(LiveLafManager::class)
        val theme=laf.getCurrentUIThemeLookAndFeel().getId()
        val themes=mutableListOf("ExperimentalLight","ExperimentalDark")
        val installed=laf.getInstalledLookAndFeels().map { it.getName() }
        for(id in listOf("Islands Light","Islands Dark")) if(id in installed)themes.add(id)
        try {
            for (id in themes) {
                dialog.driver.withContext(OnDispatcher.EDT) { laf.setCurrentLookAndFeel(laf.findLaf(id),true);laf.updateUI() }
                check(laf.getCurrentUIThemeLookAndFeel().getId()==id) { "Dialog audit rendered an unexpected theme" }
                for (width in listOf(if(create)840 else 780,if(create)920 else 900,1200)) {
                    val target=(width*scale).toInt()+overhead
                    dialog.driver.withContext(OnDispatcher.EDT) {
                        cast(dialog.component,Window::class).setBounds(20,20,target,original.height)
                    }
                    waitUntil("dialog audit resize") { panel.component.width >= (width*scale).toInt()-1 }
                    Thread.sleep(200)
                    val columns=dialog.x { byAccessibleName("Table columns") }.waitFound()
                    dialog.driver.withContext(OnDispatcher.EDT) { cast(columns.component,LiveColumnList::class).ensureIndexIsVisible(0) }
                    assertTableDialogText(dialog)
                    assertInspectorViewport(dialog)
                    val sql=dialog.x { byAccessibleName(if(create) "Create table SQL preview" else "Alter table SQL preview") }.waitFound()
                    dialog.driver.withContext(OnDispatcher.EDT) {
                        val pane=cast(sql.component,LiveStyledSql::class)
                        val identifier=pane.getText().indexOf('"')
                        check(identifier>=0)
                        val attrs=pane.getStyledDocument().getCharacterElement(identifier).getAttributes()
                        val actual=utility(LiveTextStyle::class).getForeground(attrs).getRGB()
                        val expected=utility(LiveUiColors::class).getColor("Label.foreground").getRGB()
                        check(actual==expected) { "SQL kept a foreground from another theme" }
                    }
                    val name=inspectorInput(dialog,"Column name")
                    val heading=dialog.x { byAccessibleName("Selected column heading") }.waitFound()
                    check(name.component.getLocationOnScreen().x==heading.component.getLocationOnScreen().x) { "Inspector title and fields are misaligned" }
                    dialog.driver.withContext(OnDispatcher.EDT) { cast(name.component,LiveSwingComponent::class).requestFocusInWindow() }
                    Robot().mouseMove(2,2);Thread.sleep(120)
                    val point=dialog.component.getLocationOnScreen()
                    savePng(directory.resolve("$prefix-$id-$width.png"),Robot().createScreenCapture(Rectangle(point.x,point.y,dialog.component.width,dialog.component.height)))
                    dialog.driver.withContext(OnDispatcher.EDT) {
                        cast(dialog.component,Window::class).setBounds(20,20,target,original.height-(8*scale).toInt())
                    }
                    Thread.sleep(180)
                    assertInspectorViewport(dialog)
                    savePng(directory.resolve("$prefix-$id-$width-compact.png"),Robot().createScreenCapture(Rectangle(point.x,point.y,dialog.component.width,dialog.component.height)))
                }
            }
        } finally {
            dialog.driver.withContext(OnDispatcher.EDT) {
                laf.setCurrentLookAndFeel(laf.findLaf(theme),true);laf.updateUI()
                cast(dialog.component,Window::class).setBounds(original.x,original.y,original.width,original.height)
            }
            Thread.sleep(200)
        }
        println("Table dialog audit: $themes at minimum, preferred and wide widths passed")
    }

    private fun assertCreateTableLayout(dialog: UiComponent) {
        val composer = dialog.x { byJavaClass("com.segfault03.ideadb.dialog.CreateTablePanel") }.waitFound()
        check(composer.component.width >= 840 && composer.component.height >= 620)
        assertTableDialogText(dialog)
        for (name in listOf("Remove column", "Move column up", "Move column down")) dialog.x { byAccessibleName(name) }.waitFound()
        val preview = dialog.x { byAccessibleName("Create table SQL preview") }.waitFound()
        val fields = composer.xx { byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField") }.list()
        dialog.driver.withContext(OnDispatcher.EDT) {
            val text = cast(preview.component, LiveTextComponent::class)
            check(text.getText().startsWith("CREATE TABLE") && text.getCaretPosition() == 0)
            val livePreview = cast(preview.component, LiveSwingComponent::class)
            check(livePreview.getVisibleRect().y == 0)
            // A longer statement scrolls inside the preview (owner decision); it must still open at the top and show
            // at least the three lines the preview reserves.
            val visibleHeight = livePreview.getVisibleRect().height
            val lineHeight = livePreview.getPreferredSize().getHeight() / text.getText().lines().size
            check(visibleHeight >= livePreview.getPreferredSize().getHeight() || visibleHeight >= lineHeight * 3) {
                "The SQL preview shows fewer than three lines: $visibleHeight px for ${text.getText().lines().size} lines"
            }
            for (field in fields) {
                val live = cast(field.component, LiveSwingComponent::class)
                if (!live.isShowing()) continue
                check(live.getVisibleRect().width == field.component.width) { "Composer input is clipped horizontally" }
            }
        }
        println("Column Composer: compact inputs fit; SQL preview starts at CREATE TABLE")
    }

    private fun assertDriverSummary(dialog: UiComponent, expected: String) {
        waitUntil("compact selected-driver summary") { dialog.hasSubtext(expected) }
        val summary = dialog.x { byAccessibleName("Selected JDBC driver") }.waitFound()
        dialog.driver.withContext(OnDispatcher.EDT) {
            check(cast(summary.component, LiveLabel::class).getText() == expected)
            val live = cast(summary.component, LiveSwingComponent::class)
            check(summary.component.width >= live.getPreferredSize().getWidth()) { "Selected driver summary is clipped" }
            println("Selected JDBC driver: $expected")
        }
    }

    /** The SQL editors of the WHERE and ORDER BY clauses, in that order. */
    private fun filterClauses(editor: UiComponent): List<UiComponent> {
        val clauses = editor.x { byJavaClass("com.segfault03.ideadb.ui.TableFilterPanel") }.waitFound()
            .xx { byType("com.intellij.ui.EditorTextField") }.list()
        check(clauses.size == 2) { "Expected WHERE and ORDER BY editors, found ${clauses.size}" }
        return clauses
    }

    private fun setWhereClause(editor: UiComponent, text: String) {
        val where = filterClauses(editor).first()
        editor.driver.withContext(OnDispatcher.EDT) { cast(where.component, LiveEditorTextField::class).setText(text) }
    }

    private fun twoRowFilterWindowWidth(frame: IdeaFrameUI, editor: UiComponent): Int {
        // Clear adds to the action group; font/theme metrics vary by OS.
        val filters = editor.x { byJavaClass("com.segfault03.ideadb.ui.TableFilterPanel") }.waitFound()
        val (where, order) = filterClauses(editor)
        val apply = editor.x { byAccessibleName("Apply filter and sort") }.waitFound()
        return editor.driver.withContext(OnDispatcher.EDT) {
            // Each clause's editor sits in its frame, and the frame beside its label in the group.
            fun group(clause: UiComponent) = cast(cast(cast(clause.component, LiveSwingComponent::class).getParent(), LiveSwingComponent::class).getParent(), LiveSwingComponent::class)
            val whereGroup = group(where)
            val orderGroup = group(order)
            val actions = cast(cast(apply.component, LiveSwingComponent::class).getParent(), LiveSwingComponent::class)
            // The filter panel has symmetric horizontal padding. Its group's X
            // position measures that padding without crossing Driver's Insets API.
            val targetWidth = orderGroup.getMinimumSize().getWidth().toInt() +
                actions.getPreferredSize().getWidth().toInt() + 8 +
                whereGroup.getMinimumSize().getWidth().toInt() / 2 + 2 * whereGroup.getX()
            frame.component.width - filters.component.width + targetWidth
        }
    }

    private fun Driver.tabTitles(tabs: LiveTabs): List<String> =
        withContext(OnDispatcher.EDT) { (0 until tabs.getTabCount()).map { tabs.getTitleAt(it) } }

    private fun assertQueryOutcome(console: UiComponent, cancelled: Boolean) {
        val messages = console.x { byAccessibleName("SQL query messages") }.waitFound()
        console.driver.withContext(OnDispatcher.EDT) {
            val text = cast(messages.component, LiveTextArea::class).getText()
            if (cancelled) {
                check(text.startsWith("Query cancelled") && !text.contains("Query failed"))
            } else {
                check(text.startsWith("Query failed"))
            }
        }
        println("SQL outcome: ${if (cancelled) "neutral cancellation" else "real failure feedback"}")
    }

    private fun verifySqlScriptDialog(frame: IdeaFrameUI, root: UiComponent, fixture: JdbcUiFixture, script: Path, directory: Path) {
        openConnectionMenu(root, frame, "HSQLDB…")
        frame.x(DialogUiComponent::class.java) { byTitle("New connection") }.waitFound().also { dialog ->
            inspectorInput(dialog, "Name:").text = "Local development"
            dialog.x { byVisibleText("JDBC URL") }.waitFound().click()
            inspectorInput(dialog, "JDBC URL:").text = fixture.jdbcUrl
            inspectorInput(dialog, "User:").text = "SA"
            waitUntil("fixture connection ready") { dialog.x { byVisibleText("Add connection") }.waitFound().component.isEnabled() }
            dialog.pressButton("Add connection")
        }
        frame.waitForNoOpenedDialogs()
        val tree = root.x(JTreeUiComponent::class.java) { byJavaClass("com.intellij.ui.treeStructure.Tree") }.waitFound()
        val separator = tree.fixture.separator()
        val schema = arrayOf("Data Sources", "HSQLDB", "Local development", "PUBLIC")
        expandExplorerPath(tree, schema.take(3).joinToString(separator))
        waitUntil("script schema connected") { tree.pathExists(*schema) }

        fun open(): DialogUiComponent {
            rightClickExplorerPath(tree, schema.joinToString(separator))
            frame.x { byVisibleText("Run SQL script…") }.waitFound().click()
            return frame.x(DialogUiComponent::class.java) { byTitle("Execute SQL Script") }.waitFound()
        }
        fun status(dialog: UiComponent): String {
            var text = ""
            dialog.driver.withContext(OnDispatcher.EDT) {
                text = cast(dialog.x { byAccessibleName("Script status") }.waitFound().component, LiveLabel::class).getText()
            }
            return text
        }
        fun crop(dialog: UiComponent, name: String) {
            Robot().mouseMove(10, 10); repaintIdeBeforeCapture?.invoke(); Thread.sleep(500)
            val point = dialog.component.getLocationOnScreen()
            savePng(directory.resolve(name), Robot().createScreenCapture(Rectangle(point.x, point.y, dialog.component.width, dialog.component.height)))
        }
        fun count(sql: String): Int = java.sql.DriverManager.getConnection(fixture.jdbcUrl, "SA", "").use { conn ->
            conn.createStatement().use { statement -> statement.executeQuery(sql).use { rows -> rows.next(); rows.getInt(1) } }
        }
        fun assertNothingClipped(dialog: UiComponent) {
            dialog.driver.withContext(OnDispatcher.EDT) {
                for (label in dialog.xx { byJavaClass("com.intellij.ui.components.JBLabel") }.list()) {
                    val live = cast(label.component, LiveSwingComponent::class)
                    if (!live.isShowing() || cast(label.component, LiveLabel::class).getText().isEmpty()) continue
                    check(label.component.width >= live.getPreferredSize().getWidth()) {
                        "Clipped label: ${cast(label.component, LiveLabel::class).getText()} (${label.component.width} < ${live.getPreferredSize().getWidth()})"
                    }
                }
            }
        }

        var dialog = open()
        check(status(dialog) == "Choose a .sql file to check and run") { status(dialog) }
        crop(dialog, "sql-script-empty.png")
        dialog.x(JTextFieldUI::class.java) { byAccessibleName("SQL script file") }.waitFound().text = script.toString()
        try { waitUntil("script checked against the schema", 60_000) { status(dialog).contains("1 error") } }
        catch (failure: Throwable) { crop(dialog, "sql-script-check-timeout.png"); throw AssertionError("Status: ${status(dialog)}", failure) }
        check(status(dialog).startsWith("5 statements")) { status(dialog) }
        assertNothingClipped(dialog)
        crop(dialog, "sql-script-checked.png")
        captureScreen(directory.resolve("sql-script-full-ide.png"))

        dialog.pressButton("Execute")
        frame.x(DialogUiComponent::class.java) { byTitle("Run Script with Errors") }.waitFound().pressButton("Run Anyway")
        waitUntil("script run finished", 60_000) { status(dialog).startsWith("Stopped at statement 4 of 5") }
        assertNothingClipped(dialog)
        crop(dialog, "sql-script-failed.png")
        check(count("SELECT COUNT(*) FROM COUPONS") == 2)
        check(count("SELECT COUNT(*) FROM CUSTOMERS WHERE TIER = 'gold'") == 1)
        check(count("SELECT COUNT(*) FROM ORDERS") == 0)
        println("Script run: ${status(dialog)}")
        dialog.pressButton("Close")
        frame.waitForNoOpenedDialogs()

        // A second run in one transaction: the failure rolls back the statements before it.
        java.sql.DriverManager.getConnection(fixture.jdbcUrl, "SA", "").use { conn -> conn.createStatement().use { it.execute("DROP TABLE COUPONS") } }
        dialog = open()
        dialog.x(JTextFieldUI::class.java) { byAccessibleName("SQL script file") }.waitFound().text = script.toString()
        waitUntil("script checked again", 60_000) { status(dialog).contains("1 error") }
        dialog.x { byVisibleText("Run in one transaction, roll back on error") }.waitFound().click()
        dialog.pressButton("Execute")
        frame.x(DialogUiComponent::class.java) { byTitle("Run Script with Errors") }.waitFound().pressButton("Run Anyway")
        waitUntil("transactional run finished", 60_000) { status(dialog).contains("rolled back") }
        crop(dialog, "sql-script-rolled-back.png")
        check(count("SELECT COUNT(*) FROM CUSTOMERS WHERE TIER = 'gold'") == 1)
        println("Transactional run: ${status(dialog)}")
        dialog.pressButton("Close")
        frame.waitForNoOpenedDialogs()
    }

    private fun inspectorInput(dialog: UiComponent, name: String): JTextFieldUI = dialog.x(JTextFieldUI::class.java) {
        and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"), byAccessibleName(name))
    }.waitFound()

    /**
     * New connections start with no user (and no database name), and the dialog keeps
     * "Add connection" disabled until the readiness rules pass, so supply what they require.
     */
    private fun fillNewConnection(dialog: UiComponent, name: String, user: String, database: String? = null) {
        inspectorInput(dialog, "Name:").text = name
        if (database != null) inspectorInput(dialog, "Database:").text = database
        inspectorInput(dialog, "User:").text = user
        waitUntil("New connection '$name' ready to add") {
            dialog.x { byVisibleText("Add connection") }.waitFound().component.isEnabled()
        }
    }

    /** New tables start with only an id; the scenarios need a required name and a timestamp beside it. */
    private fun addScenarioColumns(dialog: UiComponent) {
        dialog.x { byAccessibleName("Add column") }.waitFound().click()
        inspectorInput(dialog, "Column name").text = "name"
        dialog.x { byAccessibleName("Allow NULL values") }.waitFound().click()
        dialog.x { byAccessibleName("Add column") }.waitFound().click()
        inspectorInput(dialog, "Column name").text = "created_at"
        selectComboItemWithKeyboard(dialog.x(JComboBoxUiComponent::class.java) {
            and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"), byAccessibleName("Data type"))
        }.waitFound(), "TIMESTAMP")
    }

    private fun selectInspectorColumn(dialog: UiComponent, index: Int) {
        dialog.x(JListUiComponent::class.java) { byAccessibleName("Table columns") }.waitFound().clickItemAtIndex(index)
    }

    private fun assertInspectorLayout(dialog: UiComponent) {
        val inspector = dialog.x { byJavaClass("com.segfault03.ideadb.dialog.AlterTablePanel") }.waitFound()
        val bounds = inspector.component.getBounds()
        check(bounds.width >= 780 && bounds.height >= 570)
        assertTableDialogText(dialog)
        val fields = inspector.xx { byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField") }.list()
        dialog.driver.withContext(OnDispatcher.EDT) {
            for (field in fields) {
                val live = cast(field.component, LiveSwingComponent::class)
                if (!live.isShowing()) continue
                val visible = live.getVisibleRect()
                check(visible.width == field.component.width) { "Inspector field is clipped horizontally" }
            }
        }
    }

    private fun verifyCreateComposer(frame: IdeaFrameUI, root: UiComponent, fixture: JdbcUiFixture, directory: Path) {
        openConnectionMenu(root, frame, "HSQLDB…")
        frame.x(DialogUiComponent::class.java) { byTitle("New connection") }.waitFound().also { dialog ->
            inspectorInput(dialog, "Name:").text = "Local development"
            dialog.x { byVisibleText("JDBC URL") }.waitFound().click()
            inspectorInput(dialog, "JDBC URL:").text = fixture.jdbcUrl
            inspectorInput(dialog, "User:").text = "SA"
            waitUntil("Composer fixture connection ready") { dialog.x { byVisibleText("Add connection") }.waitFound().component.isEnabled() }
            dialog.pressButton("Add connection")
        }
        frame.waitForNoOpenedDialogs()
        val tree = root.x(JTreeUiComponent::class.java) { byJavaClass("com.intellij.ui.treeStructure.Tree") }.waitFound()
        val separator = tree.fixture.separator()
        val schema = arrayOf("Data Sources", "HSQLDB", "Local development", "PUBLIC")
        expandExplorerPath(tree, schema.take(3).joinToString(separator))
        waitUntil("Composer schema connected") { tree.pathExists(*schema) }
        expandExplorerPath(tree, schema.joinToString(separator))
        fun open(): DialogUiComponent {
            rightClickExplorerPath(tree, schema.joinToString(separator))
            frame.x { byVisibleText("Create table…") }.waitFound().click()
            return frame.x(DialogUiComponent::class.java) { byTitle("Create table in PUBLIC") }.waitFound()
        }
        fun select(dialog: UiComponent, name: String) {
            val list = dialog.x(JListUiComponent::class.java) { byAccessibleName("Table columns") }.waitFound()
            val index = list.rawItems.indexOfFirst { it.substringBefore(" : ") == name }
            check(index >= 0) { "Composer column $name is missing: ${list.rawItems}" }; list.clickItemAtIndex(index)
        }
        fun add(dialog: UiComponent, name: String) {
            dialog.x { byAccessibleName("Add column") }.waitFound().click(); inspectorInput(dialog,"Column name").text = name
        }
        fun ready(dialog: UiComponent) = waitUntil("Composer ready") { dialog.x { byAccessibleName("Create new table") }.waitFound().component.isEnabled() }
        fun columns(table: String): List<Pair<String,Int>> = java.sql.DriverManager.getConnection(fixture.jdbcUrl,"SA","").use { conn ->
            conn.metaData.getColumns(null,"PUBLIC",table,"%").use { rows -> buildList { while(rows.next())add(rows.getString("COLUMN_NAME") to rows.getInt("COLUMN_SIZE")) } }
        }
        var dialog = open(); inspectorInput(dialog,"Table name").text = "customers"
        add(dialog,"name"); inspectorInput(dialog,"Length / precision").text = "120"
        add(dialog,"created_at")
        selectComboItemWithKeyboard(dialog.x(JComboBoxUiComponent::class.java) { and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"),byAccessibleName("Data type")) }.waitFound(),"TIMESTAMP")
        dialog.x { byAccessibleName("Allow NULL values") }.waitFound().click()
        inspectorInput(dialog,"Default value").text = "SQL:CURRENT_TIMESTAMP"
        add(dialog,"email"); inspectorInput(dialog,"Length / precision").text = "oops"
        select(dialog,"name"); check(!dialog.x { byAccessibleName("Create new table") }.waitFound().component.isEnabled())
        select(dialog,"email"); check(inspectorInput(dialog,"Length / precision").text == "oops")
        inspectorInput(dialog,"Length / precision").text = "255"; dialog.x { byAccessibleName("Allow NULL values") }.waitFound().click()
        dialog.x { byAccessibleName("Move column up") }.waitFound().click()
        inspectorInput(dialog,"Filter columns").text = "EMAIL"; inspectorInput(dialog,"Filter columns").text = ""
        check(inspectorInput(dialog,"Length / precision").text == "255")
        add(dialog,"status"); inspectorInput(dialog,"Length / precision").text = "20"; inspectorInput(dialog,"Default value").text = "TEXT:active"
        dialog.x { byAccessibleName("Allow NULL values") }.waitFound().click(); dialog.x { byAccessibleName("Move column up") }.waitFound().click()
        add(dialog,"balance")
        selectComboItemWithKeyboard(dialog.x(JComboBoxUiComponent::class.java) { and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"),byAccessibleName("Data type")) }.waitFound(),"DECIMAL")
        inspectorInput(dialog,"Length / precision").text = "10, 2"; inspectorInput(dialog,"Default value").text = "0"
        dialog.x { byAccessibleName("Move column up") }.waitFound().click()
        inspectorInput(dialog,"Column name").text = "email"; check(!dialog.x { byAccessibleName("Create new table") }.waitFound().component.isEnabled())
        inspectorInput(dialog,"Column name").text = "balance"
        add(dialog,"temporary"); dialog.x { byAccessibleName("Remove column") }.waitFound().click()
        select(dialog,"email"); ready(dialog); assertCreateTableLayout(dialog)
        dialog.pressButton("Cancel")
        frame.x(DialogUiComponent::class.java) { byTitle("Discard changes") }.waitFound().pressButton("Keep editing")
        check(columns("customers").isEmpty()); check(inspectorInput(dialog,"Column name").text == "email")
        Robot().mouseMove(10,10); repaintIdeBeforeCapture?.invoke(); Thread.sleep(350)
        auditTableDialog(dialog,directory,"create-composer",true)
        captureScreen(directory.resolve("create-composer-full-ide.png"))
        val point = dialog.component.getLocationOnScreen()
        savePng(directory.resolve("create-composer-dialog.png"),Robot().createScreenCapture(Rectangle(point.x,point.y,dialog.component.width,dialog.component.height)))
        captureBusyState(fixture,dialog,"Creating table…","create-composer-busy.png",directory) {
            dialog.x { byAccessibleName("Create new table") }.waitFound().click()
        }
        frame.waitForNoOpenedDialogs()
        check(columns("customers").map { it.first } == listOf("id","name","email","status","balance","created_at"))
        check(columns("customers")[1].second == 120 && columns("customers")[2].second == 255)
        java.sql.DriverManager.getConnection(fixture.jdbcUrl,"SA","").use { conn ->
            conn.metaData.getColumns(null,"PUBLIC","customers","id").use { rows -> check(rows.next() && rows.getString("IS_AUTOINCREMENT") == "YES") }
            conn.metaData.getPrimaryKeys(null,"PUBLIC","customers").use { rows -> check(rows.next() && rows.getString("COLUMN_NAME") == "id") }
            conn.metaData.getColumns(null,"PUBLIC","customers","balance").use { rows -> check(rows.next() && rows.getInt("COLUMN_SIZE") == 10 && rows.getInt("DECIMAL_DIGITS") == 2) }
            conn.createStatement().use { stmt ->
                stmt.execute("INSERT INTO \"PUBLIC\".\"customers\" (\"name\",\"email\") VALUES('Ada Lovelace','ada@example.com')")
                stmt.executeQuery("SELECT \"id\",\"status\",\"balance\",\"created_at\" FROM \"PUBLIC\".\"customers\"").use { rows -> check(rows.next() && rows.getObject(1) != null && rows.getString(2) == "active" && rows.getBigDecimal(3).toPlainString() == "0.00" && rows.getTimestamp(4) != null) }
            }
        }
        waitUntil("created table appears") { tree.pathExists(*(schema + arrayOf("Tables (1)","customers"))) }
        dialog = open(); inspectorInput(dialog,"Table name").text = "customers"; add(dialog,"nickname"); inspectorInput(dialog,"Length / precision").text = "64"
        ready(dialog); dialog.x { byAccessibleName("Create new table") }.waitFound().click()
        waitUntil("create failure banner") { dialog.xx { byJavaClass("com.intellij.ui.InlineBanner") }.list().any { it.hasSubtext("Could not create table") } }
        captureScreen(directory.resolve("create-composer-error.png"))
        check(inspectorInput(dialog,"Column name").text == "nickname" && inspectorInput(dialog,"Length / precision").text == "64")
        inspectorInput(dialog,"Table name").text = "customers_archive"; ready(dialog)
        dialog.x { byAccessibleName("Create new table") }.waitFound().click()
        frame.waitForNoOpenedDialogs()
        check(columns("customers_archive").size == 2 && columns("customers_archive").last() == ("nickname" to 64))
        waitUntil("archive appears") { tree.pathExists(*(schema + arrayOf("Tables (2)","customers_archive"))) }
        dialog = open(); inspectorInput(dialog,"Table name").text = "discarded_table"; dialog.pressButton("Cancel")
        frame.x(DialogUiComponent::class.java) { byTitle("Discard changes") }.waitFound().pressButton("Discard"); frame.waitForNoOpenedDialogs()
        check(columns("discarded_table").isEmpty())
        verifyMutationRefresh(frame, tree, schema, directory)
        println("Column Composer: real creation, order, keys, identity, precision, defaults, hidden drafts, validation, cancellation, busy animation and retry verified in the running IDE")
    }

    /** The run actions by their default shortcuts, and bracket and quote matching, on a project .sql file bound to the HSQLDB fixture. */
    private fun Driver.verifySqlEditorRunActions(frame: IdeaFrameUI, root: UiComponent, fixture: JdbcUiFixture, directory: Path) {
        openConnectionMenu(root, frame, "HSQLDB…")
        frame.x(DialogUiComponent::class.java) { byTitle("New connection") }.waitFound().also { dialog ->
            inspectorInput(dialog, "Name:").text = "Orders fixture"
            dialog.x { byVisibleText("Driver options") }.waitFound().click()
            dialog.x(JComboBoxUiComponent::class.java) {
                and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"), byAccessibleName("Available driver"))
            }.waitFound().selectItem("2.7.4 · Bundled")
            dialog.x { byVisibleText("JDBC URL") }.waitFound().click()
            inspectorInput(dialog, "JDBC URL:").text = fixture.jdbcUrl
            inspectorInput(dialog, "User:").text = "SA"
            waitUntil("SQL editor fixture connection ready") { dialog.x { byVisibleText("Add connection") }.waitFound().component.isEnabled() }
            dialog.pressButton("Add connection")
        }
        frame.waitForNoOpenedDialogs()
        ideFrame { invokeAction("HideAllWindows") }

        // The only saved connection applies to the project's SQL files, so the file is HSQLDB SQL.
        openFile(SQL_EDITOR_FILE)
        val editor = frame.x { byJavaClass("com.intellij.openapi.editor.impl.EditorComponentImpl") }.waitFound()
        // A bound file shows no banner; the status bar names its dialect and connection.
        waitUntil("SQL file bound to the fixture connection") { frame.xx { byVisibleText("SQL: HSQLDB · Orders fixture") }.list().isNotEmpty() }
        fun caretAt(text: String): Int {
            editor.click()
            val offset = SQL_EDITOR_TEXT.indexOf(text).also { check(it >= 0) { "Missing $text in the fixture file" } } + 1
            withContext(OnDispatcher.EDT) {
                requireNotNull(service(FileEditorManager::class, singleProject()).getSelectedTextEditor()).getCaretModel().moveToOffset(offset)
            }
            return offset
        }
        // Real key presses, so the keymap and the IDE's other actions on the same keys take part.
        fun press(key: Int, vararg modifiers: Int) = pressKeys(*modifiers, key)
        val all = intArrayOf(KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_SHIFT)
        fun sendToConsole() = press(KeyEvent.VK_G, *all)
        fun explain() = press(KeyEvent.VK_X, *all)
        fun runAndRollBack() = press(KeyEvent.VK_ENTER, *all)
        fun dialog(title: String) = frame.x(DialogUiComponent::class.java) { byTitle(title) }.waitFound()
        fun valueField(name: String) = frame.x(JTextFieldUI::class.java) { byAccessibleName("Value of $name") }.waitFound(15.seconds)
        fun textOf(component: UiComponent): String = cast(component.component, JTextComponent::class).getText()
        fun orderStatus(): String = java.sql.DriverManager.getConnection(fixture.jdbcUrl, "SA", "").use { conn ->
            conn.createStatement().use { it.executeQuery("SELECT STATUS FROM ORDERS WHERE ID = 1").use { rows -> rows.next(); rows.getString(1) } }
        }

        // Editor popup menu with the Lattice SQL group open.
        val menuOffset = caretAt("SELECT ID")
        // Right-click where the caret is, so the menu acts on that statement.
        val caretPoint = withContext(OnDispatcher.EDT) {
            requireNotNull(service(FileEditorManager::class, singleProject()).getSelectedTextEditor()).offsetToXY(menuOffset)
        }
        editor.rightClick(Point(caretPoint.x + 2, caretPoint.y + 6))
        frame.x { byVisibleText("Lattice SQL") }.waitFound().moveMouse()
        waitUntil("Lattice SQL submenu open") { frame.xx { contains(byVisibleText("Run and Roll Back")) }.list().isNotEmpty() }
        captureScreen(directory.resolve("sql-editor-context-menu.png"))
        pressEscape(); pressEscape()

        // Lattice's status icon in the inspection widget, and its details.
        val status = frame.x { contains(byAccessibleName("Lattice: ")) }.waitFound(30.seconds)
        // Settled: no longer reading the schema or checking (those states end in an ellipsis).
        waitUntil("Lattice status settled", 60_000) {
            frame.xx { contains(byAccessibleName("Lattice: ")) }.list().any { it.component.isShowing() } &&
                frame.xx { and(contains(byAccessibleName("Lattice: ")), contains(byAccessibleName("\u2026"))) }.list().none { it.component.isShowing() }
        }
        status.click()
        frame.x { or(byVisibleText("Reload Schema"), byVisibleText("Read Schema")) }.waitFound()
        captureScreen(directory.resolve("sql-editor-status.png"))
        pressEscape()

        // Send to Console: the statement lands in the console as written, parameters and all, and is not run.
        caretAt("SELECT ID")
        sendToConsole()
        val console = frame.x { byJavaClass("com.segfault03.ideadb.ui.SqlQueryConsolePanel") }.waitFound()
        // The console's input is the embedded SQL editor in a real IDE, a plain text area only where that is unavailable.
        val consoleText = console.x {
            or(byJavaClass("com.intellij.openapi.editor.impl.EditorComponentImpl"), byJavaClass("com.intellij.ui.components.JBTextArea"))
        }.waitFound()
        waitUntil("statement sent to the console") { textOf(consoleText).contains(":customer") }
        check(textOf(consoleText).contains(":status")) { "The console must receive the SQL as written" }
        // A URL connection names no database; the console must start on the connection's own schema.
        waitUntil("console on the connection's default schema") {
            console.xx(JComboBoxUiComponent::class.java) { byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox") }.list()
                .firstOrNull { "INFORMATION_SCHEMA" in it.listValues() }?.getSelectedItem() == "PUBLIC"
        }
        captureScreen(directory.resolve("sql-editor-send-to-console.png"))
        consoleText.click()
        pressReservedKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_L)
        waitUntil("the console's SQL reformatted") { textOf(consoleText) == SQL_EDITOR_QUERY_FORMATTED.removeSuffix(";") }
        captureScreen(directory.resolve("sql-editor-console-reformatted.png"))

        // Run in the console: the same card asks for the values, and Enter runs the query with them.
        val consoleStatus = console.x(JLabelUiComponent::class.java) { byAccessibleName("SQL query status") }.waitFound()
        pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_ENTER)
        valueField(":status").text = "'new'"
        valueField(":customer").also { it.text = "42"; it.click() }
        captureScreen(directory.resolve("sql-console-parameters.png"))
        pressEnter()
        waitUntil("the console ran the query with its values", 60_000) { consoleStatus.getText().startsWith("1 row") }
        check(textOf(consoleText).contains(":customer")) { "The console must keep the query as written" }

        // An UPDATE without WHERE waits for Run Anyway, also when it is run again; editing it takes the warning away.
        val consoleInput = console.driver.cast(console.xx { byType("com.intellij.ui.EditorTextField") }.list().first().component, LiveEditorTextField::class)
        fun runAnyway() = console.xx { byVisibleText("Run Anyway") }.list().filter { it.component.isShowing() }
        withContext(OnDispatcher.EDT) { consoleInput.setText("UPDATE ORDERS SET STATUS = 'all'") }
        consoleText.click()
        repeat(2) {
            pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_ENTER)
            waitUntil("the missing WHERE stopped the run") { runAnyway().size == 1 && consoleStatus.getText() == "Not run" }
        }
        captureScreen(directory.resolve("sql-console-missing-where.png"))
        check(orderStatus() == "new") { "Nothing may run before Run Anyway" }
        withContext(OnDispatcher.EDT) { consoleInput.setText("UPDATE ORDERS SET STATUS = STATUS") }
        waitUntil("the warning left with the text it was about") { runAnyway().isEmpty() && consoleStatus.getText() == "Ready" }
        pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_ENTER)
        waitUntil("the new statement is warned about") { runAnyway().size == 1 }
        runAnyway().single().click()
        waitUntil("Run Anyway ran the statement", 60_000) { consoleStatus.getText().contains("affected") }

        // Of several statements Ctrl+Enter runs the one at the caret, the gutter icon its own, and Ctrl+Shift+Enter all of them.
        withContext(OnDispatcher.EDT) {
            consoleInput.setText("SELECT ID FROM ORDERS;\n\nUPDATE ORDERS\nSET STATUS = 'new'\nWHERE ID = 1;\n\nSELECT STATUS, COUNT(*)\nFROM ORDERS\nGROUP BY STATUS;\n")
        }
        consoleText.click()
        pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_HOME)
        repeat(3) { pressKeys(KeyEvent.VK_DOWN) }
        captureScreen(directory.resolve("sql-console-statement-framed.png"))
        pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_ENTER)
        waitUntil("the statement at the caret ran", 60_000) { consoleStatus.getText().startsWith("Line 3 · 1 row affected") }
        captureScreen(directory.resolve("sql-console-statement-ran.png"))
        val gutter = console.x { byJavaClass("com.intellij.openapi.editor.impl.EditorGutterComponentImpl") }.waitFound()
        gutter.click(Point(gutter.component.width - 14, 16))
        waitUntil("the gutter icon ran its statement", 60_000) { consoleStatus.getText().startsWith("Line 1 · 2 rows") }
        consoleText.click()
        pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_ENTER)
        waitUntil("all statements ran", 60_000) { consoleStatus.getText().startsWith("3 statements") }
        captureScreen(directory.resolve("sql-console-run-all.png"))

        // Each query has its tab; the caret opens the one of its statement, and choosing a tab moves the caret there.
        val resultTabs = console.x { byJavaClass("javax.swing.JTabbedPane") }.waitFound()
        val liveTabs = cast(resultTabs.component, LiveTabs::class)
        fun openTab() = withContext(OnDispatcher.EDT) { liveTabs.getTitleAt(liveTabs.getSelectedIndex()) }
        check(tabTitles(liveTabs) == listOf("Summary", "ORDERS (2)", "ORDERS 2 (1)")) { "Tabs: ${tabTitles(liveTabs)}" }
        pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_HOME)
        waitUntil("the first result open") { openTab() == "ORDERS (2)" }
        repeat(3) { pressKeys(KeyEvent.VK_DOWN) }
        waitUntil("the UPDATE's line in the Summary") { openTab() == "Summary" }
        captureScreen(directory.resolve("sql-console-summary.png"))
        val lastTab = withContext(OnDispatcher.EDT) { liveTabs.getBoundsAt(2) }
        resultTabs.click(Point(lastTab.x + lastTab.width / 2, lastTab.y + lastTab.height / 2))
        captureScreen(directory.resolve("sql-console-tab-chosen.png"))

        // A pinned result stays when the statement runs again, and the two can be compared.
        fun shown(name: String) = console.xx { byAccessibleName(name) }.list().single { it.component.isShowing() }
        shown("Pin").click()
        waitUntil("the result pinned") { tabTitles(liveTabs) == listOf("ORDERS 2 (1)", "Summary", "ORDERS (2)") }
        consoleText.click()
        pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_END)
        java.sql.DriverManager.getConnection(fixture.jdbcUrl, "SA", "").use { conn -> conn.createStatement().use { it.execute("UPDATE ORDERS SET STATUS = 'sent' WHERE ID = 1") } }
        pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_ENTER)
        waitUntil("the last statement ran again", 60_000) { consoleStatus.getText().startsWith("Line 7") && tabTitles(liveTabs).size == 2 }
        shown("Compare With…").click()
        val pinned = ui.xx { contains(byVisibleText("ORDERS 2, run at")) }
        waitUntil("the results to compare with") { pinned.list().any { it.component.isShowing() } }
        captureScreen(directory.resolve("sql-console-compare-with.png"))
        pinned.list().first { it.component.isShowing() }.click()
        waitUntil("the comparison open") { openTab().startsWith("Compare: ") }
        captureScreen(directory.resolve("sql-console-compare.png"))
        java.sql.DriverManager.getConnection(fixture.jdbcUrl, "SA", "").use { conn -> conn.createStatement().use { it.execute("UPDATE ORDERS SET STATUS = 'new' WHERE ID = 1") } }
        consoleText.click()
        pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_A)
        waitUntil("Run names the selection") { console.xx { byVisibleText("Run Selection") }.list().any { it.component.isShowing() } }
        captureScreen(directory.resolve("sql-console-run-selection.png"))

        // Explain: the card lifts with a field in place of each parameter, then HSQLDB's plan appears in the Dry Run tab.
        openFile(SQL_EDITOR_FILE)
        caretAt("SELECT ID")
        explain()
        val statusField = valueField(":status")
        val customerField = valueField(":customer")
        // In place: each field sits on the line of the parameter it stands for.
        for ((field, name) in listOf(statusField to ":status", customerField to ":customer")) {
            val line = withContext(OnDispatcher.EDT) {
                requireNotNull(service(FileEditorManager::class, singleProject()).getSelectedTextEditor()).offsetToXY(SQL_EDITOR_TEXT.indexOf(name)).y
            }
            val fieldY = field.component.getLocationOnScreen().y - editor.component.getLocationOnScreen().y
            check(kotlin.math.abs(fieldY - line) < 40) { "Field for $name at y=$fieldY, its parameter's line at y=$line" }
        }
        // Values are written into the SQL as typed, so a text value carries its quotes.
        statusField.text = "'new'"
        customerField.text = "42"
        customerField.click()
        captureScreen(directory.resolve("sql-editor-parameters.png"))
        pressEnter()
        val dryRun = frame.x { byJavaClass("com.segfault03.ideadb.sql.run.DryRunPanel") }.waitFound()
        waitUntil("plan in the Dry Run tab", 60_000) { dryRun.xx { byVisibleText("Copy") }.list().isNotEmpty() &&
            dryRun.xx { byJavaClass("com.intellij.ui.components.JBTextArea") }.list().any { textOf(it).contains("ORDERS", ignoreCase = true) } }
        captureScreen(directory.resolve("sql-editor-explain.png"))

        // Run and Roll Back: confirmation, one row, rolled back, data unchanged.
        openFile(SQL_EDITOR_FILE)
        caretAt("UPDATE ORDERS")
        runAndRollBack()
        dialog("Run and Roll Back").also { confirm ->
            confirm.x { byVisibleText("Don't ask again for this project") }.waitFound()
            captureScreen(directory.resolve("sql-editor-rollback-confirm.png"))
            confirm.pressButton("Run and Roll Back")
        }
        waitUntil("Rolled back badge", 60_000) { dryRun.xx { byVisibleText("Rolled back") }.list().isNotEmpty() }
        check(orderStatus() == "new") { "Run and Roll Back must leave ORDERS unchanged" }
        captureScreen(directory.resolve("sql-editor-rolled-back.png"))

        // Refused before connecting: DDL.
        openFile(SQL_EDITOR_FILE)
        caretAt("CREATE TABLE")
        runAndRollBack()
        // An editor hint in its own popup, not a dialog.
        waitUntil("the refusal hint") { ui.xx { contains(byVisibleText("runs only INSERT")) }.list().any { it.component.isShowing() } }
        captureScreen(directory.resolve("sql-editor-rollback-refused.png"))
        pressEscape()
        val created = java.sql.DriverManager.getConnection(fixture.jdbcUrl, "SA", "").use { conn ->
            conn.metaData.getTables(null, "PUBLIC", "AUDIT_LOG", null).use { it.next() }
        }
        check(!created) { "A refused statement must never reach the database" }

        // Reformat Code lays the statements out, and one Undo brings the file back.
        fun document() = requireNotNull(service(FileEditorManager::class, singleProject()).getSelectedTextEditor()).getDocument().getText()
        editor.click()
        pressReservedKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_L)
        waitUntil("the file reformatted") { document() == SQL_EDITOR_TEXT.replace(SQL_EDITOR_QUERY, SQL_EDITOR_QUERY_FORMATTED) }
        captureScreen(directory.resolve("sql-editor-reformatted.png"))
        press(KeyEvent.VK_Z, KeyEvent.VK_CONTROL)
        waitUntil("the file back as written") { document() == SQL_EDITOR_TEXT }

        // Brackets and quotes close as they are typed, are typed over, and the caret jumps between them.
        editor.click()
        press(KeyEvent.VK_END, KeyEvent.VK_CONTROL)
        press(KeyEvent.VK_9, KeyEvent.VK_SHIFT)
        waitUntil("the parenthesis closed") { document() == "$SQL_EDITOR_TEXT()" }
        press(KeyEvent.VK_QUOTE)
        waitUntil("the quote closed") { document() == "$SQL_EDITOR_TEXT('')" }
        press(KeyEvent.VK_A)
        press(KeyEvent.VK_QUOTE)
        press(KeyEvent.VK_0, KeyEvent.VK_SHIFT)
        waitUntil("the closing quote and parenthesis typed over") { document() == "$SQL_EDITOR_TEXT('a')" }
        pressReservedKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_M)
        Thread.sleep(1_000)
        captureScreen(directory.resolve("sql-editor-brace-match.png"))
        press(KeyEvent.VK_1)
        waitUntil("the caret at the opening parenthesis") { document() == "${SQL_EDITOR_TEXT}1('a')" }
    }

    /** Presses the keys in order and releases them in reverse. */
    private fun pressKeys(vararg codes: Int) = Robot().apply { autoDelay = 40 }.let { robot ->
        codes.forEach(robot::keyPress)
        codes.reversed().forEach(robot::keyRelease)
        robot.waitForIdle()
    }

    /**
     * Presses keys that other applications tend to reserve as global hotkeys, so that they never reach the IDE.
     * With LATTICE_UI_INJECT_RESERVED_KEYS=true they are posted into the IDE's event queue instead of pressed; the keymap
     * and dispatchers still see them.
     */
    private fun Driver.pressReservedKeys(vararg codes: Int) {
        if (System.getenv("LATTICE_UI_INJECT_RESERVED_KEYS") != "true") return pressKeys(*codes)
        val mask = codes.dropLast(1).fold(0) { mask, code ->
            mask or when (code) {
                KeyEvent.VK_CONTROL -> InputEvent.CTRL_DOWN_MASK
                KeyEvent.VK_SHIFT -> InputEvent.SHIFT_DOWN_MASK
                KeyEvent.VK_ALT -> InputEvent.ALT_DOWN_MASK
                else -> error("Not a modifier: $code")
            }
        }
        withContext(OnDispatcher.EDT) {
            val owner = utility(LiveFocusManagers::class).getCurrentKeyboardFocusManager().getFocusOwner()
                ?: error("No focus owner for the injected key")
            val queue = utility(LiveToolkits::class).getDefaultToolkit().getSystemEventQueue()
            listOf(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED).forEach { id ->
                queue.postEvent(new(LiveKeyEvent::class, owner, id, System.currentTimeMillis(), mask, codes.last(), KeyEvent.CHAR_UNDEFINED))
            }
        }
        Thread.sleep(300)
    }

    /** SQL cards in a Java file: painted behind both strings, and a hover toolbar whose Run and Roll Back follows the statement kind. */
    private fun Driver.verifySqlCards(frame: IdeaFrameUI, directory: Path) {
        openFile(SQL_CARDS_FILE)
        val editor = frame.x { byJavaClass("com.intellij.openapi.editor.impl.EditorComponentImpl") }.waitFound()
        fun pointAt(text: String): Point {
            val offset = SQL_CARDS_TEXT.indexOf(text).also { check(it >= 0) { "Missing $text in the cards fixture" } } + 2
            val xy = withContext(OnDispatcher.EDT) {
                requireNotNull(service(FileEditorManager::class, singleProject()).getSelectedTextEditor()).offsetToXY(offset)
            }
            return Point(xy.x + 4, xy.y + 6)
        }
        // Empty space below the code: resting on code would open the IDE's own quick documentation over the cards.
        fun park() = Point(editor.component.width - 20, editor.component.height - 20)
        /** Hovers the card and returns its Copy SQL button, which every card's toolbar has. */
        fun hover(text: String): UiComponent {
            editor.moveMouse(park())
            Thread.sleep(500)
            editor.moveMouse(pointAt(text))
            return frame.x { byAccessibleName("Copy SQL") }.waitFound(15.seconds)
        }
        // The console has its own Run button; a card's buttons are the showing ones on the Copy SQL button's row.
        fun cardButtons(name: String, copy: UiComponent): List<UiComponent> {
            val row = copy.component.getLocationOnScreen().y
            return frame.xx { byAccessibleName(name) }.list().filter { it.component.isShowing() && it.component.getLocationOnScreen().y == row }
        }
        // Highlighting has run once the editor settles; the cards are painted by then.
        Thread.sleep(3_000)
        editor.moveMouse(park())
        captureScreen(directory.resolve("sql-cards.png"))

        val copy = hover("UPDATE ORDERS")
        val updateRollback = cardButtons("Run and Roll Back", copy).single()
        check(updateRollback.component.isEnabled()) { "Run and Roll Back must be enabled on the UPDATE card" }
        check(cardButtons("Run", copy).isEmpty()) { "A DML card offers Run and Roll Back, not Run" }
        // The toolbar fills itself after the popup opens; once it has, the popup must sit inside the editor's visible area.
        Thread.sleep(500)
        val editorOrigin = editor.component.getLocationOnScreen()
        val visible = Rectangle(editorOrigin.x, editorOrigin.y, editor.component.width, editor.component.height)
        val sendToConsole = cardButtons("Send to Console", copy).single()
        for (button in listOf(updateRollback, sendToConsole, copy)) {
            val at = button.component.getLocationOnScreen()
            val bounds = Rectangle(at.x, at.y, button.component.width, button.component.height)
            check(visible.contains(bounds)) { "Card toolbar button at $bounds outside the editor's visible area $visible" }
            // Inside the popup's own window too: a popup sized before its toolbar filled clips the buttons after the first.
            var window = button.component
            while (window.getParent() != null) window = window.getParent()!!
            val windowAt = window.getLocationOnScreen()
            check(Rectangle(windowAt.x, windowAt.y, window.width, window.height).contains(bounds)) {
                "Card toolbar button at $bounds clipped by its popup at $windowAt ${window.width}x${window.height}"
            }
        }
        captureScreen(directory.resolve("sql-cards-hover.png"))

        // Run and Roll Back from the toolbar: the text block card lifts with a field in place of its ?.
        updateRollback.click()
        val idField = frame.x(JTextFieldUI::class.java) { byAccessibleName("Value of ?1") }.waitFound(15.seconds)
        idField.text = "2"
        idField.click()
        captureScreen(directory.resolve("sql-cards-parameters.png"))
        pressEscape()
        waitUntil("the parameter card closed") { frame.xx { byAccessibleName("Value of ?1") }.list().none { it.component.isShowing() } }

        val selectCopy = hover("SELECT ID")
        Thread.sleep(500)
        check(cardButtons("Run and Roll Back", selectCopy).isEmpty()) { "A query card offers Run, not Run and Roll Back" }
        val run = cardButtons("Run", selectCopy).single()
        check(run.component.isEnabled()) { "Run must be enabled on the SELECT card" }
        captureScreen(directory.resolve("sql-cards-hover-select.png"))

        // Run: the console opens with the query and runs it at once.
        run.click()
        val console = frame.x { byJavaClass("com.segfault03.ideadb.ui.SqlQueryConsolePanel") }.waitFound()
        val status = console.x(JLabelUiComponent::class.java) { byAccessibleName("SQL query status") }.waitFound()
        waitUntil("the query ran in the console", 60_000) { status.getText().startsWith("1 row") }
        waitUntil("the card toolbar closed after Run") { frame.xx { byAccessibleName("Copy SQL") }.list().none { it.component.isShowing() } }
        captureScreen(directory.resolve("sql-cards-run.png"))

        // Ctrl+Enter runs the string at the caret, and still splits the line in the Java code around it.
        openFile(SQL_CARDS_FILE)
        fun caretAt(text: String) = withContext(OnDispatcher.EDT) {
            requireNotNull(service(FileEditorManager::class, singleProject()).getSelectedTextEditor()).getCaretModel().moveToOffset(SQL_CARDS_TEXT.indexOf(text))
        }
        fun document() = requireNotNull(service(FileEditorManager::class, singleProject()).getSelectedTextEditor()).getDocument().getText()
        editor.click()
        caretAt("STATUS FROM")
        pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_ENTER)
        waitUntil("Ctrl+Enter opened the console") { console.component.isShowing() }
        captureScreen(directory.resolve("sql-cards-run-shortcut.png"))
        openFile(SQL_CARDS_FILE)
        check(document() == SQL_CARDS_TEXT) { "Ctrl+Enter must not edit the string it runs" }
        editor.click()
        caretAt("c.prepareStatement(sql)")
        pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_ENTER)
        waitUntil("Ctrl+Enter split the line in Java code") { document().lines().size == SQL_CARDS_TEXT.lines().size + 1 }

        // The Reformat Code keys format the SQL of the string at the caret and leave the Java code alone.
        val formatted = document().replace("   SET STATUS", "SET STATUS").replace(" WHERE ID = ?", "WHERE ID = ?")
        withContext(OnDispatcher.EDT) {
            requireNotNull(service(FileEditorManager::class, singleProject()).getSelectedTextEditor()).getCaretModel().moveToOffset(document().indexOf("'shipped'"))
        }
        pressReservedKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_L)
        waitUntil("the text block's SQL formatted") { document() == formatted }
        captureScreen(directory.resolve("sql-cards-formatted.png"))

        // Settings | Editor | Code Style | Lattice SQL.
        pressKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_S)
        // A dialog in 2025.1 and a window of its own in 2026.3, so it is not looked up in the frame.
        fun categories() = ui.xx(JTreeUiComponent::class.java) { byAccessibleName("Settings categories") }.list().filter { it.component.isShowing() }
        waitUntil("the settings open", 30_000) { categories().isNotEmpty() }
        val pages = categories().single()
        pages.keyboard { typeText("Lattice SQL") }
        // The filter also finds the SQL editor's own page and the color schemes.
        fun codeStylePage() = pages.collectExpandedPaths().firstOrNull { it.path.takeLast(2) == listOf("Code Style", "Lattice SQL") }
        waitUntil("the code style page listed") { codeStylePage() != null }
        pages.clickRow(requireNotNull(codeStylePage()).row)
        ui.x { byAccessibleName("Keep line breaks") }.waitFound(30.seconds)
        waitUntil("the preview formatted") {
            ui.xx { byJavaClass("com.intellij.openapi.editor.impl.EditorComponentImpl") }.list()
                .any { cast(it.component, JTextComponent::class).getText().startsWith("SELECT o.id, o.placed_at") }
        }
        captureScreen(directory.resolve("sql-code-style.png"))
        pressEscape()
        if (categories().isNotEmpty()) pressEscape()
    }

    private fun verifyMutationRefresh(frame: IdeaFrameUI, tree: JTreeUiComponent, schema: Array<String>, directory: Path) {
        val tablePath = schema + arrayOf("Tables (2)", "customers")
        val explorerStatus = frame.driver.cast(frame.x { byAccessibleName("Database explorer status") }.waitFound().component, LiveLabel::class)
        fun menu(label: String) {
            expandExplorerPath(tree, tablePath.dropLast(1).joinToString(tree.fixture.separator()))
            // pathExists uses substring matching: customers also matches customers_archive.
            var targetRow: Int? = null
            waitUntil("refresh target present and metadata read finished") {
                val ready = !explorerStatus.getText().startsWith("Loading") && tree.component.isEnabled()
                val row = if (ready) tree.collectExpandedPaths().firstOrNull { it.path == tablePath.toList() }?.row else null
                targetRow = row
                row != null
            }
            tree.fixture.rightClickRow(requireNotNull(targetRow) { "Refresh target disappeared: ${tablePath.joinToString(" / ")}" })
            frame.x { byVisibleText(label) }.waitFound().click()
        }
        menu("Open data editor")
        val editor = frame.x { byJavaClass("com.segfault03.ideadb.ui.TableDataEditorPanel") }.waitFound()
        val grid = editor.x(JTableUiComponent::class.java) { byJavaClass("com.segfault03.ideadb.ui.DatabaseTable") }.waitFound()
        fun values() = grid.content().values.flatMap { it.values }
        val model = editor.driver.cast(grid.component, LiveTableEditor::class).getModel()
        val status = editor.driver.cast(editor.x { byAccessibleName("Table operation status") }.waitFound().component, LiveLabel::class)
        fun columnNames() = (0 until model.getColumnCount()).map { model.getColumnName(it) }
        waitUntil("refresh fixture grid loaded") { grid.rowCount() == 1 && editor.hasSubtext("1 row ·") }
        val commit = editor.x { byAccessibleName("Commit") }.waitFound()
        val revert = editor.x { byAccessibleName("Revert All") }.waitFound()

        replaceCellValue(grid, 0, 1, "Grid update")
        commit.click()
        waitUntil("grid update forces reload") { "Grid update" in values() && editor.hasSubtext("1 row ·") }
        editor.x { byAccessibleName("Add Row") }.waitFound().click()
        replaceCellValue(grid, 1, 1, "Grid insert")
        replaceCellValue(grid, 1, 2, "insert@example.com")
        commit.click()
        waitUntil("grid insert forces reload including identity") { grid.rowCount() == 2 && editor.hasSubtext("2 rows ·") && "(Auto)" !in values() }
        grid.clickCell(1, 1)
        editor.x { byAccessibleName("Delete Rows") }.waitFound().click()
        commit.click()
        frame.x(DialogUiComponent::class.java) { byTitle("Commit changes") }.waitFound().pressButton("Delete 1 row")
        // The label's own text: on screen the longer message wraps inside "1 row · 1 ms".
        waitUntil("grid delete forces a server reload") { grid.rowCount() == 1 && status.getText().contains("1 row ·") }

        menu("Alter table…")
        frame.x(DialogUiComponent::class.java) { byTitle("Edit table: customers") }.waitFound().also { dialog ->
            dialog.x { byAccessibleName("Add column") }.waitFound().click()
            inspectorInput(dialog, "Column name").text = "refresh_note"
            waitUntil("refresh DDL ready") { dialog.x { byAccessibleName("Apply table changes") }.waitFound().component.isEnabled() }
            if (System.getProperty("ui.dialog.audit", "false").toBoolean()) {
                selectInspectorColumn(dialog,0)
                waitUntil("existing column audit ready") { dialog.x { byAccessibleName("Apply table changes") }.waitFound().component.isEnabled() }
                auditTableDialog(dialog,directory,"alter-refresh",false)
            }
            dialog.x { byAccessibleName("Apply table changes") }.waitFound().click()
        }
        frame.waitForNoOpenedDialogs()
        waitUntil("alter dialog refreshes the existing grid") { columnNames().any { it.startsWith("refresh_note") } }
        menu("Open in SQL console")
        val console = frame.x { byJavaClass("com.segfault03.ideadb.ui.SqlQueryConsolePanel") }.waitFound()
        val text = console.driver.cast(console.xx { byType("com.intellij.ui.EditorTextField") }.list().first().component, LiveEditorTextField::class)
        val run = console.x { byVisibleText("Run") }.waitFound()
        val stop = console.x { byVisibleText("Stop") }.waitFound()
        fun execute(sql: String) {
            console.driver.withContext(OnDispatcher.EDT) { text.setText(sql) }
            run.click()
            waitUntil("refresh SQL completed") { run.component.isEnabled() && !stop.component.isEnabled() }
            check(!console.hasSubtext("Query failed")) { "Refresh fixture SQL failed: $sql" }
        }
        execute("UPDATE \"PUBLIC\".\"customers\" SET \"name\" = 'Console update' WHERE TRUE")
        waitUntil("console DML refreshes the hidden open grid") { "Console update" in values() }
        execute("ALTER TABLE \"PUBLIC\".\"customers\" ADD COLUMN \"console_note\" INTEGER")
        waitUntil("console DDL refreshes open grid metadata") { columnNames().any { it.startsWith("console_note") } }

        menu("Open data editor")
        replaceCellValue(grid, 0, 1, "Unsaved draft")
        menu("Open in SQL console")
        execute("UPDATE \"PUBLIC\".\"customers\" SET \"name\" = 'Fresh after revert' WHERE TRUE")
        waitUntil("dirty editor queues automatic refresh") { status.getText().contains("Database changed") }
        check("Unsaved draft" in values()) { "A refresh must preserve uncommitted cells" }
        menu("Open data editor")
        revert.click()
        waitUntil("queued refresh runs after revert") { "Fresh after revert" in values() && !revert.component.isEnabled() }
        captureScreen(directory.resolve("table-mutation-refresh.png"))

        menu("Truncate table…")
        frame.x(DialogUiComponent::class.java) { byTitle("Truncate table") }.waitFound().pressButton("Truncate table")
        waitUntil("explorer truncate refreshes the open grid") { grid.rowCount() == 0 && editor.hasSubtext("0 rows ·") }
        menu("Drop table…")
        frame.x(DialogUiComponent::class.java) { byTitle("Drop table") }.waitFound().pressButton("Drop table")
        waitUntil("drop refreshes folder counts and the open grid") {
            tree.pathExists(*(schema + arrayOf("Tables (1)", "customers_archive"))) && editor.hasSubtext("Table no longer exists")
        }
        check(grid.rowCount() == 0 && !grid.component.isEnabled())
        println("Automatic refresh: grid insert/update/delete, alter dialog, console DML/DDL, hidden editor, retained draft/revert, explorer truncate/drop and table counts verified without manual refresh")
    }

    private fun verifyAlterInspector(frame: IdeaFrameUI, root: UiComponent, fixture: JdbcUiFixture, directory: Path) {
        openConnectionMenu(root, frame, "HSQLDB…")
        frame.x(DialogUiComponent::class.java) { byTitle("New connection") }.waitFound().also { dialog ->
            inspectorInput(dialog, "Name:").text = "Local development"
            dialog.x { byVisibleText("JDBC URL") }.waitFound().click()
            inspectorInput(dialog, "JDBC URL:").text = fixture.jdbcUrl
            inspectorInput(dialog, "User:").text = "SA"
            waitUntil("fixture connection ready") { dialog.x { byVisibleText("Add connection") }.waitFound().component.isEnabled() }
            dialog.pressButton("Add connection")
        }
        frame.waitForNoOpenedDialogs()
        val tree = root.x(JTreeUiComponent::class.java) { byJavaClass("com.intellij.ui.treeStructure.Tree") }.waitFound()
        val separator = tree.fixture.separator()
        val schema = arrayOf("Data Sources", "HSQLDB", "Local development", "PUBLIC")
        expandExplorerPath(tree, schema.take(3).joinToString(separator))
        waitUntil("inspector schema connected") { tree.pathExists(*schema) }
        expandExplorerPath(tree, schema.joinToString(separator))
        waitUntil("customers loaded") { tree.pathExists(*(schema + arrayOf("Tables (1)", "customers"))) }
        fun open(table: String = "customers"): DialogUiComponent {
            waitUntil("$table in explorer") { tree.pathExists(*(schema + arrayOf("Tables (1)", table))) }
            val path = (schema + arrayOf("Tables (1)", table)).joinToString(separator)
            rightClickExplorerPath(tree, path)
            frame.x { byVisibleText("Alter table…") }.waitFound().click()
            return frame.x(DialogUiComponent::class.java) { byTitle("Edit table: $table") }.waitFound()
        }
        fun select(dialog: UiComponent, name: String) {
            val list = dialog.x(JListUiComponent::class.java) { byAccessibleName("Table columns") }.waitFound()
            val index = list.rawItems.indexOfFirst { it.substringBefore(" : ") == name }
            check(index >= 0) { "Column $name is absent: ${list.rawItems}" }
            list.clickItemAtIndex(index)
        }
        fun ready(dialog: UiComponent) = waitUntil("inspector SQL ready") { dialog.x { byAccessibleName("Apply table changes") }.waitFound().component.isEnabled() }
        fun applied(dialog: UiComponent) {
            ready(dialog); dialog.x { byAccessibleName("Apply table changes") }.waitFound().click()
            frame.waitForNoOpenedDialogs()
        }
        fun columns(table: String = "customers"): Map<String,Int> = java.sql.DriverManager.getConnection(fixture.jdbcUrl,"SA","").use { conn ->
            conn.metaData.getColumns(null,"PUBLIC",table,"%").use { rows -> buildMap { while(rows.next()) put(rows.getString("COLUMN_NAME"),rows.getInt("COLUMN_SIZE")) } }
        }
        fun add(dialog: UiComponent, name: String, length: String = "32") {
            dialog.x { byAccessibleName("Add column") }.waitFound().click()
            inspectorInput(dialog,"Column name").text = name
            inspectorInput(dialog,"Length / precision").text = length
        }
        var dialog = open(); select(dialog,"email"); assertInspectorLayout(dialog)
        inspectorInput(dialog,"Length / precision").text = "oops"
        select(dialog,"balance")
        selectComboItemWithKeyboard(dialog.x(JComboBoxUiComponent::class.java) { and(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"), byAccessibleName("Data type")) }.waitFound(), "DOUBLE")
        check(!dialog.x { byAccessibleName("Apply table changes") }.waitFound().component.isEnabled())
        select(dialog,"email"); check(inspectorInput(dialog,"Length / precision").text == "oops")
        inspectorInput(dialog,"Length / precision").text = "255"
        inspectorInput(dialog,"Column name").text = "email_address"
        add(dialog,"id"); check(!dialog.x { byAccessibleName("Apply table changes") }.waitFound().component.isEnabled())
        inspectorInput(dialog,"Column name").text = "loyalty"
        add(dialog,"nickname","64")
        select(dialog,"status"); dialog.x { byAccessibleName("Drop column") }.waitFound().click()
        dialog.x { byAccessibleName("Rename table") }.waitFound().click()
        inspectorInput(dialog,"New table name").text = "contacts"
        select(dialog,"email_address")
        inspectorInput(dialog,"Filter columns").text = "EMAIL"
        inspectorInput(dialog,"Filter columns").text = ""
        check(inspectorInput(dialog,"Length / precision").text == "255")
        ready(dialog); assertTableDialogText(dialog)
        dialog.pressButton("Close")
        frame.x(DialogUiComponent::class.java) { byTitle("Discard changes") }.waitFound().pressButton("Keep editing")
        check(inspectorInput(dialog,"Column name").text == "email_address")
        dialog.x { byAccessibleName("Apply table changes") }.waitFound().click()
        frame.x(DialogUiComponent::class.java) { byTitle("Drop column") }.waitFound().pressButton("Cancel")
        check(columns()["email"] == 180 && !columns().containsKey("loyalty"))
        Robot().mouseMove(10,10); repaintIdeBeforeCapture?.invoke(); Thread.sleep(350)
        auditTableDialog(dialog,directory,"alter-inspector",false)
        captureScreen(directory.resolve("alter-inspector-full-ide.png"))
        val point = dialog.component.getLocationOnScreen()
        savePng(directory.resolve("alter-inspector-dialog.png"),Robot().createScreenCapture(Rectangle(point.x,point.y,dialog.component.width,dialog.component.height)))
        captureBusyState(fixture,dialog,"Updating table…","alter-inspector-updating.png",directory) {
            dialog.x { byAccessibleName("Apply table changes") }.waitFound().click()
            frame.x(DialogUiComponent::class.java) { byTitle("Drop column") }.waitFound().pressButton("Apply all changes")
        }
        frame.waitForNoOpenedDialogs()
        val renamed = columns("contacts")
        check(columns().isEmpty() && renamed["email_address"] == 255 && renamed["nickname"] == 64 && renamed.containsKey("loyalty") && !renamed.containsKey("status"))
        java.sql.DriverManager.getConnection(fixture.jdbcUrl,"SA","").use { conn ->
            conn.metaData.getColumns(null,"PUBLIC","contacts","balance").use { rows -> check(rows.next() && rows.getInt("DATA_TYPE") == java.sql.Types.DOUBLE) }
            conn.createStatement().use { stmt -> stmt.executeQuery("SELECT \"email_address\" FROM \"PUBLIC\".\"contacts\"").use { rows -> check(rows.next() && rows.getString(1) == "ada@example.com") } }
        }
        println("Mixed batch applied: modify + rename same column, change another type, add twice, drop and rename table")

        dialog = open("contacts"); select(dialog,"email_address")
        inspectorInput(dialog,"Length / precision").text = "300"
        select(dialog,"nickname"); inspectorInput(dialog,"Column name").text = "preferred_name"
        add(dialog,"region")
        add(dialog,"invalid_column"); inspectorInput(dialog,"Default value").text = "SQL:NO_SUCH_FUNCTION()"
        add(dialog,"later_note")
        ready(dialog); dialog.x { byAccessibleName("Apply table changes") }.waitFound().click()
        waitUntil("batch failure banner") { dialog.xx { byJavaClass("com.intellij.ui.InlineBanner") }.list().any { it.hasSubtext("Batch stopped") } }
        // The refreshed preview must not replace the footer's consequence line.
        ready(dialog); check(dialog.hasSubtext("Completed changes applied")) { "The consequence line was replaced by the preview status" }
        captureScreen(directory.resolve("alter-inspector-error.png"))
        val partial = columns("contacts")
        check(partial["email_address"] == 300 && partial.containsKey("preferred_name") && partial.containsKey("region"))
        check(!partial.containsKey("invalid_column") && !partial.containsKey("later_note"))
        select(dialog,"invalid_column"); check(inspectorInput(dialog,"Default value").text == "SQL:NO_SUCH_FUNCTION()")
        inspectorInput(dialog,"Default value").text = ""
        select(dialog,"later_note"); check(inspectorInput(dialog,"Length / precision").text == "32")
        applied(dialog)
        val final = columns("contacts")
        check(final.size == 9 && final.containsKey("invalid_column") && final.containsKey("later_note") && final["email_address"] == 300)
        println("Column Inspector: mixed batch, pending drafts, invalid hidden input, destructive cancellation, busy controls, partial success and retry verified in the running IDE")
    }

    private fun openCellEditor(grid: UiComponent, row: Int, column: Int) {
        waitUntil("data grid ready for editing") { grid.component.isEnabled() }
        grid.driver.withContext(OnDispatcher.EDT) {
            val table = cast(grid.component, LiveTableEditor::class)
            check(table.editCellAt(row, column)) { "The production editor did not open" }
            cast(table.getEditorComponent(), LiveSwingComponent::class).requestFocusInWindow()
        }
    }

    private fun assertEditorControlsVisible(editor: UiComponent, description: String) {
        val controls = editor.xx {
            or(byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputTextField"),
                byJavaClass("com.segfault03.ideadb.ui.DatabaseInputs\$InputComboBox"),
                byJavaClass("com.segfault03.ideadb.ui.DatabaseUi\$ActionButton"),
                byJavaClass("com.segfault03.ideadb.ui.WrappingLabel"),
                byJavaClass("com.intellij.ui.components.JBLabel"))
        }.list()
        check(controls.size >= 10) { "Expected production controls in $description" }
        editor.driver.withContext(OnDispatcher.EDT) {
            for (control in controls) {
                val live = cast(control.component, LiveSwingComponent::class)
                if (!live.isVisible()) continue // Optional validation details are absent when the grid is valid.
                val bounds = control.component.getBounds()
                if (live.getClientProperty("lattice.toolbar.control") == true && live.getVisibleRect().isEmpty) continue
                check(live.getVisibleRect() == Rectangle(0, 0, bounds.width, bounds.height)) {
                    "$description clips a control: bounds=$bounds, visible=${live.getVisibleRect()}"
                }
                check(live.getPreferredSize().getHeight() <= bounds.height) {
                    "$description clips control content vertically: preferred height=${live.getPreferredSize().getHeight()}, bounds=$bounds"
                }
            }
        }
        println("P1 visibility checked: $description, ${controls.size} real Swing controls")
    }

    /** The open popups of the table toolbar's drop-downs, which list actions in the platform's popup, not in Swing menus. */
    private fun Driver.menuLists() = ui.xx(JListUiComponent::class.java) { byType(javax.swing.JList::class.java) }.list().filter { it.component.isShowing() }

    private fun Driver.menuListWith(item: String): JListUiComponent {
        var found: JListUiComponent? = null
        waitUntil("menu with '$item'", 8_000) {
            found = menuLists().firstOrNull { it.hasSubtext(item) }
            found != null
        }
        return requireNotNull(found)
    }

    private fun Driver.chooseMenuItem(item: String) = menuListWith(item).waitOneText(item).click()

    /**
     * Hovering a scope opens its formats; a click would close them again. The pointer then enters the formats at the
     * scope's own height, so that moving down to another one does not hover a sibling scope.
     */
    private fun Driver.openSubmenu(item: String, child: String) {
        menuListWith(item).waitOneText(item).moveMouse()
        menuListWith("CSV…").waitOneText("CSV…").moveMouse()
        menuListWith(child)
    }

    private fun openToolbarOverflow(editor: UiComponent, title: String): UiComponent {
        val toolbar = editor.x { byAccessibleName(title) }.waitFound()
        val live = editor.driver.cast(toolbar.component, LiveSwingComponent::class)
        // Actions that already fit are reachable without an overflow popup.
        if (live.getPreferredSize().getWidth() <= toolbar.component.width) return toolbar
        val bounds = toolbar.component.getBounds()
        toolbar.moveMouse(Point(bounds.width - 16, bounds.height / 2))
        return editor.driver.ui.x { byType("com.intellij.openapi.actionSystem.impl.ActionToolbarImpl\$PopupToolbar") }.waitFound()
    }

    private fun assertExplorerOverflow(root: UiComponent, frame: IdeaFrameUI, directory: Path) {
        val origin = root.component.getLocationOnScreen()
        val originalWidth = root.component.width
        val robot = Robot()
        val dividerX = origin.x - 2
        val dividerY = origin.y + root.component.height / 2
        fun drag(from: Int, to: Int) {
            robot.mouseMove(from, dividerY)
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
            repeat(10) { step -> robot.mouseMove(from + (to - from) * (step + 1) / 10, dividerY); Thread.sleep(20) }
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            Thread.sleep(300)
        }
        drag(dividerX, dividerX + originalWidth - 170)
        check(root.component.width < 210) { "The explorer resize did not constrain its toolbar: ${root.component.width}" }
        captureScreen(directory.resolve("explorer-narrow.png"))
        val toolbar = openToolbarOverflow(root, "Explorer actions")
        captureScreen(directory.resolve("explorer-narrow-toolbar-expanded.png"))
        for (name in listOf("Add connection…", "Edit connection…", "Remove connection settings", "Refresh", "Open SQL Console", "What's New in Lattice", "Lattice settings…")) {
            val button = toolbar.x { byAccessibleName(name) }.waitFound()
            val live = toolbar.driver.cast(button.component, LiveSwingComponent::class)
            check(live.getVisibleRect() == Rectangle(0, 0, button.component.width, button.component.height)) {
                "The explorer hover toolbar clips $name"
            }
        }
        // Exercise an actual mirrored action and its popup invoker, then cancel.
        toolbar.x { byAccessibleName("Add connection…") }.waitFound().click()
        frame.x { byVisibleText("MySQL…") }.waitFound().click()
        frame.x(DialogUiComponent::class.java) { byTitle("New connection") }.waitFound().pressButton("Cancel")
        closeToolbarOverflow(toolbar)
        drag(root.component.getLocationOnScreen().x - 2, dividerX)
        waitUntil("explorer width restored") { kotlin.math.abs(root.component.width - originalWidth) <= 3 }
        println("Native explorer overflow: all six actions visible at 170px; mirrored Add connection opens the production dialog")
    }

    private fun closeToolbarOverflow(toolbar: UiComponent) {
        // The native popup consumes an outside click to dismiss itself. Dismiss explicitly
        // before testing another action rather than relying on its mouse-exit timer.
        val popups = toolbar.driver.ui.xx {
            byType("com.intellij.openapi.actionSystem.impl.ActionToolbarImpl\$PopupToolbar")
        }.list().map { toolbar.driver.cast(it.component, LiveSwingComponent::class) }
        if (popups.isEmpty()) return
        var outside = Point()
        toolbar.driver.ui.ideFrame {
            val origin = component.getLocationOnScreen()
            outside = Point(origin.x + component.width / 2, origin.y + component.height / 2)
        }
        val robot = Robot()
        robot.mouseMove(outside.x, outside.y)
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
        pressEscape()
        waitUntil("native hover toolbar dismissed") {
            popups.all { !it.isShowing() }
        }
    }

    private fun openConnectionMenu(root: UiComponent, frame: IdeaFrameUI, itemText: String) {
        // With no connections, the explorer's first-run state links each data source directly.
        val firstRunLink = root.xx { byVisibleText(itemText) }.list().firstOrNull { it.component.isShowing() }
        if (firstRunLink != null) {
            firstRunLink.click()
            return
        }
        // A late IDE focus change (for example Maven import finishing) can close a
        // transient popup. Retry opening the production menu, not the whole test.
        repeat(3) {
            val addButton = root.xx { byAccessibleName("Add connection…") }.list().firstOrNull()
            if (addButton != null) addButton.click()
            else openToolbarOverflow(root, "Explorer actions").x { byAccessibleName("Add connection…") }.waitFound().click()
            repeat(20) {
                val item = frame.xx { byVisibleText(itemText) }.list().firstOrNull()
                if (item != null) {
                    item.click()
                    return
                }
                Thread.sleep(100)
            }
        }
        error("Could not open production connection menu item $itemText")
    }

    /** CUSTOMERS (12 rows) and ORDERS (20 rows, CUSTOMER_ID → CUSTOMERS.ID, a NULL NOTE every fifth row, 26-digit BIG). */
    private fun seedGridNavigationFixture(jdbcUrl: String) {
        java.sql.DriverManager.getConnection(jdbcUrl, "SA", "").use { conn ->
            conn.createStatement().use { statement ->
                statement.execute("CREATE TABLE CUSTOMERS (ID INT PRIMARY KEY, NAME VARCHAR(60) NOT NULL, CITY VARCHAR(40), JOINED DATE, CREDIT DECIMAL(12,2))")
                statement.execute("CREATE TABLE ORDERS (ID INT PRIMARY KEY, CUSTOMER_ID INT REFERENCES CUSTOMERS(ID), TOTAL DECIMAL(12,2), NOTE VARCHAR(60), BIG DECIMAL(38,0))")
            }
            val names = listOf("Amelia Brooks", "Liam Chen", "Sofia Patel", "Noah Williams", "Olivia Reyes", "Ethan Kim",
                "Isabella Rossi", "Lucas Martin", "Mia Thompson", "Aiden Davis", "Charlotte Wilson", "Leo Garcia")
            conn.prepareStatement("INSERT INTO CUSTOMERS VALUES (?, ?, ?, ?, ?)").use { insert ->
                names.forEachIndexed { index, name ->
                    insert.setInt(1, 1001 + index)
                    insert.setString(2, name)
                    insert.setString(3, listOf("Lisbon", "Oslo", "Pune", "Quito")[index % 4])
                    insert.setDate(4, java.sql.Date.valueOf("2026-${(index + 1).toString().padStart(2, '0')}-15"))
                    insert.setBigDecimal(5, java.math.BigDecimal("${(index + 1) * 125}.50"))
                    insert.addBatch()
                }
                insert.executeBatch()
            }
            conn.prepareStatement("INSERT INTO ORDERS VALUES (?, ?, ?, ?, ?)").use { insert ->
                repeat(20) { index ->
                    insert.setInt(1, 5001 + index)
                    insert.setInt(2, 1001 + index % 12)
                    insert.setBigDecimal(3, java.math.BigDecimal("${(index + 1) * 10}.25"))
                    insert.setString(4, if (index % 5 == 4) null else "Order ${5001 + index}")
                    insert.setBigDecimal(5, java.math.BigDecimal("12345678901234567890123456").add(java.math.BigDecimal(index)))
                    insert.addBatch()
                }
                insert.executeBatch()
            }
        }
    }

    /**
     * Focused T1.8/T1.9 run (`ui.gridNavigation.only`): drives foreign-key navigation and selection aggregates with real
     * key and mouse events, following docs/testing/TABLE_EDITOR_TESTING.md 3.8 and 3.9. Each step is recorded as PASS or
     * FAIL with a screenshot in grid-navigation-results.txt; the run fails at the end if any step failed.
     */
    private fun Driver.runGridNavigationScenario(frame: IdeaFrameUI, tree: JTreeUiComponent, schemaPath: Array<String>,
                                                 directory: Path, displayBounds: Rectangle, jdbcUrl: String) {
        val results = mutableListOf<String>()
        val robot = Robot().apply { autoDelay = 40 }
        val clipboard = Toolkit.getDefaultToolkit().systemClipboard
        fun step(id: String, title: String, cleanup: (() -> Unit)? = null, block: () -> String) {
            val outcome = runCatching(block)
            val shot = "grid-${id.replace('.', '-')}.png"
            captureScreen(directory.resolve(shot))
            val line = outcome.fold({ "PASS $id $title: $it" }, { "FAIL $id $title: ${it.message?.lineSequence()?.firstOrNull()}" }) + " [$shot]"
            println(line)
            results += line
            if (outcome.isFailure) repeat(2) { pressEscape() }
            cleanup?.let { runCatching(it).onFailure { error -> results += "NOTE $id cleanup failed: ${error.message?.lineSequence()?.firstOrNull()}" } }
        }
        fun keys(vararg codes: Int) {
            codes.forEach(robot::keyPress)
            codes.reversed().forEach(robot::keyRelease)
            robot.waitForIdle()
        }
        fun copyKey() = pressReservedKeys(KeyEvent.VK_CONTROL, KeyEvent.VK_SHIFT, KeyEvent.VK_C)
        fun click(point: Point, vararg modifiers: Int) {
            modifiers.forEach(robot::keyPress)
            robot.mouseMove(point.x, point.y)
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            modifiers.reversed().forEach(robot::keyRelease)
            robot.waitForIdle()
        }
        fun clip(): String = runCatching { clipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as String }.getOrDefault("")
        // The system clipboard as the test JVM sees it, else as the IDE's CopyPasteManager holds it (tells a copy that
        // never reached Windows from one the test cannot read).
        fun copiedText(): String {
            runCatching { waitUntil("clipboard changed", 4_000) { clip() != "lattice-sentinel" } }
            if (clip() != "lattice-sentinel") return clip()
            val ide = withContext(OnDispatcher.EDT) {
                val contents = utility(LiveCopyPasteManager::class).getInstance().getContents()
                contents?.let { it.getTransferData(it.getTransferDataFlavors().first { flavor -> flavor.getRepresentationClass().getName() == "java.lang.String" }) }
            }
            error("Windows clipboard unchanged; IDE CopyPasteManager holds '$ide'")
        }
        fun live(grid: JTableUiComponent) = cast(grid.component, LiveTableEditor::class)
        fun cellPoint(grid: JTableUiComponent, row: Int, column: Int): Point = withContext(OnDispatcher.EDT) {
            val table = cast(grid.component, LiveTableEditor::class)
            val rect = table.getCellRect(row, column, false)
            val origin = table.getLocationOnScreen()
            Point(origin.x + rect.x + rect.width / 2, origin.y + rect.y + rect.height / 2)
        }
        fun headers(grid: JTableUiComponent): List<String> = withContext(OnDispatcher.EDT) {
            val columns = cast(grid.component, LiveTableEditor::class).getColumnModel()
            (0 until columns.getColumnCount()).map { columns.getColumn(it).getHeaderValue() }
        }
        fun column(grid: JTableUiComponent, name: String) = headers(grid).indexOf(name).also { check(it >= 0) { "No column $name" } }
        fun number(text: String) = java.math.BigDecimal(text.replace(",", ""))
        fun cellNumber(grid: JTableUiComponent, row: Int, column: Int) = number(tableCellText(grid, row, column))
        fun anyWindowHas(text: String) = ui.xx { byType(javax.swing.JRootPane::class.java) }.list().any { it.component.isShowing() && it.hasSubtext(text) }
        fun cursorType(grid: JTableUiComponent) = withContext(OnDispatcher.EDT) { live(grid).getCursor().getType() }

        // A table editor in front, told apart by a column only that table has.
        fun frontTable(table: String): Pair<UiComponent, JTableUiComponent> {
            val marker = if (table == "ORDERS") "CUSTOMER_ID" else "CITY"
            var found: Pair<UiComponent, JTableUiComponent>? = null
            waitUntil("$table editor in front") {
                found = frame.xx { byJavaClass("com.segfault03.ideadb.ui.TableDataEditorPanel") }.list()
                    .filter { it.component.isShowing() }
                    .mapNotNull { panel ->
                        panel.xx(JTableUiComponent::class.java) { byJavaClass("com.segfault03.ideadb.ui.DatabaseTable") }.list()
                            .firstOrNull { it.component.isShowing() }?.let { panel to it }
                    }
                    .firstOrNull { (_, grid) -> runCatching { marker in headers(grid) }.getOrDefault(false) }
                found != null
            }
            return requireNotNull(found)
        }
        val tablesPath = schemaPath + "Tables (2)"
        expandExplorerPath(tree, schemaPath.joinToString(tree.fixture.separator()))
        waitUntil("both fixture tables in the explorer") { tree.pathExists(*tablesPath) }
        fun openTable(table: String): Pair<UiComponent, JTableUiComponent> {
            rightClickExplorerPath(tree, (tablesPath + table).joinToString(tree.fixture.separator()))
            frame.x { byVisibleText("Open data editor") }.waitFound().click()
            return frontTable(table)
        }
        fun readout(editor: UiComponent) = editor.xx { byAccessibleName("Selection aggregates") }.list().firstOrNull { it.component.isShowing() }
        fun readoutLabels(editor: UiComponent) = readout(editor)?.xx { byJavaClass("com.intellij.ui.components.JBLabel") }?.list().orEmpty()
        fun readoutText(editor: UiComponent): String? = readout(editor)?.let {
            readoutLabels(editor).joinToString(" ") { label -> cast(label.component, LiveReadoutLabel::class).getText().orEmpty() }.trim()
        }
        fun readoutValue(editor: UiComponent) = requireNotNull(readoutText(editor)) { "No readout" }.substringAfterLast(' ')
        fun waitReadout(editor: UiComponent, description: String, condition: (String) -> Boolean): String {
            var text: String? = null
            runCatching { waitUntil(description, 8_000) { readoutText(editor)?.also { text = it }?.let(condition) == true } }
                .onFailure { error("$description; readout was '${readoutText(editor)}'") }
            return requireNotNull(text)
        }
        fun openChooser(editor: UiComponent): UiComponent {
            val panel = requireNotNull(readout(editor)) { "No readout to open" }
            val at = panel.component.getLocationOnScreen()
            click(Point(at.x + panel.component.width / 2, at.y + panel.component.height / 2))
            var list: UiComponent? = null
            waitUntil("aggregate chooser list", 5_000) {
                list = ui.xx { byJavaClass("com.intellij.ui.components.JBList") }.list()
                    .firstOrNull { it.component.isShowing() && cast(it.component, LiveChooserList::class).getModel().getSize() == 7 }
                list != null
            }
            return requireNotNull(list)
        }
        fun chooserIndex(list: UiComponent) = cast(list.component, LiveChooserList::class).getSelectedIndex()
        fun moveChooser(list: UiComponent, index: Int) {
            val current = chooserIndex(list)
            repeat(kotlin.math.abs(index - current)) { keys(if (index > current) KeyEvent.VK_DOWN else KeyEvent.VK_UP) }
            waitUntil("chooser on item $index", 3_000) { chooserIndex(list) == index }
        }
        fun select(grid: JTableUiComponent, fromRow: Int, fromColumn: Int, toRow: Int, toColumn: Int) {
            grid.clickCell(fromRow, fromColumn)
            click(cellPoint(grid, toRow, toColumn), KeyEvent.VK_SHIFT)
        }
        fun menuItems() = ui.xx { byType(javax.swing.JMenuItem::class.java) }.list().filter { it.component.isShowing() }
        fun menuItem(prefix: String) = menuItems().firstOrNull { cast(it.component, LiveMenuItem::class).getText().startsWith(prefix) }
        fun revert(editor: UiComponent) {
            val button = editor.x { byAccessibleName("Revert All") }.waitFound()
            if (button.component.isEnabled()) button.click()
            waitUntil("pending changes reverted") { !editor.hasSubtext("pending change") && !editor.hasSubtext("to delete") }
        }
        // The footer's aggregate is remembered across steps; a step that reads one sets it first (needs a visible readout).
        fun ensureKind(editor: UiComponent, label: String, index: Int) {
            if (readoutText(editor)?.contains(label) == true) return
            moveChooser(openChooser(editor), index)
            pressEnter()
            waitReadout(editor, "$label in the footer") { label in it }
        }

        withContext(OnDispatcher.EDT) {
            cast(frame.component, Window::class).setBounds(16, 32, displayBounds.width - 32, displayBounds.height - 64)
        }
        var (ordersEditor, orders) = openTable("ORDERS")
        waitUntil("ORDERS loaded") { orders.rowCount() == 20 }
        val total = column(orders, "TOTAL")
        val cid = column(orders, "CUSTOMER_ID")
        val orderId = column(orders, "ID")

        // ---------------------------------------------------------------- 3.9 selection aggregates
        step("3.9.1", "One cell has no readout; five TOTAL cells show the sum") {
            orders.clickCell(0, total)
            Thread.sleep(400)
            check(readoutText(ordersEditor) == null) { "Readout showed for one cell: ${readoutText(ordersEditor)}" }
            select(orders, 0, total, 4, total)
            val expected = (0..4).sumOf { cellNumber(orders, it, total) }
            var text = waitReadout(ordersEditor, "readout for five cells") { "5 cells" in it }
            if ("Sum" !in text) {
                // A remembered choice from an earlier run: put Sum back first.
                openChooser(ordersEditor).also { moveChooser(it, 3) }
                pressEnter()
                text = waitReadout(ordersEditor, "Sum restored") { "Sum" in it }
            }
            check(number(readoutValue(ordersEditor)).compareTo(expected) == 0) { "Sum ${readoutValue(ordersEditor)} != $expected" }
            "'$text' (expected sum $expected)"
        }
        step("3.9.2", "Clicking the readout lists every aggregate with Sum checked") {
            val list = openChooser(ordersEditor)
            check(chooserIndex(list) == 3) { "Chooser opened on item ${chooserIndex(list)}, not Sum" }
            captureScreen(directory.resolve("grid-3-9-2-chooser.png"))
            pressEscape()
            "chooser with 7 aggregates, Sum (index 3) selected; see grid-3-9-2-chooser.png for values"
        }
        step("3.9.3", "Average chosen with Enter is remembered in another table") {
            select(orders, 0, total, 4, total)
            val list = openChooser(ordersEditor)
            moveChooser(list, 4)
            pressEnter()
            waitReadout(ordersEditor, "Average in ORDERS") { "Average" in it }
            val (customersEditor, customers) = openTable("CUSTOMERS")
            waitUntil("CUSTOMERS loaded") { customers.rowCount() == 12 }
            val credit = column(customers, "CREDIT")
            select(customers, 0, credit, 2, credit)
            val text = waitReadout(customersEditor, "Average in CUSTOMERS") { "3 cells" in it && "Average" in it }
            "'$text'"
        }
        step("3.9.4", "Ctrl+Shift+C copies the plain average over Copy Path") {
            val (customersEditor, customers) = frontTable("CUSTOMERS")
            val credit = column(customers, "CREDIT")
            select(customers, 0, credit, 2, credit)
            val shown = readoutValue(customersEditor)
            clipboard.setContents(StringSelection("lattice-sentinel"), null)
            copyKey()
            waitUntil("'Copied average' status", 5_000) { customersEditor.hasSubtext("Copied average") }
            captureScreen(directory.resolve("grid-3-9-4-copied.png"), 100)
            val copied = copiedText()
            check(copied == shown.replace(",", "")) { "Clipboard '$copied' is not the plain average of '$shown'" }
            Thread.sleep(2_500)
            check(!customersEditor.hasSubtext("Copied average")) { "Copied status did not return after 2.5 s" }
            "clipboard '$copied', status 'Copied average …' then restored"
        }
        step("3.9.5", "Ctrl+Shift+C in the list copies the highlighted Max") {
            val (customersEditor, customers) = frontTable("CUSTOMERS")
            val credit = column(customers, "CREDIT")
            select(customers, 0, credit, 2, credit)
            val max = (0..2).maxOf { cellNumber(customers, it, credit) }
            val list = openChooser(customersEditor)
            moveChooser(list, 6)
            clipboard.setContents(StringSelection("lattice-sentinel"), null)
            copyKey()
            try {
                waitUntil("'Copied max' status", 5_000) { customersEditor.hasSubtext("Copied max") }
                val copied = copiedText()
                pressEscape()
                check(number(copied).compareTo(max) == 0) { "Clipboard '$copied' is not max $max" }
                val text = waitReadout(customersEditor, "footer keeps Average") { "Average" in it }
                "clipboard '$copied' (max $max); footer kept '$text'"
            } finally {
                pressEscape()
                select(customers, 0, credit, 2, credit)
                ensureKind(customersEditor, "Sum", 3) // later steps expect the default again
            }
        }
        step("3.9.7", "A date column shows Range") {
            val (customersEditor, customers) = frontTable("CUSTOMERS")
            val joined = column(customers, "JOINED")
            select(customers, 0, joined, 3, joined)
            "'${waitReadout(customersEditor, "date range") { "4 cells" in it && "Range" in it }}'"
        }
        ordersEditor = openTable("ORDERS").also { orders = it.second }.first
        step("3.9.6", "NOTE cells with a NULL fall back to Distinct") {
            val note = column(orders, "NOTE")
            select(orders, 0, note, 4, note)
            val text = waitReadout(ordersEditor, "distinct fallback") { "5 cells" in it && "Distinct" in it }
            openChooser(ordersEditor)
            captureScreen(directory.resolve("grid-3-9-6-chooser.png"))
            pressEscape()
            "'$text'; list in grid-3-9-6-chooser.png (Sum and Average should read –)"
        }
        step("3.9.8", "A staged TOTAL edit is included in the sum", cleanup = { revert(ordersEditor) }) {
            select(orders, 0, total, 4, total)
            ensureKind(ordersEditor, "Sum", 3)
            replaceCellValue(orders, 0, total, "1000.00")
            select(orders, 0, total, 4, total)
            val expected = (0..4).sumOf { cellNumber(orders, it, total) }
            check(expected.compareTo(number("1000.00") + (1..4).sumOf { cellNumber(orders, it, total) }) == 0)
            val text = waitReadout(ordersEditor, "sum with the staged value") { "5 cells" in it && number(it.substringAfterLast(' ')).compareTo(expected) == 0 }
            check(ordersEditor.hasSubtext("1 pending change")) { "Pending-changes status missing" }
            "'$text' with 1 pending change"
        }
        step("3.9.9", "ID and TOTAL over three rows sum both columns") {
            select(orders, 0, orderId, 2, total)
            ensureKind(ordersEditor, "Sum", 3)
            val expected = (0..2).sumOf { cellNumber(orders, it, orderId) + cellNumber(orders, it, cid) + cellNumber(orders, it, total) }
            val columnsSelected = withContext(OnDispatcher.EDT) { live(orders).getSelectedColumnCount() }
            val cells = 3 * columnsSelected
            val text = waitReadout(ordersEditor, "$cells-cell readout") { "$cells cells" in it }
            check(number(readoutValue(ordersEditor)).compareTo(expected) == 0) { "Sum ${readoutValue(ordersEditor)} != $expected over $columnsSelected columns" }
            "'$text' (ID, CUSTOMER_ID and TOTAL lie between the clicked cells: $columnsSelected columns)"
        }
        step("3.9.10", "A row marked for deletion leaves the readout", cleanup = { revert(ordersEditor) }) {
            orders.clickCell(1, total)
            ordersEditor.x { byAccessibleName("Delete Rows") }.waitFound().click()
            waitUntil("row 2 marked") { ordersEditor.hasSubtext("1 row to delete") }
            select(orders, 0, total, 3, total)
            ensureKind(ordersEditor, "Sum", 3)
            val expected = listOf(0, 2, 3).sumOf { cellNumber(orders, it, total) }
            val text = waitReadout(ordersEditor, "three cells without the deleted row") { "3 cells" in it }
            check(number(readoutValue(ordersEditor)).compareTo(expected) == 0) { "Sum ${readoutValue(ordersEditor)} != $expected" }
            "'$text'"
        }
        step("3.9.11", "With one cell selected Ctrl+Shift+C does not copy an aggregate") {
            orders.clickCell(0, total)
            Thread.sleep(400)
            clipboard.setContents(StringSelection("lattice-sentinel"), null)
            copyKey()
            Thread.sleep(1_500)
            check(readoutText(ordersEditor) == null) { "Readout visible for one cell" }
            check(!ordersEditor.hasSubtext("Copied ")) { "An aggregate was copied" }
            "no readout, no 'Copied' status; clipboard afterwards: '${clip().take(120)}' (Copy Path result, sentinel if it had nothing to copy)"
        }
        step("3.9.long", "26-digit BIG sums fit the footer with the editor at full, 1000 px and 800 px widths") {
            val big = column(orders, "BIG")
            val widths = listOf(displayBounds.width - 32, displayBounds.width - 32, 800)
            // Tool windows would leave the editor far narrower than the frame; measure the editor at the stated width.
            invokeAction("HideAllWindows")
            val notes = widths.map { width ->
                frame.resize(width, minOf(900, displayBounds.height - 80))
                Thread.sleep(500)
                select(orders, 0, big, 4, big)
                waitReadout(ordersEditor, "BIG readout at $width px") { "5 cells" in it }
                ensureKind(ordersEditor, "Sum", 3)
                val clipped = readoutLabels(ordersEditor).mapNotNull { label ->
                    withContext(OnDispatcher.EDT) {
                        val live = cast(label.component, LiveReadoutLabel::class)
                        val preferred = live.getPreferredSize().getWidth().toInt()
                        val visible = live.getVisibleRect().width
                        if (visible < preferred) "'${live.getText()}' $visible of $preferred px" else null
                    }
                }
                captureScreen(directory.resolve("grid-3-9-long-$width.png"))
                width to clipped
            }
            withContext(OnDispatcher.EDT) {
                cast(frame.component, Window::class).setBounds(16, 32, displayBounds.width - 32, displayBounds.height - 64)
            }
            invokeAction("com.segfault03.lattice.open")
            val failures = notes.filter { it.second.isNotEmpty() }
            check(failures.isEmpty()) { "Clipped: " + failures.joinToString("; ") { "${it.first} px: ${it.second.joinToString()}" } }
            "'${readoutText(ordersEditor)}' fully visible at ${widths.joinToString(", ")} px"
        }

        // ---------------------------------------------------------------- 3.8 foreign key navigation
        ordersEditor = openTable("ORDERS").also { orders = it.second }.first
        runCatching { revert(ordersEditor) }
        waitUntil("ORDERS reloaded") { orders.rowCount() == 20 }
        step("3.8.1", "Ctrl-hover underlines the key and shows the target row hint") {
            orders.clickCell(5, total)
            val target = tableCellText(orders, 0, cid)
            val point = cellPoint(orders, 0, cid)
            robot.mouseMove(point.x - 20, point.y)
            robot.keyPress(KeyEvent.VK_CONTROL)
            try {
                robot.mouseMove(point.x, point.y)
                robot.mouseMove(point.x + 3, point.y)
                waitUntil("hand cursor over the key", 5_000) { cursorType(orders) == java.awt.Cursor.HAND_CURSOR }
                waitUntil("hover hint", 5_000) { anyWindowHas("CUSTOMERS · ID = $target") }
                captureScreen(directory.resolve("grid-3-8-1-hint.png"), 100)
            } finally {
                robot.keyRelease(KeyEvent.VK_CONTROL)
            }
            waitUntil("releasing Ctrl clears the hint and cursor", 5_000) {
                !anyWindowHas("CUSTOMERS · ID = $target") && cursorType(orders) == java.awt.Cursor.DEFAULT_CURSOR
            }
            "hand cursor and hint 'CUSTOMERS · ID = $target' (grid-3-8-1-hint.png); both cleared on release"
        }
        step("3.8.2", "Ctrl+Click opens the customer filtered and selected") {
            val target = tableCellText(orders, 1, cid)
            val origin = tableCellText(orders, 1, orderId)
            click(cellPoint(orders, 1, cid), KeyEvent.VK_CONTROL)
            val (customersEditor, customers) = frontTable("CUSTOMERS")
            waitUntil("landed on CUSTOMERS $target") { customers.rowCount() == 1 && customersEditor.hasSubtext("From ORDERS $origin · CUSTOMER_ID = $target") }
            val selected = withContext(OnDispatcher.EDT) { live(customers).getSelectedRowCount() }
            check(selected == 1) { "$selected customer rows selected" }
            val ordersSelection = withContext(OnDispatcher.EDT) { live(orders).getSelectedRowCount() to live(orders).getSelectedRow() }
            check(ordersSelection == (1 to 1)) { "ORDERS selection after Ctrl+Click: $ordersSelection" }
            "CUSTOMERS filtered to $target, row selected, footer 'From ORDERS $origin · CUSTOMER_ID = $target'; ORDERS selection not toggled"
        }
        step("3.8.3", "Ctrl+B reuses the CUSTOMERS tab; Ctrl+Alt+Left goes back") {
            ordersEditor = openTable("ORDERS").also { orders = it.second }.first
            orders.clickCell(2, cid)
            val target = tableCellText(orders, 2, cid)
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_B)
            val (customersEditor, customers) = frontTable("CUSTOMERS")
            waitUntil("Ctrl+B landed on $target") { customers.rowCount() == 1 && customersEditor.hasSubtext("CUSTOMER_ID = $target") }
            val tabs = frame.xx { byJavaClass("com.segfault03.ideadb.ui.TableDataEditorPanel") }.list().size
            check(tabs <= 2) { "$tabs table editors open; CUSTOMERS was not reused" }
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_LEFT)
            frontTable("ORDERS")
            "Ctrl+B opened CUSTOMERS $target in the existing tab ($tabs editors); Back returned to ORDERS"
        }
        step("3.8.4", "Go to with three keys filters with IN and selects all three") {
            val (editor, grid) = frontTable("ORDERS")
            ordersEditor = editor; orders = grid
            select(orders, 0, cid, 2, cid)
            val item = findAfterOpeningMenu({ orders.rightClickCell(2, cid) }) {
                requireNotNull(menuItem("Go to CUSTOMERS")) { "No Go to item" }
            }
            val text = cast(item.component, LiveMenuItem::class).getText()
            check(text == "Go to CUSTOMERS · ID in 3 values") { "Menu item reads '$text'" }
            item.click()
            val (_, customers) = frontTable("CUSTOMERS")
            waitUntil("three customers selected") {
                customers.rowCount() == 3 && withContext(OnDispatcher.EDT) { live(customers).getSelectedRowCount() } == 3
            }
            "'$text' → CUSTOMERS filtered with IN, 3 rows selected"
        }
        step("3.8.5", "Alt+F7 lists referencing rows; Enter opens ORDERS filtered") {
            val (_, customers) = frontTable("CUSTOMERS")
            customers.clickCell(0, column(customers, "ID"))
            val key = tableCellText(customers, 0, column(customers, "ID"))
            val expected = (0 until 20).count { 1001 + it % 12 == key.toInt() }
            keys(KeyEvent.VK_ALT, KeyEvent.VK_F7)
            waitUntil("Rows Referencing popup", 8_000) { anyWindowHas("Rows Referencing CUSTOMERS $key") }
            val listed = anyWindowHas("ORDERS.CUSTOMER_ID")
            captureScreen(directory.resolve("grid-3-8-5-popup.png"), 100)
            pressEnter()
            val (editor, grid) = frontTable("ORDERS")
            ordersEditor = editor; orders = grid
            waitUntil("ORDERS filtered by $key") { orders.rowCount() == expected && ordersEditor.hasSubtext("From CUSTOMERS $key") }
            "popup 'Rows Referencing CUSTOMERS $key' (ORDERS.CUSTOMER_ID entry found: $listed); Enter opened ORDERS with $expected rows"
        }
        step("3.8.6", "A new row's NULL key disables Go to and Find Rows Referencing") {
            val before = orders.rowCount()
            ordersEditor.x { byAccessibleName("Add Row") }.waitFound().click()
            waitUntil("new row") { orders.rowCount() == before + 1 }
            val goTo = findAfterOpeningMenu({ orders.rightClickCell(before, cid) }) {
                requireNotNull(menuItem("Go to CUSTOMERS")) { "No Go to item" }
            }
            val find = requireNotNull(menuItem("Find Rows Referencing")) { "No Find Rows Referencing item" }
            val goToText = cast(goTo.component, LiveMenuItem::class).getText()
            val findLive = cast(find.component, LiveMenuItem::class)
            val summary = "'$goToText' enabled=${goTo.component.isEnabled()}; '${findLive.getText()}' enabled=${find.component.isEnabled()}, tooltip '${findLive.getToolTipText()}'"
            captureScreen(directory.resolve("grid-3-8-6-menu.png"), 100)
            pressEscape()
            revert(ordersEditor)
            check(!goTo.component.isEnabled() && !find.component.isEnabled() && findLive.getToolTipText() != null) { summary }
            summary
        }
        step("3.8.7", "Pending edits in CUSTOMERS block the jump with a banner") {
            val (customersEditor, customers) = openTable("CUSTOMERS")
            val city = column(customers, "CITY")
            replaceCellValue(customers, 0, city, "Testville")
            waitUntil("CUSTOMERS edit staged") { customersEditor.hasSubtext("1 pending change") }
            val (editor, grid) = openTable("ORDERS")
            ordersEditor = editor; orders = grid
            click(cellPoint(orders, 0, cid), KeyEvent.VK_CONTROL)
            frontTable("CUSTOMERS")
            waitUntil("pending-edits banner") { customersEditor.hasSubtext("has pending edits") }
            check(tableCellText(customers, 0, city) == "Testville") { "CUSTOMERS reloaded over the pending edit" }
            revert(customersEditor)
            "banner 'CUSTOMERS has pending edits…' shown, staged value kept"
        }
        // ---------------------------------------------------------------- 3.12 toolbar and keymap commands
        fun commitText(editor: UiComponent) = cast(editor.x { byAccessibleName("Commit") }.waitFound().component, LiveToolbarButton::class).getText()
        fun waitCommit(editor: UiComponent, text: String) = runCatching { waitUntil("Commit reads '$text'", 5_000) { commitText(editor) == text } }
            .onFailure { error("Commit reads '${commitText(editor)}', expected '$text'") }
        fun reopenOrders() { openTable("ORDERS").let { (editor, grid) -> ordersEditor = editor; orders = grid } }
        step("3.12.1", "Alt+Insert, Ctrl+Y and Ctrl+Alt+Z work on the grid; Commit counts the changes") {
            reopenOrders()
            val before = orders.rowCount()
            orders.clickCell(0, total)
            keys(KeyEvent.VK_ALT, KeyEvent.VK_INSERT)
            waitUntil("Alt+Insert added a row", 5_000) { orders.rowCount() == before + 1 }
            revert(ordersEditor)
            waitUntil("ORDERS reloaded") { orders.rowCount() == before }
            orders.clickCell(0, total)
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_Y)
            waitUntil("Ctrl+Y marked the row", 5_000) { ordersEditor.hasSubtext("1 row to delete") }
            waitCommit(ordersEditor, "Commit 1")
            captureScreen(directory.resolve("grid-3-12-1-pending.png"))
            orders.clickCell(0, total)
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_Z)
            waitUntil("Ctrl+Alt+Z reverted the row", 5_000) { !ordersEditor.hasSubtext("to delete") }
            waitCommit(ordersEditor, "Commit")
            "row added, row marked (Commit 1), row reverted (Commit)"
        }
        step("3.12.2", "Ctrl+Enter commits from an open cell editor") {
            val note = column(orders, "NOTE")
            orders.clickCell(0, note)
            keys(KeyEvent.VK_F2)
            waitUntil("cell editing", 3_000) { withContext(OnDispatcher.EDT) { live(orders).isEditing() } }
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_A)
            keys(KeyEvent.VK_K); keys(KeyEvent.VK_E); keys(KeyEvent.VK_Y)
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_ENTER)
            waitUntil("commit finished", 10_000) { ordersEditor.hasSubtext("Changes committed") }
            check(tableCellText(orders, 0, note) == "key") { "cell reads '${tableCellText(orders, 0, note)}'" }
            waitCommit(ordersEditor, "Commit")
            "NOTE committed and reloaded as 'key'"
        }
        step("3.12.3", "In the WHERE field Ctrl+Y and Alt+Insert do not touch the grid") {
            val before = orders.rowCount()
            orders.clickCell(0, total)
            setWhereClause(ordersEditor, "ID > 0")
            filterClauses(ordersEditor).first().click()
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_Y)
            keys(KeyEvent.VK_ALT, KeyEvent.VK_INSERT)
            Thread.sleep(500)
            check(orders.rowCount() == before && !ordersEditor.hasSubtext("to delete")) { "the grid changed: ${orders.rowCount()} rows" }
            pressEscape()
            "$before rows, nothing staged"
        }
        step("3.12.4", "Ctrl+F5 reloads the page") {
            reopenOrders()
            orders.clickCell(0, total)
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_F5)
            waitUntil("reloaded", 8_000) { ordersEditor.hasSubtext(" ms ") && ordersEditor.hasSubtext("Total") }
            "footer shows a new load"
        }
        step("3.12.5", "Refresh, Export and More open their menus") {
            for ((name, item) in listOf("Refresh" to "Every 10 Seconds", "Export" to "All persisted rows (current filter)", "More" to "Truncate Table…")) {
                ordersEditor.x { byAccessibleName(name) }.waitFound().click()
                menuListWith(item)
                captureScreen(directory.resolve("grid-3-12-5-${name.lowercase()}.png"), 100)
                pressEscape()
                waitUntil("$name menu closed", 5_000) { menuLists().none { it.hasSubtext(item) } }
            }
            "three menus opened"
        }
        step("3.12.6", "The cell menu and Commit's tooltip show the keymap's shortcuts") {
            findAfterOpeningMenu({ orders.rightClickCell(0, total) }) { requireNotNull(menuItem("Delete Row")) { "No Delete Row" } }
            captureScreen(directory.resolve("grid-3-12-6-menu.png"), 100)
            pressEscape()
            orders.clickCell(0, total)
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_Y)
            waitCommit(ordersEditor, "Commit 1")
            val commit = ordersEditor.x { byAccessibleName("Commit") }.waitFound().component
            val at = commit.getLocationOnScreen()
            robot.mouseMove(at.x + commit.width / 2, at.y + commit.height / 2)
            robot.mouseMove(at.x + commit.width / 2 + 2, at.y + commit.height / 2)
            Thread.sleep(1_800)
            captureScreen(directory.resolve("grid-3-12-6-tooltip.png"), 100)
            revert(ordersEditor)
            "see the menu and tooltip screenshots"
        }
        step("3.12.4b", "Ctrl+Alt+Down and Ctrl+Alt+Up load the next and previous pages") {
            // Committed behind the editor's back, so the table spans two pages of 100.
            java.sql.DriverManager.getConnection(jdbcUrl, "SA", "").use { conn ->
                conn.createStatement().use { statement ->
                    repeat(100) { statement.execute("INSERT INTO ORDERS VALUES (${6001 + it}, 1001, 1.00, 'extra', 1)") }
                }
            }
            reopenOrders()
            val id = column(orders, "ID")
            fun firstId() = tableCellText(orders, 0, id)
            orders.clickCell(0, total)
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_F5)
            waitUntil("a full first page", 8_000) { orders.rowCount() == 100 && firstId() == "5001" }
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_DOWN)
            waitUntil("the second page", 8_000) { orders.rowCount() == 20 && firstId() == "6081" }
            captureScreen(directory.resolve("grid-3-12-4-page-2.png"))
            orders.clickCell(0, total)
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_UP)
            waitUntil("the first page again", 8_000) { orders.rowCount() == 100 && firstId() == "5001" }
            "page 2 started at 6081, page 1 at 5001"
        }
        val keymaps = utility(LiveKeymapManager::class).getInstanceEx()
        val originalKeymap = keymaps.getActiveKeymap()
        step("3.12.7", "Commit follows a shortcut changed in the keymap", cleanup = {
            withContext(OnDispatcher.EDT) { keymaps.setActiveKeymap(originalKeymap) }
            revert(ordersEditor)
        }) {
            // A derived keymap that is never registered, so the test profile does not keep it.
            withContext(OnDispatcher.EDT) {
                val keymap = originalKeymap.deriveKeymap("Lattice rebound")
                keymap.removeAllActionShortcuts(COMMIT_ACTION)
                keymap.addShortcut(COMMIT_ACTION, utility(LiveKeyboardShortcut::class).fromString("control alt shift J"))
                keymaps.setActiveKeymap(keymap)
            }
            orders.clickCell(0, total)
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_Y)
            waitCommit(ordersEditor, "Commit 1")
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_ENTER)
            Thread.sleep(1_500)
            check(frame.xx(DialogUiComponent::class.java) { byTitle("Commit changes") }.list().isEmpty() && commitText(ordersEditor) == "Commit 1") {
                "Ctrl+Enter still commits"
            }
            val commit = ordersEditor.x { byAccessibleName("Commit") }.waitFound().component
            val at = commit.getLocationOnScreen()
            robot.mouseMove(at.x + commit.width / 2, at.y + commit.height / 2)
            robot.mouseMove(at.x + commit.width / 2 + 2, at.y + commit.height / 2)
            Thread.sleep(1_800)
            captureScreen(directory.resolve("grid-3-12-7-tooltip.png"), 100)
            orders.clickCell(0, total)
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_SHIFT, KeyEvent.VK_J)
            val confirm = frame.x(DialogUiComponent::class.java) { byTitle("Commit changes") }.waitFound(10.seconds)
            confirm.pressButton("Delete 1 row")
            waitUntil("the rebound key committed", 10_000) { ordersEditor.hasSubtext("Changes committed") }
            "Ctrl+Enter left the change pending; Ctrl+Alt+Shift+J committed it"
        }
        results += "NOT RUN 3.8.8 Alternate keymap: the harness runs the default keymap only"

        Files.writeString(directory.resolve("grid-navigation-results.txt"), buildString {
            appendLine("Focused real-IDE run: FK navigation (3.8), selection aggregates (3.9), toolbar and keymap (3.12)")
            appendLine("IDE: ${System.getProperty("ui.ide.version")} (${System.getProperty("ui.ide.build")}); theme ${System.getProperty("ui.theme.id")}; UI scale ${System.getProperty("ui.scale", "1.0")}")
            appendLine("OS: ${System.getProperty("os.name")} ${System.getProperty("os.version")}; display ${displayBounds.width}x${displayBounds.height}")
            results.forEach(::appendLine)
        })
        val failed = results.filter { it.startsWith("FAIL") }
        check(failed.isEmpty()) { "${failed.size} grid navigation steps failed:\n" + failed.joinToString("\n") }
    }

    private fun seedColumnLayoutFixture(jdbcUrl: String) {
        java.sql.DriverManager.getConnection(jdbcUrl, "SA", "").use { conn ->
            conn.createStatement().use { statement ->
                statement.execute("CREATE TABLE CUSTOMERS (ID INT PRIMARY KEY, NAME VARCHAR(60) NOT NULL, EMAIL VARCHAR(120), PHONE VARCHAR(30), " +
                    "CITY VARCHAR(40), COUNTRY VARCHAR(40), STATUS VARCHAR(20), CREDIT DECIMAL(12,2), JOINED DATE, SEGMENT VARCHAR(30), " +
                    "REFERRER VARCHAR(60), ADDRESS VARCHAR(120), POSTCODE VARCHAR(12), REGION VARCHAR(40), TIMEZONE VARCHAR(40), " +
                    "WEBSITE VARCHAR(120), MANAGER VARCHAR(60), NOTES VARCHAR(400), AVATAR VARBINARY(64))")
            }
            val names = listOf("Amelia Brooks", "Liam Chen", "Sofia Patel", "Noah Williams", "Olivia Reyes", "Ethan Kim",
                "Isabella Rossi", "Lucas Martin", "Mia Thompson", "Aiden Davis", "Charlotte Wilson", "Leo Garcia")
            conn.prepareStatement("INSERT INTO CUSTOMERS VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)").use { insert ->
                names.forEachIndexed { index, name ->
                    val first = name.substringBefore(' ').lowercase()
                    insert.setInt(1, 1001 + index)
                    insert.setString(2, name)
                    insert.setString(3, "$first.${name.substringAfter(' ').lowercase()}@example.com")
                    insert.setString(4, "+351 21 555 ${(1200 + index * 37).toString().padStart(4, '0')}")
                    insert.setString(5, listOf("Lisbon", "Oslo", "Pune", "Quito")[index % 4])
                    insert.setString(6, listOf("Portugal", "Norway", "India", "Ecuador")[index % 4])
                    insert.setString(7, listOf("active", "trial", "paused")[index % 3])
                    insert.setBigDecimal(8, java.math.BigDecimal("${(index + 1) * 125}.50"))
                    insert.setDate(9, java.sql.Date.valueOf("2026-${(index + 1).toString().padStart(2, '0')}-15"))
                    insert.setString(10, listOf("Retail", "Wholesale", "Partner")[index % 3])
                    insert.setString(11, if (index % 4 == 0) null else "Referred by ${names[(index + 5) % names.size]}")
                    insert.setString(12, "${100 + index * 7} Harbour Street, Building ${index + 2}, Floor ${index % 5 + 1}")
                    insert.setString(13, "${1000 + index * 91}-${100 + index}")
                    insert.setString(14, listOf("Lisboa", "Oslo", "Maharashtra", "Pichincha")[index % 4])
                    insert.setString(15, listOf("Europe/Lisbon", "Europe/Oslo", "Asia/Kolkata", "America/Guayaquil")[index % 4])
                    insert.setString(16, "https://www.example.com/customers/$first-${1001 + index}")
                    insert.setString(17, names[(index + 3) % names.size])
                    // Only NOTES holds "zebracode", so a find with NOTES hidden must match nothing (3.10 #11).
                    insert.setString(18, "Prefers email contact; renewal reviewed in spring" + if (index == 2) " · zebracode" else "")
                    insert.setBytes(19, ByteArray(16) { (it * 7 + index).toByte() })
                    insert.addBatch()
                }
                insert.executeBatch()
            }
        }
    }

    /** T1.11 fixture: a JSON domain column, a text column holding JSON, image and gzip BLOBs, multi-line and oversized CLOBs. */
    private fun seedValueEditorFixture(jdbcUrl: String) {
        java.sql.DriverManager.getConnection(jdbcUrl, "SA", "").use { conn ->
            conn.createStatement().use { statement ->
                // HSQLDB reports the domain as PUBLIC.JSON, which the Cell tab treats as a JSON column (3.11 #2).
                statement.execute("CREATE DOMAIN JSON AS VARCHAR(4000)")
                statement.execute("CREATE TABLE CUSTOMERS (ID INT PRIMARY KEY, NAME VARCHAR(60) NOT NULL, PREFERENCES JSON, " +
                    "SETTINGS VARCHAR(2000), AVATAR BLOB, ATTACHMENT BLOB, NOTES CLOB, HISTORY CLOB)")
            }
            val names = listOf("Amelia Brooks", "Liam Chen", "Sofia Patel", "Noah Williams", "Olivia Reyes", "Ethan Kim")
            conn.prepareStatement("INSERT INTO CUSTOMERS VALUES (?, ?, ?, ?, ?, ?, ?, ?)").use { insert ->
                names.forEachIndexed { index, name ->
                    insert.setInt(1, 1001 + index)
                    insert.setString(2, name)
                    insert.setString(3, VALUE_PREFERENCES.replace("en-GB", listOf("en-GB", "es-MX", "pt-PT")[index % 3]))
                    insert.setString(4, if (index == 0) VALUE_SETTINGS else null)
                    if (index % 2 == 0) insert.setBytes(5, valueAvatar(index)) else insert.setNull(5, java.sql.Types.BLOB)
                    if (index == 0) insert.setBytes(6, valueAttachment()) else insert.setNull(6, java.sql.Types.BLOB)
                    insert.setString(7, if (index == 0) valueNotes() else null)
                    insert.setString(8, if (index == 0) valueHistory() else null)
                    insert.addBatch()
                }
                insert.executeBatch()
            }
        }
    }

    private fun valueAvatar(seed: Int): ByteArray {
        val image = BufferedImage(96, 96, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        g.paint = java.awt.GradientPaint(0f, 0f, java.awt.Color(0xF0, 0x8A, 0x4B), 96f, 96f, java.awt.Color(0xB8 - seed * 10, 0x3C, 0x8C))
        g.fillOval(4, 4, 88, 88)
        g.dispose()
        return java.io.ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    private fun valueAttachment(): ByteArray = java.io.ByteArrayOutputStream().also { out ->
        java.util.zip.GZIPOutputStream(out).use { it.write(valueNotes().toByteArray()) }
    }.toByteArray()

    private fun valueNotes() = (1..40).joinToString("\n") { "2026-${(it % 12 + 1).toString().padStart(2, '0')}-14 10:22  Note $it: follow-up none needed." }

    /** Over the 1 Mi character load limit, so the Cell tab shows a read-only preview (3.11 #5). */
    private fun valueHistory() = buildString {
        var i = 0
        while (length < 1_200_000) appendLine("{\"event\": \"page_view\", \"at\": \"2026-11-10T00:${(i % 60).toString().padStart(2, '0')}:00Z\", \"n\": ${i++}}")
    }

    /**
     * Focused T1.11 run (`ui.valueEditors.only`): drives the Cell tab's views, JSON validation, Format and the file
     * actions with real key and mouse events, following docs/testing/TABLE_EDITOR_TESTING.md 3.11. Each step is recorded
     * as PASS, FAIL or NOT RUN with a screenshot in value-editors-results.txt.
     */
    private inner class ValueEditorRun(private val driver: Driver, private val frame: IdeaFrameUI, private val tree: JTreeUiComponent,
                                       private val schemaPath: Array<String>, private val directory: Path,
                                       private val projectDirectory: Path, private val jdbcUrl: String,
                                       private val results: MutableList<String>) {
        private val robot = Robot().apply { autoDelay = 30 }
        private val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
        private lateinit var editor: UiComponent
        private lateinit var grid: JTableUiComponent
        private lateinit var details: UiComponent
        private val columns = listOf("ID", "NAME", "PREFERENCES", "SETTINGS", "AVATAR", "ATTACHMENT", "NOTES", "HISTORY")

        private fun step(id: String, title: String, block: () -> String) {
            val outcome = runCatching(block)
            val shot = "values-${id.replace('.', '-')}.png"
            captureScreen(directory.resolve(shot))
            val line = outcome.fold({ "PASS $id $title: $it" }, { "FAIL $id $title: ${it.message?.lineSequence()?.firstOrNull()}" }) + " [$shot]"
            println(line)
            results += line
            // Escape would close the side panel, so a failed step only leaves edit mode.
            if (outcome.isFailure) cancelEdit()
        }

        private fun keys(vararg codes: Int) {
            codes.forEach(robot::keyPress)
            codes.reversed().forEach(robot::keyRelease)
            robot.waitForIdle()
            Thread.sleep(150)
        }

        private fun click(point: Point) {
            robot.mouseMove(point.x, point.y)
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            robot.waitForIdle()
            Thread.sleep(250)
        }

        private fun centre(component: UiComponent): Point = driver.withContext(OnDispatcher.EDT) {
            val at = component.component.getLocationOnScreen()
            Point(at.x + component.component.width / 2, at.y + component.component.height / 2)
        }

        /** The cell's centre on screen, scrolling the grid sideways first when the column is out of view. */
        private fun cell(row: Int, column: String): Point {
            driver.withContext(OnDispatcher.EDT) {
                val table = cast(grid.component, LiveScrollingGrid::class)
                table.scrollRectToVisible(table.getCellRect(row, columns.indexOf(column), false))
            }
            Thread.sleep(200)
            return driver.withContext(OnDispatcher.EDT) {
                val table = cast(grid.component, LiveScrollingGrid::class)
                val rect = table.getCellRect(row, columns.indexOf(column), false)
                val origin = table.getLocationOnScreen()
                Point(origin.x + rect.x + rect.width / 2, origin.y + rect.y + rect.height / 2)
            }
        }

        private fun select(row: Int, column: String) {
            click(cell(row, column))
            if (::details.isInitialized && !details.component.isShowing()) keys(KeyEvent.VK_ALT, KeyEvent.VK_ENTER)
            waitUntil("Cell tab shows $column of row ${row + 1}", 10_000) {
                !::details.isInitialized || details.hasSubtext("Row ${row + 1} · Column ${columns.indexOf(column) + 1}")
            }
        }

        private fun showing(name: String): UiComponent? = details.xx { byAccessibleName(name) }.list().firstOrNull { it.component.isShowing() }

        private fun pane(): UiComponent = requireNotNull(showing("Cell value")) { "the value pane is not showing" }

        private fun paneText(): String = driver.withContext(OnDispatcher.EDT) { cast(pane().component, LiveValuePane::class).getText() }

        private fun toggle(label: String): UiComponent = details.xx { byType(javax.swing.JToggleButton::class.java) }.list()
            .firstOrNull { it.component.isShowing() && driver.cast(it.component, LiveButtonState::class).getText() == label }
            ?: error("no '$label' view toggle")

        private fun selected(label: String) = driver.withContext(OnDispatcher.EDT) { cast(toggle(label).component, LiveButtonState::class).isSelected() }

        private fun foreground(offset: Int): Int = driver.withContext(OnDispatcher.EDT) {
            val attributes = cast(pane().component, LiveValuePane::class).getStyledDocument().getCharacterElement(offset).getAttributes()
            utility(LiveTextStyle::class).getForeground(attributes).getRGB()
        }

        /** The wrapped notices' whole text; painted lines break mid-sentence, so visible-text matching misses them. */
        private fun notices(): List<String> = details.xx { byJavaClass("com.segfault03.ideadb.ui.WrappingLabel") }.list()
            .filter { it.component.isShowing() }.map { driver.cast(it.component, LiveLabel::class).getText() }

        private fun stageEnabled() = requireNotNull(showing("Stage this value; Commit saves it to the database")) { "no Stage change button" }.component.isEnabled()

        private fun beginEdit() {
            click(centre(requireNotNull(showing("Edit selected cell value")) { "no Edit value button" }))
            waitUntil("Cell tab in edit mode", 5_000) { showing("Stage this value; Commit saves it to the database") != null }
        }

        private fun cancelEdit() {
            if (!::details.isInitialized) return
            showing("Cancel")?.let { click(centre(it)) }
        }

        /** Puts the caret after the first ",\n" and deletes that comma with a real Backspace. */
        private fun deleteFirstComma(): Int {
            click(centre(pane()))
            val comma = paneText().indexOf(",\n")
            check(comma > 0) { "no comma at a line end in the draft" }
            driver.withContext(OnDispatcher.EDT) { cast(pane().component, LiveValuePane::class).setCaretPosition(comma + 1) }
            keys(KeyEvent.VK_BACK_SPACE)
            return comma
        }

        private fun dbBytes(column: String, id: Int): ByteArray = java.sql.DriverManager.getConnection(jdbcUrl, "SA", "").use { conn ->
            conn.prepareStatement("SELECT $column FROM CUSTOMERS WHERE ID = ?").use { query ->
                query.setInt(1, id)
                query.executeQuery().use { rs -> check(rs.next()); rs.getBytes(1) }
            }
        }

        private fun dbText(column: String, id: Int): String = java.sql.DriverManager.getConnection(jdbcUrl, "SA", "").use { conn ->
            conn.prepareStatement("SELECT $column FROM CUSTOMERS WHERE ID = ?").use { query ->
                query.setInt(1, id)
                query.executeQuery().use { rs -> check(rs.next()); rs.getString(1) }
            }
        }

        private fun nativePath(path: Path) {
            Thread.sleep(1500) // the common dialog opens outside the IDE's event queue
            pasteNativeFileChooserPath(path.toString())
            Thread.sleep(300)
            acceptNativeFileChooser()
        }

        /** Saves the inspected value through Save to File and returns the file written. */
        private fun saveValue(target: Path, extension: String): Path {
            Files.deleteIfExists(target)
            click(centre(requireNotNull(showing("Save value to file")) { "no Save to File button" }))
            var written = target
            if (windows) nativePath(target)
            else frame.x(DialogUiComponent::class.java) { byTitle("Save Value to File") }.waitFound().also { dialog ->
                written = nameSaveTarget(dialog, target, extension, projectDirectory)
                dialog.pressButton("OK")
            }
            // "Saving … to <file>…" shows while the write runs; only "Saved … to <file>" means it finished.
            waitUntil("${written.fileName} written", 30_000) { editor.hasSubtext("Saved ") && editor.hasSubtext("to ${written.fileName} · ") }
            return written
        }

        private fun loadValue(source: Path) {
            click(centre(requireNotNull(showing("Load value from file")) { "no Load from File button" }))
            if (windows) nativePath(source)
            else frame.x(DialogUiComponent::class.java) { byTitle("Load Value from File") }.waitFound().also { dialog ->
                val field = dialog.xx(JTextFieldUI::class.java) { byType(javax.swing.JTextField::class.java) }.list().first { it.component.isShowing() }
                field.text = source.toString()
                Thread.sleep(1200) // the chooser selects the typed path after a short delay
                dialog.pressButton("OK")
            }
        }

        fun run(displayBounds: Rectangle) {
            driver.withContext(OnDispatcher.EDT) {
                cast(frame.component, Window::class).setBounds(16, 32, displayBounds.width - 32, displayBounds.height - 64)
            }
            expandExplorerPath(tree, schemaPath.joinToString(tree.fixture.separator()))
            val tablePath = schemaPath + "Tables (1)" + "CUSTOMERS"
            waitUntil("CUSTOMERS in the explorer", 30_000) { tree.pathExists(*tablePath) }
            rightClickExplorerPath(tree, tablePath.joinToString(tree.fixture.separator()))
            frame.x { byVisibleText("Open data editor") }.waitFound().click()
            waitUntil("CUSTOMERS editor with 6 rows", 30_000) {
                val found = frame.xx { byJavaClass("com.segfault03.ideadb.ui.TableDataEditorPanel") }.list().firstOrNull { it.component.isShowing() }
                    ?.let { panel -> panel.xx(JTableUiComponent::class.java) { byJavaClass("com.segfault03.ideadb.ui.DatabaseTable") }.list()
                        .firstOrNull { it.component.isShowing() }?.let { panel to it } }
                if (found != null) { editor = found.first; grid = found.second }
                found != null && runCatching { grid.rowCount() == 6 }.getOrDefault(false)
            }
            val files = Files.createDirectories(directory.resolve("value-files"))
            driver.invokeAction("HideAllWindows") // room for the grid beside the side panel

            step("3.11.1", "JSON view: indented and coloured; Text shows the stored text") {
                click(cell(0, "PREFERENCES"))
                keys(KeyEvent.VK_ALT, KeyEvent.VK_ENTER)
                waitUntil("Cell tab open", 10_000) {
                    editor.xx { byJavaClass("com.segfault03.ideadb.ui.CellDetailsPanel") }.list().firstOrNull { it.component.isShowing() }
                        ?.also { details = it } != null
                }
                waitUntil("JSON summary", 10_000) { details.hasSubtext("JSON · ") }
                check(selected("JSON")) { "JSON view not selected first" }
                val text = paneText()
                check(text.startsWith("{\n  \"newsletter\": true,")) { "not indented: ${text.take(40)}" }
                val key = foreground(text.indexOf("\"newsletter\"") + 1)
                val keyword = foreground(text.indexOf("true"))
                val string = foreground(text.indexOf("\"en-GB\"") + 1)
                val number = foreground(text.indexOf("3307"))
                check(setOf(key, keyword, string, number).size == 4) { "key, keyword, string and number share colours: ${listOf(key, keyword, string, number).map(Integer::toHexString)}" }
                click(centre(toggle("Text")))
                waitUntil("Text view shows the stored text", 5_000) { paneText() == dbText("PREFERENCES", 1001) }
                click(centre(toggle("JSON")))
                "indented; key #${Integer.toHexString(key)}, keyword #${Integer.toHexString(keyword)}, string #${Integer.toHexString(string)}, number #${Integer.toHexString(number)}; Text equals the stored value"
            }
            step("3.11.2a", "JSON column: a broken draft is underlined, named and refused") {
                select(0, "PREFERENCES")
                beginEdit()
                deleteFirstComma()
                waitUntil("JSON problem shown", 5_000) { details.hasSubtext("Not valid JSON · line") }
                check(details.hasSubtext("Fix it to stage.")) { "no 'Fix it to stage.'" }
                check(!stageEnabled()) { "Stage change enabled for an invalid JSON column draft" }
                captureScreen(directory.resolve("values-3-11-2a-invalid.png"))
                keys(KeyEvent.VK_COMMA)
                waitUntil("JSON problem cleared", 5_000) { !details.hasSubtext("Not valid JSON") }
                // The restored draft equals the stored value, so change a number to have something to stage.
                driver.withContext(OnDispatcher.EDT) { cast(pane().component, LiveValuePane::class).setCaretPosition(paneText().indexOf("3307") + 4) }
                keys(KeyEvent.VK_1)
                waitUntil("Stage change enabled for the valid edit", 5_000) { stageEnabled() }
                cancelEdit()
                "problem named, Stage change disabled, restored by typing the comma"
            }
            step("3.11.2b", "Text column: a broken JSON draft only warns; Format indents") {
                select(0, "SETTINGS")
                beginEdit()
                deleteFirstComma()
                waitUntil("JSON warning shown", 5_000) { details.hasSubtext("Not valid JSON · line") }
                check(notices().any { "The column stores text, so it can still be staged." in it }) { "no text-column warning in ${notices()}" }
                check(stageEnabled()) { "Stage change disabled for a text column" }
                keys(KeyEvent.VK_COMMA)
                driver.withContext(OnDispatcher.EDT) { cast(pane().component, JTextComponent::class).setText("{\"theme\":\"dark\",\"panels\":[1,2]}") }
                click(centre(requireNotNull(showing("Format")) { "no Format button" }))
                waitUntil("draft formatted", 5_000) { paneText().startsWith("{\n  \"theme\": \"dark\",") }
                cancelEdit()
                "warning shown with Stage change enabled; Format indented the draft"
            }
            step("3.11.3", "Image view, grid label, Hex remembered for the column") {
                val label = tableCellText(grid, 0, columns.indexOf("AVATAR"))
                check(label.startsWith("PNG · ")) { "grid shows '$label'" }
                select(0, "AVATAR")
                waitUntil("image summary", 5_000) { details.hasSubtext("PNG · 96 × 96") }
                check(selected("Image") && showing("Image preview") != null) { "image preview not shown" }
                click(centre(toggle("Hex")))
                waitUntil("hex dump", 5_000) { paneText().startsWith("0000 8950 4E47") }
                select(2, "AVATAR")
                check(selected("Hex")) { "the next image opened in ${if (selected("Image")) "Image" else "another view"}" }
                click(centre(toggle("Image")))
                waitUntil("image preview again", 5_000) { showing("Image preview") != null }
                "grid '$label'; summary PNG · 96 × 96; Hex held for row 3; Image restored"
            }
            step("3.11.4", "Non-image BLOB: Hex rows and Text with dots") {
                select(0, "ATTACHMENT")
                waitUntil("gzip summary", 5_000) { details.hasSubtext("gzip · ") }
                check(selected("Hex")) { "Hex not the first view" }
                val first = paneText().lineSequence().first()
                check(first.startsWith("0000 1F8B 0800")) { "first row '$first'" }
                val perRow = first.split(' ').drop(1).takeWhile { it.length == 4 && it.all { c -> c.isDigit() || c in 'A'..'F' } }.size * 2
                check(perRow == 8 || perRow == 16) { "$perRow bytes a row" }
                click(centre(toggle("Text")))
                waitUntil("binary text", 5_000) { '\u00B7' in paneText() }
                click(centre(toggle("Hex")))
                "$perRow bytes a row at this panel width; Text shows control bytes as dots"
            }
            results += "NOT RUN 3.11.4b Panel resize between 8 and 16 bytes a row: the side panel width is not driven here"
            step("3.11.5a", "Save to File writes the image") {
                select(0, "AVATAR")
                val written = saveValue(files.resolve("CUSTOMERS-AVATAR.png").toAbsolutePath(), "png")
                check(Files.readAllBytes(written).contentEquals(dbBytes("AVATAR", 1001))) { "saved file differs from the database value" }
                "${written.fileName} matches the database (${Files.size(written)} bytes)"
            }
            step("3.11.5b", "Save to File writes the whole truncated CLOB") {
                select(0, "HISTORY")
                waitUntil("truncated notice", 5_000) { details.hasSubtext("Showing the first") }
                val written = saveValue(files.resolve("CUSTOMERS-HISTORY.txt").toAbsolutePath(), "txt")
                val expected = dbText("HISTORY", 1001)
                val saved = Files.readString(written)
                check(saved == expected) { "saved ${saved.length} chars, database holds ${expected.length}" }
                "${written.fileName} holds all ${expected.length} characters"
            }
            step("3.11.6", "Load from File stages a small image and refuses a large file") {
                val small = files.resolve("load-avatar.png").toAbsolutePath().also { Files.write(it, valueAvatar(5)) }
                val large = files.resolve("load-large.bin").toAbsolutePath().also { Files.write(it, ByteArray(2_500_000) { i -> (i * 31).toByte() }) }
                select(1, "AVATAR")
                loadValue(small)
                waitUntil("file staged", 15_000) { editor.hasSubtext("Staged load-avatar.png") }
                waitUntil("staged image previewed", 5_000) { showing("Image preview") != null }
                captureScreen(directory.resolve("values-3-11-6-staged.png"))
                loadValue(large)
                waitUntil("large file refused", 15_000) { editor.hasSubtext("Values up to 2 MB can be loaded from a file.") }
                click(cell(1, "NAME"))
                keys(KeyEvent.VK_CONTROL, KeyEvent.VK_Z)
                "staged ${Files.size(small)} bytes with a preview; ${Files.size(large)} bytes refused; undone"
            }
            results += "NOT RUN 3.11.7 font scale 2.0: the harness scales components, not fonts; dark runs with -Theme ExperimentalDark"
        }
    }

    /** The layout at the end of the first IDE run, checked again after the restart (3.10 #8). */
    private data class ColumnLayoutSnapshot(val table: String, val shown: List<String>, val hidden: Set<String>, val pinned: Int,
                                            val widths: Map<String, Int>)

    /**
     * Focused T1.10 run (`ui.columnLayout.only`): drives column hide, reorder and pin with real key and mouse events,
     * following docs/testing/TABLE_EDITOR_TESTING.md 3.10, then restarts the IDE and checks the saved layout. Each step is
     * recorded as PASS, FAIL or NOT RUN with a screenshot in column-layout-results.txt.
     */
    private inner class ColumnLayoutRun(private val driver: Driver, private val frame: IdeaFrameUI, private val tree: JTreeUiComponent,
                                        private val schemaPath: Array<String>, private val directory: Path,
                                        private val results: MutableList<String>) {
        private val robot = Robot().apply { autoDelay = 30 }
        private val natural = listOf("ID", "NAME", "EMAIL", "PHONE", "CITY", "COUNTRY", "STATUS", "CREDIT", "JOINED", "SEGMENT",
            "REFERRER", "ADDRESS", "POSTCODE", "REGION", "TIMEZONE", "WEBSITE", "MANAGER", "NOTES", "AVATAR")
        private lateinit var editor: UiComponent
        private lateinit var grid: JTableUiComponent

        private fun step(id: String, title: String, block: () -> String) {
            val outcome = runCatching(block)
            val shot = "columns-${id.replace('.', '-')}.png"
            captureScreen(directory.resolve(shot))
            val line = outcome.fold({ "PASS $id $title: $it" }, { "FAIL $id $title: ${it.message?.lineSequence()?.firstOrNull()}" }) + " [$shot]"
            println(line)
            results += line
            if (outcome.isFailure) { robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK); repeat(2) { pressEscape() } }
        }

        private fun keys(vararg codes: Int) {
            codes.forEach(robot::keyPress)
            codes.reversed().forEach(robot::keyRelease)
            robot.waitForIdle()
            Thread.sleep(150)
        }

        private fun type(text: String) = text.forEach { keys(KeyEvent.getExtendedKeyCodeForChar(it.code)) }

        private fun move(point: Point) { robot.mouseMove(point.x, point.y); robot.waitForIdle() }

        private fun click(point: Point, button: Int = InputEvent.BUTTON1_DOWN_MASK) {
            move(point)
            robot.mousePress(button)
            robot.mouseRelease(button)
            robot.waitForIdle()
            Thread.sleep(200)
        }

        /** Presses at {@code from} and moves to {@code to} in small steps, leaving the button held (call {@link #release}). */
        private fun dragTo(from: Point, to: Point) {
            move(from)
            Thread.sleep(150)
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
            val steps = 16
            for (i in 1..steps) {
                robot.mouseMove(from.x + (to.x - from.x) * i / steps, from.y + (to.y - from.y) * i / steps)
                Thread.sleep(25)
            }
            robot.waitForIdle()
            Thread.sleep(250)
        }

        private fun release() {
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            robot.waitForIdle()
            Thread.sleep(300)
        }

        private fun wheel(at: Point, notches: Int) {
            move(at)
            robot.keyPress(KeyEvent.VK_SHIFT)
            robot.mouseWheel(notches)
            robot.keyRelease(KeyEvent.VK_SHIFT)
            robot.waitForIdle()
            Thread.sleep(300)
        }

        private fun table() = driver.cast(grid.component, LiveColumnGrid::class)
        // Plugin classes cannot be reached through a cast UI component (the ref carries no plugin), so the pinned count
        // the run expects is tracked here and checked by hit-testing the scrolled grid (pinnedByHitTest).
        private var knownPinned = 0

        private fun headers(): List<String> = driver.withContext(OnDispatcher.EDT) {
            val columns = table().getColumnModel()
            (0 until columns.getColumnCount()).map { columns.getColumn(it).getHeaderValue() }
        }

        private fun widths(): Map<String, Int> = driver.withContext(OnDispatcher.EDT) {
            val columns = table().getColumnModel()
            (0 until columns.getColumnCount()).associate { columns.getColumn(it).getHeaderValue() to columns.getColumn(it).getWidth() }
        }

        private fun scrollOffset() = driver.withContext(OnDispatcher.EDT) { table().getParent().getViewPosition().x }

        /** Where a cell is on screen in table coordinates: pinned cells sit at the viewport's left edge. */
        private fun visibleRect(row: Int, column: Int): Rectangle = driver.withContext(OnDispatcher.EDT) {
            val rect = table().getCellRect(row, column, false)
            if (column < knownPinned) rect.x += table().getParent().getViewPosition().x
            rect
        }

        private fun pinnedWidth() = driver.withContext(OnDispatcher.EDT) {
            val columns = table().getColumnModel()
            (0 until knownPinned).sumOf { columns.getColumn(it).getWidth() }
        }

        /**
         * The pinned columns as the grid hit-tests them: scrolled sideways, a pinned column still takes the pointer at the
         * viewport's left edge, where an unpinned grid shows a later column. Leaves the grid scrolled to the left edge.
         */
        private fun pinned(): Int {
            if (scrollOffset() < 300) wheel(gridCentre(), 25)
            val offset = scrollOffset()
            val count = driver.withContext(OnDispatcher.EDT) {
                val columns = table().getColumnModel()
                var x = offset
                var pins = 0
                for (column in 0 until columns.getColumnCount()) {
                    val width = columns.getColumn(column).getWidth()
                    check(offset >= width / 2) { "grid scrolled only $offset px, too little to hit-test a $width px column" }
                    if (table().columnAtPoint(Point(x + width / 2, 5)) != column) break
                    pins++
                    x += width
                }
                pins
            }
            scrollHome()
            return count
        }
        private fun column(name: String) = headers().indexOf(name).also { check(it >= 0) { "No column $name in ${headers()}" } }

        private fun cellPoint(row: Int, column: Int): Point {
            val rect = visibleRect(row, column)
            val origin = driver.withContext(OnDispatcher.EDT) { table().getLocationOnScreen() }
            return Point(origin.x + rect.x + rect.width / 2, origin.y + rect.y + rect.height / 2)
        }

        private fun headerPoint(column: Int, dx: Int = 0): Point {
            val rect = visibleRect(0, column)
            return driver.withContext(OnDispatcher.EDT) {
            val header = table().getTableHeader()
            val origin = header.getLocationOnScreen()
            Point(origin.x + rect.x + rect.width / 2 + dx, origin.y + header.getHeight() / 2)
            }
        }

        /** The column's right edge on the header, where a drag resizes it. */
        private fun headerEdge(column: Int): Point {
            val rect = visibleRect(0, column)
            return driver.withContext(OnDispatcher.EDT) {
            val header = table().getTableHeader()
            val origin = header.getLocationOnScreen()
            Point(origin.x + rect.x + rect.width - 1, origin.y + header.getHeight() / 2)
            }
        }

        /** The freeze grip: the pinned edge, halfway down the header. */
        private fun gripPoint(): Point {
            val edge = scrollOffset() + pinnedWidth()
            return driver.withContext(OnDispatcher.EDT) {
                val header = table().getTableHeader()
                val origin = header.getLocationOnScreen()
                Point(origin.x + edge, origin.y + header.getHeight() / 2)
            }
        }

        private fun viewportLeft(): Point {
            val offset = scrollOffset()
            return driver.withContext(OnDispatcher.EDT) { val origin = table().getLocationOnScreen(); Point(origin.x + offset, origin.y) }
        }

        private fun gridCentre(): Point = driver.withContext(OnDispatcher.EDT) {
            val viewport = table().getParent()
            val origin = viewport.getLocationOnScreen()
            Point(origin.x + viewport.getWidth() / 2, origin.y + 40)
        }

        private fun scrollHome() {
            wheel(gridCentre(), -40)
            waitUntil("grid scrolled to the left edge", 5_000) { scrollOffset() == 0 }
        }

        private fun front(rows: Int = 12) {
            waitUntil("table editor in front with $rows rows", 30_000) {
                val found = frame.xx { byJavaClass("com.segfault03.ideadb.ui.TableDataEditorPanel") }.list()
                    .filter { it.component.isShowing() }
                    .firstNotNullOfOrNull { panel ->
                        panel.xx(JTableUiComponent::class.java) { byJavaClass("com.segfault03.ideadb.ui.DatabaseTable") }.list()
                            .firstOrNull { it.component.isShowing() }?.let { panel to it }
                    }
                if (found != null) { editor = found.first; grid = found.second }
                found != null && runCatching { grid.rowCount() == rows }.getOrDefault(false)
            }
        }

        private fun tablesPath(table: String) = schemaPath + "Tables (1)" + table

        private fun openTable(table: String) {
            expandExplorerPath(tree, schemaPath.joinToString(tree.fixture.separator()))
            waitUntil("$table in the explorer", 30_000) { tree.pathExists(*tablesPath(table)) }
            rightClickExplorerPath(tree, tablesPath(table).joinToString(tree.fixture.separator()))
            frame.x { byVisibleText("Open data editor") }.waitFound().click()
            front()
        }

        private fun closeEditor() {
            scrollHome()
            click(cellPoint(0, 0))
            keys(KeyEvent.VK_CONTROL, KeyEvent.VK_F4)
            waitUntil("table editor closed", 10_000) {
                frame.xx { byJavaClass("com.segfault03.ideadb.ui.TableDataEditorPanel") }.list().none { it.component.isShowing() }
            }
        }

        private fun columnsButton(): UiComponent = editor.xx { byAccessibleName("Columns") }.list()
            .first { it.component.isShowing() && runCatching { driver.cast(it.component, LiveNativeButton::class).getPresentation() }.isSuccess }

        /** The Columns button's description, which counts the hidden columns. */
        private fun buttonText() = driver.cast(columnsButton().component, LiveNativeButton::class).getPresentation().getDescription().orEmpty()

        private fun popupList(): UiComponent? = driver.ui.xx { and(byJavaClass("com.intellij.ui.components.JBList"), byAccessibleName("Columns")) }
            .list().firstOrNull { it.component.isShowing() }

        private fun listSize(list: UiComponent) = driver.cast(list.component, LiveChooserList::class).getModel().getSize()

        private fun waitPopup(): UiComponent {
            var list: UiComponent? = null
            waitUntil("Columns popup", 5_000) { popupList().also { list = it } != null }
            return requireNotNull(list)
        }

        private fun openPopup(): UiComponent {
            val button = columnsButton()
            val at = button.component.getLocationOnScreen()
            click(Point(at.x + button.component.width / 2, at.y + button.component.height / 2))
            return waitPopup()
        }

        private fun closePopup() {
            pressEscape()
            waitUntil("Columns popup closed", 5_000) { popupList() == null }
        }

        private fun menuItem(text: String) = driver.ui.xx { byType(javax.swing.JMenuItem::class.java) }.list()
            .firstOrNull { it.component.isShowing() && driver.cast(it.component, LiveMenuItem::class).getText() == text }

        private fun headerMenu(column: Int, item: String): UiComponent = findAfterOpeningMenu({ click(headerPoint(column), InputEvent.BUTTON3_DOWN_MASK) }) {
            requireNotNull(menuItem(item)) { "No '$item' in the header menu" }
        }

        private fun snapshot(table: String) = ColumnLayoutSnapshot(table, headers(), natural.toSet() - headers().toSet(), pinned().also { knownPinned = it }, widths())

        private fun matches(expected: ColumnLayoutSnapshot): String {
            val now = snapshot(expected.table)
            check(now.shown == expected.shown) { "order ${now.shown}, expected ${expected.shown}" }
            check(now.pinned == expected.pinned) { "pinned ${now.pinned}, expected ${expected.pinned}" }
            val off = expected.widths.filter { (name, width) -> kotlin.math.abs((now.widths[name] ?: -1) - width) > 2 }
            check(off.isEmpty()) { "widths differ: ${off.keys.associateWith { "${now.widths[it]} not ${expected.widths[it]}" }}" }
            val button = buttonText()
            check(expected.hidden.isEmpty() || button.startsWith("${expected.hidden.size} column")) {
                "layout restored (order, ${now.pinned} pinned, widths) but the button reads '$button' with ${expected.hidden.size} hidden"
            }
            return "button '$button'; order ${now.shown.joinToString(",")}; hidden ${now.hidden.sorted()}; ${now.pinned} pinned; widths within 2 px"
        }

        fun runBeforeRestart(displayBounds: Rectangle): ColumnLayoutSnapshot? {
            // Narrow enough that the grid scrolls sideways.
            driver.withContext(OnDispatcher.EDT) {
                cast(frame.component, Window::class).setBounds(16, 32, displayBounds.width - 32, displayBounds.height - 64)
            }
            openTable("CUSTOMERS")
            check(headers() == natural) { "Unexpected starting columns ${headers()}" }

            step("3.10.1", "Columns popup lists every column; typing narrows; Escape closes") {
                val list = openPopup()
                val all = listSize(list)
                type("at")
                waitUntil("narrowed list", 3_000) { listSize(list) in 1 until all }
                val narrowed = listSize(list)
                captureScreen(directory.resolve("columns-3-10-1-filtered.png"))
                closePopup()
                check(all == natural.size) { "popup listed $all of ${natural.size} columns" }
                "$all columns listed, 'at' narrowed to $narrowed, Escape closed it"
            }
            step("3.10.2", "Space hides NOTES and AVATAR") {
                openPopup()
                type("notes"); keys(KeyEvent.VK_SPACE)
                repeat(5) { keys(KeyEvent.VK_BACK_SPACE) }
                type("avatar"); keys(KeyEvent.VK_SPACE)
                captureScreen(directory.resolve("columns-3-10-2-popup.png"))
                closePopup()
                waitUntil("NOTES and AVATAR hidden", 5_000) { "NOTES" !in headers() && "AVATAR" !in headers() }
                val text = buttonText()
                check(text == "2 columns hidden") { "button reads '$text'" }
                check(editor.hasSubtext("2 hidden")) { "footer does not mention 2 hidden columns" }
                "grid ${headers().size} columns; button '$text'; footer mentions 2 hidden"
            }
            step("3.10.3", "Ctrl+0 on an EMAIL cell hides EMAIL") {
                click(cellPoint(1, column("EMAIL")))
                keys(KeyEvent.VK_CONTROL, KeyEvent.VK_0)
                waitUntil("EMAIL hidden", 5_000) { "EMAIL" !in headers() }
                "EMAIL hidden; button '${buttonText()}'"
            }
            results += "NOT RUN 3.10.3b One column left: Hide Column disabled and Ctrl+0 warning are not driven here (ColumnLayoutTest covers the last-column rule)"
            step("3.10.keys", "Ctrl+F12 on the grid opens the Columns popup") {
                click(cellPoint(1, column("NAME")))
                keys(KeyEvent.VK_CONTROL, KeyEvent.VK_F12)
                waitPopup()
                closePopup()
                "popup opened from the grid"
            }
            step("3.10.7", "Alt+Down in the popup moves CITY; a header resize sets its width") {
                val before = headers()
                openPopup()
                type("city")
                keys(KeyEvent.VK_ALT, KeyEvent.VK_DOWN)
                closePopup()
                val after = headers()
                check(after.indexOf("CITY") == before.indexOf("CITY") + 1) { "CITY at ${after.indexOf("CITY")}, was ${before.indexOf("CITY")}: $after" }
                val width = widths().getValue("CITY")
                val edge = headerEdge(column("CITY"))
                dragTo(edge, Point(edge.x + 60, edge.y))
                release()
                val resized = widths().getValue("CITY")
                check(resized - width in 50..70) { "CITY width $width -> $resized" }
                "CITY moved from ${before.indexOf("CITY")} to ${after.indexOf("CITY")}; width $width -> $resized"
            }
            step("3.10.4", "Pin Column on NAME; it stays put while the grid scrolls; pinned cells click and edit") {
                headerMenu(column("NAME"), "Pin Column").click()
                waitUntil("NAME moved first", 5_000) { headers().first() == "NAME" }
                knownPinned = 1
                wheel(gridCentre(), 6)
                val offset = scrollOffset()
                check(offset > 0) { "Shift+wheel did not scroll the grid sideways" }
                val left = viewportLeft()
                val atEdge = driver.withContext(OnDispatcher.EDT) { table().columnAtPoint(Point(offset + 5, 5)) }
                check(atEdge == 0) { "column at the viewport edge is $atEdge, not NAME" }
                captureScreen(directory.resolve("columns-3-10-4-scrolled.png"))
                click(cellPoint(3, 0))
                val selected = driver.withContext(OnDispatcher.EDT) { table().getSelectedRow() to table().getSelectedColumn() }
                check(selected == 3 to 0) { "click on pinned cell selected $selected" }
                val original = tableCellText(grid, 3, 0)
                keys(KeyEvent.VK_F2)
                waitUntil("pinned cell editing", 3_000) { driver.withContext(OnDispatcher.EDT) { table().isEditing() } }
                // The editor must cover the whole pinned cell and show the value from its start (no scrolled-off text).
                Thread.sleep(400)
                val (editorLeft, editorWidth, textScroll) = driver.withContext(OnDispatcher.EDT) {
                    val field = cast(table().getEditorComponent()!!, LiveEditorField::class)
                    Triple(field.getLocationOnScreen().x, field.getWidth(), field.getScrollOffset())
                }
                val cellWidth = driver.withContext(OnDispatcher.EDT) { table().getColumnModel().getColumn(0).getWidth() }
                captureScreen(directory.resolve("columns-3-10-4-editing.png"))
                keys(KeyEvent.VK_END); type("x"); keys(KeyEvent.VK_ENTER)
                waitUntil("pinned edit staged", 5_000) { tableCellText(grid, 3, 0) == original + "x" }
                check(scrollOffset() == offset) { "editing scrolled the grid from $offset to ${scrollOffset()}" }
                val revert = editor.x { byAccessibleName("Revert All") }.waitFound()
                if (revert.component.isEnabled()) revert.click()
                waitUntil("edit reverted", 5_000) { tableCellText(grid, 3, 0) == original }
                check(editorLeft in left.x - 2..left.x + 40) { "cell editor at x=$editorLeft, pinned area starts at ${left.x} (the edit itself staged and reverted)" }
                check(kotlin.math.abs(editorWidth - cellWidth) <= 2) { "cell editor $editorWidth px wide, pinned cell $cellWidth px (offset $offset)" }
                check(textScroll == 0) { "cell editor text scrolled by $textScroll px: the value's start is hidden" }
                "pinned at offset $offset; editor at x=$editorLeft (pinned area x=${left.x}), $editorWidth px wide (cell $cellWidth px), text scroll $textScroll; '$original' -> '${original}x' staged and reverted"
            }
            step("3.10.5", "Grip drag pins three columns, then dragging to the start unpins all") {
                scrollHome()
                val grip = gripPoint()
                val target = driver.withContext(OnDispatcher.EDT) {
                    val columns = table().getColumnModel()
                    table().getTableHeader().getLocationOnScreen().x + (0 until 3).sumOf { columns.getColumn(it).getWidth() }
                }
                move(Point(grip.x, grip.y))
                Thread.sleep(300)
                captureScreen(directory.resolve("columns-3-10-5-hover.png"))
                dragTo(grip, Point(target, grip.y))
                captureScreen(directory.resolve("columns-3-10-5-drag.png"))
                release()
                knownPinned = 3
                val three = headers().take(3)
                pinned().let { check(it == 3) { "grip drop left $it pinned" } }
                val back = gripPoint()
                val start = driver.withContext(OnDispatcher.EDT) { table().getTableHeader().getLocationOnScreen().x }
                dragTo(back, Point(start + 2, back.y))
                captureScreen(directory.resolve("columns-3-10-5-unpin-drag.png"))
                release()
                knownPinned = 0
                pinned().let { check(it == 0) { "dragging the grip back left $it pinned" } }
                "3 pinned (${three.joinToString(",")}), then 0 after dragging back"
            }
            step("3.10.6", "A scrolling header stops at the first scrolling slot; a pinned header does not drag") {
                headerMenu(column("NAME"), "Pin Column").click()
                waitUntil("NAME first again", 5_000) { headers().first() == "NAME" }
                knownPinned = 1
                pinned().let { check(it == 1) { "Pin Column left $it pinned" } }
                val city = column("CITY")
                val from = headerPoint(city)
                dragTo(from, headerPoint(0, -20))
                release()
                val afterScrolling = headers()
                check(afterScrolling.first() == "NAME" && afterScrolling[1] == "CITY") { "after drop: $afterScrolling" }
                val pinnedFrom = headerPoint(0)
                dragTo(pinnedFrom, Point(pinnedFrom.x + 250, pinnedFrom.y))
                captureScreen(directory.resolve("columns-3-10-6-pinned-drag.png"))
                release()
                val afterPinned = headers()
                check(afterPinned == afterScrolling) { "pinned drag changed the order to $afterPinned" }
                "CITY dropped on the pinned area landed at slot 1; NAME drag left ${afterPinned.take(3)} unchanged"
            }
            step("3.10.10", "Shift+Enter: Record lists shown fields in grid order, then hidden ones") {
                click(cellPoint(2, column("PHONE")))
                keys(KeyEvent.VK_SHIFT, KeyEvent.VK_ENTER)
                val record = editor.x { byJavaClass("com.segfault03.ideadb.ui.RecordPanel") }.waitFound()
                waitUntil("Record shows hidden fields", 5_000) { record.hasSubtext("hidden in grid") }
                val labels = record.xx { byJavaClass("com.intellij.ui.components.JBLabel") }.list()
                    .filter { it.component.isShowing() }
                    .mapNotNull { label -> driver.cast(label.component, LiveReadoutLabel::class).getText()?.takeIf { it in natural }?.let { it to label.component.getLocationOnScreen().y } }
                    .sortedBy { it.second }.map { it.first }
                val expected = headers() + listOf("EMAIL", "NOTES", "AVATAR").sortedBy { natural.indexOf(it) }
                check(labels.take(headers().size) == headers()) { "record order $labels, grid ${headers()}" }
                check(labels.drop(headers().size).toSet() == setOf("EMAIL", "NOTES", "AVATAR")) { "hidden fields last expected, record order $labels" }
                pressEscape()
                "record order ${labels.joinToString(",")} (grid then hidden; expected ${expected.joinToString(",")})"
            }
            step("3.10.11", "Find does not match a value only in a hidden column") {
                click(cellPoint(0, column("NAME")))
                keys(KeyEvent.VK_CONTROL, KeyEvent.VK_F)
                editor.x { byAccessibleName("Find in table") }.waitFound()
                type("zebracode")
                val count = editor.x { byAccessibleName("Find results") }.waitFound()
                waitUntil("find counted", 5_000) { count.hasSubtext("No matches") || count.hasSubtext("match") }
                val text = driver.cast(count.component, LiveReadoutLabel::class).getText()
                editor.x { byVisibleText("Matching rows only") }.waitFound().click()
                Thread.sleep(500)
                val rows = grid.rowCount()
                captureScreen(directory.resolve("columns-3-10-11-matching.png"))
                editor.x { byVisibleText("Matching rows only") }.waitFound().click()
                pressEscape()
                check(text?.contains("No matches") == true) { "find over hidden NOTES reported '$text'" }
                check(rows == 0) { "Matching rows only kept $rows rows" }
                "'$text'; Matching rows only showed $rows rows"
            }
            var before: ColumnLayoutSnapshot? = null
            step("3.10.8a", "Close and reopen the table restores the layout") {
                before = snapshot("CUSTOMERS")
                closeEditor()
                openTable("CUSTOMERS")
                matches(requireNotNull(before))
            }
            var renamed: ColumnLayoutSnapshot? = null
            step("3.10.9", "Renaming the table keeps its layout") {
                val expected = before ?: snapshot("CUSTOMERS")
                closeEditor()
                rightClickExplorerPath(tree, tablesPath("CUSTOMERS").joinToString(tree.fixture.separator()))
                frame.x { byVisibleText("Alter table…") }.waitFound().click()
                val dialog = frame.x(DialogUiComponent::class.java) { byTitle("Edit table: CUSTOMERS") }.waitFound()
                dialog.x { byAccessibleName("Rename table") }.waitFound().click()
                inspectorInput(dialog, "New table name").text = "CLIENTS"
                waitUntil("rename ready", 10_000) { dialog.x { byAccessibleName("Apply table changes") }.waitFound().component.isEnabled() }
                dialog.x { byAccessibleName("Apply table changes") }.waitFound().click()
                frame.waitForNoOpenedDialogs()
                openTable("CLIENTS")
                // Saved first, so the restart check runs even when this step fails.
                renamed = snapshot("CLIENTS")
                matches(expected.copy(table = "CLIENTS"))
            }
            captureScreen(directory.resolve("columns-before-restart.png"))
            return renamed
        }

        fun runAfterRestart(expected: ColumnLayoutSnapshot, displayBounds: Rectangle) {
            driver.withContext(OnDispatcher.EDT) {
                cast(frame.component, Window::class).setBounds(16, 32, displayBounds.width - 32, displayBounds.height - 64)
            }
            step("3.10.8b", "Layout restored after an IDE restart") {
                openTable(expected.table)
                matches(expected)
            }
            step("3.10.12", "Reset Layout restores natural order and widths") {
                openPopup()
                driver.ui.xx { byVisibleText("Reset Layout") }.list().first { it.component.isShowing() }.click()
                Thread.sleep(400)
                if (popupList() != null) closePopup()
                waitUntil("natural layout", 5_000) { headers() == natural }
                knownPinned = 0
                pinned().let { check(it == 0) { "Reset Layout left $it pinned" } }
                val text = buttonText()
                check(text == "Show, hide, order and pin columns") { "button reads '$text'" }
                "${headers().size} columns in table order, nothing pinned, button '$text'"
            }
        }
    }

    private fun captureScreen(path: Path, settleMillis: Long = 350) {
        if (settleMillis > 0) repaintIdeBeforeCapture?.invoke()
        Thread.sleep(settleMillis) // Allow live Swing layout and popup painting to settle.
        val bounds = Rectangle(Toolkit.getDefaultToolkit().screenSize)
        savePng(path, Robot().createScreenCapture(bounds))
    }

    private fun replaceCellValue(table: JTableUiComponent, row: Int, column: Int, value: String) {
        waitUntil("data grid ready for editing") { table.component.isEnabled() }
        table.clickCell(row, column)
        // Drive the real JTable editor on the IDE EDT. Repeated native double clicks
        // and global Ctrl+A are focus-sensitive under virtual desktop window managers.
        // This uses the production editor and its normal conversion/listener lifecycle.
        table.driver.withContext(OnDispatcher.EDT) {
            val liveTable = cast(table.component, LiveTableEditor::class)
            check(liveTable.editCellAt(row, column)) { "Production cell editor did not open at $row,$column" }
            cast(liveTable.getEditorComponent(), JTextComponent::class).setText(value)
            check(liveTable.getCellEditor().stopCellEditing()) { "Production cell editor did not finish at $row,$column" }
        }
    }

    private fun tableCellText(table: JTableUiComponent, row: Int, column: Int): String =
        table.content().values.elementAt(row).values.elementAt(column)

    private fun clickComboArrow(combo: JComboBoxUiComponent) {
        val location = combo.component.getLocationOnScreen()
        val robot = Robot()
        robot.mouseMove(location.x + combo.component.width - 6, location.y + combo.component.height / 2)
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
        robot.waitForIdle()
    }

    private fun selectNextComboPopupRow() {
        val robot = Robot()
        robot.keyPress(KeyEvent.VK_DOWN)
        robot.keyRelease(KeyEvent.VK_DOWN)
        robot.keyPress(KeyEvent.VK_ENTER)
        robot.keyRelease(KeyEvent.VK_ENTER)
        robot.waitForIdle()
    }

    private fun selectComboItemWithKeyboard(combo: JComboBoxUiComponent, label: String) {
        val index = combo.listValues().indexOf(label)
        check(index >= 0) { "Missing combo item '$label': ${combo.listValues()}" }
        // Navigate the real popup and verify its result before using the next card. Home stays in an
        // editable combo's text, so step from the row the popup opens on.
        val live = combo.driver.cast(combo.component, LiveComboSelection::class)
        val robot = Robot()
        // Keys sent before the popup opens are lost and leave the selection short; wait for it, and retry a miss.
        for (attempt in 1..3) {
            val current = live.getSelectedIndex().coerceAtLeast(0)
            if (current == index) break
            clickComboArrow(combo)
            waitUntil("combo popup for '$label'", 5_000) { live.isPopupVisible() }
            val step = if (index >= current) KeyEvent.VK_DOWN else KeyEvent.VK_UP
            repeat(kotlin.math.abs(index - current)) {
                robot.keyPress(step)
                robot.keyRelease(step)
            }
            robot.waitForIdle()
            robot.keyPress(KeyEvent.VK_ENTER)
            robot.keyRelease(KeyEvent.VK_ENTER)
            robot.waitForIdle()
            val deadline = System.nanoTime() + 5_000_000_000
            while (System.nanoTime() < deadline && live.getSelectedIndex() != index) Thread.sleep(100)
            if (live.getSelectedIndex() == index) break
            if (live.isPopupVisible()) pressEscape()
        }
        waitUntil("combo selection '$label'") { live.getSelectedIndex() == index }
        println("Keyboard combo transition verified: $label")
    }

    private fun pressEnter() {
        val robot = Robot()
        robot.keyPress(KeyEvent.VK_ENTER)
        robot.keyRelease(KeyEvent.VK_ENTER)
        robot.waitForIdle()
    }

    private fun pressEscape() {
        val robot = Robot()
        robot.keyPress(KeyEvent.VK_ESCAPE)
        robot.keyRelease(KeyEvent.VK_ESCAPE)
        robot.waitForIdle()
    }

    /**
     * Names the file in the Swing save chooser and returns where it will be written. Older choosers accept a full path
     * as the name. The 2026.3 chooser validates the name as a bare file name, disables OK for a path, and saves into
     * its own folder, which is the project directory.
     */
    private fun nameSaveTarget(dialog: DialogUiComponent, target: Path, extension: String, chooserFolder: Path): Path {
        val field = dialog.xx(JTextFieldUI::class.java) { byType(javax.swing.JTextField::class.java) }
            .list().single { it.text.endsWith(".$extension") }
        field.text = target.toString()
        val ok = dialog.x { byVisibleText("OK") }.waitFound()
        if (runCatching { waitUntil("save chooser accepts the full path", 3_000) { ok.component.isEnabled() } }.isSuccess) return target
        field.text = target.fileName.toString()
        return chooserFolder.resolve(target.fileName)
    }

    /** A right-click right after a grid refresh can be dropped on a slow runner, so reopen the menu before failing. */
    private fun <T> findAfterOpeningMenu(openMenu: () -> Unit, find: () -> T): T {
        var failure: Exception? = null
        repeat(3) {
            openMenu()
            try {
                return find()
            } catch (e: Exception) {
                failure = e
                pressEscape()
            }
        }
        throw failure!!
    }

    private fun pasteNativeFileChooserPath(path: String) {
        val clipboard = Toolkit.getDefaultToolkit().systemClipboard
        val previousContents = runCatching { clipboard.getContents(null) }.getOrNull()
        try {
            clipboard.setContents(StringSelection(path), null)
            val robot = Robot().apply { autoDelay = 60 }
            // Windows' common file dialog exposes no Swing text field to the IDE driver.
            // Focus the File name control, replace its default name, and paste the full path.
            robot.keyPress(KeyEvent.VK_ALT)
            robot.keyPress(KeyEvent.VK_N)
            robot.keyRelease(KeyEvent.VK_N)
            robot.keyRelease(KeyEvent.VK_ALT)
            robot.keyPress(KeyEvent.VK_CONTROL)
            robot.keyPress(KeyEvent.VK_A)
            robot.keyRelease(KeyEvent.VK_A)
            robot.keyRelease(KeyEvent.VK_CONTROL)
            robot.keyPress(KeyEvent.VK_CONTROL)
            robot.keyPress(KeyEvent.VK_V)
            robot.keyRelease(KeyEvent.VK_V)
            robot.keyRelease(KeyEvent.VK_CONTROL)
            robot.waitForIdle()
        } finally {
            previousContents?.let { old -> runCatching { clipboard.setContents(old, null) } }
        }
    }

    private fun acceptNativeFileChooser() {
        val robot = Robot()
        robot.keyPress(KeyEvent.VK_ENTER)
        robot.keyRelease(KeyEvent.VK_ENTER)
        robot.waitForIdle()
    }

    private fun waitUntil(description: String, timeoutMillis: Long = 20_000, condition: () -> Boolean) {
        val deadline = System.nanoTime() + timeoutMillis * 1_000_000
        while (System.nanoTime() < deadline) {
            if (condition()) return
            Thread.sleep(200)
        }
        assertTrue(condition(), "Timed out waiting for $description")
    }
}

private const val SQL_SCRIPT_FILE = "db/seed.sql"
private val SQL_SCRIPT_TEXT = """
-- seed data for the shop schema
CREATE TABLE COUPONS (
  ID INT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  CODE VARCHAR(32) NOT NULL UNIQUE,
  PERCENT_OFF DECIMAL(5,2) NOT NULL
);

INSERT INTO COUPONS (CODE, PERCENT_OFF) VALUES ('WELCOME10', 10.00), ('SPRING25', 25.00);

UPDATE CUSTOMERS SET TIER = 'gold' WHERE LIFETIME_SPEND > 5000;

INSERT INTO ORDERS (CUSTOMER_ID, TOTL, STATUS)
SELECT ID, 0, 'draft' FROM CUSTOMERS WHERE TIER = 'gold';

DELETE FROM ORDERS WHERE STATUS = 'expired';
""".trimStart()

private const val SQL_EDITOR_FILE = "orders.sql"
private val SQL_EDITOR_TEXT = """
    -- Orders awaiting shipment
    SELECT ID, STATUS FROM ORDERS
    WHERE STATUS = :status AND CUSTOMER_ID = :customer;

    UPDATE ORDERS SET STATUS = 'shipped' WHERE ID = 1;

    CREATE TABLE AUDIT_LOG (ID INT);
""".trimIndent() + "\n"

private const val SQL_EDITOR_QUERY = "SELECT ID, STATUS FROM ORDERS\nWHERE STATUS = :status AND CUSTOMER_ID = :customer;"
private const val SQL_EDITOR_QUERY_FORMATTED = "SELECT ID, STATUS\nFROM ORDERS\nWHERE STATUS = :status AND CUSTOMER_ID = :customer;"

private const val SQL_CARDS_FILE = "src/main/java/Orders.java"
private val SQL_CARDS_TEXT = """
    class Orders {
        void ship(java.sql.Connection c) throws Exception {
            c.prepareStatement("SELECT ID, STATUS FROM ORDERS WHERE ID = 2");
            String sql = ${'"'}""
                UPDATE ORDERS
                   SET STATUS = 'shipped'
                 WHERE ID = ?
                ${'"'}"";
            c.prepareStatement(sql);
        }
    }
""".trimIndent() + "\n"

@Remote("java.awt.KeyboardFocusManager")
interface LiveFocusManagers { fun getCurrentKeyboardFocusManager(): LiveFocusManager }
@Remote("java.awt.KeyboardFocusManager")
interface LiveFocusManager { fun getFocusOwner(): LiveAwtComponent? }
@Remote("java.awt.Component")
interface LiveAwtComponent
@Remote("java.awt.Toolkit")
interface LiveToolkits { fun getDefaultToolkit(): LiveToolkit }
@Remote("java.awt.Toolkit")
interface LiveToolkit { fun getSystemEventQueue(): LiveEventQueue }
@Remote("java.awt.EventQueue")
interface LiveEventQueue { fun postEvent(event: LiveKeyEvent) }
@Remote("java.awt.event.KeyEvent")
interface LiveKeyEvent

@Remote("javax.swing.JFrame")
interface LiveFrame {
    fun getRootPane(): LiveSwingComponent
}

@Remote("com.intellij.openapi.wm.IdeFrame")
interface LiveIdeFrame { fun getBalloonLayout(): LiveBalloonLayout? }

@Remote("com.intellij.ui.BalloonLayout")
interface LiveBalloonLayout {
    fun closeAll()
    fun add(balloon: LiveBalloon)
}

@Remote("com.intellij.openapi.ui.popup.JBPopupFactory")
interface LivePopupFactory {
    fun getInstance(): LivePopupFactory
    fun createBalloonBuilder(content: LiveSwingComponent): LiveBalloonBuilder
}

@Remote("com.intellij.openapi.ui.popup.BalloonBuilder")
interface LiveBalloonBuilder {
    fun setAnimationCycle(milliseconds: Int): LiveBalloonBuilder
    fun setHideOnClickOutside(hide: Boolean): LiveBalloonBuilder
    fun setHideOnKeyOutside(hide: Boolean): LiveBalloonBuilder
    fun setHideOnFrameResize(hide: Boolean): LiveBalloonBuilder
    fun setHideOnAction(hide: Boolean): LiveBalloonBuilder
    fun createBalloon(): LiveBalloon
}

@Remote("com.intellij.openapi.ui.popup.Balloon")
interface LiveBalloon {
    fun isDisposed(): Boolean
    fun setBounds(bounds: Rectangle)
}

@Remote("com.intellij.ui.EditorTextField")
interface LiveEditorTextField {
    fun setText(text: String)
}

@Remote("javax.swing.JComponent")
interface LiveSwingComponent {
    fun validate()
    fun setPreferredSize(size: LiveDimension)
    fun setSize(width: Int, height: Int)
    fun getLocationOnScreen(): Point
    fun requestFocusInWindow(): Boolean
    fun isShowing(): Boolean
    fun paintImmediately(x: Int, y: Int, width: Int, height: Int)
    fun isVisible(): Boolean
    fun isOpaque(): Boolean
    fun getVisibleRect(): Rectangle
    fun getPreferredSize(): LiveDimension
    fun getMinimumSize(): LiveDimension
    fun getParent(): com.intellij.driver.sdk.ui.remote.Component
    fun getX(): Int
    fun getClientProperty(key: String): Boolean?
    fun getForeground(): LiveColor
    fun getBackground(): LiveColor
    fun getFont(): LiveFont
    fun getFontMetrics(font: LiveFont): LiveFontMetrics
    fun getBaseline(width: Int, height: Int): Int
    fun getInsets(): LiveInsets
}

@Remote("javax.swing.JTree")
interface LiveTree {
    fun expandRow(row: Int)
    fun getRowCount(): Int
    fun getClientProperty(key: String): LiveSearchMatches?
}

@Remote("java.util.Map")
interface LiveSearchMatches { fun size(): Int }

@Remote("javax.swing.JList")
interface LiveColumnList { fun ensureIndexIsVisible(index: Int) }

@Remote("javax.swing.JList")
interface LiveList { fun getModel(): LiveListModel }
@Remote("javax.swing.ListModel")
interface LiveListModel { fun getSize(): Int }

@Remote("javax.swing.JTextPane")
interface LiveStyledSql {
    fun getText(): String
    fun getStyledDocument(): LiveStyledDocument
}
@Remote("javax.swing.text.StyledDocument")
interface LiveStyledDocument { fun getCharacterElement(offset: Int): LiveStyledElement }
@Remote("javax.swing.text.Element")
interface LiveStyledElement { fun getAttributes(): LiveTextAttributes }
@Remote("javax.swing.text.AttributeSet")
interface LiveTextAttributes
@Remote("javax.swing.text.StyleConstants")
interface LiveTextStyle { fun getForeground(attributes: LiveTextAttributes): LiveColor }
@Remote("javax.swing.UIManager")
interface LiveUiColors { fun getColor(key: String): LiveColor }

@Remote("java.awt.FontMetrics")
interface LiveFontMetrics { fun stringWidth(text: String): Int }

@Remote("java.awt.Insets")
interface LiveInsets

@Remote("com.intellij.util.ui.JBInsets")
interface LiveInsetsMath { fun removeFrom(size: LiveDimension, insets: LiveInsets) }

@Remote("com.intellij.util.ui.JBUI")
interface LiveUiScale { fun scale(value: Float): Float }

@Remote("java.awt.Dimension")
interface LiveDimension {
    fun getWidth(): Double
    fun getHeight(): Double
}

@Remote("java.awt.Color")
interface LiveColor { fun getRGB(): Int }

@Remote("javax.swing.JLabel")
interface LiveLabel {
    fun getIconTextGap(): Int
    fun getText(): String
    fun getIcon(): LiveIcon?
}

@Remote("java.awt.Font")
interface LiveFont { fun isItalic(): Boolean; fun getSize2D(): Float }

@Remote("javax.swing.UIManager")
interface LiveUiFontDefaults { fun getFont(key: String): LiveFont }

@Remote("java.lang.System")
interface LiveJavaSystem { fun getProperty(key: String): String }

@Remote("javax.swing.JTextArea")
interface LiveTextArea {
    fun getText(): String
    fun getCaretPosition(): Int
    fun getLineCount(): Int
    fun getRows(): Int
}

@Remote("javax.swing.table.TableColumnModel")
interface LiveColumnModel {
    fun getColumnCount(): Int
    fun getColumn(index: Int): LiveColumn
}

@Remote("javax.swing.table.TableColumn")
interface LiveColumn {
    fun getHeaderValue(): String
    fun getWidth(): Int
}

@Remote("javax.swing.table.JTableHeader")
interface LiveTableHeader {
    fun getDefaultRenderer(): LiveCellRenderer
    fun getLocationOnScreen(): Point
    fun getVisibleRect(): Rectangle
    fun getHeight(): Int
}

@Remote("javax.swing.table.TableCellRenderer")
interface LiveCellRenderer {
    fun getTableCellRendererComponent(table: LiveTableEditor, value: String, selected: Boolean, focus: Boolean, row: Int, column: Int): LiveSwingComponent
}

@Remote("javax.swing.JButton")
interface LiveToolbarButton {
    fun getUI(): LiveButtonUi
    fun isDefaultButton(): Boolean
    fun getMargin(): LiveInsets
    fun getIconTextGap(): Int
    fun doClick()
    fun isFocusOwner(): Boolean
    fun getModel(): LiveButtonModel
    fun requestFocusInWindow(): Boolean
    fun getText(): String
    fun getToolTipText(): String
    fun getIcon(): LiveIcon?
}

@Remote("com.intellij.openapi.actionSystem.impl.ActionButton")
interface LiveNativeButton { fun getPresentation(): LivePresentation }

@Remote("com.intellij.openapi.actionSystem.Presentation")
interface LivePresentation { fun getDescription(): String? }

@Remote("javax.swing.plaf.ButtonUI")
interface LiveButtonUi { fun getPreferredSize(component: LiveSwingComponent): LiveDimension }

@Remote("javax.swing.JMenuItem")
interface LiveMenuItem {
    fun getText(): String
    fun getToolTipText(): String?
    fun getParent(): LivePopupMenu
}

@Remote("javax.swing.JPopupMenu")
interface LivePopupMenu { fun getInvoker(): LiveMenuItem }

@Remote("javax.swing.ButtonModel")
interface LiveButtonModel {
    fun isPressed(): Boolean
    fun isArmed(): Boolean
    fun isRollover(): Boolean
}

@Remote("javax.swing.Icon")
interface LiveIcon {
    fun getIconWidth(): Int
    fun getIconHeight(): Int
}

@Remote("java.lang.Object")
interface LiveObject { fun getClass(): LiveClass }

@Remote("javax.swing.JComboBox")
interface LiveComboSelection { fun getSelectedIndex(): Int; fun isPopupVisible(): Boolean }

@Remote("java.lang.Class")
interface LiveClass { fun getName(): String }

@Remote("com.intellij.ide.ui.LafManager")
interface LiveLafManager {
    fun getCurrentUIThemeLookAndFeel(): LiveTheme
    fun getInstalledLookAndFeels(): Array<LiveLafInfo>
    fun findLaf(themeId: String): LiveTheme
    fun setCurrentLookAndFeel(theme: LiveTheme, installEditorScheme: Boolean)
    fun updateUI()
}

@Remote("com.intellij.ide.ui.laf.UIThemeLookAndFeelInfo")
interface LiveTheme {
    fun getId(): String
    fun getName(): String
}

@Remote("javax.swing.UIManager\$LookAndFeelInfo")
interface LiveLafInfo {
    fun getName(): String
}

@Remote("javax.swing.JTabbedPane")
interface LiveTabs {
    fun setSelectedIndex(index: Int)
    fun getSelectedIndex(): Int
    fun getTabCount(): Int
    fun getTitleAt(index: Int): String
    fun getBoundsAt(index: Int): Rectangle
}

@Remote("javax.swing.JScrollPane")
interface LiveInspectorScroll {
    fun getViewport(): LiveInspectorViewport
    fun getVerticalScrollBar(): LiveSwingComponent
}

@Remote("javax.swing.JViewport")
interface LiveInspectorViewport {
    fun getView(): LiveSwingComponent
    fun getExtentSize(): LiveDimension
}

@Remote("javax.swing.JTable")
interface LiveTableEditor {
    fun getModel(): LiveTableModel
    fun getRowCount(): Int
    fun getColumnModel(): LiveColumnModel
    fun getTableHeader(): LiveTableHeader
    fun getCellRenderer(row: Int, column: Int): LiveCellRenderer
    fun prepareRenderer(renderer: LiveCellRenderer, row: Int, column: Int): LiveSwingComponent
    fun clearSelection()
    fun isEditing(): Boolean
    fun editCellAt(row: Int, column: Int): Boolean
    fun getEditorComponent(): com.intellij.driver.sdk.ui.remote.Component
    fun getCellEditor(): LiveCellEditor
    fun getCellRect(row: Int, column: Int, includeSpacing: Boolean): Rectangle
    fun getLocationOnScreen(): Point
    fun getSelectedRowCount(): Int
    fun getSelectedRow(): Int
    fun getSelectedColumnCount(): Int
    fun getCursor(): LiveCursor
}

private const val COMMIT_ACTION = "com.segfault03.lattice.table.commit"

@Remote("com.intellij.openapi.keymap.ex.KeymapManagerEx")
interface LiveKeymapManager {
    fun getInstanceEx(): LiveKeymapManager
    fun getActiveKeymap(): LiveKeymap
    fun setActiveKeymap(keymap: LiveKeymap)
}

@Remote("com.intellij.openapi.keymap.Keymap")
interface LiveKeymap {
    fun deriveKeymap(name: String): LiveKeymap
    fun removeAllActionShortcuts(actionId: String)
    fun addShortcut(actionId: String, shortcut: LiveKeyboardShortcut)
}

@Remote("com.intellij.openapi.actionSystem.KeyboardShortcut")
interface LiveKeyboardShortcut { fun fromString(text: String): LiveKeyboardShortcut }

@Remote("com.intellij.openapi.ide.CopyPasteManager")
interface LiveCopyPasteManager {
    fun getInstance(): LiveCopyPasteManager
    fun getContents(): LiveTransferable?
}

@Remote("java.awt.datatransfer.Transferable")
interface LiveTransferable {
    fun getTransferDataFlavors(): Array<LiveFlavor>
    fun getTransferData(flavor: LiveFlavor): String?
}

@Remote("java.awt.datatransfer.DataFlavor")
interface LiveFlavor { fun getRepresentationClass(): LiveClass }

@Remote("java.awt.Cursor")
interface LiveCursor { fun getType(): Int }

@Remote("javax.swing.JLabel")
interface LiveReadoutLabel {
    fun getText(): String?
    fun getPreferredSize(): LiveDimension
    fun getVisibleRect(): Rectangle
}

@Remote("javax.swing.JList")
interface LiveChooserList {
    fun getSelectedIndex(): Int
    fun getModel(): LiveListModel
}

@Remote("javax.swing.table.TableCellEditor")
interface LiveCellEditor {
    fun stopCellEditing(): Boolean
}

@Remote("javax.swing.table.TableModel")
interface LiveTableModel {
    fun getColumnCount(): Int
    fun getColumnName(column: Int): String
}

@Remote("javax.swing.JToggleButton")
interface LiveSourceChoice {
    fun getIcon(): LiveIcon?
    fun isSelected(): Boolean
}

@Remote("javax.swing.JTextPane")
interface LiveValuePane {
    fun getText(): String
    fun setCaretPosition(position: Int)
    fun getStyledDocument(): LiveStyledDocument
}

@Remote("javax.swing.JTable")
interface LiveScrollingGrid {
    fun getCellRect(row: Int, column: Int, includeSpacing: Boolean): Rectangle
    fun scrollRectToVisible(rect: Rectangle)
    fun getLocationOnScreen(): Point
}

@Remote("javax.swing.AbstractButton")
interface LiveButtonState { fun getText(): String; fun isSelected(): Boolean }

@Remote("javax.swing.text.JTextComponent")
interface LiveTextComponent { fun getText(): String; fun getCaretPosition(): Int }

@Remote("javax.swing.JTable")
interface LiveColumnGrid {
    fun getColumnModel(): LiveColumnModel
    fun getTableHeader(): LiveTableHeader
    fun getLocationOnScreen(): Point
    fun getParent(): LiveGridViewport
    fun columnAtPoint(point: Point): Int
    fun getSelectedRow(): Int
    fun getSelectedColumn(): Int
    fun isEditing(): Boolean
    fun getEditorComponent(): com.intellij.driver.sdk.ui.remote.Component?
    fun getCellRect(row: Int, column: Int, includeSpacing: Boolean): Rectangle
}

@Remote("javax.swing.JViewport")
interface LiveGridViewport {
    fun getLocationOnScreen(): Point
    fun getWidth(): Int
    fun getViewPosition(): Point
}

@Remote("javax.swing.JTextField")
interface LiveEditorField {
    fun getLocationOnScreen(): Point
    fun getWidth(): Int
    fun getScrollOffset(): Int
}

/** Compact JSON as an application stores it: a key, keywords, strings, nested objects and a number (3.11 #1). */
private const val VALUE_PREFERENCES = "{\"newsletter\":true,\"locale\":\"en-GB\",\"theme\":\"light\",\"notifications\":{\"email\":true," +
    "\"sms\":false,\"push\":{\"orders\":true,\"marketing\":false}},\"shipping\":{\"default_address_id\":3307," +
    "\"instructions\":\"Leave with the concierge\"},\"tags\":[\"wholesale\",\"early-access\"],\"referrer\":null}"
private const val VALUE_SETTINGS = "{\"layout\":\"compact\",\"columns\":[\"name\",\"email\",\"status\"],\"page_size\":100}"
