package com.example.plugin.schedule;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;
import com.example.plugin.host.CoreServices;
import com.example.plugin.host.ScheduleHost;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Font;

/**
 * 排程任務外掛（#1368 起是獨立 jar）：打卡槽位設定、略過日期與打卡紀錄。
 *
 * <p>排程引擎（{@code SchedulerService}）、任務存檔與設定檔仍由主程式持有，
 * 心跳、首頁倒數與迷你列也會用到；外掛在 {@link #onStart} 經由
 * {@link CoreServices#scheduleHost()} 拿到它們，再把 {@link SlotController} 登記回去。
 */
public final class SchedulePlugin implements SysHelperPlugin {

    public static final String ID = "schedule";

    private final PanelFactory.SlotPanelRefs slotRefs = new PanelFactory.SlotPanelRefs();
    private final PanelFactory.CheckInHistoryRefs historyRefs = new PanelFactory.CheckInHistoryRefs();
    private boolean panelBuilt;
    private SlotController controller;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return "定時工作";
    }

    @Override
    public String tooltip() {
        return "定時開啟指定網址，可立即測試";
    }

    @Override
    public String navLabel() {
        return "定時";
    }

    @Override
    public int tabOrder() {
        return TabOrder.SCHEDULE;
    }

    @Override
    public int apiVersion() {
        return PluginApi.VERSION;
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
        panelBuilt = true;
        return tasksTab;
    }

    @Override
    public void onStart(PluginContext context) {
        ScheduleHost host = CoreServices.scheduleHost();
        if (host == null || !panelBuilt) {
            if (context != null) {
                context.log("[外掛] 定時工作：主程式沒有提供定時服務，略過");
            }
            return;
        }
        controller = new SlotController(
                host.owner(), slotRefs, historyRefs,
                host.scheduler(), host.heartbeat(),
                host.taskPersistence(), host.checkInHistory(), host.configPersistence(),
                host::log, host::onSlotStateChanged);
        controller.bindUi();
        CoreServices.registerScheduleFeature(controller);
    }

    @Override
    public void onStop() {
        SlotController current = controller;
        controller = null;
        if (current == null) {
            return;
        }
        try {
            current.persistTasks();
        } finally {
            CoreServices.unregisterScheduleFeature(current);
        }
    }

    SlotController controllerForTests() {
        return controller;
    }
}
