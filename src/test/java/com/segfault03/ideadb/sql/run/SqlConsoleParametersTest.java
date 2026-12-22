package com.segfault03.ideadb.sql.run;

import com.segfault03.ideadb.model.ConnectionConfig;
import com.segfault03.ideadb.model.DatabaseType;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SqlConsoleParametersTest {
    @BeforeAll static void enableSvgIcons() {
        com.intellij.ui.IconManager.Companion.activate(new com.intellij.ui.icons.CoreIconManager());
        com.intellij.openapi.util.IconLoader.activate();
    }

    private static SqlConsoleParameters of(String sql, DatabaseType type) {
        ConnectionConfig config = new ConnectionConfig();
        config.setType(type);
        return SqlConsoleParameters.of(sql, config);
    }

    private static SqlParameterValue raw(String text) { return new SqlParameterValue(SqlParameterValue.Type.RAW, text); }

    @Test void theCardShowsOnlyStatementsWithParametersAndTheWholeTextIsFilled() {
        var parameters = of("-- setup\nselect 1;\nselect * from a where x = ?;\nselect 2;\nselect * from b where y = ?;", DatabaseType.MYSQL);
        var values = Map.of("1", raw("10"), "2", raw("'b'"));
        // Each field stands in the text as one character.
        assertEquals("select * from a where x =  ;\nselect * from b where y =  ", parameters.form(values).paneTextForTests().replace("\r\n", "\n"));
        assertEquals("select * from a where x = 10;\nselect * from b where y = 'b'", parameters.form(values).renderedSql());
        assertEquals("-- setup\nselect 1;\nselect * from a where x = 10;\nselect 2;\nselect * from b where y = 'b';", parameters.render(values));
    }

    @Test void stylesMayDifferBetweenStatementsButNotWithinOne() {
        assertNull(of("select ?; select :name", DatabaseType.MYSQL).error());
        assertEquals(SqlParameters.MIXED_STYLES, of("select ?, :name", DatabaseType.MYSQL).error());
    }

    @Test void postgresTellsPlaceholdersFromJsonOperators() {
        String sql = "select a::jsonb ? 'k', b ?| array['x'], c @? '$.a' from t where id = ? and d ? ? and e in (?, ?) limit ?";
        assertEquals(List.of("1", "2", "3", "4", "5"), SqlParameters.ofConsole(sql, SqlDialects.POSTGRESQL).keys());
        assertEquals(List.of(), SqlParameters.of(sql, SqlDialects.POSTGRESQL, false).keys());
        assertTrue(of("select x::int, data ? 'k' from t", DatabaseType.POSTGRESQL).isEmpty());
    }
}
