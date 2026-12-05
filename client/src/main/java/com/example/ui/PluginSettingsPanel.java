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
    private final Map<String, CandyCheckBox> switches = new LinkedHashMap<>();
    private final Map<String, JLabel> versionLabels = new LinkedHashMap<>();
    private final Map<String, String> externalVersions = new LinkedHashMap<>();
    private final Map<String, Long> externalSizes = new LinkedHashMap<>();
    private final Map<String, CandyButton> removeButtons = new LinkedHashMap<>();
    private final Map<String, String> statusTexts = new LinkedHashMap<>();
    private final java.util.Set<String> backgroundIds = new java.util.HashSet<>();
    private final java.util.Set<String> pendingRemoval = new java.util.HashSet<>();
    /** 回傳 true 代表成功排定（或取消）移除。 */
    private java.util.function.BiPredicate<String, Boolean> onRemove = (id, remove) -> false;
    /** 頁尾說明：取消勾選的實際效果（#1368 改寫）。 */
    static final String FOOTER = "取消勾選只隱藏分頁，背景功能照常；按「移除」會在重新開啟後刪掉該外掛，之後也不會自動裝回。";
    static final String REMOVE_LABEL = "移除";
    static final String UNDO_REMOVE_LABEL = "復原";
    static final String REMOVE_PENDING = "重開後移除";
    private final JLabel notes = new CompactShellPanels.WrappingLabel("").trackWidth();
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
        rows.setAlignmentX(LEFT_ALIGNMENT);
        add(rows, BorderLayout.CENTER);

        JLabel footer = new CompactShellPanels.WrappingLabel(FOOTER).trackWidth();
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
        removeButtons.clear();
        statusTexts.clear();
        backgroundIds.clear();
        rows.removeAll();
        if (plugins == null || plugins.isEmpty()) {
            showEmpty();
            return;
        }
        boolean first = true;
        for (SysHelperPlugin plugin : plugins) {
            if (!first) {
                rows.add(Box.createVerticalStrut(6));
            }
            first = false;
            rows.add(buildRow(plugin));
        }
        rows.revalidate();
        rows.repaint();
    }

    /** 同步開關狀態（不觸發回呼）。找不到 id 時不動作。 */
    public void setPluginEnabled(String id, boolean enabled) {
        CandyCheckBox toggle = switches.get(id);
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
        refreshVersionLabels();
    }

    /** 外部外掛 jar 的大小（位元組），名稱旁顯示「外部外掛 v1.0.0 · 69 KB」。讀不到的不寫大小。 */
    public void setExternalSizes(Map<String, Long> sizes) {
        externalSizes.clear();
        if (sizes != null) {
            externalSizes.putAll(sizes);
        }
        refreshVersionLabels();
    }

    /** 「移除」按鈕的處理：{@code (id, true)} 排定移除、{@code (id, false)} 取消。回傳是否成功。 */
    public void setRemoveHandler(java.util.function.BiPredicate<String, Boolean> handler) {
        this.onRemove = handler == null ? (id, remove) -> false : handler;
    }

    /** 啟動時同步「已排定移除」的外掛（不觸發回呼）。 */
    public void setPendingRemoval(java.util.Collection<String> ids) {
        pendingRemoval.clear();
        if (ids != null) {
            pendingRemoval.addAll(ids);
        }
        refreshVersionLabels();
    }

    public boolean isRemovalPending(String id) {
        return pendingRemoval.contains(id);
    }

    public CandyButton removeButtonFor(String id) {
        return removeButtons.get(id);
    }

    private void refreshVersionLabels() {
        for (Map.Entry<String, JLabel> e : versionLabels.entrySet()) {
            e.getValue().setText(versionText(e.getKey()));
        }
        for (Map.Entry<String, CandyButton> e : removeButtons.entrySet()) {
            boolean external = externalVersions.containsKey(e.getKey());
            e.getValue().setVisible(external);
            e.getValue().setText(pendingRemoval.contains(e.getKey()) ? UNDO_REMOVE_LABEL : REMOVE_LABEL);
        }
        revalidate();
        repaint();
    }

    String versionText(String id) {
        String version = externalVersions.get(id);
        if (version == null) {
            return "內建";
        }
        Long size = externalSizes.get(id);
        StringBuilder text = new StringBuilder("外部外掛 ").append(version);
        if (size != null && size >= 0) {
            text.append(" · ").append(FileSizes.format(size));
        }
        if (backgroundIds.contains(id)) {
            text.append(" · 背景執行");
        }
        if (pendingRemoval.contains(id)) {
            text.append(" · ").append(REMOVE_PENDING);
        }
        return text.toString();
    }

    private void toggleRemoval(String id) {
        boolean remove = !pendingRemoval.contains(id);
        if (!onRemove.test(id, remove)) {
            return;
        }
        if (remove) {
            pendingRemoval.add(id);
        } else {
            pendingRemoval.remove(id);
        }
        refreshVersionLabels();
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

        // #1368 一般勾選框，名稱就是勾選框文字（點名稱也能切換），旁邊灰色小字是版本與大小。
        // 背景外掛（沒有分頁，例如打卡）沒有可隱藏的分頁，只列名稱。
        boolean background = !com.example.plugin.PluginManager.hasTab(plugin);
        javax.swing.JComponent head;
        if (background) {
            backgroundIds.add(id);
            JLabel title = new JLabel(name);
            title.setFont(boldFont);
            title.setBorder(new javax.swing.border.EmptyBorder(3, 24, 3, 0));
            title.setToolTipText(description == null || description.isBlank() ? name : description);
            head = title;
        } else {
            CandyCheckBox toggle = new CandyCheckBox(name, true);
            toggle.setFont(boldFont);
            toggle.setOpaque(false);
            toggle.getAccessibleContext().setAccessibleName("啟用外掛 " + name);
            toggle.setToolTipText(description == null || description.isBlank() ? name : description);
            toggle.addActionListener(e -> onToggle.accept(id, toggle.isSelected()));
            switches.put(id, toggle);
            head = toggle;
        }

        JLabel versionLabel = new JLabel();
        versionLabel.setFont(mainFont.deriveFont(Math.max(10f, mainFont.getSize2D() - 1f)));
        versionLabel.setForeground(NightTheme.MUTED);
        versionLabels.put(id, versionLabel);
        versionLabel.setText(versionText(id));

        JPanel titleRow = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
        titleRow.setOpaque(false);
        titleRow.setAlignmentX(LEFT_ALIGNMENT);
        titleRow.add(head);
        titleRow.add(Box.createHorizontalStrut(8));
        titleRow.add(versionLabel);
        CandyButton remove = new CandyButton(REMOVE_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        remove.setFont(UiFonts.chinesePlain(11));
        remove.setFocusable(false);
        remove.setName("pluginRemove-" + id);
        remove.setToolTipText("重新開啟後刪掉這個外掛（不會再自動裝回）；再按一次可復原");
        remove.addActionListener(e -> toggleRemoval(id));
        remove.setVisible(externalVersions.containsKey(id));
        removeButtons.put(id, remove);
        titleRow.add(Box.createHorizontalStrut(8));
        titleRow.add(remove);
        titleRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, titleRow.getPreferredSize().height));

        JPanel row = new JPanel();
        row.setOpaque(false);
        row.setLayout(new BoxLayout(row, BoxLayout.Y_AXIS));
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.add(titleRow);
        if (description != null && !description.isBlank()) {
            // 說明縮排到勾選框文字下面，依實際寬度折行，不會在右邊被切掉。
            JLabel hint = new CompactShellPanels.WrappingLabel(description).trackWidth();
            hint.setFont(UiFonts.chinesePlain(12));
            hint.setForeground(NightTheme.MUTED);
            hint.setAlignmentX(LEFT_ALIGNMENT);
            hint.setBorder(new javax.swing.border.EmptyBorder(0, 24, 0, 0));
            row.add(hint);
        }
        return row;
    }
}
