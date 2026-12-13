package com.example.plugin.schedule;

import com.example.ui.NightTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 單次模式的小月曆（深色、跟隨目前主題色）：◀ 上月／年月標題／下月 ▶、週日～週六標頭，
 * 標示今天與目前已選日期，點一天就回呼並自動收起。
 */
final class MiniCalendarPopup extends JPopupMenu {

    static final String[] WEEKDAYS = {"日", "一", "二", "三", "四", "五", "六"};
    static final int CELL_W = 32;
    static final int CELL_H = 26;

    private final LocalDate today;
    private final Consumer<LocalDate> onPick;
    private LocalDate selected;
    private YearMonth shown;
    private final JLabel title = new JLabel("", SwingConstants.CENTER);
    private final JPanel grid = new JPanel(new GridLayout(0, 7, 1, 1));
    private final Map<LocalDate, DayButton> dayButtons = new LinkedHashMap<>();
    private final JButton prevButton = navButton("\u25C0", "上個月");
    private final JButton nextButton = navButton("\u25B6", "下個月");

    MiniCalendarPopup(LocalDate selected, LocalDate today, Consumer<LocalDate> onPick) {
        this.today = today == null ? LocalDate.now() : today;
        this.selected = selected;
        this.onPick = onPick;
        this.shown = YearMonth.from(selected != null ? selected : this.today);
        setName("mini-calendar");
        setLayout(new BorderLayout(0, 4));
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(NightTheme.EDGE, 1),
                BorderFactory.createEmptyBorder(6, 6, 6, 6)));
        setBackground(NightTheme.PANEL);
        setOpaque(true);

        title.setFont(UiFonts.chineseBold(13));
        title.setForeground(NightTheme.INK);
        title.setName("mini-calendar-title");
        JPanel header = new JPanel(new BorderLayout(4, 0));
        header.setOpaque(false);
        header.add(prevButton, BorderLayout.WEST);
        header.add(title, BorderLayout.CENTER);
        header.add(nextButton, BorderLayout.EAST);
        prevButton.addActionListener(e -> prevMonth());
        nextButton.addActionListener(e -> nextMonth());
        add(header, BorderLayout.NORTH);

        grid.setOpaque(false);
        add(grid, BorderLayout.CENTER);
        rebuild();
    }

    YearMonth shownMonth() {
        return shown;
    }

    LocalDate selectedDate() {
        return selected;
    }

    String titleText() {
        return shown.getYear() + " 年 " + shown.getMonthValue() + " 月";
    }

    void prevMonth() {
        showMonth(shown.minusMonths(1));
    }

    void nextMonth() {
        showMonth(shown.plusMonths(1));
    }

    void showMonth(YearMonth month) {
        if (month == null || month.equals(shown)) {
            return;
        }
        shown = month;
        rebuild();
    }

    /** 這個月 1 號前面要補幾格空白（週日開頭）。 */
    static int leadingBlanks(YearMonth month) {
        return month.atDay(1).getDayOfWeek().getValue() % 7;
    }

    /** 選一天：記下、回呼、收起。 */
    void pick(LocalDate date) {
        if (date == null) {
            return;
        }
        selected = date;
        setVisible(false);
        if (onPick != null) {
            onPick.accept(date);
        }
    }

    JButton dayButtonForTests(LocalDate date) {
        return dayButtons.get(date);
    }

    JButton prevButtonForTests() {
        return prevButton;
    }

    JButton nextButtonForTests() {
        return nextButton;
    }

    boolean isTodayMarked(LocalDate date) {
        DayButton b = dayButtons.get(date);
        return b != null && b.isToday;
    }

    boolean isSelectedMarked(LocalDate date) {
        DayButton b = dayButtons.get(date);
        return b != null && b.isSelected;
    }

    int dayCountForTests() {
        return dayButtons.size();
    }

    /** 顯示在輸入框正下方。 */
    void showBelow(Component invoker) {
        show(invoker, 0, invoker.getHeight() + 2);
    }

    private void rebuild() {
        title.setText(titleText());
        grid.removeAll();
        dayButtons.clear();
        for (int i = 0; i < WEEKDAYS.length; i++) {
            JLabel head = new JLabel(WEEKDAYS[i], SwingConstants.CENTER);
            head.setFont(UiFonts.chineseBold(12));
            head.setForeground(i == 0 || i == 6 ? NightTheme.ACCENT_INFO : NightTheme.MUTED);
            head.setPreferredSize(new Dimension(CELL_W, CELL_H - 4));
            grid.add(head);
        }
        for (int i = 0; i < leadingBlanks(shown); i++) {
            JLabel blank = new JLabel("");
            blank.setPreferredSize(new Dimension(CELL_W, CELL_H));
            grid.add(blank);
        }
        for (int d = 1; d <= shown.lengthOfMonth(); d++) {
            LocalDate date = shown.atDay(d);
            DayButton b = new DayButton(date, date.equals(today), date.equals(selected), date.isBefore(today));
            b.addActionListener(e -> pick(date));
            dayButtons.put(date, b);
            grid.add(b);
        }
        // 補滿到 6 週，換月時浮層高度不跳動
        int cells = leadingBlanks(shown) + shown.lengthOfMonth();
        for (int i = cells; i < 42; i++) {
            JLabel blank = new JLabel("");
            blank.setPreferredSize(new Dimension(CELL_W, CELL_H));
            grid.add(blank);
        }
        grid.revalidate();
        grid.repaint();
        pack();
        revalidate();
        repaint();
    }

    private static JButton navButton(String text, String tip) {
        JButton b = new JButton(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                if (getModel().isRollover() || getModel().isPressed()) {
                    g2.setColor(NightTheme.SELECT);
                    g2.fillRect(0, 0, getWidth(), getHeight());
                }
                g2.setColor(NightTheme.PINK);
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                int x = (getWidth() - fm.stringWidth(getText())) / 2;
                int y = (getHeight() - fm.getHeight()) / 2 + fm.getAscent();
                g2.drawString(getText(), x, y);
                g2.dispose();
            }
        };
        b.setFont(UiFonts.chineseBold(12));
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setOpaque(false);
        b.setRolloverEnabled(true);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setPreferredSize(new Dimension(30, 24));
        return b;
    }

    /** 一天：已選＝粉底、今天＝亮色外框、過去的日子字較暗。 */
    private static final class DayButton extends JButton {
        final boolean isToday;
        final boolean isSelected;
        private final boolean past;

        DayButton(LocalDate date, boolean isToday, boolean isSelected, boolean past) {
            super(String.valueOf(date.getDayOfMonth()));
            this.isToday = isToday;
            this.isSelected = isSelected;
            this.past = past;
            setName("day-" + date);
            setFont(UiFonts.latinPlain(13));
            setFocusable(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(CELL_W, CELL_H));
            setToolTipText(date.toString());
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            int w = getWidth();
            int h = getHeight();
            if (isSelected) {
                g2.setColor(NightTheme.PINK);
                g2.fillRect(0, 0, w, h);
            } else if (getModel().isRollover() || getModel().isPressed()) {
                g2.setColor(NightTheme.SELECT);
                g2.fillRect(0, 0, w, h);
            } else {
                g2.setColor(NightTheme.FIELD);
                g2.fillRect(0, 0, w, h);
            }
            if (isToday) {
                g2.setColor(NightTheme.ACCENT_TITLE);
                g2.drawRect(0, 0, w - 1, h - 1);
                g2.drawRect(1, 1, w - 3, h - 3);
            }
            g2.setColor(isSelected ? NightTheme.PINK_INK : past ? NightTheme.MUTED : NightTheme.INK);
            Font font = isToday || isSelected ? UiFonts.latinPlain(13).deriveFont(Font.BOLD) : getFont();
            g2.setFont(font);
            FontMetrics fm = g2.getFontMetrics();
            int x = (w - fm.stringWidth(getText())) / 2;
            int y = (h - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(getText(), x, y);
            g2.dispose();
        }
    }
}
