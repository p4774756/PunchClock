package com.example.ui;

import com.example.model.CheckInHistoryEntry;
import com.example.plugin.ui.StateColor;
import com.example.plugin.ui.StateListCellRenderer;
import com.example.plugin.ui.StateTableCellRenderer;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GridLayout;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/** #1557 截圖：共用狀態色元件。核心執行記錄、外掛表格（深藍與淺色兩種選取底）、清單，各自選取與未選取。 */
public class Issue1557ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static final String SEP = CheckInHistoryEntry.DISPLAY_SEPARATOR;

    private static String line(String time, String status, String result) {
        return String.join(SEP, time, "每日工作", status, "手動", result, "");
    }

    private static JPanel historyPanel(int selected) {
        DefaultListModel<String> model = new DefaultListModel<>();
        model.addElement(line("2026-12-09 08:30:02", "成功", "完成"));
        model.addElement(line("2026-12-09 08:00:01", "失敗", "逾時"));
        model.addElement(line("2026-12-08 22:10:00", "成功", "完成"));
        CandyHistoryColumns.View view = new CandyHistoryColumns.View(model);
        view.setFont(UiFonts.chinesePlain(13));
        if (selected >= 0) {
            view.setSelectedIndex(selected);
        }
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder(selected < 0 ? "核心執行記錄（未選取）"
                : "核心執行記錄（選取第 " + (selected + 1) + " 列：" + (selected == 1 ? "失敗" : "成功") + "）"));
        p.add(view, BorderLayout.CENTER);
        return p;
    }

    private static JPanel tablePanel(String title, Color selectionBackground, Color selectionForeground, int selectedRow) {
        DefaultTableModel m = new DefaultTableModel(new Object[][] {
                {"2330", "台積電", "2,130.00", "-10.00", "-0.47%"},
                {"6488", "環球晶", "541.00", "+8.00", "+1.50%"},
                {"0050", "元大台灣50", "91.30", "0.00", "0.00%"}},
                new Object[] {"代號", "名稱", "現價", "漲跌", "漲跌幅"});
        JTable t = new JTable(m);
        t.setFont(UiFonts.chinesePlain(13));
        t.setRowHeight(24);
        t.setSelectionBackground(selectionBackground);
        t.setSelectionForeground(selectionForeground);
        StateTableCellRenderer r = new StateTableCellRenderer((table, row, col, v) -> {
            if (col < 2) {
                return null;
            }
            String s = String.valueOf(m.getValueAt(row, 3));
            return s.startsWith("+") ? StateColor.UP : (s.startsWith("-") ? StateColor.DOWN : StateColor.NEUTRAL);
        });
        t.setDefaultRenderer(Object.class, r);
        if (selectedRow >= 0) {
            t.setRowSelectionInterval(selectedRow, selectedRow);
        }
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder(title));
        JScrollPane sp = new JScrollPane(t);
        p.add(sp, BorderLayout.CENTER);
        return p;
    }

    private static JPanel listPanel(String title, int selected) {
        DefaultListModel<String> model = new DefaultListModel<>();
        model.addElement("連線　正常");
        model.addElement("連線　中斷");
        model.addElement("更新　有新版");
        model.addElement("傳檔　閒置");
        JList<String> list = new JList<>(model);
        list.setFont(UiFonts.chinesePlain(13));
        list.setSelectionBackground(CandyTheme.ROW_SELECT);
        list.setSelectionForeground(Color.WHITE);
        list.setCellRenderer(new StateListCellRenderer<String>(v -> v.endsWith("正常") ? StateColor.SUCCESS
                : v.endsWith("中斷") ? StateColor.FAIL : v.endsWith("有新版") ? StateColor.WARNING : StateColor.NEUTRAL));
        if (selected >= 0) {
            list.setSelectedIndex(selected);
        }
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder(title));
        p.add(list, BorderLayout.CENTER);
        return p;
    }

    @Test
    public void shots() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Color light = new Color(204, 224, 255);
            write("core-history-unselected.png", historyPanel(-1), 420, 150);
            write("core-history-selected-fail.png", historyPanel(1), 420, 150);
            write("core-history-selected-success.png", historyPanel(0), 420, 150);
            write("plugin-table-unselected.png", tablePanel("外掛表格（未選取）", CandyTheme.ROW_SELECT, Color.WHITE, -1), 520, 150);
            write("plugin-table-navy-selected-down.png", tablePanel("外掛表格：深藍選取底，選取下跌列", CandyTheme.ROW_SELECT, Color.WHITE, 0), 520, 150);
            write("plugin-table-navy-selected-up.png", tablePanel("外掛表格：深藍選取底，選取上漲列", CandyTheme.ROW_SELECT, Color.WHITE, 1), 520, 150);
            write("plugin-table-light-selected-down.png", tablePanel("外掛表格：淺色選取底，選取下跌列", light, Color.BLACK, 0), 520, 150);
            write("plugin-table-light-selected-up.png", tablePanel("外掛表格：淺色選取底，選取上漲列", light, Color.BLACK, 1), 520, 150);
            write("plugin-list-unselected.png", listPanel("外掛清單（未選取）", -1), 300, 130);
            write("plugin-list-selected-fail.png", listPanel("外掛清單：選取「中斷」", 1), 300, 130);
            write("plugin-list-selected-success.png", listPanel("外掛清單：選取「正常」", 0), 300, 130);

            // 合成一張總覽
            JPanel all = new JPanel(new GridLayout(0, 2, 6, 6));
            all.add(historyPanel(-1));
            all.add(historyPanel(1));
            all.add(tablePanel("深藍選取底，選取下跌列", CandyTheme.ROW_SELECT, Color.WHITE, 0));
            all.add(tablePanel("深藍選取底，選取上漲列", CandyTheme.ROW_SELECT, Color.WHITE, 1));
            all.add(listPanel("清單：選取「正常」", 0));
            all.add(listPanel("清單：選取「中斷」", 1));
            write("overview.png", all, 1000, 460);
        });
    }

    private static void write(String name, JPanel panel, int w, int h) {
        try {
            BufferedImage img = WindowChrome.renderOffscreen(panel, w, h, ClassicBevel.FACE);
            List<Path> dirs = new ArrayList<>();
            dirs.add(Paths.get("target", "shots-1557"));
            Path keep = Paths.get("/workspace/batch5/shots/1557");
            if (Files.isDirectory(keep)) {
                dirs.add(keep);
            }
            for (Path d : dirs) {
                Files.createDirectories(d);
                ImageIO.write(img, "png", d.resolve(name).toFile());
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }
}
