package com.example.server.bbs;

import java.util.ArrayList;
import java.util.List;

/**
 * 多行文字編輯器（#1773）：游標上下左右、Home/End、Delete、刪整行，全形字算 2 格；
 * 行內的 SGR 色碼當成 0 寬度、不可分割的記號，游標只在可見字元之間移動。
 */
final class BbsEditor {

    final List<StringBuilder> lines = new ArrayList<>();
    int row;
    /** 游標前有幾個可見字元。 */
    int vcol;
    int top;
    final int maxWidth;
    final int maxLines;
    final int maxChars;

    BbsEditor(int maxWidth, int maxLines, int maxChars) {
        this.maxWidth = maxWidth;
        this.maxLines = maxLines;
        this.maxChars = maxChars;
        lines.add(new StringBuilder());
    }

    void load(String text) {
        lines.clear();
        for (String l : (text == null ? "" : text).split("\n", -1)) {
            if (lines.size() >= maxLines) {
                break;
            }
            lines.add(new StringBuilder(BbsText.truncateAnsi(l, maxWidth)));
        }
        if (lines.isEmpty()) {
            lines.add(new StringBuilder());
        }
        row = lines.size() - 1;
        vcol = visibleCount(lines.get(row));
        top = 0;
    }

    String text() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(lines.get(i));
        }
        return sb.toString();
    }

    int totalChars() {
        int n = 0;
        for (StringBuilder sb : lines) {
            n += sb.length() + 1;
        }
        return n;
    }

    StringBuilder cur() {
        return lines.get(row);
    }

    /** 從 i 開始的記號結尾（SGR 整段或一個字元）。 */
    static int tokenEnd(CharSequence s, int i) {
        if (s.charAt(i) == 0x1b) {
            int j = i + 1;
            if (j < s.length() && s.charAt(j) == '[') {
                j++;
                while (j < s.length() && s.charAt(j) != 'm') {
                    j++;
                }
                return Math.min(s.length(), j + 1);
            }
            return j;
        }
        return i + Character.charCount(Character.codePointAt(s, i));
    }

    static boolean isEsc(CharSequence s, int i) {
        return s.charAt(i) == 0x1b;
    }

    static int visibleCount(CharSequence s) {
        int n = 0;
        for (int i = 0; i < s.length(); i = tokenEnd(s, i)) {
            if (!isEsc(s, i)) {
                n++;
            }
        }
        return n;
    }

    /** 第 v 個可見字元前的位置（在它前面的色碼之後）；v 超過時回傳行尾。 */
    static int posOf(CharSequence s, int v) {
        int seen = 0;
        for (int i = 0; i < s.length(); i = tokenEnd(s, i)) {
            if (!isEsc(s, i)) {
                if (seen == v) {
                    return i;
                }
                seen++;
            }
        }
        return s.length();
    }

    /** 前 v 個可見字元的顯示寬度。 */
    static int widthOf(CharSequence s, int v) {
        int seen = 0;
        int w = 0;
        for (int i = 0; i < s.length() && seen < v; i = tokenEnd(s, i)) {
            if (!isEsc(s, i)) {
                w += BbsText.width(Character.codePointAt(s, i));
                seen++;
            }
        }
        return w;
    }

    int cursorColumn() {
        return widthOf(cur(), vcol);
    }

    /** 位置 pos 之前最後一個色碼（還原色則為空字串）。 */
    static String activeSgr(CharSequence s, int pos) {
        String last = "";
        for (int i = 0; i < pos && i < s.length(); i = tokenEnd(s, i)) {
            if (isEsc(s, i)) {
                String t = s.subSequence(i, tokenEnd(s, i)).toString();
                last = t.equals("\u001b[m") || t.equals("\u001b[0m") ? "" : t;
            }
        }
        return last;
    }

    /** 插入文字（可含安全色碼）；放不下時回傳錯誤訊息。 */
    String insert(String text) {
        String t = BbsText.sanitizeAnsi(text, false);
        for (int i = 0; i < t.length(); ) {
            int e = tokenEnd(t, i);
            String tok = t.substring(i, e);
            i = e;
            if (totalChars() + tok.length() > maxChars) {
                return "內文已達上限";
            }
            StringBuilder line = cur();
            if (isEsc(tok, 0)) {
                line.insert(posOf(line, vcol), tok);
                continue;
            }
            int cw = BbsText.width(tok.codePointAt(0));
            if (BbsText.visibleWidth(line.toString()) + cw > maxWidth) {
                if (vcol >= visibleCount(line) && lines.size() < maxLines) {
                    String carry = activeSgr(line, line.length());
                    lines.add(row + 1, new StringBuilder(carry));
                    row++;
                    vcol = 0;
                    line = cur();
                } else {
                    return "這一行已滿，請按 Enter 換行";
                }
            }
            int p = posOf(line, vcol);
            line.insert(p, tok);
            vcol++;
        }
        return null;
    }

    String newline() {
        if (lines.size() >= maxLines) {
            return "已達行數上限（" + maxLines + " 行）";
        }
        StringBuilder line = cur();
        int p = posOf(line, vcol);
        String carry = activeSgr(line, p);
        String rest = line.substring(p);
        line.setLength(p);
        lines.add(row + 1, new StringBuilder(carry + rest));
        row++;
        vcol = 0;
        return null;
    }

    void backspace() {
        StringBuilder line = cur();
        if (vcol > 0) {
            int p = posOf(line, vcol - 1);
            line.delete(p, tokenEnd(line, p));
            vcol--;
            return;
        }
        int p = posOf(line, 0);
        if (p > 0) {
            line.delete(0, p);
            return;
        }
        if (row > 0) {
            StringBuilder prev = lines.get(row - 1);
            int pv = visibleCount(prev);
            if (BbsText.visibleWidth(prev.toString()) + BbsText.visibleWidth(line.toString()) > maxWidth) {
                // 接不上去：只移游標
                row--;
                vcol = pv;
                return;
            }
            prev.append(line);
            lines.remove(row);
            row--;
            vcol = pv;
        }
    }

    void delete() {
        StringBuilder line = cur();
        int n = visibleCount(line);
        if (vcol < n) {
            int p = posOf(line, vcol);
            line.delete(p, tokenEnd(line, p));
            return;
        }
        if (row + 1 < lines.size()) {
            StringBuilder next = lines.get(row + 1);
            if (BbsText.visibleWidth(line.toString()) + BbsText.visibleWidth(next.toString()) <= maxWidth) {
                line.append(next);
                lines.remove(row + 1);
            }
        }
    }

    void left() {
        if (vcol > 0) {
            vcol--;
        } else if (row > 0) {
            row--;
            vcol = visibleCount(cur());
        }
    }

    void right() {
        if (vcol < visibleCount(cur())) {
            vcol++;
        } else if (row + 1 < lines.size()) {
            row++;
            vcol = 0;
        }
    }

    void up() {
        if (row > 0) {
            moveRow(row - 1);
        }
    }

    void down() {
        if (row + 1 < lines.size()) {
            moveRow(row + 1);
        }
    }

    private void moveRow(int r) {
        int target = cursorColumn();
        row = r;
        StringBuilder line = cur();
        int n = visibleCount(line);
        int v = 0;
        while (v < n && widthOf(line, v + 1) <= target) {
            v++;
        }
        vcol = v;
    }

    void home() {
        vcol = 0;
    }

    void end() {
        vcol = visibleCount(cur());
    }

    void deleteLine() {
        if (lines.size() <= 1) {
            lines.get(0).setLength(0);
        } else {
            lines.remove(row);
            row = Math.min(row, lines.size() - 1);
        }
        vcol = 0;
    }

    /** 讓游標所在列留在 rows 列的可視範圍內，回傳第一列。 */
    int scroll(int rows) {
        if (row < top) {
            top = row;
        } else if (row >= top + rows) {
            top = row - rows + 1;
        }
        top = Math.max(0, Math.min(top, Math.max(0, lines.size() - 1)));
        return top;
    }
}
