package com.segfault03.ideadb.sql.run;

import com.segfault03.ideadb.sql.dialect.SqlDialects;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SqlResultNameTest {
    private static List<String> names(String sql) {
        var text = SqlConsoleText.of(sql, SqlDialects.H2);
        return SqlResultName.of(text, text.statements(), SqlDialects.H2);
    }

    @Test void theCommentRightAboveNamesTheResult() {
        assertEquals(List.of("Who owes us money"), names("-- shop\n\n-- Who owes us money\n-- without closed ones\nselect * from customers"));
        assertEquals(List.of("By status"), names("/*\n * By status\n */\nselect * from customers"));
        // The console's introduction is followed by a blank line; a comment behind a statement is about that one.
        assertEquals(List.of("customers", "orders"), names("-- Write your query\n\nselect * from customers; -- all of them\nselect * from orders"));
    }

    @Test void otherwiseItsTableAndWhatItDoes() {
        assertEquals(List.of("customers", "customers 2", "Update customers", "Delete orders", "Insert orders", "Result"),
                names("select * from shop.customers; select 1 from \"customers\"; update customers set a = 1; delete from orders; insert into orders values (1); select 1"));
        assertEquals(List.of("orders"), names("with recent as (select * from orders) select * from recent"));
        assertEquals(List.of("Create table t", "Set schema other"), names("create table t (a int); set schema other"));
    }
}
