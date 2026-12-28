package com.example.plugin.schedule;

import com.example.ui.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 編輯不上班打卡的日期。取消時回傳 null。
 * <p>
 * 日期用年月日下拉，不用 LGoodDatePicker。Mac 上那個月曆彈出層會疊字，
 * 日期欄也會畫成「年 月9日」。
 */
public class SkipDatesDialog extends JDialog {

    private static final DateTimeFormatter LABEL =
            DateTimeFormatter.ofPattern("yyyy-MM-dd（E）", Locale.TAIWAN);

    private final JComboBox<Integer> yearCombo;
    private final JComboBox<Integer> monthCombo;
    private final JComboBox<Integer> dayCombo;
    private final DefaultListModel<LocalDate> listModel;
    private final JList<LocalDate> dateList;
    private final JButton importButton;
    private final JLabel statusLabel;
    private final LocalDate today;
    private boolean confirmed;
    private boolean adjustingDays;

    private SkipDatesDialog(Frame owner, List<LocalDate> initial) {
        this(owner, initial, LocalDate.now());
    }

    SkipDatesDialog(Frame owner, List<LocalDate> initial, LocalDate today) {
        super(owner, "跳過日期", true);
        setLayout(new BorderLayout(8, 8));

        Font font = UiFonts.chinesePlain(13);
        Font bold = UiFonts.chineseBold(13);
        Font fieldFont = UiFonts.latinPlain(13);
        this.today = today;

        JLabel hint = new JLabel("這些日期不執行。時分維持原設定。");
        hint.setFont(font);
        hint.setBorder(new EmptyBorder(8, 12, 0, 12));
        add(hint, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(0, 8));
        center.setBorder(new EmptyBorder(8, 12, 4, 12));

        int maxYear = today.getYear() + 1;
        if (initial != null) {
            for (LocalDate date : initial) {
                if (date != null && date.getYear() > maxYear) {
                    maxYear = date.getYear();
                }
            }
        }
        yearCombo = numberCombo(today.getYear(), maxYear, today.getYear(), false, fieldFont);
        monthCombo = numberCombo(1, 12, today.getMonthValue(), true, fieldFont);
        dayCombo = numberCombo(1, 31, today.getDayOfMonth(), true, fieldFont);
        refreshDays(today.getDayOfMonth());
        yearCombo.addActionListener(e -> refreshDays(selectedDay()));
        monthCombo.addActionListener(e -> refreshDays(selectedDay()));

        JButton addButton = new CandyButton("加入", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        addButton.setFont(bold);
        addButton.addActionListener(e -> addSelectedDate());

        JPanel addRow = new JPanel();
        addRow.setLayout(new BoxLayout(addRow, BoxLayout.X_AXIS));
        addRow.add(yearCombo);
        addRow.add(unitLabel("年", font));
        addRow.add(Box.createHorizontalStrut(8));
        addRow.add(monthCombo);
        addRow.add(unitLabel("月", font));
        addRow.add(Box.createHorizontalStrut(8));
        addRow.add(dayCombo);
        addRow.add(unitLabel("日", font));
        addRow.add(Box.createHorizontalStrut(12));
        addRow.add(addButton);
        center.add(addRow, BorderLayout.NORTH);

        listModel = new DefaultListModel<>();
        if (initial != null) {
            for (LocalDate date : initial) {
                if (date != null && !listModel.contains(date)) {
                    listModel.addElement(date);
                }
            }
        }
        dateList = new JList<>(listModel);
        dateList.setFont(font);
        dateList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        dateList.setVisibleRowCount(6);
        dateList.setBackground(CandyTheme.ROW);
        dateList.setForeground(CandyTheme.INK);
        dateList.setSelectionBackground(CandyTheme.ROW_SELECT);
        dateList.setSelectionForeground(CandyTheme.INK);
        dateList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                String text = value instanceof LocalDate ? labelFor((LocalDate) value) : String.valueOf(value);
                return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
            }
        });
        JScrollPane scroll = new JScrollPane(dateList);
        scroll.putClientProperty(CandyScrollBar.MARK, Boolean.TRUE);
        scroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        scroll.setPreferredSize(new Dimension(440, 190));
        UiScrollSpeed.tune(scroll);
        center.add(scroll, BorderLayout.CENTER);

        JButton removeButton = new CandyButton("移除", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        removeButton.setFont(bold);
        removeButton.addActionListener(e -> removeSelected());
        JButton clearButton = new CandyButton("清除全部", CandyButton.Variant.DANGER, CandyButton.Size.SMALL);
        clearButton.setFont(bold);
        clearButton.addActionListener(e -> clearAll());

        JPanel listActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        listActions.setOpaque(false);
        listActions.add(removeButton);
        listActions.add(clearButton);
        importButton = new CandyButton("匯入國定假日", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        importButton.setFont(bold);
        importButton.setToolTipText("加入今天以後的台灣國定假日（人事行政總處辦公日曆表，含補假）");
        importButton.addActionListener(e -> importHolidays());
        listActions.add(importButton);

        statusLabel = new JLabel(" ");
        statusLabel.setFont(font);

        JPanel listFooter = new JPanel(new BorderLayout(0, 4));
        listFooter.setOpaque(false);
        listFooter.add(listActions, BorderLayout.NORTH);
        JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        statusRow.setOpaque(false);
        statusRow.add(statusLabel);
        listFooter.add(statusRow, BorderLayout.SOUTH);
        center.add(listFooter, BorderLayout.SOUTH);
        add(center, BorderLayout.CENTER);

        JButton okButton = new CandyButton("完成", CandyButton.Variant.PRIMARY, CandyButton.Size.SMALL);
        okButton.setFont(bold);
        okButton.addActionListener(e -> {
            confirmed = true;
            dispose();
        });
        JButton cancelButton = new CandyButton("取消", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        cancelButton.setFont(font);
        cancelButton.addActionListener(e -> dispose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setBorder(new EmptyBorder(0, 12, 10, 12));
        buttons.add(cancelButton);
        buttons.add(okButton);
        add(buttons, BorderLayout.SOUTH);

        getRootPane().setDefaultButton(addButton);
        NightTheme.apply(getContentPane());
        pack();
        setMinimumSize(getSize());
        setLocationRelativeTo(owner);
    }

    /**
     * @return 確認後的日期（已排序）；取消為 null
     */
    public static List<LocalDate> showDialog(Frame owner, List<LocalDate> initial) {
        SkipDatesDialog dialog = new SkipDatesDialog(owner, initial);
        dialog.setVisible(true);
        if (!dialog.confirmed) {
            return null;
        }
        List<LocalDate> dates = new ArrayList<>();
        for (int i = 0; i < dialog.listModel.size(); i++) {
            dates.add(dialog.listModel.get(i));
        }
        dates.sort(LocalDate::compareTo);
        return dates;
    }

    /** 清單顯示文字：日期（星期），內建的台灣國定假日再加上假日名稱。 */
    static String labelFor(LocalDate date) {
        String text = LABEL.format(date);
        String name = TaiwanNationalHolidays.nameOf(date);
        return name == null ? text : text + name;
    }

    /** 加入今天以後、尚未在清單中的台灣國定假日，維持由舊到新排序。 */
    int importHolidays() {
        List<LocalDate> current = new ArrayList<>();
        for (int i = 0; i < listModel.size(); i++) {
            current.add(listModel.get(i));
        }
        List<LocalDate> merged = TaiwanNationalHolidays.mergeUpcoming(current, today);
        int added = merged.size() - current.size();
        if (added > 0) {
            listModel.clear();
            for (LocalDate date : merged) {
                listModel.addElement(date);
            }
            statusLabel.setText("已加入 " + added + " 個台灣國定假日。");
        } else if (TaiwanNationalHolidays.upcoming(today).isEmpty()) {
            statusLabel.setText("目前沒有可匯入的台灣國定假日。");
        } else {
            statusLabel.setText("今天以後的台灣國定假日都已在清單中。");
        }
        return added;
    }

    List<LocalDate> datesForTests() {
        List<LocalDate> dates = new ArrayList<>();
        for (int i = 0; i < listModel.size(); i++) {
            dates.add(listModel.get(i));
        }
        return dates;
    }

    JButton importButtonForTests() {
        return importButton;
    }

    String statusForTests() {
        return statusLabel.getText().trim();
    }

    JList<LocalDate> listForTests() {
        return dateList;
    }

    private void addSelectedDate() {
        LocalDate date = selectedDate();
        if (date == null) {
            UiFonts.showWarning(this, "請選擇有效的日期。", "跳過日期");
            return;
        }
        if (date.isBefore(LocalDate.now())) {
            UiFonts.showWarning(this, "不能加入今天以前的日期。", "跳過日期");
            return;
        }
        if (listModel.contains(date)) {
            UiFonts.showWarning(this, "這個日期已在清單中。", "跳過日期");
            return;
        }
        int index = 0;
        while (index < listModel.size() && listModel.get(index).isBefore(date)) {
            index++;
        }
        listModel.add(index, date);
        dateList.setSelectedIndex(index);
    }

    private void removeSelected() {
        int index = dateList.getSelectedIndex();
        if (index < 0) {
            UiFonts.showWarning(this, "請先選取要移除的日期。", "跳過日期");
            return;
        }
        listModel.remove(index);
        if (!listModel.isEmpty()) {
            dateList.setSelectedIndex(Math.min(index, listModel.size() - 1));
        }
    }

    private void clearAll() {
        if (listModel.isEmpty()) {
            return;
        }
        int confirm = UiFonts.showConfirm(
                this,
                "確定清除全部跳過日期？",
                "跳過日期",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE);
        if (confirm == JOptionPane.YES_OPTION) {
            listModel.clear();
        }
    }

    private LocalDate selectedDate() {
        Integer year = (Integer) yearCombo.getSelectedItem();
        Integer month = (Integer) monthCombo.getSelectedItem();
        Integer day = (Integer) dayCombo.getSelectedItem();
        if (year == null || month == null || day == null) {
            return null;
        }
        int length = YearMonth.of(year, month).lengthOfMonth();
        if (day < 1 || day > length) {
            return null;
        }
        return LocalDate.of(year, month, day);
    }

    private int selectedDay() {
        Integer day = (Integer) dayCombo.getSelectedItem();
        return day == null ? 1 : day;
    }

    private void refreshDays(int preferredDay) {
        if (adjustingDays) {
            return;
        }
        Integer year = (Integer) yearCombo.getSelectedItem();
        Integer month = (Integer) monthCombo.getSelectedItem();
        if (year == null || month == null) {
            return;
        }
        int length = YearMonth.of(year, month).lengthOfMonth();
        int day = Math.min(Math.max(preferredDay, 1), length);
        adjustingDays = true;
        try {
            dayCombo.removeAllItems();
            for (int d = 1; d <= length; d++) {
                dayCombo.addItem(d);
            }
            dayCombo.setSelectedItem(day);
        } finally {
            adjustingDays = false;
        }
    }

    private static JLabel unitLabel(String text, Font font) {
        JLabel label = new JLabel(text);
        label.setFont(font);
        label.setBorder(new EmptyBorder(0, 4, 0, 0));
        return label;
    }

    private static JComboBox<Integer> numberCombo(int from, int to, int selected, boolean pad2, Font font) {
        JComboBox<Integer> combo = new JComboBox<>();
        for (int i = from; i <= to; i++) {
            combo.addItem(i);
        }
        combo.setFont(font);
        combo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                String text = "";
                if (value instanceof Integer) {
                    int number = (Integer) value;
                    text = pad2 ? String.format("%02d", number) : Integer.toString(number);
                }
                Component component = super.getListCellRendererComponent(
                        list, text, index, isSelected, cellHasFocus);
                component.setFont(font);
                return component;
            }
        });
        combo.setSelectedItem(selected);
        CandyComboBox.install(combo);
        FontMetrics fm = combo.getFontMetrics(font);
        String sample = pad2 ? "31" : "2099";
        int textW = fm.stringWidth(sample);
        int chromePad = 44;
        int w = Math.max(combo.getPreferredSize().width, textW + chromePad);
        int h = Math.max(30, combo.getPreferredSize().height);
        Dimension size = new Dimension(w, h);
        combo.setMinimumSize(size);
        combo.setPreferredSize(size);
        combo.setMaximumSize(size);
        return combo;
    }
}
