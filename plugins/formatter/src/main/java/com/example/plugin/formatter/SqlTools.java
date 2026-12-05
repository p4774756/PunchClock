package com.example.plugin.formatter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 離線 SQL 排版（#1288）：換行縮排、關鍵字大小寫、壓成單行。
 * 自己做詞法切分，字串（'…'）、識別字（"…"、[…]、`…`）與註解（-- 、/* *&#47;）原樣保留。
 * 目標是常見標準 SQL／Oracle／SQL Server／PostgreSQL，不做完整語法解析。
 */
public final class SqlTools {

    enum Kind { WORD, STRING, QUOTED_IDENT, LINE_COMMENT, BLOCK_COMMENT, NUMBER, SYMBOL, COMMA, OPEN, CLOSE, SEMI }

    static final class Token {
        final Kind kind;
        final String text;
        /** 此 token 前面原本有空白（用來決定壓縮時是否需要保留一個空格）。 */
        final boolean spaceBefore;

        Token(Kind kind, String text, boolean spaceBefore) {
            this.kind = kind;
            this.text = text;
            this.spaceBefore = spaceBefore;
        }

        String upper() {
            return text.toUpperCase(Locale.ROOT);
        }

        boolean isWord(String w) {
            return kind == Kind.WORD && text.equalsIgnoreCase(w);
        }
    }

    private static final Set<String> KEYWORDS = new HashSet<>(Arrays.asList(
            "SELECT", "FROM", "WHERE", "GROUP", "BY", "ORDER", "HAVING", "UNION", "ALL", "INTERSECT", "EXCEPT", "MINUS",
            "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE", "WITH", "AS", "ON", "AND", "OR", "NOT", "NULL",
            "IN", "IS", "LIKE", "BETWEEN", "EXISTS", "DISTINCT", "TOP", "LIMIT", "OFFSET", "FETCH", "NEXT", "ROWS",
            "ONLY", "FIRST", "JOIN", "INNER", "LEFT", "RIGHT", "FULL", "OUTER", "CROSS", "NATURAL", "USING", "CASE",
            "WHEN", "THEN", "ELSE", "END", "ASC", "DESC", "CREATE", "ALTER", "DROP", "TABLE", "INDEX", "VIEW", "PRIMARY",
            "KEY", "FOREIGN", "REFERENCES", "DEFAULT", "UNIQUE", "CHECK", "CONSTRAINT", "RETURNING", "OVER", "PARTITION",
            "WINDOW", "TRUE", "FALSE", "ANY", "SOME", "ESCAPE", "MERGE", "MATCHED", "CONNECT", "START", "PRIOR",
            "FOR", "LATERAL", "APPLY", "RECURSIVE", "CAST", "TRUNCATE", "BEGIN", "COMMIT", "ROLLBACK"));

    private SqlTools() {
    }

    // ---------------- 詞法 ----------------

    static List<Token> tokenize(String sql) {
        String s = sql == null ? "" : sql;
        List<Token> out = new ArrayList<>();
        int i = 0;
        int n = s.length();
        boolean space = false;
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == '\uFEFF') {
                space = true;
                i++;
                continue;
            }
            int start = i;
            Kind kind;
            if (c == '-' && i + 1 < n && s.charAt(i + 1) == '-') {
                while (i < n && s.charAt(i) != '\n' && s.charAt(i) != '\r') {
                    i++;
                }
                kind = Kind.LINE_COMMENT;
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                int end = s.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
                kind = Kind.BLOCK_COMMENT;
            } else if (c == '\'') {
                i = quotedEnd(s, i, '\'');
                kind = Kind.STRING;
            } else if (c == '"') {
                i = quotedEnd(s, i, '"');
                kind = Kind.QUOTED_IDENT;
            } else if (c == '`') {
                i = quotedEnd(s, i, '`');
                kind = Kind.QUOTED_IDENT;
            } else if (c == '[' && isBracketIdent(s, i)) {
                int end = s.indexOf(']', i);
                i = end + 1;
                kind = Kind.QUOTED_IDENT;
            } else if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(s.charAt(i + 1)))) {
                i++;
                while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '.')) {
                    i++;
                }
                kind = Kind.NUMBER;
            } else if (Character.isLetter(c) || c == '_' || c == '@' || c == '#' || c == '$' || c == ':') {
                i++;
                while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || "_$#@".indexOf(s.charAt(i)) >= 0
                        || (s.charAt(i) == '.' && i + 1 < n && !Character.isWhitespace(s.charAt(i + 1))
                        && s.charAt(i + 1) != '*' && c != ':') || (c == ':' && false))) {
                    i++;
                }
                if (c == ':' && i == start + 1) {
                    kind = Kind.SYMBOL;
                } else {
                    kind = Kind.WORD;
                }
            } else if (c == ',') {
                i++;
                kind = Kind.COMMA;
            } else if (c == '(') {
                i++;
                kind = Kind.OPEN;
            } else if (c == ')') {
                i++;
                kind = Kind.CLOSE;
            } else if (c == ';') {
                i++;
                kind = Kind.SEMI;
            } else {
                i++;
                while (i < n && "<>=!|&+-*/%^~".indexOf(s.charAt(i)) >= 0 && "<>=!|&+-*/%^~".indexOf(c) >= 0
                        && !(s.charAt(i) == '-' && i + 1 < n && s.charAt(i + 1) == '-')
                        && !(s.charAt(i) == '/' && i + 1 < n && s.charAt(i + 1) == '*')) {
                    i++;
                }
                kind = Kind.SYMBOL;
            }
            out.add(new Token(kind, s.substring(start, i), space));
            space = false;
        }
        return out;
    }

    private static boolean isBracketIdent(String s, int at) {
        int end = s.indexOf(']', at);
        if (end < 0) {
            return false;
        }
        String inner = s.substring(at + 1, end);
        return !inner.isEmpty() && inner.indexOf('\n') < 0 && inner.indexOf('[') < 0 && inner.indexOf('\'') < 0
                && !inner.trim().isEmpty() && !isNumeric(inner);
    }

    private static boolean isNumeric(String x) {
        for (int i = 0; i < x.length(); i++) {
            if (!Character.isDigit(x.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static int quotedEnd(String s, int start, char q) {
        int i = start + 1;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == q) {
                if (i + 1 < n && s.charAt(i + 1) == q) {
                    i += 2;
                    continue;
                }
                return i + 1;
            }
            i++;
        }
        return n;
    }

    // ---------------- 壓縮 ----------------

    /** 壓成單行：行註解改成區塊註解，避免後面的 SQL 被註解吃掉。 */
    public static String minify(String sql) {
        List<Token> tokens = tokenize(sql);
        StringBuilder sb = new StringBuilder();
        Token prev = null;
        for (Token t : tokens) {
            String text = t.text;
            if (t.kind == Kind.LINE_COMMENT) {
                String body = text.substring(2).trim().replace("*/", "* /");
                text = "/* " + body + " */";
            } else if (t.kind == Kind.BLOCK_COMMENT) {
                text = collapseBlock(text);
            }
            if (prev != null && needSpace(prev, t)) {
                sb.append(' ');
            }
            sb.append(text);
            prev = t;
        }
        return sb.toString();
    }

    private static String collapseBlock(String c) {
        return c.replaceAll("\\s*[\\r\\n]+\\s*", " ");
    }

    private static boolean needSpace(Token prev, Token cur) {
        if (cur.kind == Kind.COMMA || cur.kind == Kind.SEMI || cur.kind == Kind.CLOSE) {
            return false;
        }
        if (prev.kind == Kind.OPEN) {
            return false;
        }
        if (cur.kind == Kind.OPEN) {
            // 函式呼叫 f(...) 原本沒空格就不補
            return cur.spaceBefore || prev.kind != Kind.WORD || KEYWORDS.contains(prev.upper());
        }
        if (prev.kind == Kind.SYMBOL && prev.text.equals(".") || cur.kind == Kind.SYMBOL && cur.text.equals(".")) {
            return false;
        }
        return true;
    }

    // ---------------- 排版 ----------------

    /** 排版選項。 */
    public static final class Options {
        public int indent = 4;
        public boolean upperKeywords = true;

        public Options indent(int v) {
            this.indent = Math.max(1, Math.min(8, v));
            return this;
        }

        public Options upperKeywords(boolean v) {
            this.upperKeywords = v;
            return this;
        }
    }

    private static final Set<String> CLAUSE_FIRST = new HashSet<>(Arrays.asList(
            "SELECT", "FROM", "WHERE", "HAVING", "LIMIT", "OFFSET", "VALUES", "SET", "RETURNING", "FETCH"));
    private static final Set<String> SET_OPS = new HashSet<>(Arrays.asList("UNION", "INTERSECT", "EXCEPT", "MINUS"));
    private static final Set<String> JOIN_MODS = new HashSet<>(Arrays.asList(
            "INNER", "LEFT", "RIGHT", "FULL", "CROSS", "NATURAL", "OUTER"));
    /** 這些子句後面逗號項目各佔一行。 */
    private static final Set<String> LIST_CLAUSES = new HashSet<>(Arrays.asList("SELECT", "SET", "GROUP BY", "ORDER BY"));

    public static String format(String sql, Options opts) {
        Options o = opts == null ? new Options() : opts;
        List<Token> tokens = tokenize(sql);
        Formatter f = new Formatter(tokens, o);
        return f.run();
    }

    private static final class Formatter {
        private final List<Token> toks;
        private final Options o;
        private final StringBuilder out = new StringBuilder();
        /** 目前括號層的狀態堆疊。 */
        private final List<Level> stack = new ArrayList<>();
        private boolean lineStart = true;
        private Token prevTok;

        Formatter(List<Token> toks, Options o) {
            this.toks = toks;
            this.o = o;
            stack.add(new Level(0, false));
        }

        private static final class Level {
            int baseIndent;
            /** true = 子查詢或 WITH 括號（子句換行），false = 一般括號／函式（行內）。 */
            final boolean block;
            String clause = "";
            /** 條件（WHERE/ON/HAVING）內的 AND/OR 是否要換行。 */
            boolean inCondition;
            boolean caseDepthOpen;
            int caseDepth;

            Level(int baseIndent, boolean block) {
                this.baseIndent = baseIndent;
                this.block = block;
            }
        }

        private Level cur() {
            return stack.get(stack.size() - 1);
        }

        String run() {
            for (int i = 0; i < toks.size(); i++) {
                Token t = toks.get(i);
                Level lv = cur();
                switch (t.kind) {
                    case LINE_COMMENT:
                        placeComment(t, i);
                        break;
                    case BLOCK_COMMENT:
                        placeComment(t, i);
                        break;
                    case OPEN: {
                        Token next = i + 1 < toks.size() ? toks.get(i + 1) : null;
                        boolean sub = next != null && (next.isWord("SELECT") || next.isWord("WITH") || next.isWord("VALUES"));
                        boolean cte = prevTok != null && prevTok.isWord("AS") && lv.clause.equals("WITH");
                        boolean block = sub || cte;
                        space(t);
                        append("(");
                        Level child = new Level(lv.baseIndent + (block ? 1 : 0), block);
                        if (block) {
                            lineBreak(child.baseIndent);
                        }
                        stack.add(child);
                        prevTok = t;
                        continue;
                    }
                    case CLOSE: {
                        if (stack.size() > 1) {
                            Level done = stack.remove(stack.size() - 1);
                            if (done.block) {
                                lineBreak(cur().baseIndent);
                            }
                        }
                        append(")");
                        break;
                    }
                    case COMMA:
                        append(",");
                        if (lv.block || stack.size() == 1) {
                            if (LIST_CLAUSES.contains(lv.clause) || lv.clause.equals("WITH")) {
                                lineBreak(lv.baseIndent + 1);
                            } else {
                                // FROM a, b / VALUES 之類保持行內
                                space(null);
                            }
                        }
                        break;
                    case SEMI:
                        if (lineStart) {
                            int e = out.length();
                            while (e > 0 && Character.isWhitespace(out.charAt(e - 1))) {
                                e--;
                            }
                            out.setLength(e);
                            lineStart = false;
                        }
                        append(";");
                        out.append('\n').append('\n');
                        lineStart = true;
                        lv.clause = "";
                        lv.inCondition = false;
                        break;
                    case WORD:
                        word(t, i);
                        break;
                    default:
                        space(t);
                        append(t.text);
                }
                prevTok = t;
            }
            return trimEnd(out.toString());
        }

        private static String trimEnd(String s) {
            int e = s.length();
            while (e > 0 && Character.isWhitespace(s.charAt(e - 1))) {
                e--;
            }
            return s.substring(0, e);
        }

        private void placeComment(Token t, int i) {
            boolean endsLine = t.kind == Kind.LINE_COMMENT;
            if (lineStart || (i > 0 && !t.spaceBefore && false)) {
                append(t.text);
            } else {
                out.append(' ');
                out.append(t.text);
                lineStart = false;
            }
            if (endsLine) {
                lineBreak(cur().baseIndent + (cur().clause.isEmpty() ? 0 : 1));
            }
            prevTok = t;
        }

        private void word(Token t, int i) {
            Level lv = cur();
            String u = t.upper();
            String shown = o.upperKeywords && KEYWORDS.contains(u) ? u : t.text;
            boolean topLevelOfBlock = lv.block || stack.size() == 1;
            if (topLevelOfBlock) {
                boolean afterJoinMod = prevTok != null && prevTok.kind == Kind.WORD && JOIN_MODS.contains(prevTok.upper())
                        && (JOIN_MODS.contains(u) || u.equals("JOIN"));
                if (CLAUSE_FIRST.contains(u) && !(u.equals("SET") && !lv.clause.equals("UPDATE") && !lv.clause.equals("MERGE") && !lv.clause.equals("")
                        && !lv.clause.equals("SET")) && !(u.equals("FETCH") && prevTok != null && prevTok.isWord("FOR"))) {
                    if (u.equals("FROM") && lv.clause.equals("DELETE")) {
                        // DELETE FROM 同一行
                        space(t);
                        append(shown);
                        lv.clause = "FROM";
                        lv.inCondition = false;
                        return;
                    }
                    startClause(u, shown, lv);
                    return;
                }
                if (u.equals("GROUP") || u.equals("ORDER") || u.equals("PARTITION") && false) {
                    Token nx = i + 1 < toks.size() ? toks.get(i + 1) : null;
                    if (nx != null && nx.isWord("BY") && !(lv.block == false && stack.size() > 1)) {
                        startClause(u + " BY", shown, lv);
                        lv.clause = u + " BY";
                        return;
                    }
                }
                if (SET_OPS.contains(u)) {
                    lineBreak(lv.baseIndent);
                    append(shown);
                    lv.clause = "";
                    lv.inCondition = false;
                    // UNION ALL 同行
                    Token nx = i + 1 < toks.size() ? toks.get(i + 1) : null;
                    if (nx != null && (nx.isWord("ALL") || nx.isWord("DISTINCT"))) {
                        lv.clause = "UNION-NEXT";
                    } else {
                        lineBreak(lv.baseIndent);
                    }
                    return;
                }
                if (lv.clause.equals("UNION-NEXT") && (u.equals("ALL") || u.equals("DISTINCT"))) {
                    space(t);
                    append(shown);
                    lineBreak(lv.baseIndent);
                    lv.clause = "";
                    return;
                }
                if ((u.equals("INSERT") || u.equals("UPDATE") || u.equals("DELETE") || u.equals("MERGE")
                        || u.equals("WITH") || u.equals("CREATE") || u.equals("ALTER") || u.equals("DROP"))
                        && !(u.equals("UPDATE") && prevTok != null && prevTok.isWord("FOR"))
                        && (prevTok == null || prevTok.kind == Kind.SEMI || prevTok.kind == Kind.OPEN
                        || prevTok.kind == Kind.LINE_COMMENT || prevTok.kind == Kind.BLOCK_COMMENT || lineStart)) {
                    startClause(u, shown, lv);
                    return;
                }
                if (afterJoinMod || u.equals("JOIN") && !(prevTok != null && prevTok.kind == Kind.WORD && JOIN_MODS.contains(prevTok.upper()))
                        || (JOIN_MODS.contains(u) && nextIsJoin(i) && !afterJoinMod)) {
                    if (afterJoinMod) {
                        space(t);
                        append(shown);
                    } else {
                        lineBreak(lv.baseIndent);
                        append(shown);
                    }
                    lv.clause = "FROM";
                    lv.inCondition = false;
                    return;
                }
                if ((u.equals("ON") || u.equals("USING")) && lv.clause.equals("FROM")) {
                    lineBreak(lv.baseIndent + 1);
                    append(shown);
                    lv.inCondition = true;
                    return;
                }
                if (u.equals("INTO") && (lv.clause.equals("INSERT") || lv.clause.equals("MERGE"))) {
                    space(t);
                    append(shown);
                    return;
                }
                if ((u.equals("AND") || u.equals("OR")) && lv.inCondition && lv.caseDepth == 0
                        && !(prevTok != null && prevTok.isWord("BETWEEN"))) {
                    if (u.equals("AND") && betweenPending(i)) {
                        space(t);
                        append(shown);
                        return;
                    }
                    lineBreak(lv.baseIndent + 1);
                    append(shown);
                    return;
                }
            }
            if (u.equals("CASE")) {
                lv.caseDepth++;
            } else if (u.equals("END") && lv.caseDepth > 0) {
                lv.caseDepth--;
            }
            space(t);
            append(shown);
        }

        /** 往回找：同一個條件裡剛出現 BETWEEN 還沒配到 AND。 */
        private boolean betweenPending(int andIndex) {
            int depth = 0;
            for (int k = andIndex - 1; k >= 0; k--) {
                Token t = toks.get(k);
                if (t.kind == Kind.CLOSE) {
                    depth++;
                } else if (t.kind == Kind.OPEN) {
                    if (depth == 0) {
                        return false;
                    }
                    depth--;
                } else if (depth == 0 && t.kind == Kind.WORD) {
                    String u = t.upper();
                    if (u.equals("BETWEEN")) {
                        return true;
                    }
                    if (u.equals("AND") || u.equals("OR") || u.equals("WHERE") || u.equals("ON") || u.equals("HAVING")) {
                        return false;
                    }
                }
            }
            return false;
        }

        private boolean nextIsJoin(int i) {
            for (int k = i + 1; k < toks.size() && k <= i + 3; k++) {
                Token t = toks.get(k);
                if (t.isWord("JOIN")) {
                    return true;
                }
                if (!(t.kind == Kind.WORD && JOIN_MODS.contains(t.upper()))) {
                    return false;
                }
            }
            return false;
        }

        private void startClause(String key, String shown, Level lv) {
            lineBreak(lv.baseIndent);
            append(shown);
            lv.clause = key;
            lv.inCondition = key.equals("WHERE") || key.equals("HAVING");
            lv.caseDepth = 0;
            if (LIST_CLAUSES.contains(key) && (key.equals("SELECT") || key.equals("SET"))) {
                // 第一個項目接在關鍵字後面同一行，後續逗號換行並縮排
                return;
            }
        }

        private void space(Token t) {
            if (lineStart) {
                return;
            }
            if (prevTok != null && prevTok.kind == Kind.OPEN) {
                return;
            }
            if (t != null && prevTok != null && ((prevTok.kind == Kind.SYMBOL && prevTok.text.equals("."))
                    || (t.kind == Kind.SYMBOL && t.text.equals(".")))) {
                return;
            }
            if (t != null && t.kind == Kind.OPEN && prevTok != null && prevTok.kind == Kind.WORD
                    && !t.spaceBefore && !KEYWORDS.contains(prevTok.upper())) {
                return;
            }
            if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') {
                out.append(' ');
            }
        }

        private void append(String text) {
            if (lineStart) {
                lineStart = false;
            }
            out.append(text);
        }

        private void lineBreak(int level) {
            int e = out.length();
            while (e > 0 && out.charAt(e - 1) == ' ') {
                e--;
            }
            out.setLength(e);
            if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
                out.append('\n');
            }
            for (int k = 0; k < level * o.indent; k++) {
                out.append(' ');
            }
            lineStart = true;
        }
    }
}
