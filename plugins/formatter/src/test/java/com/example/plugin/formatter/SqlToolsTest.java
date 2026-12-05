package com.example.plugin.formatter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1288 離線 SQL 排版：換行縮排、關鍵字大小寫、字串與註解不被破壞、壓成單行。 */
public class SqlToolsTest {

    private static String fmt(String sql) {
        return SqlTools.format(sql, new SqlTools.Options().indent(4));
    }

    @Test
    public void selectWithJoinWhereGroupOrder() {
        String out = fmt("select a.id,a.name,count(*) as cnt from users a left join orders b on a.id=b.uid and b.s='A' "
                + "where a.age>18 and (a.c='T' or a.c='K') and a.d between 1 and 5 group by a.id,a.name having count(*)>1 "
                + "order by cnt desc,a.name limit 10");
        assertEquals("SELECT a.id,\n"
                + "    a.name,\n"
                + "    count(*) AS cnt\n"
                + "FROM users a\n"
                + "LEFT JOIN orders b\n"
                + "    ON a.id = b.uid\n"
                + "    AND b.s = 'A'\n"
                + "WHERE a.age > 18\n"
                + "    AND (a.c = 'T' OR a.c = 'K')\n"
                + "    AND a.d BETWEEN 1 AND 5\n"
                + "GROUP BY a.id,\n"
                + "    a.name\n"
                + "HAVING count(*) > 1\n"
                + "ORDER BY cnt DESC,\n"
                + "    a.name\n"
                + "LIMIT 10", out);
    }

    @Test
    public void subqueryWithAndUnion() {
        String out = fmt("with t as (select id from x where y=1) select * from t where id in (select id from z) "
                + "union all select 1 from dual;");
        assertEquals("WITH t AS (\n    SELECT id\n    FROM x\n    WHERE y = 1\n)\nSELECT *\nFROM t\n"
                + "WHERE id IN (\n    SELECT id\n    FROM z\n)\nUNION ALL\nSELECT 1\nFROM dual;", out);
    }

    @Test
    public void insertUpdateDeleteStatements() {
        String out = fmt("insert into t (a,b) values (1,'x'); update t set a=1,b=2 where id=3; delete from t where x=1");
        assertEquals("INSERT INTO t (a, b)\nVALUES (1, 'x');\n\nUPDATE t\nSET a = 1,\n    b = 2\nWHERE id = 3;\n\n"
                + "DELETE FROM t\nWHERE x = 1", out);
    }

    @Test
    public void stringsIdentifiersAndCommentsAreKept() {
        String sql = "select 'it''s from where', \"Select\", [Order By] from t -- go left join\nwhere a='x' /* and b */";
        String out = fmt(sql);
        assertTrue(out, out.contains("'it''s from where'"));
        assertTrue(out, out.contains("\"Select\""));
        assertTrue(out, out.contains("[Order By]"));
        assertTrue(out, out.contains("-- go left join"));
        assertTrue(out, out.contains("/* and b */"));
        // 字串裡的關鍵字不會被改大寫
        assertFalse(out, out.contains("IT''S"));
    }

    @Test
    public void keywordCaseCanStayAsTyped() {
        String out = SqlTools.format("Select a From t Where x=1", new SqlTools.Options().upperKeywords(false));
        assertEquals("Select a\nFrom t\nWhere x = 1", out);
    }

    @Test
    public void minifyIsSingleLineAndTurnsLineCommentsIntoBlockComments() {
        String out = SqlTools.minify("select a,\n   b\nfrom t -- note\nwhere x = 'a\n b'  and  y=1;");
        assertFalse(out, out.substring(0, out.indexOf("'a")).contains("\n"));
        assertTrue(out, out.contains("/* note */"));
        assertTrue(out, out.contains("'a\n b'"));
        assertEquals("select a, b from t /* note */ where x = 'a\n b' and y = 1;", out);
    }

    @Test
    public void caseAndBetweenAndDoNotBreakLines() {
        String out = fmt("select case when a=1 and b=2 then 'x' else 'y' end from t where c between 1 and 2 and d=3");
        assertTrue(out, out.startsWith("SELECT CASE WHEN a = 1 AND b = 2 THEN 'x' ELSE 'y' END\nFROM t\n"));
        assertTrue(out, out.endsWith("WHERE c BETWEEN 1 AND 2\n    AND d = 3"));
    }
}
