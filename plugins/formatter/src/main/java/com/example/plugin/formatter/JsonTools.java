package com.example.plugin.formatter;

/**
 * 離線 JSON 排版（#1288）：美化、壓縮、跳脫／取消跳脫與語法檢查。
 * 不經過 Gson 重組，數字原樣保留、鍵順序不變、重複鍵不丟。
 */
public final class JsonTools {

    /** 語法錯誤：訊息與行／列（從 1 開始）。 */
    public static final class SyntaxError extends Exception {
        private static final long serialVersionUID = 1L;
        private final int line;
        private final int column;

        SyntaxError(String message, String text, int offset) {
            super(message);
            int l = 1;
            int c = 1;
            int end = Math.min(offset, text.length());
            for (int i = 0; i < end; i++) {
                if (text.charAt(i) == '\n') {
                    l++;
                    c = 1;
                } else {
                    c++;
                }
            }
            this.line = l;
            this.column = c;
        }

        public int line() {
            return line;
        }

        public int column() {
            return column;
        }

        /** 給使用者看的完整訊息，例如「第 3 行第 5 欄：缺少逗號」。 */
        public String describe() {
            return "第 " + line + " 行第 " + column + " 欄：" + getMessage();
        }
    }

    private final String s;
    private int pos;

    private JsonTools(String text) {
        this.s = text;
    }

    /** 驗證語法；失敗丟 {@link SyntaxError}。 */
    public static void validate(String text) throws SyntaxError {
        JsonTools p = new JsonTools(text == null ? "" : text);
        p.parseDocument();
    }

    /** 美化。indent 為空白數（2 或 4）。 */
    public static String pretty(String text, int indent) throws SyntaxError {
        return format(text, Math.max(1, Math.min(8, indent)));
    }

    /** 壓成單行。 */
    public static String minify(String text) throws SyntaxError {
        return format(text, 0);
    }

    private static String format(String text, int indent) throws SyntaxError {
        String src = text == null ? "" : text;
        validate(src);
        StringBuilder out = new StringBuilder(src.length() + src.length() / 4);
        int depth = 0;
        int i = 0;
        int n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            if (c == '"') {
                int end = stringEnd(src, i);
                out.append(src, i, end);
                i = end;
            } else if (c == '{' || c == '[') {
                int j = nextNonWs(src, i + 1);
                char close = c == '{' ? '}' : ']';
                if (j < n && src.charAt(j) == close) {
                    out.append(c).append(close);
                    i = j + 1;
                } else {
                    out.append(c);
                    depth++;
                    newline(out, indent, depth);
                    i++;
                }
            } else if (c == '}' || c == ']') {
                depth--;
                newline(out, indent, depth);
                out.append(c);
                i++;
            } else if (c == ',') {
                out.append(',');
                newline(out, indent, depth);
                i++;
            } else if (c == ':') {
                out.append(indent > 0 ? ": " : ":");
                i++;
            } else if (Character.isWhitespace(c) || c == '\uFEFF') {
                i++;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static void newline(StringBuilder out, int indent, int depth) {
        if (indent <= 0) {
            return;
        }
        out.append('\n');
        for (int k = 0; k < depth * indent; k++) {
            out.append(' ');
        }
    }

    private static int nextNonWs(String t, int from) {
        int i = from;
        while (i < t.length() && (Character.isWhitespace(t.charAt(i)) || t.charAt(i) == '\uFEFF')) {
            i++;
        }
        return i;
    }

    private static int stringEnd(String t, int start) {
        int i = start + 1;
        while (i < t.length()) {
            char c = t.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (c == '"') {
                return i + 1;
            } else {
                i++;
            }
        }
        return t.length();
    }

    /**
     * 跳脫：把整段文字變成 JSON 字串內容（不含外層引號），例如 log 中的 {@code \"key\":\"value\"}。
     */
    public static String escape(String text) {
        String t = text == null ? "" : text;
        StringBuilder sb = new StringBuilder(t.length() + 16);
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    /**
     * 取消跳脫：把 {@code \"}、{@code \\}、{@code \n}、Unicode 跳脫（反斜線加 u 與四碼十六進位） 等還原。
     * 若整段被一對雙引號包住（完整的 JSON 字串）就先去掉外層引號。
     */
    public static String unescape(String text) throws SyntaxError {
        String t = text == null ? "" : text.trim();
        if (t.length() >= 2 && t.charAt(0) == '"' && t.charAt(t.length() - 1) == '"') {
            t = t.substring(1, t.length() - 1);
        }
        StringBuilder sb = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (i + 1 >= t.length()) {
                throw new SyntaxError("結尾的反斜線後面沒有字元", t, i);
            }
            char e = t.charAt(++i);
            switch (e) {
                case '"':
                    sb.append('"');
                    break;
                case '\\':
                    sb.append('\\');
                    break;
                case '/':
                    sb.append('/');
                    break;
                case 'n':
                    sb.append('\n');
                    break;
                case 'r':
                    sb.append('\r');
                    break;
                case 't':
                    sb.append('\t');
                    break;
                case 'b':
                    sb.append('\b');
                    break;
                case 'f':
                    sb.append('\f');
                    break;
                case 'u':
                    if (i + 4 >= t.length()) {
                        throw new SyntaxError("\\u 後面需要 4 位十六進位數字", t, i);
                    }
                    try {
                        sb.append((char) Integer.parseInt(t.substring(i + 1, i + 5), 16));
                    } catch (NumberFormatException ex) {
                        throw new SyntaxError("\\u 後面需要 4 位十六進位數字", t, i);
                    }
                    i += 4;
                    break;
                default:
                    throw new SyntaxError("不認得的跳脫字元 \\" + e, t, i - 1);
            }
        }
        return sb.toString();
    }

    // ---- 語法檢查（遞迴下降） ----

    private void parseDocument() throws SyntaxError {
        skipWs();
        if (pos >= s.length()) {
            throw err("內容是空的", pos);
        }
        parseValue(0);
        skipWs();
        if (pos < s.length()) {
            throw err("多出無法解析的內容「" + preview(pos) + "」", pos);
        }
    }

    private SyntaxError err(String msg, int at) {
        return new SyntaxError(msg, s, at);
    }

    private String preview(int at) {
        int end = Math.min(s.length(), at + 12);
        return s.substring(at, end).replace('\n', ' ');
    }

    private void skipWs() {
        pos = nextNonWs(s, pos);
    }

    private void parseValue(int depth) throws SyntaxError {
        if (depth > 512) {
            throw err("巢狀層數過深", pos);
        }
        skipWs();
        if (pos >= s.length()) {
            throw err("內容在這裡突然結束，缺少值", pos);
        }
        char c = s.charAt(pos);
        if (c == '{') {
            parseObject(depth);
        } else if (c == '[') {
            parseArray(depth);
        } else if (c == '"') {
            parseString();
        } else if (c == '-' || (c >= '0' && c <= '9')) {
            parseNumber();
        } else if (s.startsWith("true", pos) || s.startsWith("false", pos) || s.startsWith("null", pos)) {
            pos += s.startsWith("false", pos) ? 5 : 4;
        } else {
            throw err("這裡不是合法的值：「" + preview(pos) + "」", pos);
        }
    }

    private void parseObject(int depth) throws SyntaxError {
        int open = pos;
        pos++;
        skipWs();
        if (pos < s.length() && s.charAt(pos) == '}') {
            pos++;
            return;
        }
        while (true) {
            skipWs();
            if (pos >= s.length()) {
                throw err("物件的 { 沒有對應的 }", open);
            }
            if (s.charAt(pos) != '"') {
                throw err("鍵必須是雙引號包住的字串（單引號或沒有引號都不行）", pos);
            }
            parseString();
            skipWs();
            if (pos >= s.length() || s.charAt(pos) != ':') {
                throw err("鍵後面缺少冒號 :", pos);
            }
            pos++;
            parseValue(depth + 1);
            skipWs();
            if (pos >= s.length()) {
                throw err("物件的 { 沒有對應的 }", open);
            }
            char c = s.charAt(pos);
            if (c == ',') {
                pos++;
                skipWs();
                if (pos < s.length() && s.charAt(pos) == '}') {
                    throw err("逗號後面不能直接結束（多餘的逗號）", pos - 1);
                }
            } else if (c == '}') {
                pos++;
                return;
            } else {
                throw err("缺少逗號或 }", pos);
            }
        }
    }

    private void parseArray(int depth) throws SyntaxError {
        int open = pos;
        pos++;
        skipWs();
        if (pos < s.length() && s.charAt(pos) == ']') {
            pos++;
            return;
        }
        while (true) {
            parseValue(depth + 1);
            skipWs();
            if (pos >= s.length()) {
                throw err("陣列的 [ 沒有對應的 ]", open);
            }
            char c = s.charAt(pos);
            if (c == ',') {
                pos++;
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ']') {
                    throw err("逗號後面不能直接結束（多餘的逗號）", pos - 1);
                }
            } else if (c == ']') {
                pos++;
                return;
            } else {
                throw err("缺少逗號或 ]", pos);
            }
        }
    }

    private void parseString() throws SyntaxError {
        int start = pos;
        pos++;
        while (pos < s.length()) {
            char c = s.charAt(pos);
            if (c == '"') {
                pos++;
                return;
            }
            if (c == '\\') {
                if (pos + 1 >= s.length()) {
                    break;
                }
                char e = s.charAt(pos + 1);
                if ("\"\\/bfnrt".indexOf(e) >= 0) {
                    pos += 2;
                } else if (e == 'u') {
                    for (int k = 2; k <= 5; k++) {
                        if (pos + k >= s.length() || Character.digit(s.charAt(pos + k), 16) < 0) {
                            throw err("\\u 後面需要 4 位十六進位數字", pos);
                        }
                    }
                    pos += 6;
                } else {
                    throw err("不合法的跳脫字元 \\" + e, pos);
                }
            } else if (c < 0x20) {
                throw err("字串裡不能直接換行或放控制字元（請用 \\n）", pos);
            } else {
                pos++;
            }
        }
        throw err("字串沒有結尾的雙引號", start);
    }

    private void parseNumber() throws SyntaxError {
        int start = pos;
        if (s.charAt(pos) == '-') {
            pos++;
        }
        if (pos >= s.length() || !Character.isDigit(s.charAt(pos))) {
            throw err("數字格式不正確", start);
        }
        if (s.charAt(pos) == '0') {
            pos++;
            if (pos < s.length() && Character.isDigit(s.charAt(pos))) {
                throw err("數字不能以 0 開頭", start);
            }
        } else {
            while (pos < s.length() && Character.isDigit(s.charAt(pos))) {
                pos++;
            }
        }
        if (pos < s.length() && s.charAt(pos) == '.') {
            pos++;
            if (pos >= s.length() || !Character.isDigit(s.charAt(pos))) {
                throw err("小數點後面需要數字", pos - 1);
            }
            while (pos < s.length() && Character.isDigit(s.charAt(pos))) {
                pos++;
            }
        }
        if (pos < s.length() && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
            pos++;
            if (pos < s.length() && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) {
                pos++;
            }
            if (pos >= s.length() || !Character.isDigit(s.charAt(pos))) {
                throw err("指數 e 後面需要數字", pos - 1);
            }
            while (pos < s.length() && Character.isDigit(s.charAt(pos))) {
                pos++;
            }
        }
    }
}
