package com.segfault03.ideadb.sql.run;

import com.segfault03.ideadb.sql.dialect.SqlDialects;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SqlConsoleTextTest {
    private static List<String> statements(SqlConsoleText text) { return text.statements().stream().map(text::text).toList(); }

    @Test void theCaretTakesTheStatementAroundItElseTheOneBeforeElseTheFirst() {
        String sql = "-- intro\nselect 1;\n\nselect 2;\n-- end";
        var text = SqlConsoleText.of(sql, SqlDialects.H2);
        assertEquals("select 1", text.text(text.at(0)));
        assertEquals("select 1", text.text(text.at(sql.indexOf("select 2") - 1)));
        assertEquals("select 2", text.text(text.at(sql.indexOf("select 2"))));
        assertEquals("select 2", text.text(text.at(sql.length())));
        assertNull(SqlConsoleText.of("-- nothing", SqlDialects.H2).at(3));
    }

    @Test void aRoutineBodyStaysInOnePieceWithoutADelimiterLine() {
        String routine = """
                create procedure p(in a int)
                begin
                  declare b int;
                  if a > 1 then set b = case a when 2 then 1 else 0 end; end if;
                  while b > 0 do begin set b = b - 1; end; end while;
                  case a when 1 then select 1; else select 2; end case;
                end""";
        assertEquals(List.of(routine, "call p(1)"), statements(SqlConsoleText.of(routine + ";\ncall p(1);", SqlDialects.MYSQL)));
    }

    @Test void aTransactionAndAPlainCreateAreNotRoutines() {
        assertEquals(List.of("begin", "update t set a = 1", "end"), statements(SqlConsoleText.of("begin; update t set a = 1; end;", SqlDialects.POSTGRESQL)));
        assertEquals(List.of("create view v as select case a when 1 then 2 end b from t", "select 1"),
                statements(SqlConsoleText.of("create view v as select case a when 1 then 2 end b from t; select 1", SqlDialects.H2)));
    }
}
