package com.example.plugin.formatter;

import com.example.plugin.formatter.InvisibleChars.Kind;
import com.example.plugin.formatter.InvisibleChars.Mark;
import com.example.plugin.formatter.InvisibleChars.Options;
import com.example.plugin.formatter.InvisibleChars.Special;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1456 隱藏字元顯示模型：只回報位置與種類，不動原文。 */
public class InvisibleCharsTest {

    private static final Options ALL = new Options(true, true, true, true);

    private static Mark m(int start, int len, Kind kind) {
        return new Mark(start, len, kind, Special.NONE);
    }

    @Test
    public void allOffByDefaultMarksNothing() {
        assertEquals(List.of(), InvisibleChars.marks("a b\t\r\nc\u3000", new Options()));
        assertEquals(List.of(), InvisibleChars.marks(null, ALL));
        assertEquals(List.of(), InvisibleChars.marks("", ALL));
    }

    @Test
    public void newlinesDistinguishLfCrlfAndLoneCr() {
        String text = "a\nb\r\nc\rd";
        assertEquals(List.of(m(1, 1, Kind.LF), m(3, 2, Kind.CRLF), m(6, 1, Kind.CR)),
                InvisibleChars.marks(text, new Options(true, false, false, false)));
    }

    @Test
    public void tabsOnlyWhenTabSwitchIsOn() {
        String text = "a\tb\t";
        assertEquals(List.of(m(1, 1, Kind.TAB), m(3, 1, Kind.TAB)),
                InvisibleChars.marks(text, new Options(false, true, false, false)));
        assertEquals(List.of(), InvisibleChars.marks(text, new Options(true, false, true, true)));
    }

    @Test
    public void spacesSplitInteriorAndTrailing() {
        // "a b  \nc \r\nd e " → 行中空白、行尾空白（\n 前、\r\n 前、文字結尾）
        String text = "a b  \nc \r\nd e ";
        List<Mark> marks = InvisibleChars.marks(text, new Options(false, false, true, false));
        assertEquals(List.of(
                m(1, 1, Kind.SPACE),
                m(3, 1, Kind.TRAILING_SPACE),
                m(4, 1, Kind.TRAILING_SPACE),
                m(7, 1, Kind.TRAILING_SPACE),
                m(11, 1, Kind.SPACE),
                m(13, 1, Kind.TRAILING_SPACE)), marks);
    }

    @Test
    public void spacesBeforeTabAtLineEndCountAsTrailing() {
        assertEquals(List.of(m(1, 1, Kind.TRAILING_SPACE)),
                InvisibleChars.marks("a \t\nb", new Options(false, false, true, false)));
    }

    @Test
    public void specialWhitespaceIsCategorised() {
        String text = "\u3000|\u00A0|\u200B|\u200C|\u200D|\uFEFF|\u2003|\u202F|\u2060|x";
        List<Mark> marks = InvisibleChars.marks(text, new Options(false, false, false, true));
        assertEquals(9, marks.size());
        assertEquals(new Mark(0, 1, Kind.SPECIAL, Special.FULLWIDTH), marks.get(0));
        assertEquals(new Mark(2, 1, Kind.SPECIAL, Special.NBSP), marks.get(1));
        assertEquals(Special.ZERO_WIDTH, marks.get(2).special);
        assertEquals(Special.ZERO_WIDTH, marks.get(3).special);
        assertEquals(Special.ZERO_WIDTH, marks.get(4).special);
        assertEquals(Special.ZERO_WIDTH, marks.get(5).special);
        assertEquals(Special.OTHER_SPACE, marks.get(6).special);
        assertEquals(Special.OTHER_SPACE, marks.get(7).special);
        assertEquals(Special.ZERO_WIDTH, marks.get(8).special);
        for (int i = 0; i < marks.size(); i++) {
            assertEquals(i * 2, marks.get(i).start);
        }
    }

    @Test
    public void switchesAreIndependentAndCombine() {
        String text = "a b\t\u3000\r\n ";
        assertEquals(1, InvisibleChars.marks(text, new Options(true, false, false, false)).size());
        assertEquals(1, InvisibleChars.marks(text, new Options(false, true, false, false)).size());
        assertEquals(2, InvisibleChars.marks(text, new Options(false, false, true, false)).size());
        assertEquals(1, InvisibleChars.marks(text, new Options(false, false, false, true)).size());
        assertEquals(5, InvisibleChars.marks(text, ALL).size());
    }

    @Test
    public void rangeScanReportsAbsoluteOffsetsAndKeepsTrailingLogic() {
        String text = "x\nab  \ncd \r\nz";
        // 只掃第二、三行（從行首到行尾），結果位置仍是整份文字裡的位置
        List<Mark> marks = InvisibleChars.marks(text, 2, 11, new Options(false, false, true, false));
        assertEquals(List.of(m(4, 1, Kind.TRAILING_SPACE), m(5, 1, Kind.TRAILING_SPACE),
                m(9, 1, Kind.TRAILING_SPACE)), marks);
    }

    @Test
    public void optionsAreImmutableAndComparable() {
        Options a = new Options().withNewline(true);
        assertTrue(a.newline && !a.tab && !a.space && !a.special);
        assertEquals(new Options(true, false, false, false), a);
        assertEquals(new Options(true, true, true, true), a.withTab(true).withSpace(true).withSpecial(true));
        assertTrue(a.any());
        assertTrue(!new Options().any());
    }
}
