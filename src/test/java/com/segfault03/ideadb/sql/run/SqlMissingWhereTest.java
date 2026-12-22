package com.segfault03.ideadb.sql.run;

import com.segfault03.ideadb.sql.dialect.SqlDialectProfile;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SqlMissingWhereTest {
    private static List<String> found(String sql, SqlDialectProfile profile) {
        return SqlMissingWhere.find(sql, profile).stream().map(f -> (f.delete() ? "DELETE " : "UPDATE ") + f.table()).toList();
    }

    @Test void statementsThatCannotReachEveryRowPass() {
        for (String sql : List.of(
                "update t set a = 1 where id = 2",
                "delete from t where true",
                "select * from t for update",
                "insert into t (id) values (1) on conflict (id) do update set a = 2",
                "merge into t using s on t.id = s.id when matched then update set a = 1 when not matched by source then delete",
                "create table c (id int references t (id) on delete cascade on update cascade)",
                "select 'delete from t' -- delete from t",
                "explain delete from t",
                "with d as (select 1) select * from d for update",
                "create function f() returns trigger as $$ begin delete from t; end $$ language plpgsql"))
            assertEquals(List.of(), found(sql, SqlDialects.POSTGRESQL), sql);
    }

    @Test void theWhereMustBelongToTheStatementItself() {
        assertEquals(List.of("UPDATE t"), found("update t set a = (select max(b) from s where s.id = 1)", SqlDialects.POSTGRESQL));
        assertEquals(List.of("DELETE log"), found("with gone as (delete from log returning *) select * from gone where id = 1", SqlDialects.POSTGRESQL));
        assertEquals(List.of("DELETE shop.t"), found("with d as (select 1 where true) delete from only shop.\"t\" returning id", SqlDialects.POSTGRESQL));
        assertEquals(List.of("DELETE t"), found("explain (analyze, buffers) delete from t", SqlDialects.POSTGRESQL));
    }

    @Test void mysqlFormsAndRowLimits() {
        assertEquals(List.of("UPDATE a b"), found("update low_priority ignore `a b` set x = 1", SqlDialects.MYSQL));
        assertEquals(List.of(), found("delete from t order by id limit 10", SqlDialects.MYSQL));
        assertEquals(List.of(), found("insert into t values (1) on duplicate key update a = 2", SqlDialects.MYSQL));
        // A routine's own statements do not run when it is created.
        assertEquals(List.of(), found("create procedure p() begin delete from t; update t set a = 1; end", SqlDialects.MYSQL));
    }

    @Test void theMessageNamesTheTableAndTheLineInTheConsole() {
        String one = "update customers set status = 'x'";
        assertEquals("This UPDATE has no WHERE and can change every row in customers",
                SqlMissingWhere.message(SqlMissingWhere.find(one, SqlDialects.MYSQL), one, 1, false));
        String script = "select 1;\ndelete from orders;\nupdate customers set a = 1";
        var findings = SqlMissingWhere.find(script, SqlDialects.MYSQL);
        assertEquals("2 statements have no WHERE and can reach every row: DELETE orders (line 6), UPDATE customers (line 7)",
                SqlMissingWhere.message(findings, script, 5, true));
        assertEquals("This DELETE on line 6 has no WHERE and can delete every row in orders",
                SqlMissingWhere.message(findings.subList(0, 1), script, 5, true));
    }
}
