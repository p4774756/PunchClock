package com.example.plugin.schedule;

import com.example.plugin.PluginContext;
import com.example.plugin.host.CoreServices;
import com.example.plugin.host.ScheduleHost;
import com.example.service.CheckInHistoryService;
import com.example.service.ConfigPersistenceService;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.HeartbeatService;
import com.example.service.SchedulerService;
import com.example.service.TaskPersistenceService;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1368 排程外掛：從主程式拿服務、登記回去、停止時存檔並取消登記；拿不到服務時安靜略過。 */
public class SchedulePluginTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final List<String> logs = new ArrayList<>();

    @After
    public void reset() {
        CoreServices.resetForTests();
    }

    private PluginContext context() {
        return new PluginContext() {
            @Override
            public java.awt.Window owner() {
                return null;
            }

            @Override
            public void log(String message) {
                logs.add(message);
            }

            @Override
            public void showTab(String tabId) {
            }

            @Override
            public void showCloudSettings() {
            }
        };
    }

    private ScheduleHost host(Path dir, CloudConfig config, SchedulerService scheduler, int[] changes) {
        TaskPersistenceService tasks = new TaskPersistenceService(dir.resolve("tasks.json"));
        CheckInHistoryService history = new CheckInHistoryService(dir.resolve("history.json"));
        ConfigPersistenceService configs = new ConfigPersistenceService(dir.resolve("config.json"));
        HeartbeatService heartbeat = new HeartbeatService();
        return new ScheduleHost() {
            @Override
            public JFrame owner() {
                return null;
            }

            @Override
            public SchedulerService scheduler() {
                return scheduler;
            }

            @Override
            public HeartbeatService heartbeat() {
                return heartbeat;
            }

            @Override
            public TaskPersistenceService taskPersistence() {
                return tasks;
            }

            @Override
            public CheckInHistoryService checkInHistory() {
                return history;
            }

            @Override
            public ConfigPersistenceService configPersistence() {
                return configs;
            }

            @Override
            public CloudConfig config() {
                return config;
            }

            @Override
            public void log(String line) {
                logs.add(line);
            }

            @Override
            public void onSlotStateChanged() {
                changes[0]++;
            }
        };
    }

    @Test
    public void startRegistersFeatureAndStopPersistsAndUnregisters() throws Exception {
        Path dir = tmp.newFolder().toPath();
        CloudConfig config = new CloudConfig();
        config.targetUrl = "https://example.invalid/punch";
        config.buttonId = "#go";
        SchedulerService scheduler = new SchedulerService();
        CoreServices.registerScheduleHost(host(dir, config, scheduler, new int[1]));
        SchedulePlugin plugin = new SchedulePlugin();
        SwingUtilities.invokeAndWait(() -> {
            JComponent panel = plugin.createPanel(context());
            assertNotNull(panel);
            plugin.onStart(context());
            SlotController controller = plugin.controllerForTests();
            assertSame(controller, CoreServices.scheduleFeature());
            // 主程式載入設定後交給外掛，存檔前再把畫面值寫回同一份設定
            controller.loadConfigToUi(config);
            controller.readConfigFromUi(config);
            assertEquals("https://example.invalid/punch", config.targetUrl);
            controller.initializeFromPersistence();
            plugin.onStop();
        });
        assertNull(CoreServices.scheduleFeature());
        assertTrue("停止時存了排程", Files.isRegularFile(dir.resolve("tasks.json")));
        scheduler.shutdown();
    }

    @Test
    public void withoutHostItStaysQuiet() throws Exception {
        SchedulePlugin plugin = new SchedulePlugin();
        SwingUtilities.invokeAndWait(() -> {
            plugin.createPanel(context());
            plugin.onStart(context());
            plugin.onStop();
        });
        assertNull(CoreServices.scheduleFeature());
        assertTrue(logs.toString(), logs.stream().anyMatch(l -> l.contains("略過")));
    }
}
