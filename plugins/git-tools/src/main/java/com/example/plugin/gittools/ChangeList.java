package com.example.plugin.gittools;

import com.example.plugin.ui.StateColors;

import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Patch 分頁的變更檔案清單：每個檔案前面有勾選框，狀態字上色（新增綠、修改橘、刪除紅、更名紫、未追蹤灰），
 * 顏色會依實際底色調整到對比 ≥ 4.5，選取列（深藍底）上也看得清楚。
 * 點勾選框（或按空白鍵）切換勾選；點其他地方選取該列。
 * 第一次出現的檔案：已追蹤的預設勾選，未追蹤的預設不勾；之後重新整理時，還在清單裡的檔案保留原本的勾選。
 */
final class ChangeList extends JList<GitStatus.Change> {

    static final Color ADDED = new Color(0x00, 0x78, 0x00);
    static final Color MODIFIED = new Color(0xA0, 0x5A, 0x00);
    static final Color DELETED = new Color(0xB4, 0x00, 0x00);
    static final Color RENAMED = new Color(0x80, 0x00, 0x80);
    static final Color UNTRACKED = new Color(0x50, 0x50, 0x50);
    static final int BOX_W = 22;

    private final DefaultListModel<GitStatus.Change> model;
    private final Set<String> checked = new HashSet<>();
    /** 已經出現過的檔案（用來分辨「新出現」與「使用者取消勾選」）。 */
    private final Set<String> seen = new HashSet<>();
    private Runnable onCheckChange = () -> { };

    ChangeList() {
        this(new DefaultListModel<>());
    }

    private ChangeList(DefaultListModel<GitStatus.Change> model) {
        super(model);
        this.model = model;
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setBackground(CandyTheme.FIELD);
        setForeground(CandyTheme.INK);
        setSelectionBackground(CandyTheme.ROW_SELECT);
        setSelectionForeground(CandyTheme.PINK_INK);
        setCellRenderer(new Renderer());
        javax.swing.ToolTipManager.sharedInstance().registerComponent(this);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                int i = locationToIndex(e.getPoint());
                if (i >= 0 && getCellBounds(i, i).contains(e.getPoint()) && e.getX() - getCellBounds(i, i).x < BOX_W) {
                    toggle(i);
                }
            }
        });
        getInputMap().put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), "toggleCheck");
        getActionMap().put("toggleCheck", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                int i = getSelectedIndex();
                if (i >= 0) {
                    toggle(i);
                }
            }
        });
    }

    void setOnCheckChange(Runnable r) {
        onCheckChange = r == null ? () -> { } : r;
    }

    static String key(GitStatus.Change c) {
        return c.path;
    }

    /** 換上新的變更清單；reset 為 true（換專案）時忘掉之前的勾選，全部回到預設。 */
    void setChanges(List<GitStatus.Change> changes, boolean reset) {
        if (reset) {
            checked.clear();
            seen.clear();
        }
        GitStatus.Change sel = getSelectedValue();
        model.clear();
        Set<String> now = new HashSet<>();
        for (GitStatus.Change c : changes) {
            model.addElement(c);
            String k = key(c);
            now.add(k);
            if (seen.add(k) && !c.untracked()) {
                checked.add(k);
            }
        }
        checked.retainAll(now);
        seen.retainAll(now);
        clearSelection();
        if (sel != null) {
            for (int i = 0; i < model.size(); i++) {
                if (key(model.get(i)).equals(key(sel))) {
                    setSelectedIndex(i);
                    break;
                }
            }
        }
        onCheckChange.run();
    }

    void clearChanges() {
        model.clear();
        checked.clear();
        seen.clear();
        onCheckChange.run();
    }

    void toggle(int i) {
        String k = key(model.get(i));
        if (!checked.remove(k)) {
            checked.add(k);
        }
        repaint(getCellBounds(i, i));
        onCheckChange.run();
    }

    void setChecked(int i, boolean on) {
        String k = key(model.get(i));
        if (on) {
            checked.add(k);
        } else {
            checked.remove(k);
        }
        repaint();
        onCheckChange.run();
    }

    void setAllChecked(boolean on) {
        checked.clear();
        if (on) {
            for (int i = 0; i < model.size(); i++) {
                checked.add(key(model.get(i)));
            }
        }
        repaint();
        onCheckChange.run();
    }

    boolean isChecked(GitStatus.Change c) {
        return checked.contains(key(c));
    }

    List<GitStatus.Change> checkedChanges() {
        List<GitStatus.Change> out = new ArrayList<>();
        for (int i = 0; i < model.size(); i++) {
            if (checked.contains(key(model.get(i)))) {
                out.add(model.get(i));
            }
        }
        return out;
    }

    int changeCount() {
        return model.size();
    }

    int checkedCount() {
        return checkedChanges().size();
    }

    static Color stateColor(GitStatus.Change c) {
        if (c.untracked()) {
            return UNTRACKED;
        }
        String label = c.label();
        switch (label) {
            case "新增":
                return ADDED;
            case "刪除":
            case "衝突":
                return DELETED;
            case "更名":
            case "複製":
                return RENAMED;
            default:
                return MODIFIED;
        }
    }

    /** 勾選框＋狀態字（上色、對比檢查）＋路徑。 */
    private static final class Renderer extends JPanel implements ListCellRenderer<GitStatus.Change> {
        private final JCheckBox box = new JCheckBox();
        private final JLabel tag = new JLabel();
        private final JLabel path = new JLabel();

        Renderer() {
            super(new BorderLayout(4, 0));
            box.setOpaque(false);
            box.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 0));
            tag.setFont(UiFonts.chineseBold(12));
            tag.setPreferredSize(new java.awt.Dimension(80, 18));
            path.setFont(UiFonts.chinesePlain(12));
            JPanel west = new JPanel(new BorderLayout(2, 0));
            west.setOpaque(false);
            west.add(box, BorderLayout.WEST);
            west.add(tag, BorderLayout.CENTER);
            add(west, BorderLayout.WEST);
            add(path, BorderLayout.CENTER);
            setBorder(BorderFactory.createEmptyBorder(1, 2, 1, 4));
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends GitStatus.Change> list, GitStatus.Change value,
                                                      int index, boolean selected, boolean focus) {
            ChangeList cl = (ChangeList) list;
            Color bg = selected ? list.getSelectionBackground() : list.getBackground();
            Color fg = selected ? list.getSelectionForeground() : list.getForeground();
            setOpaque(true);
            setBackground(bg);
            box.setSelected(cl.isChecked(value));
            box.setBackground(bg);
            tag.setText(value.label());
            tag.setForeground(StateColors.ensureContrast(stateColor(value), bg, StateColors.MIN_CONTRAST));
            path.setText(value.renamed() ? value.oldPath() + " → " + value.newPath() : value.newPath());
            path.setForeground(StateColors.ensureContrast(fg, bg, StateColors.MIN_CONTRAST));
            setToolTipText(value.label() + "：" + path.getText());
            Font f = list.getFont();
            if (f != null) {
                path.setFont(UiFonts.chinesePlain(Math.max(12, f.getSize())));
            }
            return this;
        }
    }
}
