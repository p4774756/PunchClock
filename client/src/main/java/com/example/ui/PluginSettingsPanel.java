package com.example.ui;

import com.example.plugin.SysHelperPlugin;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * 「設定 → 外掛」：每個已登記的外掛一列（開關＋名稱＋一行說明）。
 *
 * <p>只負責畫面。開關由使用者按下時才呼叫 {@code onToggle}；程式端用
 * {@link #setPluginEnabled} 同步狀態不會觸發回呼，所以載入設定檔不會又存一次檔。
 */
public final class PluginSettingsPanel extends JPanel {

    private final Font mainFont;
    private final Font boldFont;
    private final Map<String, CandySwitch> switches = new LinkedHashMap<>();
    private final Map<String, JLabel> versionLabels = new LinkedHashMap<>();
    private final Map<String, String> externalVersions = new LinkedHashMap<>();
    private final JLabel notes = new CompactShellPanels.WrappingLabel("");
    private final JPanel rows = new JPanel();
    private BiConsumer<String, Boolean> onToggle = (id, enabled) -> { };

    public PluginSettingsPanel(Font mainFont, Font boldFont) {
        super(new BorderLayout(0, 8));
        this.mainFont = mainFont;
        this.boldFont = boldFont;
        setOpaque(false);
        setAlignmentX(LEFT_ALIGNMENT);

        rows.setOpaque(false);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        add(rows, BorderLayout.CENTER);

        JLabel footer = new CompactShellPanels.WrappingLabel(
                "關閉只會隱藏分頁入口；背景功能（排程、傳檔）仍照常運作。");
        footer.setFont(mainFont);
        footer.setForeground(NightTheme.MUTED);
        // #1361 外掛載入略過、外掛更新已下載等安靜提示；沒有時整列隱藏。
        notes.setFont(mainFont);
        notes.setForeground(NightTheme.MUTED);
        notes.setVisible(false);
        JPanel south = new JPanel();
        south.setOpaque(false);
        south.setLayout(new BoxLayout(south, BoxLayout.Y_AXIS));
        notes.setAlignmentX(LEFT_ALIGNMENT);
        footer.setAlignmentX(LEFT_ALIGNMENT);
        south.add(notes);
        south.add(footer);
        add(south, BorderLayout.SOUTH);
        showEmpty();
    }

    /**
     * 依傳入順序列出外掛，全部先設為開啟（之後用 {@link #setPluginEnabled} 套用設定檔）。
     * 可重複呼叫，會整個重建。
     */
    public void setPlugins(List<SysHelperPlugin> plugins, BiConsumer<String, Boolean> onToggle) {
        this.onToggle = onToggle == null ? (id, enabled) -> { } : onToggle;
        switches.clear();
        versionLabels.clear();
        rows.removeAll();
        if (plugins == null || plugins.isEmpty()) {
            showEmpty();
            return;
        }
        boolean first = true;
        for (SysHelperPlugin plugin : plugins) {
            if (!first) {
                rows.add(Box.createVerticalStrut(10));
            }
            first = false;
            rows.add(buildRow(plugin));
        }
        rows.revalidate();
        rows.repaint();
    }

    /** 同步開關狀態（不觸發回呼）。找不到 id 時不動作。 */
    public void setPluginEnabled(String id, boolean enabled) {
        CandySwitch toggle = switches.get(id);
        if (toggle != null && toggle.isSelected() != enabled) {
            toggle.setSelected(enabled);
        }
    }

    /**
     * 外部外掛（獨立 jar）的版本標示，例如 {@code v1.0.0}；名稱旁會顯示「外部外掛 v1.0.0」。
     * 沒列在這裡的是主程式內建分頁。
     */
    public void setExternalVersions(Map<String, String> versions) {
        externalVersions.clear();
        if (versions != null) {
            externalVersions.putAll(versions);
        }
        for (Map.Entry<String, JLabel> e : versionLabels.entrySet()) {
            String version = externalVersions.get(e.getKey());
            e.getValue().setText(version == null ? "內建" : "外部外掛 " + version);
        }
    }

    /** 外掛載入時被略過的 jar（一行一顆）。空清單時隱藏。 */
    public void setLoadNotes(List<String> skipped) {
        if (skipped == null || skipped.isEmpty()) {
            setNote("");
            return;
        }
        setNote("已略過 " + skipped.size() + " 個外掛：" + String.join("；", skipped));
    }

    /** 安靜的一行提示（例如「已下載 2 個外掛更新，重新啟動後套用」）；空字串隱藏。 */
    public void setNote(String text) {
        String value = text == null ? "" : text.trim();
        notes.setText(value);
        notes.setVisible(!value.isEmpty());
        revalidate();
        repaint();
    }

    public String noteText() {
        return notes.isVisible() ? notes.getText() : "";
    }

    public String versionTextFor(String id) {
        JLabel label = versionLabels.get(id);
        return label == null ? "" : label.getText();
    }

    public JToggleButton switchFor(String id) {
        return switches.get(id);
    }

    public List<String> pluginIds() {
        return List.copyOf(switches.keySet());
    }

    private void showEmpty() {
        rows.removeAll();
        JLabel empty = new JLabel("目前沒有可設定的外掛");
        empty.setFont(mainFont);
        empty.setForeground(NightTheme.MUTED);
        empty.setAlignmentX(LEFT_ALIGNMENT);
        rows.add(empty);
    }

    private JPanel buildRow(SysHelperPlugin plugin) {
        String id = plugin.id();
        String name = plugin.displayName();
        String description = plugin.tooltip();

        CandySwitch toggle = new CandySwitch();
        toggle.setSelected(true);
        toggle.setFont(boldFont);
        toggle.getAccessibleContext().setAccessibleName("啟用外掛 " + name);
        toggle.setToolTipText(description == null || description.isBlank() ? name : description);
        toggle.addActionListener(e -> onToggle.accept(id, toggle.isSelected()));
        switches.put(id, toggle);

        JLabel title = new JLabel(name);
        title.setFont(boldFont);
        title.setLabelFor(toggle);
        title.setAlignmentX(LEFT_ALIGNMENT);
        title.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        title.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (toggle.isEnabled()) {
                    toggle.doClick();
                }
            }
        });

        String version = externalVersions.get(id);
        JLabel versionLabel = new JLabel(version == null ? "內建" : "外部外掛 " + version);
        versionLabel.setFont(mainFont.deriveFont(Math.max(10f, mainFont.getSize2D() - 1f)));
        versionLabel.setForeground(NightTheme.MUTED);
        versionLabels.put(id, versionLabel);
        JPanel titleRow = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
        titleRow.setOpaque(false);
        titleRow.setAlignmentX(LEFT_ALIGNMENT);
        titleRow.add(title);
        titleRow.add(Box.createHorizontalStrut(8));
        titleRow.add(versionLabel);
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(titleRow);
        if (description != null && !description.isBlank()) {
            JLabel hint = new CompactShellPanels.WrappingLabel(description);
            hint.setFont(mainFont);
            hint.setForeground(NightTheme.MUTED);
            hint.setAlignmentX(LEFT_ALIGNMENT);
            text.add(Box.createVerticalStrut(2));
            text.add(hint);
        }

        // 開關靠上對齊第一行文字，不要被兩行文字撐到垂直置中。
        JPanel switchHolder = new JPanel(new BorderLayout());
        switchHolder.setOpaque(false);
        switchHolder.add(toggle, BorderLayout.NORTH);

        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.add(switchHolder, BorderLayout.WEST);
        row.add(text, BorderLayout.CENTER);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        return row;
    }
}
