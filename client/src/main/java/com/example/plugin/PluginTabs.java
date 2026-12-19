package com.example.plugin;

import com.example.ui.CompactShellPanels;

import javax.swing.JComponent;
import javax.swing.JTabbedPane;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** 主視窗分頁清單：把外掛分頁與核心分頁合併、排序，並安裝到 {@link JTabbedPane}。 */
public final class PluginTabs {

    /** 核心（非外掛）分頁的識別碼。 */
    public static final String SETTINGS_ID = "settings";
    public static final String LOG_ID = "log";
    /** 底部列「外掛」分頁（外掛管理頁，原本在「設定」裡）。 */
    public static final String PLUGINS_ID = "plugins";

    /** 單一分頁的描述。 */
    public static final class Entry {
        private final String id;
        private final String title;
        private final String tooltip;
        private final int order;
        private final boolean fillsHeight;
        private final JComponent panel;

        public Entry(String id, String title, String tooltip, int order, boolean fillsHeight, JComponent panel) {
            this.id = Objects.requireNonNull(id, "id");
            this.title = Objects.requireNonNull(title, "title");
            this.tooltip = tooltip == null ? "" : tooltip;
            this.order = order;
            this.fillsHeight = fillsHeight;
            this.panel = Objects.requireNonNull(panel, "panel");
        }

        public String id() {
            return id;
        }

        public String title() {
            return title;
        }

        public String tooltip() {
            return tooltip;
        }

        public int order() {
            return order;
        }

        public boolean fillsHeight() {
            return fillsHeight;
        }

        public JComponent panel() {
            return panel;
        }
    }

    private final List<Entry> entries;

    private PluginTabs(List<Entry> entries) {
        this.entries = Collections.unmodifiableList(entries);
    }

    /** 以 {@link Entry#order} 穩定排序（相同值保留傳入順序）。 */
    public static PluginTabs of(List<Entry> unsorted) {
        List<Entry> sorted = new ArrayList<>(unsorted);
        sorted.sort(Comparator.comparingInt(Entry::order));
        return new PluginTabs(sorted);
    }

    public List<Entry> entries() {
        return entries;
    }

    /** 分頁在 {@link JTabbedPane} 的索引；找不到回傳 -1。 */
    public int indexOf(String id) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /** 依序加入分頁，沿用原本的「候補糖果捲軸」包裝與提示文字。 */
    public void installInto(JTabbedPane tabs) {
        installInto(tabs, 0);
    }

    /** 從指定索引起依序加入分頁。 */
    public void installInto(JTabbedPane tabs, int startIndex) {
        int index = startIndex;
        for (Entry entry : entries) {
            JComponent wrapped = wrap(entry);
            tabs.insertTab(entry.title(), null, wrapped, entry.tooltip(), index++);
        }
    }

    static JComponent wrap(Entry entry) {
        return entry.fillsHeight()
                ? CompactShellPanels.wrapFill(entry.panel(), true)
                : CompactShellPanels.wrap(entry.panel(), true);
    }
}
