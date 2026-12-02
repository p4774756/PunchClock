package com.example.plugin.builtin;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Font;

/**
 * 內建外掛：排程任務（打卡槽位設定＋打卡紀錄）。
 *
 * <p>分頁組裝與生命週期在這裡；排程引擎（{@code SchedulerService}、{@code SlotController}）
 * 仍由主程式持有，因為心跳（任務清單、遠端取消）、首頁與迷你列都會用到。
 * 主程式透過 {@code startHook}／{@code stopHook} 把「建立 SlotController 並綁定畫面」與「存檔」
 * 掛在外掛生命週期上，下一步要把排程引擎也搬進外掛時只需要替換這兩個掛鉤。
 */
public final class SchedulePlugin implements SysHelperPlugin {

    public static final String ID = "schedule";

    private final PanelFactory.SlotPanelRefs slotRefs;
    private final PanelFactory.CheckInHistoryRefs historyRefs;
    private final Runnable startHook;
    private final Runnable stopHook;

    public SchedulePlugin(PanelFactory.SlotPanelRefs slotRefs,
                          PanelFactory.CheckInHistoryRefs historyRefs,
                          Runnable startHook,
                          Runnable stopHook) {
        this.slotRefs = slotRefs;
        this.historyRefs = historyRefs;
        this.startHook = startHook;
        this.stopHook = stopHook;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return "排程任務";
    }

    @Override
    public String tooltip() {
        return "設定目標網址、時間，立即測試";
    }

    @Override
    public int tabOrder() {
        return TabOrder.SCHEDULE;
    }

    @Override
    public boolean essential() {
        return true;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        Font mainFont = UiFonts.chinesePlain(13);
        Font boldFont = UiFonts.chineseBold(13);
        Font fieldFont = UiFonts.latinPlain(13);
        JPanel slotPanel = PanelFactory.createSlotPanel(slotRefs, mainFont, boldFont, fieldFont);
        JPanel historyPanel = PanelFactory.createCheckInHistoryPanel(historyRefs, mainFont, boldFont);
        JPanel tasksBody = new JPanel(new BorderLayout(0, 0));
        tasksBody.setOpaque(false);
        tasksBody.add(slotPanel, BorderLayout.NORTH);
        tasksBody.add(historyPanel, BorderLayout.CENTER);
        JPanel tasksTab = new JPanel(new BorderLayout(0, 6));
        tasksTab.setOpaque(false);
        tasksTab.setBorder(new EmptyBorder(8, 8, 8, 8));
        tasksTab.add(tasksBody, BorderLayout.CENTER);
        return tasksTab;
    }

    @Override
    public void onStart(PluginContext context) {
        startHook.run();
    }

    @Override
    public void onStop() {
        stopHook.run();
    }
}
