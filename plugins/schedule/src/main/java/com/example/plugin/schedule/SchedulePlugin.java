package com.example.plugin.schedule;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;
import com.example.plugin.host.CoreServices;
import com.example.plugin.host.ScheduleHost;
import com.example.plugin.punch.AutomationService;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Font;
import java.nio.file.Path;

/**
 * 定時工作外掛（#1420 合併網頁操作）：槽位設定、略過日期、執行紀錄與 Playwright 網頁自動化。
 *
 * <p>排程引擎（{@code SchedulerService}）、任務存檔與設定檔仍由主程式持有；
 * 外掛在 {@link #onStart} 經由 {@link CoreServices#scheduleHost()} 拿到它們，
 * 並把 {@link SlotController} 與網頁操作引擎登記到 {@link CoreServices}。
 */
public final class SchedulePlugin implements SysHelperPlugin {

    public static final String ID = "schedule";

    private final PanelFactory.SlotPanelRefs slotRefs = new PanelFactory.SlotPanelRefs();
    private final PanelFactory.CheckInHistoryRefs historyRefs = new PanelFactory.CheckInHistoryRefs();
    private boolean panelBuilt;
    private SlotController controller;
    private AutomationService automation;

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
        return "定時開啟指定網址並操作頁面，可立即測試";
    }

    @Override
    public String navLabel() {
        return "定時";
    }

    @Override
    public int tabOrder() {
        return TabOrder.SCHEDULE;
    }

    /** 與清單的 apiVersion 一致；不用 PluginApi.VERSION（編譯期常數，API 升版重編後舊主程式會略過，#1581）。 */
    @Override
    public int apiVersion() {
        return 3;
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
                host::log, host::onSlotStateChanged,
                onceFile(context, host), java.time.Clock.systemDefaultZone());
        controller.bindUi();
        CoreServices.registerScheduleFeature(controller);
        if (automation == null) {
            automation = new AutomationService();
        }
        CoreServices.registerCheckInEngine(automation);
    }

    /** #1717 單次模式設定檔：放外掛專屬資料夾；舊主程式沒有資料夾功能時退回設定檔旁邊。 */
    private static Path onceFile(PluginContext context, ScheduleHost host) {
        try {
            if (context != null) {
                return context.dataDir().resolve(SlotOnce.FILE_NAME);
            }
        } catch (UnsupportedOperationException | LinkageError ignored) {
            // 主程式沒有外掛資料夾（API v5 之前）
        }
        Path config = host.configPersistence() == null ? null : host.configPersistence().getSavePath();
        Path parent = config == null ? null : config.getParent();
        return parent == null ? null : parent.resolve(SlotOnce.FILE_NAME);
    }

    @Override
    public void onStop() {
        AutomationService engine = automation;
        automation = null;
        if (engine != null) {
            CoreServices.unregisterCheckInEngine(engine);
            try {
                engine.shutdown();
            } catch (RuntimeException ignored) {
                // 關視窗時收瀏覽器失敗不影響結束
            }
        }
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
