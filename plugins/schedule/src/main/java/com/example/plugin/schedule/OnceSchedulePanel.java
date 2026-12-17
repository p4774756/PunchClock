package com.example.plugin.schedule;

import com.example.ui.*;


import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/**
 * #1924 獨立的「單次排程」卡片：自己的啟用、日期（輸入、小月曆、「今天」）、時、分、±5 分隨機，
 * 以及狀態、倒數、預計觸發、結果、鎖定設定。版面比照核心的每日排程卡片。
 */
final class OnceSchedulePanel {

    final JPanel panel = new CandyPanel();
    final JLabel title = new JLabel("單次排程");
    final JCheckBox enabledCheckBox = new CandyCheckBox("啟用", false);
    final JComboBox<String> hourCombo;
    final JComboBox<String> minuteCombo;
    final JCheckBox randomOffsetCheckBox = new CandyCheckBox("±5 分隨機", true);
    final JLabel dateLabel;
    final JTextField dateField = new CandyTextField("", 9);
    final JButton calendarButton;
    final JButton todayButton;
    final CompactShellPanels.WrappingLabel hint = new CompactShellPanels.WrappingLabel("").trackWidth();
    final JLabel statusLabel = metric("—");
    final JLabel countdownLabel = metric("—");
    final JLabel triggerLabel = metric("—");
    final JLabel resultLabel = metric("—");
    final JLabel lockedSettingsLabel = metric("—");

    OnceSchedulePanel(Font mainFont, Font boldFont) {
        String[] hours = new String[24];
        for (int i = 0; i < 24; i++) {
            hours[i] = String.format("%02d", i);
        }
        hourCombo = new JComboBox<>(hours);
        hourCombo.setFont(mainFont);
        hourCombo.setPrototypeDisplayValue("00");
        hourCombo.setToolTipText("單次排程預定執行的小時（00–23）");
        CandyComboBox.install(hourCombo);
        PanelFactory.lockComboSize(hourCombo, 56);

        String[] minutes = new String[60];
        for (int i = 0; i < 60; i++) {
            minutes[i] = String.format("%02d", i);
        }
        minuteCombo = new JComboBox<>(minutes);
        minuteCombo.setFont(mainFont);
        minuteCombo.setPrototypeDisplayValue("00");
        minuteCombo.setToolTipText("單次排程預定執行的分鐘（00–59）");
        CandyComboBox.install(minuteCombo);
        PanelFactory.lockComboSize(minuteCombo, 56);

        enabledCheckBox.setFont(boldFont);
        enabledCheckBox.setToolTipText("勾選後在指定日期時間執行一次，跑完自動取消啟用；不影響每日排程");
        randomOffsetCheckBox.setFont(mainFont);
        randomOffsetCheckBox.setToolTipText("在設定時間前後隨機 ±5 分鐘");

        title.setFont(boldFont);
        title.setForeground(NightTheme.INK);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel hourUnit = new JLabel("時");
        hourUnit.setFont(mainFont);
        JLabel minUnit = new JLabel("分");
        minUnit.setFont(mainFont);
        JPanel scheduleRow = PanelFactory.wrapFlowRow(0, 2,
                enabledCheckBox,
                PanelFactory.inlinePair(hourCombo, hourUnit),
                PanelFactory.inlinePair(minuteCombo, minUnit),
                randomOffsetCheckBox);

        dateLabel = PanelFactory.labeled(mainFont, "日期");
        dateLabel.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 0, 0, 6));
        dateField.setFont(UiFonts.latinPlain(13));
        dateField.setToolTipText("單次執行的日期（YYYY-MM-DD）。預設今天，若今天這個時間已過就是明天");
        Dimension fieldSize = new Dimension(
                Math.max(104, dateField.getPreferredSize().width),
                Math.max(28, dateField.getPreferredSize().height));
        dateField.setPreferredSize(fieldSize);
        dateField.setMinimumSize(fieldSize);
        dateField.setMaximumSize(fieldSize);

        calendarButton = new CandyButton("", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        ((CandyButton) calendarButton).setIcon(new SlotController.CalendarIcon());
        calendarButton.setToolTipText("用小月曆選日期");
        calendarButton.setFocusable(false);
        Dimension calSize = new Dimension(32, dateField.getPreferredSize().height);
        calendarButton.setPreferredSize(calSize);
        calendarButton.setMinimumSize(calSize);
        calendarButton.setMaximumSize(calSize);

        todayButton = new CandyButton("今天", CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        todayButton.setFont(dateField.getFont().deriveFont(Font.PLAIN, 12f));
        todayButton.setToolTipText("把單次日期設成今天");
        todayButton.setFocusable(false);
        todayButton.setMargin(new Insets(0, 6, 0, 6));
        Dimension todaySize = new Dimension(
                Math.max(48, todayButton.getPreferredSize().width), dateField.getPreferredSize().height);
        todayButton.setPreferredSize(todaySize);
        todayButton.setMinimumSize(todaySize);
        todayButton.setMaximumSize(todaySize);

        JPanel dateGroup = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
        dateGroup.setOpaque(false);
        dateGroup.add(dateLabel);
        dateGroup.add(dateField);
        dateGroup.add(javax.swing.Box.createHorizontalStrut(4));
        dateGroup.add(calendarButton);
        dateGroup.add(javax.swing.Box.createHorizontalStrut(4));
        dateGroup.add(todayButton);
        JPanel dateRow = PanelFactory.wrapFlowRow(0, 2, dateGroup);

        hint.setFont(mainFont);
        hint.setForeground(NightTheme.MUTED);
        hint.setAlignmentX(Component.LEFT_ALIGNMENT);
        hint.setVisible(false);

        JPanel settings = new JPanel();
        settings.setOpaque(false);
        settings.setLayout(new javax.swing.BoxLayout(settings, javax.swing.BoxLayout.Y_AXIS));
        settings.setAlignmentX(Component.LEFT_ALIGNMENT);
        settings.add(title);
        settings.add(javax.swing.Box.createVerticalStrut(6));
        settings.add(scheduleRow);
        settings.add(javax.swing.Box.createVerticalStrut(4));
        settings.add(dateRow);
        settings.add(hint);

        JPanel statusGrid = new JPanel(new GridBagLayout());
        statusGrid.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(6, 0, 6, 12);
        g.gridwidth = 1;
        g.weightx = 0.5;
        g.gridy = 0;
        g.gridx = 0;
        statusGrid.add(cell("狀態", statusLabel, mainFont), g);
        g.gridx = 1;
        statusGrid.add(cell("倒數", countdownLabel, mainFont), g);
        g.gridy = 1;
        g.gridx = 0;
        statusGrid.add(cell("預計觸發", triggerLabel, mainFont), g);
        g.gridx = 1;
        g.insets = new Insets(2, 0, 2, 0);
        statusGrid.add(cell("結果", resultLabel, mainFont), g);
        g.gridy = 2;
        g.gridx = 0;
        g.gridwidth = 2;
        g.weightx = 1.0;
        statusGrid.add(cell("鎖定設定", lockedSettingsLabel, mainFont), g);
        int statusH = statusGrid.getPreferredSize().height;
        statusGrid.setMinimumSize(new Dimension(0, statusH));
        statusGrid.setMaximumSize(new Dimension(Integer.MAX_VALUE, statusH));

        JPanel mainCol = new JPanel(new BorderLayout(0, 12));
        mainCol.setOpaque(false);
        mainCol.add(settings, BorderLayout.NORTH);
        mainCol.add(statusGrid, BorderLayout.CENTER);

        panel.setLayout(new BorderLayout(0, 4));
        panel.add(mainCol, BorderLayout.CENTER);
        panel.setName("once-schedule-card");
    }

    private static JLabel metric(String text) {
        JLabel label = new JLabel(text);
        label.setHorizontalAlignment(JLabel.LEFT);
        return label;
    }

    private static JPanel cell(String title, JLabel value, Font font) {
        JPanel cell = new JPanel(new BorderLayout(0, 0));
        cell.setOpaque(false);
        JLabel titleLabel = new JLabel(title);
        titleLabel.setHorizontalAlignment(JLabel.LEFT);
        titleLabel.setFont(new Font(font.getName(), Font.BOLD, 12));
        titleLabel.setForeground(NightTheme.MUTED);
        value.setFont(new Font(font.getName(), Font.PLAIN, 13));
        value.setHorizontalAlignment(JLabel.LEFT);
        cell.add(titleLabel, BorderLayout.NORTH);
        cell.add(value, BorderLayout.CENTER);
        return cell;
    }
}
