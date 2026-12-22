package com.segfault03.ideadb.sql.format;

import com.segfault03.ideadb.sql.dialect.SqlDialectProfile;
import com.segfault03.ideadb.sql.dialect.SqlDialects;
import com.segfault03.ideadb.sql.format.SqlFormatOptions.KeywordCase;
import com.segfault03.ideadb.sql.format.SqlFormatOptions.Layout;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SqlFormatterTest {
    private static final SqlFormatOptions CLAUSES = new SqlFormatOptions(Layout.CLAUSES, KeywordCase.UPPER, 4, false, 80, true, "", false);
    private static final SqlFormatOptions KEEP = new SqlFormatOptions(Layout.KEEP_LINES, KeywordCase.UPPER, 4, false, 80, true, "", false);

    /** Formats, and checks that formatting the result again changes nothing. */
    private static String format(String sql, SqlDialectProfile profile, SqlFormatOptions options) {
        String once = SqlFormatter.apply(sql, SqlFormatter.format(sql, profile, options).edits());
        assertEquals(once, SqlFormatter.apply(once, SqlFormatter.format(once, profile, options).edits()), "a second pass changes nothing");
        return once;
    }

    private static void laidOut(String expected, String sql) { assertEquals(expected, format(sql, SqlDialects.POSTGRESQL, CLAUSES)); }

    @Test void aLongQueryOpensClauseByClause() {
        laidOut("""
                -- best customers
                WITH recent AS (
                    SELECT customer_id, sum(total) AS spent
                    FROM orders
                    WHERE placed_at >= DATE '2026-10-01'
                        AND status NOT IN ('cancelled', 'refunded')
                    GROUP BY customer_id
                )
                SELECT
                    c.id,
                    c.name,
                    CASE
                        WHEN r.spent > 1000 THEN 'gold'
                        WHEN r.spent > 250 THEN 'silver'
                        ELSE 'basic'
                    END AS tier -- used by the mailer
                FROM recent r
                JOIN customers c ON c.id = r.customer_id
                LEFT JOIN addresses a
                    ON a.customer_id = c.id
                        AND a.kind = 'billing'
                        AND a.valid_to IS NULL
                WHERE r.spent BETWEEN 1 AND 100000
                    AND (c.country = 'DE' OR c.country = 'AT')
                    AND NOT EXISTS (SELECT 1 FROM opt_outs o WHERE o.customer_id = c.id)
                ORDER BY r.spent DESC NULLS LAST, c.name
                LIMIT 50;
                """, """
                -- best customers
                with recent as (select customer_id, sum(total) as spent from orders where placed_at>=date '2026-10-01' and status not in ('cancelled','refunded') group by customer_id)
                select c.id, c.name, case when r.spent>1000 then 'gold' when r.spent > 250 then 'silver' else 'basic' end as tier -- used by the mailer
                from recent r join customers c on c.id=r.customer_id left join addresses a on a.customer_id = c.id and a.kind = 'billing' and a.valid_to is null
                where r.spent between 1 and 100000 and (c.country = 'DE' or c.country='AT') and not exists (select 1 from opt_outs o where o.customer_id = c.id) order by r.spent desc nulls last, c.name limit 50 ;


                """);
    }

    @Test void writesAndDefinitions() {
        laidOut("SELECT id FROM t WHERE a = 1; -- kept on its line\nDELETE FROM t WHERE id = -1;\n", "select id from t where a=1; -- kept on its line\ndelete from t where id=-1;\n");
        laidOut("""
                CREATE TABLE items (
                    id BIGINT PRIMARY KEY,
                    order_id BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
                    price NUMERIC(10, 2) DEFAULT 0
                );""", "create table items (id bigint primary key, order_id bigint not null references orders(id) on delete cascade, price numeric(10,2) default 0);");
        laidOut("""
                INSERT INTO customers (id, name)
                VALUES (1, 'a')
                ON CONFLICT (id)
                DO UPDATE SET name = excluded.name
                RETURNING id;""", "insert into customers (id,name) values (1,'a')\non conflict (id) do update set name=excluded.name returning id;");
    }

    @Test void longListsOfValuesFillTheirLines() {
        String ids = "1000001,1000002,1000003,1000004,1000005,1000006,1000007,1000008,1000009";
        laidOut("""
                SELECT *
                FROM t
                WHERE id IN (
                    1000001, 1000002, 1000003, 1000004, 1000005, 1000006, 1000007, 1000008,
                    1000009
                );""", "select * from t where id in (" + ids + ");");
    }

    @Test void wordsThatMayBeNamesKeepTheirCase() {
        laidOut("SELECT first.id, date, comment, a.key FROM users first;", "select first.id, date, comment, a.key from users first;");
        assertEquals("SELECT date, comment FROM `status` WHERE date > DATE '2026-01-01' LIMIT 5",
                format("select date, comment from `status` where date > date '2026-01-01' limit 5", SqlDialects.MYSQL, CLAUSES));
        assertEquals("SELECT a, limit FROM t LIMIT 5", format("select a, limit from t limit 5", SqlDialects.ANSI, CLAUSES));
    }

    @Test void spacesThatMeanSomethingStay() {
        laidOut("SELECT a::TEXT, b->>'k', c[1], -1, 'x  y' FROM t WHERE a = -1 AND b = 1",
                "select a ::text,b->>'k',c[1],-1,'x  y' from t where a=-1 and b=1");
        laidOut("SELECT left(b, 2), a - -1 FROM t WHERE id = :id", "select left(b,2),a - -1 from t where id=:id");
        laidOut("SELECT * FROM %s WHERE a = %d AND b LIKE ?", "select * from %s where a = %d and b like ?");
    }

    @Test void whatIsNotOrdinarySqlIsLeftAsWritten() {
        for (String sql : new String[] {"select  a from t where ((a=1);", "select  * from ${table}  where a=1",
                "create trigger x after insert on t for each row begin update t set  a=1; end;\nselect   1;"}) {
            SqlFormatter.Result result = SqlFormatter.format(sql, SqlDialects.POSTGRESQL, CLAUSES);
            assertEquals(java.util.List.of(), result.edits(), sql);
            assertEquals(1, result.skipped(), sql);
        }
        String delimiter = "select  1;\nDELIMITER //\ncreate procedure p() begin select   1; end//\n";
        assertEquals(delimiter.replace("select  1", "SELECT 1"), format(delimiter, SqlDialects.MYSQL, CLAUSES));
    }

    @Test void keepingLinesMovesNoLineBreak() {
        assertEquals("""
                SELECT a, b, -- two
                    c

                FROM t
                WHERE a IN (
                    SELECT id FROM u
                    WHERE x = 1
                )
                    AND b = 2;
                """, format("""
                  select a,b, -- two
                c

                 from t
                where a in (
                select id from u
                where x=1
                )
                and b=2;
                """, SqlDialects.POSTGRESQL, KEEP));
    }

    @Test void onlyTheStatementsInTheRangeChange() {
        String sql = "select  1;\nselect  2;\nselect  3;";
        int at = sql.indexOf('2');
        assertEquals("select  1;\nSELECT 2;\nselect  3;", SqlFormatter.apply(sql, SqlFormatter.format(sql, at, at + 1, SqlDialects.ANSI, CLAUSES).edits()));
    }
}
