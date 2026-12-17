package com.example.plugin.schedule;

import com.example.model.CheckInTask;
import com.example.model.TaskStatus;
import com.example.plugin.host.HeartbeatPort;
import com.example.service.CheckInHistoryService;
import com.example.service.ConfigPersistenceService;
import com.example.service.SchedulerService;
import com.example.service.TaskPersistenceService;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * #1930 啟動、更新或執行中載入定時工作外掛後，「啟用」勾選要和每日排程狀態一致，
 * 原本停用的排程不能被畫面預設的打勾意外啟用。
 */
public class StartupEnabledSyncTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path dir;
    private Path cfg;
    private Path tasksFile;
    private SchedulerService scheduler;
    private PanelFactory.SlotPanelRefs refs;
    private SlotController controller;

    @Before
    public void setUp() throws Exception {
        dir = tmp.newFolder().toPath();
        cfg = dir.resolve("config.json");
        tasksFile = dir.resolve("tasks.json");
        scheduler = new SchedulerService();
    }

    @After
    public void tearDown() {
        scheduler.shutdown();
    }

    private void writeConfig(boolean enabled, int hour, int minute) throws Exception {
        Files.writeString(cfg, "{\"targetUrl\":\"https://www.msn.com/zh-tw\",\"buttonId\":\"finance\","
                + "\"workIn\":{\"enabled\":" + enabled + ",\"hour\":" + hour + ",\"minute\":" + minute
                + ",\"useRandomOffset\":true}}");
    }

    private void writeTask(String status, String message, String target) throws Exception {
        Files.writeString(tasksFile, "[{\"id\":\"work-in\",\"name\":\"每日任務\",\"status\":\"" + status
                + "\",\"resultMessage\":\"" + message + "\",\"targetTime\":\"" + target + "\"}]");
    }

    /** 建立外掛畫面（和主程式啟動外掛時一樣：先建畫面、bindUi）。 */
    private void buildPluginUi() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            refs = new PanelFactory.SlotPanelRefs();
            PanelFactory.CheckInHistoryRefs h = new PanelFactory.CheckInHistoryRefs();
            PanelFactory.createSlotPanel(refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            PanelFactory.createCheckInHistoryPanel(h, UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            controller = new SlotController(null, refs, h, scheduler, HeartbeatPort.NONE,
                    new TaskPersistenceService(tasksFile), new CheckInHistoryService(dir.resolve("history.json")),
                    new ConfigPersistenceService(cfg), m -> { }, () -> { },
                    dir.resolve(SlotOnce.FILE_NAME), Clock.systemDefaultZone());
            controller.bindUi();
        });
    }

    private void flush() throws Exception {
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> { });
    }

    private boolean savedEnabled() throws Exception {
        JsonObject o = JsonParser.parseString(Files.readString(cfg)).getAsJsonObject();
        return o.getAsJsonObject("workIn").get("enabled").getAsBoolean();
    }

    private int savedHour() throws Exception {
        JsonObject o = JsonParser.parseString(Files.readString(cfg)).getAsJsonObject();
        return o.getAsJsonObject("workIn").get("hour").getAsInt();
    }

    private CheckInTask daily() {
        return scheduler.getTask("work-in");
    }

    /** 使用者截圖的情境：外掛在主程式執行中載入，主程式只呼叫 initializeFromPersistence。 */
    @Test
    public void hotLoadWithoutConfigDoesNotEnableDisabledDaily() throws Exception {
        writeConfig(false, 9, 0);
        writeTask("CANCELLED", "槽位已停用", "2026-11-09 09:00:00");
        buildPluginUi();
        SwingUtilities.invokeAndWait(() -> controller.initializeFromPersistence());
        flush();

        assertFalse("原本停用的每日排程不能被預設打勾啟用", refs.workIn.enabledCheckBox.isSelected());
        assertFalse(controller.getConfig().workIn.enabled);
        assertFalse("不能把啟用寫回設定檔", savedEnabled());
        assertEquals("時分要沿用設定檔，不是畫面預設的 00", 9, refs.workIn.hourCombo.getSelectedIndex());
        assertEquals(9, savedHour());
        assertEquals(TaskStatus.CANCELLED, daily().getStatus());
        assertEquals("槽位已停用", daily().getResultMessage());
    }

    /** 執行中載入時，原本啟用的每日排程照常啟用並排程。 */
    @Test
    public void hotLoadKeepsEnabledDailyScheduled() throws Exception {
        writeConfig(true, 9, 0);
        writeTask("SCHEDULED", "", "2099-11-09 09:00:00");
        buildPluginUi();
        SwingUtilities.invokeAndWait(() -> controller.initializeFromPersistence());
        flush();

        assertTrue(refs.workIn.enabledCheckBox.isSelected());
        assertTrue(savedEnabled());
        assertEquals(9, refs.workIn.hourCombo.getSelectedIndex());
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
    }

    /** 舊版已經寫壞的設定（啟用但任務結果是「槽位已停用」）：重開後改回停用，勾選與狀態一致。 */
    @Test
    public void corruptedEnabledWithDisabledResultIsRestoredToDisabled() throws Exception {
        writeConfig(true, 0, 0);
        writeTask("CANCELLED", "槽位已停用", "2026-11-09 09:00:00");
        buildPluginUi();
        SwingUtilities.invokeAndWait(() -> {
            controller.loadConfigToUi(new ConfigPersistenceService(cfg).loadConfig(null));
            controller.initializeFromPersistence();
        });
        flush();

        assertFalse(refs.workIn.enabledCheckBox.isSelected());
        assertFalse(controller.getConfig().workIn.enabled);
        assertFalse(savedEnabled());
        assertEquals(TaskStatus.CANCELLED, daily().getStatus());
    }

    /** 正常啟動：停用的維持停用且未勾選。 */
    @Test
    public void normalStartupKeepsDisabledUnchecked() throws Exception {
        writeConfig(false, 9, 0);
        writeTask("CANCELLED", "槽位已停用", "2026-11-09 09:00:00");
        buildPluginUi();
        SwingUtilities.invokeAndWait(() -> {
            controller.loadConfigToUi(new ConfigPersistenceService(cfg).loadConfig(null));
            controller.initializeFromPersistence();
        });
        flush();
        assertFalse(refs.workIn.enabledCheckBox.isSelected());
        assertEquals(TaskStatus.CANCELLED, daily().getStatus());
    }

    /** 啟用中但任務停在其他原因的取消：啟動後要真的排程，顯示等待中。 */
    @Test
    public void enabledWithStaleCancelledTaskIsRescheduled() throws Exception {
        writeConfig(true, 9, 0);
        writeTask("CANCELLED", "來源未標示的取消", "2026-11-09 09:00:00");
        buildPluginUi();
        SwingUtilities.invokeAndWait(() -> {
            controller.loadConfigToUi(new ConfigPersistenceService(cfg).loadConfig(null));
            controller.initializeFromPersistence();
        });
        flush();
        assertTrue(refs.workIn.enabledCheckBox.isSelected());
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
    }

    /** 正常啟動：啟用的維持啟用並排程。 */
    @Test
    public void normalStartupKeepsEnabledScheduled() throws Exception {
        writeConfig(true, 9, 0);
        writeTask("SCHEDULED", "", "2099-11-09 09:00:00");
        buildPluginUi();
        SwingUtilities.invokeAndWait(() -> {
            controller.loadConfigToUi(new ConfigPersistenceService(cfg).loadConfig(null));
            controller.initializeFromPersistence();
        });
        flush();
        assertTrue(refs.workIn.enabledCheckBox.isSelected());
        assertEquals(TaskStatus.SCHEDULED, daily().getStatus());
    }
}
