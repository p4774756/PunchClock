package com.example.plugin.schedule;

import com.example.ui.*;

import com.example.model.CheckInHistoryEntry;
import com.example.model.CheckInTask;
import com.example.model.TaskStatus;
import com.example.model.WorkSlot;
import com.example.service.CheckInErrorText;
import com.example.service.CheckInHistoryService;
import com.example.service.ConfigPersistenceService;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.ConfigPersistenceService.SlotSettings;
import com.example.plugin.host.HeartbeatPort;
import com.example.service.SchedulerService;
import com.example.service.SlotScheduleHelper;
import com.example.service.TaskPersistenceService;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 上班排程控制器。
 */
public class SlotController implements com.example.plugin.host.ScheduleFeature {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JFrame owner;
    private final PanelFactory.SlotPanelRefs slotRefs;
    private final PanelFactory.CheckInHistoryRefs historyRefs;
    private final SchedulerService schedulerService;
    private final HeartbeatPort heartbeatService;
    private final TaskPersistenceService persistenceService;
    private final CheckInHistoryService historyService;
    private final ConfigPersistenceService configPersistenceService;
    private final Consumer<String> appendLog;
    private final Runnable onSlotStateChanged;

    private CloudConfig config;
    private Consumer<CheckInTask> taskCompletedListener;
    private Consumer<CheckInTask> scheduleDueListener;
    private final Map<String, LocalDateTime> remindedTrigger = new HashMap<>();
    private boolean suppressUiSave;
    private boolean historyMenusBound;
    private ShopStrip shopStrip;
    private Timer slotNameSavedTimer;

    // ---- #1717 單次模式 ----
    private static final String ONCE_EXPIRED_MESSAGE = "已錯過，未執行";
    private static final String LEGACY_ONCE_EXPIRED_MESSAGE = "單次已過期，未執行";
    private static final String DISABLED_PAST_MESSAGE = "未啟用（時間已過），不會執行";
    private final Clock clock;
    private final Path onceFile;
    private SlotOnce once = new SlotOnce();
    /** #1924 獨立的單次排程卡片與任務。 */
    static final String ONCE_TASK_ID = "schedule-once";
    static final String ONCE_TASK_NAME = "單次排程";
    private OnceSchedulePanel oncePanel;
    private CheckInTask onceTask;
    private final Object executionLock = new Object();
    private JLabel dailyTitle;
    private JLabel dateLabel;
    private JTextField dateField;
    /** 單次日期旁的小日曆鈕與目前開著的月曆浮層（沒開就是 null）。 */
    private JButton calendarButton;
    private MiniCalendarPopup calendarPopup;
    /** #1917 單次日期旁的「今天」鈕：一鍵把日期設成今天。 */
    private JButton todayButton;
    private CompactShellPanels.WrappingLabel onceHint;
    private boolean suppressOnceUi;

    // ---- #1929 每日排程的星期勾選 ----
    private Weekdays weekdays = new Weekdays();
    private final javax.swing.JCheckBox[] weekdayBoxes = new javax.swing.JCheckBox[7];
    private JPanel weekdayRow;
    private JLabel weekdayHint;
    private boolean suppressWeekdayUi;
    /** #1930 畫面是否已經套用過主程式的設定；外掛在執行中載入時主程式不會再呼叫 loadConfigToUi。 */
    private boolean configAppliedToUi;
    static final String NO_WEEKDAY_MESSAGE = "沒有勾選任何星期，不會觸發";
    static final String SLOT_DISABLED_MESSAGE = "槽位已停用";

    public SlotController(
            JFrame owner,
            PanelFactory.SlotPanelRefs slotRefs,
            PanelFactory.CheckInHistoryRefs historyRefs,
            SchedulerService schedulerService,
            HeartbeatPort heartbeatService,
            TaskPersistenceService persistenceService,
            CheckInHistoryService historyService,
            ConfigPersistenceService configPersistenceService,
            Consumer<String> appendLog,
            Runnable onSlotStateChanged) {
        this(owner, slotRefs, historyRefs, schedulerService, heartbeatService, persistenceService,
                historyService, configPersistenceService, appendLog, onSlotStateChanged,
                null, Clock.systemDefaultZone());
    }

    /**
     * @param onceFile 單次模式設定檔（主程式設定檔旁）；null 表示只放記憶體
     * @param clock    單次模式判斷「現在」用的時鐘（測試可注入固定時間與時區）
     */
    SlotController(
            JFrame owner,
            PanelFactory.SlotPanelRefs slotRefs,
            PanelFactory.CheckInHistoryRefs historyRefs,
            SchedulerService schedulerService,
            HeartbeatPort heartbeatService,
            TaskPersistenceService persistenceService,
            CheckInHistoryService historyService,
            ConfigPersistenceService configPersistenceService,
            Consumer<String> appendLog,
            Runnable onSlotStateChanged,
            Path onceFile,
            Clock clock) {
        this.onceFile = onceFile;
        this.clock = clock != null ? clock : Clock.systemDefaultZone();
        this.owner = owner;
        this.slotRefs = slotRefs;
        this.historyRefs = historyRefs;
        this.schedulerService = schedulerService;
        this.heartbeatService = heartbeatService;
        this.persistenceService = persistenceService;
        this.historyService = historyService;
        this.configPersistenceService = configPersistenceService;
        this.appendLog = appendLog;
        this.onSlotStateChanged = onSlotStateChanged;
        this.config = new CloudConfig();
    }

    public void bindUi() {
        bindSlotCard(slotRefs.workIn, WorkSlot.Kind.WORK_IN);
        installCompactSharedRow();
        installOnceControls(slotRefs.workIn);
        installWeekdayControls(slotRefs.workIn);
        bindSharedSettingsListeners();
        slotRefs.executeNowButton.addActionListener(e -> executeNowShared());
        slotRefs.skipDatesButton.addActionListener(e -> editSkipDates());
        refreshSkipDatesButton();
        if (historyRefs != null && historyRefs.clearButton != null) {
            historyRefs.clearButton.addActionListener(e -> clearCheckInHistory());
        }
        refreshSharedSettingsActions();
        refreshHistoryList();
    }

    @Override
    public void loadConfigToUi(CloudConfig loaded) {
        suppressUiSave = true;
        try {
            config = loaded;
            configAppliedToUi = true;
            once = SlotOnce.load(onceFile);
            migrateLegacyOnce();
            applySlotToUi(slotRefs.workIn, config.workIn);
            applyOnceToUi();
            RecentValuesHelper.applyHistory(slotRefs.urlCombo, config.recentTargetUrls, config.targetUrl);
            RecentValuesHelper.applyHistory(slotRefs.buttonIdCombo, config.recentButtonIds, config.buttonId);
            slotRefs.browserCombo.setSelectedItem(config.browserChoice);
            bindHistoryMenusIfNeeded();
            refreshSharedSettingsActions();
            refreshSkipDatesButton();
        } finally {
            suppressUiSave = false;
        }
    }

    /**
     * #1930 外掛在主程式執行中才載入（例如剛安裝）時，主程式只呼叫 initializeFromPersistence，
     * 不會呼叫 loadConfigToUi。新畫面的「啟用」預設打勾、時分預設 00，若直接讀畫面就會把
     * 原本停用的每日排程當成啟用、時間變成 00:00，還會存回設定檔。這裡先從設定檔套回畫面。
     */
    private void applySavedConfigIfMissing() {
        if (configAppliedToUi || configPersistenceService == null) {
            return;
        }
        CloudConfig saved;
        try {
            saved = configPersistenceService.loadConfig(null);
        } catch (RuntimeException e) {
            saved = null;
        }
        if (saved != null) {
            loadConfigToUi(saved);
        }
    }

    /**
     * #1930 讓每日排程的「啟用」與任務狀態一致：
     * <ul>
     *   <li>任務是停用時取消的（結果「槽位已停用」），但設定卻是啟用：這是舊版在執行中載入外掛時
     *       被預設勾選寫壞的設定，使用者並沒有重新啟用（重新勾選「啟用」會立刻重排並清掉這個結果），
     *       所以改回停用，不讓原本停用的排程自己跑起來。</li>
     *   <li>設定是啟用，任務卻停在其他原因的「取消」（例如舊版留下的不一致）：重新排下一次。</li>
     * </ul>
     */
    private void reconcileDailyEnabledState() {
        SlotSettings slot = config.workIn;
        CheckInTask task = schedulerService.getTask(WorkSlot.Kind.WORK_IN.id);
        if (task == null || task.getStatus() != TaskStatus.CANCELLED) {
            applyDailyEnabledToUi();
            return;
        }
        if (SLOT_DISABLED_MESSAGE.equals(task.getResultMessage())) {
            if (slot.enabled) {
                slot.enabled = false;
                appendLog.accept("[定時] 【" + slotLabel(WorkSlot.Kind.WORK_IN)
                        + "】上次是停用狀態，維持停用（「啟用」未勾選）");
            }
        } else if (slot.enabled) {
            rescheduleEnabledSlot(WorkSlot.Kind.WORK_IN);
        }
        applyDailyEnabledToUi();
    }

    private void applyDailyEnabledToUi() {
        PanelFactory.SlotCardRefs refs = slotRefs.workIn;
        if (refs == null || refs.enabledCheckBox == null) {
            return;
        }
        if (refs.enabledCheckBox.isSelected() == config.workIn.enabled) {
            syncSlotEditorsEnabled(refs);
            return;
        }
        java.awt.event.ActionListener[] listeners = refs.enabledCheckBox.getActionListeners();
        for (java.awt.event.ActionListener listener : listeners) {
            refs.enabledCheckBox.removeActionListener(listener);
        }
        boolean previous = suppressUiSave;
        suppressUiSave = true;
        try {
            refs.enabledCheckBox.setSelected(config.workIn.enabled);
            syncSlotEditorsEnabled(refs);
        } finally {
            suppressUiSave = previous;
            for (java.awt.event.ActionListener listener : listeners) {
                refs.enabledCheckBox.addActionListener(listener);
            }
        }
    }

    private void bindHistoryMenusIfNeeded() {
        if (historyMenusBound) {
            return;
        }
        RecentValuesHelper.bindHistoryMenu(slotRefs.urlCombo, config.recentTargetUrls, this::saveConfigAfterHistoryEdit);
        RecentValuesHelper.bindHistoryMenu(slotRefs.buttonIdCombo, config.recentButtonIds, this::saveConfigAfterHistoryEdit);
        historyMenusBound = true;
    }

    /** 主程式存檔前呼叫：之後都讀寫主程式持有的這份設定。 */
    @Override
    public void readConfigFromUi(CloudConfig target) {
        if (target != null) {
            config = target;
        }
        readConfigFromUi();
    }

    public CloudConfig readConfigFromUi() {
        readSlotFromUi(slotRefs.workIn, config.workIn);
        config.targetUrl = RecentValuesHelper.getValue(slotRefs.urlCombo);
        config.buttonId = RecentValuesHelper.getValue(slotRefs.buttonIdCombo);
        Object browser = slotRefs.browserCombo.getSelectedItem();
        config.browserChoice = browser != null ? browser.toString() : config.browserChoice;
        config.weekdaysOnly = true; // 上班工具固定跳過週末
        return config;
    }

    public void saveConfig() {
        if (suppressUiSave) return;
        readConfigFromUi();
        ConfigPersistenceService.pushRecent(config.recentTargetUrls, config.targetUrl);
        ConfigPersistenceService.pushRecent(config.recentButtonIds, config.buttonId);
        configPersistenceService.saveConfig(config, null);
    }

    public CloudConfig getConfig() {
        return config;
    }

    @Override
    public void initializeFromPersistence() {
        applySavedConfigIfMissing();
        List<CheckInTask> loaded = persistenceService.loadTasks(appendLog);
        schedulerService.removeAllTasks();

        CheckInTask workIn = findOrMigrate(loaded, WorkSlot.Kind.WORK_IN);
        schedulerService.addTaskRecord(workIn);

        readConfigFromUi();
        prefillHolidaySkipDates();
        restoreOnceTask(loaded);
        if (!isSharedSettingsReady() && once.isEnabled()) {
            once.setEnabled(false);
            persistOnce();
            applyOnceToUi();
            appendLog.accept("[警告] 【" + ONCE_TASK_NAME + "】目標網址或 ID 未設定，已取消「啟用」");
        }
        if (!isSharedSettingsReady() && config.workIn.enabled) {
            config.workIn.enabled = false;
            applySlotToUi(slotRefs.workIn, config.workIn);
            appendLog.accept("[警告] 【" + slotLabel(WorkSlot.Kind.WORK_IN) + "】目標網址或 ID 未設定，已取消「啟用」");
        }
        saveConfig();

        // 程式關閉／重啟（含更新重啟）期間錯過的排程：載入時被標成「已過期取消」，
        // 槽位仍啟用就排到下一個時間，否則整個槽位會從此不再排程。錯過的那次不補打。
        SlotSettings slot = config.workIn;
        CheckInTask expired = schedulerService.getTask(WorkSlot.Kind.WORK_IN.id);
        if (slot.enabled && SlotScheduleHelper.isExpiredOnRestart(expired)) {
            String missed = expired.getActualTriggerTime() != null
                    ? expired.getActualTriggerTime().format(
                            java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                    : "未知時間";
            expired.setStatus(TaskStatus.PENDING);
            expired.setResultMessage("");
            appendLog.accept(String.format(
                    "[定時] 【" + slotLabel(WorkSlot.Kind.WORK_IN) + "】程式重啟時錯過了原定的 %s，不補執行，改排下一次", missed));
        }

        boolean enabledBeforeReconcile = config.workIn.enabled;
        reconcileDailyEnabledState();
        if (enabledBeforeReconcile != config.workIn.enabled) {
            configPersistenceService.saveConfig(config, null);
        }
        if (scheduleSlot(WorkSlot.Kind.WORK_IN, false)) {
            appendLog.accept("[成功] 已設定每日工作");
        }
        CheckInTask scheduledTask = schedulerService.getTask(WorkSlot.Kind.WORK_IN.id);
        if (scheduledTask != null) {
            if (scheduledTask.getStatus() == TaskStatus.SCHEDULED) {
                appendLog.accept(String.format("[定時] 【%s】下次觸發：%s", slotLabel(WorkSlot.Kind.WORK_IN), scheduledTask.getFormattedActualTime()));
            } else {
                String extra = scheduledTask.getResultMessage() != null && !scheduledTask.getResultMessage().isBlank()
                        ? "（" + scheduledTask.getResultMessage() + "）" : "";
                appendLog.accept(String.format("[資訊] 【%s】目前狀態：%s%s",
                        slotLabel(WorkSlot.Kind.WORK_IN),
                        scheduledTask.getStatus().getDisplayName(), WorkSlot.screenText(extra)));
            }
        }
        restoreOnceSchedule();
        refreshSlotCards();
        persistTasks();
    }

    @Override
    public void refreshSlotCards() {
        SwingUtilities.invokeLater(() -> {
            pruneExpiredSkipDates();
            refreshSkipDatesButton();
            if (config != null && config.workIn != null
                    && normalizeDisabledDaily(schedulerService.getTask(WorkSlot.Kind.WORK_IN.id), config.workIn)) {
                persistTasks();
                heartbeatService.sendHeartbeat(appendLog, null);
            }
            refreshCard(slotRefs.workIn, WorkSlot.Kind.WORK_IN);
            refreshOnceCard();
            updateShopStrip();
            remindDueTasks();
        });
    }

    @Override
    public void refreshCountdowns() {
        refreshSlotCards();
    }

    /**
     * 網頁後台取消單一任務：停止計時並取消「啟用」，避免仍顯示為開啟而自動重排。
     */
    @Override
    public void handleRemoteCancelTask(String taskId) {
        if (ONCE_TASK_ID.equals(taskId)) {
            disableOnceFromRemote("網頁後台遠端取消");
            onSlotStateChanged.run();
            heartbeatService.sendHeartbeat(appendLog, null);
            return;
        }
        WorkSlot.Kind kind = WorkSlot.Kind.fromId(taskId);
        CheckInTask task = schedulerService.getTask(taskId);
        String name = task != null && task.getName() != null ? task.getName() : taskId;
        String prev = task != null && task.getStatus() != null
                ? task.getStatus().getDisplayName() : "未知";
        boolean timerStopped = schedulerService.cancelTask(taskId, "網頁後台遠端取消");

        if (kind != null) {
            disableSlotInUi(kind);
            appendLog.accept(String.format(
                    "[取消] 【遠端指令】取消【%s】(%s)，取消前狀態：%s，計時器：%s，已取消「啟用」",
                    name,
                    taskId,
                    prev,
                    timerStopped ? "已停止" : "當時沒有在跑（可能已執行完、已過期，或本來就不是等待中）"));
        } else {
            appendLog.accept(String.format(
                    "[取消] 【遠端指令】取消【%s】(%s)，取消前狀態：%s，計時器：%s",
                    name,
                    taskId,
                    prev,
                    timerStopped ? "已停止" : "當時沒有在跑（可能已執行完、已過期，或本來就不是等待中）"));
        }

        onSlotStateChanged.run();
        heartbeatService.sendHeartbeat(appendLog, null);
    }

    /**
     * 網頁後台取消全部任務：停止計時並取消上班排程的「啟用」。
     */
    @Override
    public void handleRemoteCancelAll() {
        schedulerService.cancelAllTasks("網頁後台遠端取消全部任務");
        disableSlotInUi(WorkSlot.Kind.WORK_IN);
        if (once.isEnabled()) {
            setOnceEnabledProgrammatically(false);
        }
        onSlotStateChanged.run();
        appendLog.accept("[取消] 【遠端指令】收到網頁後台【取消全部任務】，已停止所有等待中的工作，並取消「啟用」。");
        heartbeatService.sendHeartbeat(appendLog, null);
    }

    private void disableSlotInUi(WorkSlot.Kind kind) {
        setSlotEnabledProgrammatically(kind, false);
    }

    /** 程式變更「啟用」時不觸發 onEnableChanged，避免遠端取消後又被誤判為重新啟用 */
    private void setSlotEnabledProgrammatically(WorkSlot.Kind kind, boolean enabled) {
        SlotSettings slot = SlotScheduleHelper.settingsFor(kind, config);
        slot.enabled = enabled;
        PanelFactory.SlotCardRefs refs = refsFor(kind);
        if (refs == null) {
            configPersistenceService.saveConfig(config, appendLog);
            return;
        }
        java.awt.event.ActionListener[] listeners = refs.enabledCheckBox.getActionListeners();
        for (java.awt.event.ActionListener listener : listeners) {
            refs.enabledCheckBox.removeActionListener(listener);
        }
        suppressUiSave = true;
        try {
            applySlotToUi(refs, slot);
        } finally {
            suppressUiSave = false;
            for (java.awt.event.ActionListener listener : listeners) {
                refs.enabledCheckBox.addActionListener(listener);
            }
        }
        configPersistenceService.saveConfig(config, appendLog);
    }

    private PanelFactory.SlotCardRefs refsFor(WorkSlot.Kind kind) {
        if (kind == WorkSlot.Kind.WORK_IN) {
            return slotRefs.workIn;
        }
        return null;
    }

    private void bindSlotCard(PanelFactory.SlotCardRefs refs, WorkSlot.Kind kind) {
        refs.enabledCheckBox.addActionListener(e -> {
            syncSlotEditorsEnabled(refs);
            onEnableChanged(kind);
        });
        refs.hourCombo.addActionListener(e -> onSlotTimingChanged(kind));
        refs.minuteCombo.addActionListener(e -> onSlotTimingChanged(kind));
        refs.randomOffsetCheckBox.addActionListener(e -> onSlotTimingChanged(kind));
        if (refs.nameField != null) {
            refs.nameField.addActionListener(e -> commitSlotName(kind));
            refs.nameField.addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) {
                    if (e.isTemporary()) {
                        return;
                    }
                    commitSlotName(kind);
                }
            });
            refs.nameField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                private void refresh() {
                    updateSlotNameApplyState(kind);
                }

                @Override
                public void insertUpdate(javax.swing.event.DocumentEvent e) {
                    refresh();
                }

                @Override
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                    refresh();
                }

                @Override
                public void changedUpdate(javax.swing.event.DocumentEvent e) {
                    refresh();
                }
            });
        }
        if (refs.nameApplyButton != null) {
            refs.nameApplyButton.addActionListener(e -> commitSlotName(kind));
        }
        if (refs.nameCancelButton != null) {
            refs.nameCancelButton.addActionListener(e -> revertSlotName(kind));
        }
        syncSlotEditorsEnabled(refs);
        updateSlotNameApplyState(kind);
    }

    private void updateSlotNameApplyState(WorkSlot.Kind kind) {
        PanelFactory.SlotCardRefs refs = refsFor(kind);
        if (refs == null || refs.nameApplyButton == null || refs.nameField == null) {
            return;
        }
        CheckInTask task = schedulerService.getTask(kind.id);
        String saved = task == null ? WorkSlot.normalizeName(kind, kind.displayName) : task.getName();
        boolean canSave = SlotNameApplyUi.isApplyEnabled(kind, refs.nameField.getText(), saved);
        String draft = WorkSlot.normalizeName(kind, refs.nameField.getText());
        String committed = WorkSlot.normalizeName(kind, saved);
        ConfirmEditSupport.setCommitted(refs.nameField, committed);
        ConfirmEditSupport.syncButtons(
                refs.nameApplyButton, refs.nameCancelButton, ConfirmEditSupport.isDirty(draft, committed), canSave);
    }

    private void revertSlotName(WorkSlot.Kind kind) {
        PanelFactory.SlotCardRefs refs = refsFor(kind);
        if (refs == null || refs.nameField == null) {
            return;
        }
        ConfirmEditSupport.revertText(refs.nameField);
        updateSlotNameApplyState(kind);
    }

    /** 啟用中鎖定時分／隨機偏移，避免誤改正在排程的設定 */
    private void syncSlotEditorsEnabled(PanelFactory.SlotCardRefs refs) {
        boolean editable = !refs.enabledCheckBox.isSelected();
        refs.hourCombo.setEnabled(editable);
        refs.minuteCombo.setEnabled(editable);
        refs.randomOffsetCheckBox.setEnabled(editable);
    }

    private void bindSharedSettingsListeners() {
        Runnable onSharedChanged = this::onSharedSettingsChanged;
        RecentValuesHelper.attachTextChangeListener(slotRefs.urlCombo, onSharedChanged);
        RecentValuesHelper.attachTextChangeListener(slotRefs.buttonIdCombo, onSharedChanged);
        slotRefs.browserCombo.addActionListener(e -> onSharedSettingsChanged());
    }

    private void saveConfigAfterHistoryEdit() {
        if (suppressUiSave) return;
        readConfigFromUi();
        configPersistenceService.saveConfig(config, null);
        refreshSharedSettingsActions();
    }

    private void onEnableChanged(WorkSlot.Kind kind) {
        if (suppressUiSave) return;
        readConfigFromUi();
        SlotSettings slot = SlotScheduleHelper.settingsFor(kind, config);
        if (slot.enabled && !isSharedSettingsReady()) {
            revertSlotEnable(kind);
            showSharedSettingsRequiredMessage();
            refreshSharedSettingsActions();
            return;
        }
        saveConfig();
        if (!slot.enabled) {
            scheduleSlot(kind, true);
            heartbeatService.sendHeartbeat(appendLog, null);
            refreshSharedSettingsActions();
            return;
        }
        snapshotSharedSettingsToTask(kind);
        CheckInTask task = schedulerService.getTask(kind.id);
        if (task != null && task.getStatus() == TaskStatus.CANCELLED) {
            rescheduleEnabledSlot(kind);
        } else {
            scheduleSlot(kind, true);
        }
        heartbeatService.sendHeartbeat(appendLog, null);
        refreshSharedSettingsActions();
    }

    private boolean isSharedSettingsReady() {
        String url = RecentValuesHelper.getValue(slotRefs.urlCombo);
        String buttonId = RecentValuesHelper.getValue(slotRefs.buttonIdCombo);
        return !url.isBlank() && !buttonId.isBlank();
    }

    private void showSharedSettingsRequiredMessage() {
        UiFonts.showWarning(owner, "請先設定目標網址與 ID！", "提示");
    }

    private void revertSlotEnable(WorkSlot.Kind kind) {
        SlotSettings slot = SlotScheduleHelper.settingsFor(kind, config);
        slot.enabled = false;
        PanelFactory.SlotCardRefs refs = refsFor(kind);
        suppressUiSave = true;
        try {
            refs.enabledCheckBox.setSelected(false);
            syncSlotEditorsEnabled(refs);
        } finally {
            suppressUiSave = false;
        }
    }

    private void refreshSharedSettingsActions() {
        boolean ready = isSharedSettingsReady();
        slotRefs.executeNowButton.setEnabled(ready);
        slotRefs.executeNowButton.setToolTipText(ready
                ? "使用上方共用設定立即測試，不會變更已啟用槽位的鎖定設定"
                : "請先設定目標網址與 ID");
    }

    /** 啟用當下將上方共用設定寫入該槽位任務（之後改共用欄位不會影響已啟用槽位） */
    private void snapshotSharedSettingsToTask(WorkSlot.Kind kind) {
        CheckInTask task = schedulerService.getTask(kind.id);
        if (task == null) {
            return;
        }
        SlotScheduleHelper.applySharedSettings(task, config);
        appendLog.accept(String.format(
                "[鎖定] 【%s】已鎖定網址：%s，ID：%s",
                slotLabel(kind), task.getTargetUrl(), task.getButtonId()));
    }

    /** 已取消的槽位僅儲存時分設定，不自動重排（需重新勾選「啟用」才會排程） */
    private void onSlotTimingChanged(WorkSlot.Kind kind) {
        if (suppressUiSave) return;
        syncOnceDefaultDate();
        readConfigFromUi();
        saveConfig();
        SlotSettings slot = SlotScheduleHelper.settingsFor(kind, config);
        if (!slot.enabled) {
            return;
        }
        CheckInTask task = schedulerService.getTask(kind.id);
        if (task != null && task.getStatus() == TaskStatus.CANCELLED) {
            return;
        }
        if (scheduleSlot(kind, true)) {
            heartbeatService.sendHeartbeat(appendLog, null);
        }
    }

    private void rescheduleEnabledSlot(WorkSlot.Kind kind) {
        SlotSettings slot = SlotScheduleHelper.settingsFor(kind, config);
        CheckInTask task = schedulerService.getTask(kind.id);
        if (task == null) {
            scheduleSlot(kind, true);
            return;
        }
        if (weekdays.noneSelected()) {
            task.setStatus(TaskStatus.PENDING);
            scheduleSlot(kind, true);
            return;
        }
        snapshotSharedSettingsToTask(kind);
        LocalDateTime nextTime = nextSlotTime(slot.hour, slot.minute, LocalDateTime.now());
        resetTaskForSchedule(task, kind, slot, nextTime);
        boolean ok = schedulerService.scheduleTask(
                task,
                t -> SwingUtilities.invokeLater(onSlotStateChanged),
                appendLog,
                this::executeCheckInForTask,
                t -> SwingUtilities.invokeLater(() -> rescheduleSlotAfterRun(t)));
        if (ok && fixCrossMidnightTrigger(task, kind)) {
            ok = schedulerService.scheduleTask(
                    task,
                    t -> SwingUtilities.invokeLater(onSlotStateChanged),
                    null,
                    this::executeCheckInForTask,
                    t -> SwingUtilities.invokeLater(() -> rescheduleSlotAfterRun(t)));
        }
        onSlotStateChanged.run();
        if (ok) {
            appendLog.accept(String.format("[定時] 【%s】已重新啟用", slotLabel(kind)));
        }
    }

    private void onSharedSettingsChanged() {
        if (suppressUiSave) return;
        readConfigFromUi();
        saveConfig();
        refreshSharedSettingsActions();
        refreshSlotCards();
    }

    private boolean scheduleSlot(WorkSlot.Kind kind, boolean logChanges) {
        return scheduleSlot(kind, logChanges, false, false);
    }

    private boolean scheduleSlot(WorkSlot.Kind kind, boolean logChanges, boolean skipRemainingTodayWindow) {
        return scheduleSlot(kind, logChanges, skipRemainingTodayWindow, false);
    }

    private boolean scheduleSlot(
            WorkSlot.Kind kind, boolean logChanges, boolean skipRemainingTodayWindow, boolean forceRecompute) {
        if (kind != WorkSlot.Kind.WORK_IN) {
            return false;
        }
        SlotSettings slot = SlotScheduleHelper.settingsFor(kind, config);
        CheckInTask task = schedulerService.getTask(kind.id);
        if (task == null) {
            task = SlotScheduleHelper.buildTask(kind, config,
                    nextSlotTime(slot.hour, slot.minute, LocalDateTime.now()));
            schedulerService.addTaskRecord(task);
        }

        if (!slot.enabled) {
            if (task.getStatus() == TaskStatus.SCHEDULED || task.getStatus() == TaskStatus.CHECKING_IN) {
                schedulerService.cancelTask(kind.id, "槽位已停用");
                task.setResultMessage("槽位已停用");
            }
            normalizeDisabledDaily(task, slot);
            if (logChanges) {
                appendLog.accept("[停用] 【" + slotLabel(kind) + "】已停用，工作已取消");
            }
            onSlotStateChanged.run();
            return false;
        }

        if (task.getStatus() == TaskStatus.CHECKING_IN) {
            return false;
        }

        if (task.getStatus() == TaskStatus.CANCELLED) {
            return false;
        }

        if (weekdays.noneSelected()) {
            // #1929 七天都沒勾：不排程，也不會卡住；勾回任何一天再排
            schedulerService.stopTimer(kind.id);
            task.setStatus(TaskStatus.PENDING);
            task.setActualTriggerTime(null);
            task.setRandomOffsetSeconds(0);
            task.setResultMessage(NO_WEEKDAY_MESSAGE);
            onSlotStateChanged.run();
            return false;
        }

        Collection<LocalDate> blocked = blockedDailyDates(slot.hour, slot.minute);
        SlotScheduleHelper.RestoreDecision decision = SlotScheduleHelper.resolveRestore(
                task,
                slot.hour,
                slot.minute,
                slot.useRandomOffset,
                false,
                blocked,
                LocalDateTime.now(),
                skipRemainingTodayWindow,
                forceRecompute);
        resetTaskForSchedule(task, kind, slot, decision.targetTime, decision.preservePersistedTrigger);

        boolean ok = schedulerService.scheduleTask(
                task,
                t -> SwingUtilities.invokeLater(onSlotStateChanged),
                logChanges ? appendLog : null,
                this::executeCheckInForTask,
                t -> SwingUtilities.invokeLater(() -> rescheduleSlotAfterRun(t)));
        if (ok && fixCrossMidnightTrigger(task, kind)) {
            ok = schedulerService.scheduleTask(
                    task,
                    t -> SwingUtilities.invokeLater(onSlotStateChanged),
                    null,
                    this::executeCheckInForTask,
                    t -> SwingUtilities.invokeLater(() -> rescheduleSlotAfterRun(t)));
        }
        onSlotStateChanged.run();
        return ok;
    }

    private LocalDateTime nextSlotTime(int hour, int minute, LocalDateTime after) {
        if (weekdays.noneSelected()) {
            return null;
        }
        return SlotScheduleHelper.nextTriggerTime(
                hour, minute, false, after, blockedDailyDates(hour, minute));
    }

    /**
     * 隨機偏移最多 ±5 分，可能跨過午夜落到沒勾選的星期（例如週五 23:58 往後偏到週六）。
     * 這種情況把觸發時間固定在設定時分，確保不會在沒勾選的星期執行。回傳是否有修正。
     */
    private boolean fixCrossMidnightTrigger(CheckInTask task, WorkSlot.Kind kind) {
        LocalDateTime natural = task.getTargetTime();
        LocalDateTime actual = task.getActualTriggerTime();
        if (natural == null || actual == null || actual.toLocalDate().equals(natural.toLocalDate())) {
            return false;
        }
        if (!weekdays.blocks(actual.toLocalDate())) {
            return false;
        }
        schedulerService.stopTimer(kind.id);
        task.setActualTriggerTime(natural);
        task.setRandomOffsetSeconds(0);
        task.setStatus(TaskStatus.PENDING);
        return true;
    }

    /**
     * #1929 每日排程要跳過的日期：原本的跳過日期，加上沒勾選的星期。
     * 沒勾選的星期換成接下來約三年內的日期交給核心計算，核心仍會跳過週末的邏輯就不再生效，
     * 勾了週六、週日也能排。隨機偏移最多 ±5 分，跨到隔天或前一天的情況也把那天的相鄰日算進去。
     */
    private Collection<LocalDate> blockedDailyDates(int hour, int minute) {
        Collection<LocalDate> skip = activeSkipDates();
        java.util.Set<LocalDate> blocked = new java.util.HashSet<>();
        if (skip != null) {
            blocked.addAll(skip);
        }
        // 排程計算用的是系統時間；測試時注入的時鐘可能不同，兩邊都涵蓋
        LocalDate today = LocalDate.now();
        LocalDate clockToday = now().toLocalDate();
        LocalDate start = (today.isBefore(clockToday) ? today : clockToday).minusDays(2);
        LocalDate end = (today.isAfter(clockToday) ? today : clockToday).plusDays(366 * 3);
        for (int i = 0; start.plusDays(i).isBefore(end); i++) {
            LocalDate d = start.plusDays(i);
            if (weekdays.blocks(d)) {
                blocked.add(d);
            }
        }
        return blocked;
    }

    private Collection<LocalDate> activeSkipDates() {
        return ConfigPersistenceService.skipDates(config);
    }

    private void resetTaskForSchedule(
            CheckInTask task, WorkSlot.Kind kind, SlotSettings slot, LocalDateTime targetTime) {
        resetTaskForSchedule(task, kind, slot, targetTime, false);
    }

    private void resetTaskForSchedule(
            CheckInTask task,
            WorkSlot.Kind kind,
            SlotSettings slot,
            LocalDateTime targetTime,
            boolean preservePersistedTrigger) {
        schedulerService.stopTimer(kind.id);
        task.setName(WorkSlot.normalizeName(kind, task.getName()));
        task.setTargetTime(targetTime);
        SlotScheduleHelper.applySlotSettings(task, slot);
        if (preservePersistedTrigger && task.hasComputedSchedule()) {
            // 目標時間錨在自然時分，偏移改依目前自然時分重算，讓排程服務沿用同一觸發時間。
            task.setRandomOffsetSeconds(
                    SlotScheduleHelper.offsetSeconds(targetTime, task.getActualTriggerTime()));
        } else {
            task.setActualTriggerTime(null);
            task.setRandomOffsetSeconds(0);
        }
        task.setResultMessage("");
        task.setStatus(TaskStatus.PENDING);
    }

    private CheckInTask findOrMigrate(List<CheckInTask> loaded, WorkSlot.Kind kind) {
        for (CheckInTask task : loaded) {
            if (kind.id.equals(task.getId())) {
                task.setName(WorkSlot.normalizeName(kind, task.getName()));
                return task;
            }
        }
        for (CheckInTask task : loaded) {
            if (kind.displayName.equals(task.getName()) || WorkSlot.isLegacyName(kind, task.getName())) {
                task.setId(kind.id);
                task.setName(WorkSlot.normalizeName(kind, task.getName()));
                return task;
            }
        }
        SlotSettings slot = SlotScheduleHelper.settingsFor(kind, config);
        return SlotScheduleHelper.buildTask(kind, config,
                nextSlotTime(slot.hour, slot.minute, LocalDateTime.now()));
    }

    /**
     * 跳過日期的「今天」：系統日期與注入時鐘日期取較晚者，
     * 與過期清理（用系統日期）一致，也不會帶入已經過期的假日。
     */
    private LocalDate skipDatesToday() {
        LocalDate today = LocalDate.now();
        LocalDate clockToday = now().toLocalDate();
        return today.isAfter(clockToday) ? today : clockToday;
    }

    /**
     * 第一次使用（還沒帶入過國定假日、也還沒確認過跳過日期）而且清單是空的時候，
     * 先帶入今天以後的台灣國定假日並記住已經處理過。
     * 使用者之後清除全部並確認，或假日都過期被清掉，都不會再自動帶入。
     *
     * @return 有帶入時為 true
     */
    /**
     * 是否已經帶入過台灣國定假日、或使用者已經確認過跳過日期。
     * 記在主程式設定檔旁的 schedule-skip-holidays.json，不在主程式設定類別加欄位，
     * 這樣新版外掛在舊版主程式上也能載入。onceFile 為 null（只放記憶體）時只記在記憶體。
     */
    static final String HOLIDAY_PREFILL_FILE = "schedule-skip-holidays.json";
    private Boolean holidayPrefillDoneMemory;

    private Path holidayPrefillFile() {
        if (onceFile == null || onceFile.getParent() == null) {
            return null;
        }
        return onceFile.getParent().resolve(HOLIDAY_PREFILL_FILE);
    }

    private boolean holidayPrefillDone() {
        if (holidayPrefillDoneMemory != null) {
            return holidayPrefillDoneMemory;
        }
        Path file = holidayPrefillFile();
        boolean done = false;
        if (file != null && java.nio.file.Files.isRegularFile(file)) {
            try {
                String compact = java.nio.file.Files.readString(file).replaceAll("\\s", "");
                done = compact.contains("\"done\":true");
            } catch (java.io.IOException e) {
                done = false;
            }
        }
        holidayPrefillDoneMemory = done;
        return done;
    }

    private void setHolidayPrefillDone() {
        holidayPrefillDoneMemory = true;
        Path file = holidayPrefillFile();
        if (file == null) {
            return;
        }
        try {
            java.nio.file.Files.createDirectories(file.getParent());
            java.nio.file.Files.writeString(file, "{\"done\":true}\n");
        } catch (java.io.IOException e) {
            appendLog.accept("[警告] 無法記錄跳過日期的國定假日帶入狀態：" + e.getMessage());
        }
    }

    boolean prefillHolidaySkipDates() {
        if (holidayPrefillDone()) {
            return false;
        }
        ConfigPersistenceService.normalizeSkipDates(config, LocalDate.now());
        boolean filled = false;
        if (config.skipDates.isEmpty()) {
            for (LocalDate date : TaiwanNationalHolidays.upcoming(skipDatesToday())) {
                config.skipDates.add(date.toString());
            }
            filled = !config.skipDates.isEmpty();
        }
        setHolidayPrefillDone();
        configPersistenceService.saveConfig(config, null);
        if (filled) {
            appendLog.accept("[定時] 已先帶入台灣國定假日到跳過日期（" + config.skipDates.size() + " 天）");
        }
        refreshSkipDatesButton();
        return filled;
    }

    private void editSkipDates() {
        prefillHolidaySkipDates();
        ConfigPersistenceService.normalizeSkipDates(config, LocalDate.now());
        List<LocalDate> current = ConfigPersistenceService.skipDates(config);
        List<LocalDate> edited = SkipDatesDialog.showDialog(owner, current);
        if (edited == null) {
            refreshSkipDatesButton();
            return;
        }
        if (!holidayPrefillDone()) {
            setHolidayPrefillDone();
            saveConfig();
        }
        if (edited.equals(current)) {
            refreshSkipDatesButton();
            return;
        }
        config.skipDates = new ArrayList<>();
        for (LocalDate date : edited) {
            config.skipDates.add(date.toString());
        }
        ConfigPersistenceService.normalizeSkipDates(config, LocalDate.now());
        saveConfig();
        refreshSkipDatesButton();

        int updated = 0;
        WorkSlot.Kind kind = WorkSlot.Kind.WORK_IN;
        SlotSettings slot = config.workIn;
        if (slot.enabled) {
            CheckInTask task = schedulerService.getTask(kind.id);
            boolean skip = task != null && (task.getStatus() == TaskStatus.CANCELLED
                    || task.getStatus() == TaskStatus.CHECKING_IN);
            LocalDateTime next = nextSlotTime(slot.hour, slot.minute, LocalDateTime.now());
            boolean already = task != null && task.getStatus() == TaskStatus.SCHEDULED
                    && task.getActualTriggerTime() != null
                    && task.getActualTriggerTime().isAfter(LocalDateTime.now())
                    && task.getActualTriggerTime().toLocalDate().equals(next.toLocalDate());
            if (!skip && !already && scheduleSlot(kind, true, false, true)) {
                updated++;
            }
        }
        if (config.skipDates.isEmpty()) {
            appendLog.accept(String.format("[定時] 已清除跳過日期，重新設定 %d 個工作", updated));
        } else {
            appendLog.accept(String.format(
                    "[定時] 跳過日期：%s，重新設定 %d 個工作",
                    String.join("、", config.skipDates), updated));
        }
        refreshSlotCards();
        persistTasks();
        heartbeatService.sendHeartbeat(appendLog, null);
    }

    private void pruneExpiredSkipDates() {
        int before = config.skipDates == null ? 0 : config.skipDates.size();
        ConfigPersistenceService.normalizeSkipDates(config, LocalDate.now());
        if (config.skipDates.size() != before) {
            configPersistenceService.saveConfig(config, null);
            appendLog.accept("[定時] 已移除過期的跳過日期");
        }
    }

    private void refreshSkipDatesButton() {
        if (slotRefs.skipDatesButton == null) {
            return;
        }
        int count = config.skipDates == null ? 0 : config.skipDates.size();
        slotRefs.skipDatesButton.setText(count <= 0 ? "跳過日期" : "跳過日期（" + count + "）");
    }

    /** 現在就跑一次。只有一個任務時直接確認；多個才讓使用者挑。不改原本的排程時間。 */
    @Override
    public void promptExecuteNow() {
        readConfigFromUi();
        List<CheckInTask> runnable = new ArrayList<>();
        for (CheckInTask task : schedulerService.getAllTasks()) {
            if (task == null || task.getStatus() == null) {
                continue;
            }
            TaskStatus status = task.getStatus();
            if (status == TaskStatus.CHECKING_IN) {
                continue;
            }
            runnable.add(task);
        }
        if (runnable.isEmpty()) {
            UiFonts.showMessage(owner, "目前沒有可執行的任務。可以先到定時工作啟用一個。", "執行任務",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String[] labels = new String[runnable.size()];
        for (int i = 0; i < runnable.size(); i++) {
            labels[i] = runnableLabel(runnable.get(i));
        }
        if (runnable.size() == 1) {
            CheckInTask only = runnable.get(0);
            String when = clockLabel(only);
            String message = when.isEmpty()
                    ? "現在就跑一次「" + labels[0] + "」？\n只會馬上執行，原本的排程時間不會改。"
                    : "現在就跑一次「" + labels[0] + "」？\n只會馬上執行，" + when + " 的排程不會改。";
            int confirm = UiFonts.showConfirm(
                    owner, message, "執行任務", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) {
                return;
            }
            runChosenNow(only);
            return;
        }
        int choice = UiFonts.showChoice(
                owner,
                "要現在立刻跑哪一個？只會馬上執行一次，原本的排程時間不會改。",
                "執行任務",
                labels);
        if (choice < 0 || choice >= runnable.size()) {
            return;
        }
        runChosenNow(runnable.get(choice));
    }

    private static String runnableLabel(CheckInTask task) {
        String name = WorkSlot.screenText(task.getName());
        if (name == null || name.isBlank()) {
            name = "任務";
        }
        if (task.getStatus() == TaskStatus.CANCELLED) {
            name = name + "（已取消）";
        }
        return name;
    }

    private static String clockLabel(CheckInTask task) {
        LocalDateTime when = task.getActualTriggerTime();
        if (when == null) {
            return "";
        }
        return when.format(DateTimeFormatter.ofPattern("HH:mm"));
    }

    private void runChosenNow(CheckInTask task) {
        WorkSlot.Kind kind = WorkSlot.Kind.fromId(task.getId());
        if (kind != null) {
            if (!isSharedSettingsReady()) {
                showSharedSettingsRequiredMessage();
                return;
            }
            executeNow(kind);
            return;
        }
        executeCheckInForTask(task, null);
    }

    private void executeNowShared() {
        readConfigFromUi();
        if (!isSharedSettingsReady()) {
            showSharedSettingsRequiredMessage();
            refreshSharedSettingsActions();
            return;
        }
        executeNow(WorkSlot.Kind.WORK_IN);
    }

    private void executeNow(WorkSlot.Kind kind) {
        readConfigFromUi();
        CheckInTask task = schedulerService.getTask(kind.id);
        if (task == null) {
            UiFonts.showWarning(owner, "找不到【" + slotLabel(kind) + "】槽位。", "提示");
            return;
        }
        String url = config.targetUrl;
        String buttonId = config.buttonId;
        String browser = BrowserChoices.parseBrowserType(config.browserChoice);
        appendLog.accept("[執行] 【立即執行】使用上方共用設定（不變更已鎖定工作，結果記入【" + slotLabel(kind) + "】）");
        new Thread(() -> executeCheckInForTask(task, url, buttonId, browser, null, false)).start();
    }

    public void executeCheckInForTask(CheckInTask task, Runnable onComplete) {
        executeCheckInForTask(task, task.getTargetUrl(), task.getButtonId(), task.getBrowserType(), onComplete, true);
    }

    private void executeCheckInForTask(
            CheckInTask task, String targetUrl, String buttonId, String browserType,
            Runnable onComplete, boolean fromScheduler) {
        synchronized (executionLock) {
            // #1924 兩個排程同時觸發時排隊執行；排隊等到超過寬限才輪到的單次排程視為過期
            if (fromScheduler && isOnceTask(task) && SlotOnce.isLate(task.getActualTriggerTime(), now())) {
                skipLateOnce(task, onComplete);
                return;
            }
            runCheckIn(task, targetUrl, buttonId, browserType, onComplete, fromScheduler);
        }
    }

    private void runCheckIn(
            CheckInTask task, String targetUrl, String buttonId, String browserType,
            Runnable onComplete, boolean fromScheduler) {
        LocalDateTime triggerTime = LocalDateTime.now();
        String triggerTimeStr = triggerTime.format(FMT);
        long startTimeMs = System.currentTimeMillis();

        // 引擎沒成功時只回傳 false，原因在日誌裡：記住最後一行失敗日誌，轉成看得懂的提示（#1421）
        final String[] lastFailureLog = {null};
        java.util.function.Consumer<String> engineLog = line -> {
            appendLog.accept(line);
            if (line != null && line.startsWith("[失敗]")) {
                lastFailureLog[0] = line;
            }
        };
        task.setTechnicalDetail("");
        try {
            com.example.plugin.host.CheckInEngine engine = com.example.plugin.host.CoreServices.checkInEngine();
            if (engine == null) {
                // #1368 打卡外掛被移除或載入失敗：記一筆失敗，不跳窗
                engineLog.accept("[失敗] 網頁操作外掛沒有載入，無法自動執行（設定 → 外掛）");
            }
            boolean ok = engine != null && engine.executeCheckIn(
                    targetUrl, buttonId, browserType, engineLog);
            double durationSec = (System.currentTimeMillis() - startTimeMs) / 1000.0;
            String finishTimeStr = LocalDateTime.now().format(FMT);

            if (ok) {
                String msg = String.format("[成功] 執行成功！(觸發: %s, 完成: %s, 耗時: %.1f秒)", triggerTimeStr, finishTimeStr, durationSec);
                task.setStatus(TaskStatus.SUCCESS);
                task.setResultMessage(msg);
                task.rememberLastResult();
                appendLog.accept("[成功] 【" + task.getName() + "】" + msg);
                notifyTaskCompleted(task);
            } else {
                CheckInErrorText.Result why = CheckInErrorText.describeLog(lastFailureLog[0]);
                String msg = String.format("[失敗] %s (觸發: %s, 耗時: %.1f秒)", why.friendly(), triggerTimeStr, durationSec);
                task.setStatus(TaskStatus.FAILED);
                task.setResultMessage(msg);
                task.setTechnicalDetail(why.technical());
                task.rememberLastResult();
                appendLog.accept("[失敗] 【" + task.getName() + "】" + msg);
            }
        } catch (Exception ex) {
            double durationSec = (System.currentTimeMillis() - startTimeMs) / 1000.0;
            CheckInErrorText.Result why = CheckInErrorText.describe(ex);
            String msg = String.format("[失敗] %s (觸發: %s, 耗時: %.1f秒)", why.friendly(), triggerTimeStr, durationSec);
            task.setStatus(TaskStatus.FAILED);
            task.setResultMessage(msg);
            task.setTechnicalDetail(why.technical());
            task.rememberLastResult();
            appendLog.accept("[失敗] 【" + task.getName() + "】" + msg);
        } finally {
            if (onComplete != null) onComplete.run();
            onSlotTaskFinished(task, fromScheduler);
        }
    }

    private void onSlotTaskFinished(CheckInTask task, boolean fromScheduler) {
        if (historyService != null) {
            historyService.record(task, fromScheduler);
        }
        WorkSlot.Kind kind = WorkSlot.Kind.fromId(task.getId());
        if (isOnceTask(task)) {
            if (fromScheduler) {
                completeOnce(task);
            }
        }
        if (kind != null && !fromScheduler) {
            SlotSettings slot = SlotScheduleHelper.settingsFor(kind, config);
            if (slot.enabled) {
                // 立即執行不消耗今日排程；排程觸發的重排改等排程執行緒 finally 之後
                SwingUtilities.invokeLater(() -> scheduleSlot(kind, false, false));
            }
        }
        onSlotStateChanged.run();
        persistTasks();
        refreshSlotCards();
        refreshHistoryList();
        heartbeatService.sendHeartbeat(appendLog, null);
    }

    public void refreshHistoryList() {
        if (historyRefs == null || historyRefs.listModel == null || historyService == null) {
            return;
        }
        Runnable update = () -> {
            historyRefs.listModel.clear();
            List<CheckInHistoryEntry> recent = historyService.getRecent();
            for (CheckInHistoryEntry entry : recent) {
                historyRefs.listModel.addElement(entry.toDisplayLine());
            }
            boolean empty = recent.isEmpty();
            if (historyRefs.emptyLabel != null) {
                historyRefs.emptyLabel.setVisible(empty);
            }
            if (historyRefs.clearButton != null) {
                historyRefs.clearButton.setEnabled(!empty);
            }
        };
        if (SwingUtilities.isEventDispatchThread()) {
            update.run();
        } else {
            SwingUtilities.invokeLater(update);
        }
    }

    private void clearCheckInHistory() {
        if (historyService == null) {
            return;
        }
        int confirm = UiFonts.showConfirm(
                owner,
                "確定清除本機執行歷史紀錄？\n（不會影響目前工作）",
                "清除執行記錄",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }
        historyService.clear(appendLog);
        refreshHistoryList();
        appendLog.accept("[資訊] 已清除執行歷史紀錄");
    }

    /**
     * 排程執行結束後再重排。若在 executeAction 內就重排，排程 finally 會把已改成
     * 「等待中」的明天任務誤標成「未回報最終結果」。
     */
    private void rescheduleSlotAfterRun(CheckInTask task) {
        WorkSlot.Kind kind = WorkSlot.Kind.fromId(task.getId());
        if (kind == null) {
            return;
        }
        SlotSettings slot = SlotScheduleHelper.settingsFor(kind, config);
        if (isOnceTask(task)) {
            return;
        }
        if (!slot.enabled) {
            return;
        }
        TaskStatus status = task.getStatus();
        if (status != TaskStatus.SUCCESS && status != TaskStatus.FAILED) {
            return;
        }
        boolean skipRemainingToday = status == TaskStatus.SUCCESS;
        scheduleSlot(kind, skipRemainingToday, skipRemainingToday);
    }

    @Override
    public void persistTasks() {
        persistenceService.saveTasks(schedulerService.getAllTasks(), null);
        persistOnce();
    }

    private void updateShopStrip() {
        if (shopStrip == null) {
            return;
        }
        boolean checking = false;
        boolean scheduled = false;
        boolean failed = false;
        boolean success = false;
        for (CheckInTask task : schedulerService.getAllTasks()) {
            if (task == null || task.getStatus() == null) {
                continue;
            }
            switch (task.getStatus()) {
                case CHECKING_IN:
                    checking = true;
                    break;
                case SCHEDULED:
                    scheduled = true;
                    break;
                case FAILED:
                    failed = true;
                    break;
                case SUCCESS:
                    success = true;
                    break;
                default:
                    break;
            }
        }
        if (checking) {
            shopStrip.setMood(ShopStrip.Mood.SHAKING);
        } else if (scheduled) {
            shopStrip.setMood(ShopStrip.Mood.WAITING);
        } else if (failed) {
            shopStrip.setMood(ShopStrip.Mood.FAILED);
        } else if (success) {
            shopStrip.setMood(ShopStrip.Mood.DONE);
        } else {
            shopStrip.setMood(ShopStrip.Mood.IDLE);
        }
    }

    private void refreshCard(PanelFactory.SlotCardRefs refs, WorkSlot.Kind kind) {
        CheckInTask task = schedulerService.getTask(kind.id);
        SlotSettings slot = SlotScheduleHelper.settingsFor(kind, config);
        if (task == null) {
            showSlotName(refs, null, kind);
            setWrappedMetricLabel(refs.statusLabel, null);
            setWrappedMetricLabel(refs.countdownLabel, null);
            setWrappedMetricLabel(refs.triggerLabel, null);
            setWrappedMetricLabel(refs.resultLabel, null);
            setWrappedMetricLabel(refs.lockedSettingsLabel, null);
            return;
        }
        setWrappedMetricLabel(refs.statusLabel, task.getStatus().getBadge());
        setWrappedMetricLabel(refs.countdownLabel, task.getCountdownLabel());
        if (task.getStatus() == TaskStatus.SCHEDULED && task.hasComputedSchedule()) {
            String offset = task.isUseRandomOffset()
                    ? String.format(" (%s%ds)", task.getRandomOffsetSeconds() >= 0 ? "+" : "", task.getRandomOffsetSeconds())
                    : " (精準)";
            setWrappedMetricLabel(refs.triggerLabel, task.getFormattedActualTime() + offset);
        } else if (task.getTargetTime() != null) {
            setWrappedMetricLabel(refs.triggerLabel, task.getFormattedTargetTime());
        } else {
            setWrappedMetricLabel(refs.triggerLabel, "—");
        }
        setWrappedMetricLabel(refs.resultLabel, WorkSlot.screenText(task.getDisplayResultMessage()));
        refreshLockedSettingsLabel(refs, task, slot);
        showSlotName(refs, task, kind);
    }

    /** 倒數變成「即將觸發」時通知一次。同一個觸發時間不重複。 */
    private void remindDueTasks() {
        if (scheduleDueListener == null || schedulerService == null) {
            return;
        }
        List<CheckInTask> tasks = schedulerService.getAllTasks();
        if (tasks == null) {
            return;
        }
        for (CheckInTask task : tasks) {
            if (task == null || task.getId() == null) {
                continue;
            }
            if (task.getStatus() != TaskStatus.SCHEDULED) {
                remindedTrigger.remove(task.getId());
                continue;
            }
            if (!"即將觸發".equals(task.getCountdownLabel())) {
                continue;
            }
            LocalDateTime trigger = task.getActualTriggerTime();
            if (trigger == null) {
                if (remindedTrigger.containsKey(task.getId())) {
                    continue;
                }
            } else if (trigger.equals(remindedTrigger.get(task.getId()))) {
                continue;
            }
            remindedTrigger.put(task.getId(), trigger);
            try {
                scheduleDueListener.accept(task);
            } catch (RuntimeException ex) {
                // 提醒失敗不影響倒數。
            }
        }
    }

    private void notifyTaskCompleted(CheckInTask task) {
        Consumer<CheckInTask> listener = taskCompletedListener;
        if (listener == null || task == null) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                listener.accept(task);
            } catch (RuntimeException ex) {
                // 寵物提醒失敗不影響打卡結果。
            }
        });
    }

    private void showSlotName(PanelFactory.SlotCardRefs refs, CheckInTask task, WorkSlot.Kind kind) {
        if (refs.nameField == null || refs.nameField.isFocusOwner()) {
            return;
        }
        String raw = task == null ? null : task.getName();
        String name = WorkSlot.normalizeName(kind, raw);
        if (task != null && !name.equals(raw)) {
            task.setName(name);
            persistTasks();
        }
        if (!name.equals(refs.nameField.getText())) {
            refs.nameField.setText(name);
        }
    }

    private void commitSlotName(WorkSlot.Kind kind) {
        if (suppressUiSave) {
            return;
        }
        PanelFactory.SlotCardRefs refs = refsFor(kind);
        if (refs == null || refs.nameField == null) {
            return;
        }
        String next = WorkSlot.normalizeName(kind, refs.nameField.getText());
        if (!next.equals(refs.nameField.getText())) {
            refs.nameField.setText(next);
        }
        CheckInTask task = schedulerService.getTask(kind.id);
        if (task == null || next.equals(task.getName())) {
            return;
        }
        task.setName(next);
        persistTasks();
        appendLog.accept("[定時] 任務名稱已改為「" + next + "」");
        onSlotStateChanged.run();
        heartbeatService.sendHeartbeat(appendLog, null);
        showSlotNameSavedFeedback(refs);
        ConfirmEditSupport.setCommitted(refs.nameField, next);
        updateSlotNameApplyState(kind);
    }

    private void showSlotNameSavedFeedback(PanelFactory.SlotCardRefs refs) {
        if (refs == null || refs.nameSavedLabel == null) {
            return;
        }
        if (slotNameSavedTimer != null) {
            slotNameSavedTimer.stop();
        }
        refs.nameSavedLabel.setVisible(true);
        slotNameSavedTimer = new Timer(1800, e -> {
            ((Timer) e.getSource()).stop();
            refs.nameSavedLabel.setVisible(false);
        });
        slotNameSavedTimer.setRepeats(false);
        slotNameSavedTimer.start();
    }

    JTextField dateFieldForTests() {
        return dateField;
    }

    JLabel onceHintForTests() {
        return onceHint;
    }

    JButton calendarButtonForTests() {
        return calendarButton;
    }

    MiniCalendarPopup calendarPopupForTests() {
        return calendarPopup;
    }

    JButton todayButtonForTests() {
        return todayButton;
    }

    OnceSchedulePanel oncePanelForTests() {
        return oncePanel;
    }

    CheckInTask onceTaskForTests() {
        return schedulerService.getTask(ONCE_TASK_ID);
    }

    // ==================== #1924 獨立單次排程 ====================

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private static void onEdt(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeLater(action);
        }
    }

    private static boolean isOnceTask(CheckInTask task) {
        return task != null && ONCE_TASK_ID.equals(task.getId());
    }

    private boolean dateInvalid;

    /**
     * 每日排程卡片頂端加上「每日排程」標題，並在它下面插入獨立的「單次排程」卡片。
     * 版面由核心的 PanelFactory 建好，這裡只在外掛端補上，不動核心。
     */
    private void installOnceControls(PanelFactory.SlotCardRefs refs) {
        if (oncePanel != null || refs == null || refs.enabledCheckBox == null || refs.panel == null) {
            return;
        }
        java.awt.Font mainFont = refs.hourCombo.getFont();
        java.awt.Font boldFont = refs.enabledCheckBox.getFont();
        once = SlotOnce.load(onceFile);

        Container scheduleRow = refs.enabledCheckBox.getParent();
        Container settings = scheduleRow == null ? null : scheduleRow.getParent();
        if (settings != null) {
            dailyTitle = new JLabel("每日排程");
            dailyTitle.setFont(boldFont);
            dailyTitle.setForeground(NightTheme.INK);
            dailyTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
            int at = indexOf(settings, scheduleRow);
            settings.add(dailyTitle, at);
            settings.add(javax.swing.Box.createVerticalStrut(6), at + 1);
        }

        oncePanel = new OnceSchedulePanel(mainFont, boldFont);
        dateField = oncePanel.dateField;
        dateLabel = oncePanel.dateLabel;
        calendarButton = oncePanel.calendarButton;
        todayButton = oncePanel.todayButton;
        onceHint = oncePanel.hint;

        Container root = refs.panel.getParent();
        if (root != null && root.getLayout() instanceof java.awt.GridBagLayout) {
            java.awt.GridBagConstraints gbc = new java.awt.GridBagConstraints();
            gbc.gridx = 0;
            gbc.gridy = 2;
            gbc.weightx = 1.0;
            gbc.fill = java.awt.GridBagConstraints.HORIZONTAL;
            gbc.insets = new java.awt.Insets(4, 0, 12, 0);
            root.add(oncePanel.panel, gbc);
        } else if (root != null) {
            root.add(oncePanel.panel);
        }

        OnceSchedulePanel p = oncePanel;
        p.enabledCheckBox.addActionListener(e -> onOnceEnableChanged());
        p.hourCombo.addActionListener(e -> onOnceTimingChanged());
        p.minuteCombo.addActionListener(e -> onOnceTimingChanged());
        p.randomOffsetCheckBox.addActionListener(e -> onOnceTimingChanged());
        dateField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                onDateEdited(false);
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                onDateEdited(false);
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                onDateEdited(false);
            }
        });
        calendarButton.addActionListener(e -> toggleCalendar());
        todayButton.addActionListener(e -> setDateToToday());
        // 點日期欄也會彈出月曆；仍可直接打字（月曆不搶鍵盤焦點）
        dateField.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                if (dateField.isEnabled() && SwingUtilities.isLeftMouseButton(e)
                        && (calendarPopup == null || !calendarPopup.isVisible())) {
                    openCalendar();
                }
            }
        });
        dateField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (!e.isTemporary()) {
                    onDateEdited(true);
                }
            }
        });
        applyOnceToUi();
    }

    private Path weekdaysFile() {
        Path parent = onceFile == null ? null : onceFile.getParent();
        return parent == null ? null : parent.resolve(Weekdays.FILE_NAME);
    }

    /**
     * #1929 每日排程的星期勾選：在「啟用／時分／±5 分隨機」那一列下面加一列
     * 「星期 一 二 三 四 五 六 日」與原本的「跳過日期」。勾選在每日排程啟用中也能改，改了立即重排。
     */
    private void installWeekdayControls(PanelFactory.SlotCardRefs refs) {
        if (weekdayRow != null || refs == null || refs.enabledCheckBox == null) {
            return;
        }
        Container scheduleRow = refs.enabledCheckBox.getParent();
        Container settings = scheduleRow == null ? null : scheduleRow.getParent();
        if (settings == null) {
            return;
        }
        java.awt.Font mainFont = refs.hourCombo.getFont();
        weekdays = Weekdays.load(weekdaysFile());

        weekdayRow = PanelFactory.wrapFlowRow(0, 2);
        weekdayRow.setOpaque(false);
        weekdayRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel label = new JLabel("星期");
        label.setFont(mainFont);
        label.setForeground(NightTheme.MUTED);
        weekdayRow.add(label);
        for (int i = 0; i < 7; i++) {
            java.time.DayOfWeek day = java.time.DayOfWeek.of(i + 1);
            javax.swing.JCheckBox box = new CandyCheckBox(Weekdays.LABELS[i], weekdays.isSelected(day));
            box.setFont(mainFont);
            box.setToolTipText("勾選的星期才會執行每日排程；沒勾選的星期會跳過");
            box.getAccessibleContext().setAccessibleName("星期" + Weekdays.LABELS[i]);
            box.addActionListener(e -> onWeekdayChanged(day, box.isSelected()));
            weekdayBoxes[i] = box;
            weekdayRow.add(box);
        }
        weekdayHint = new JLabel(NO_WEEKDAY_MESSAGE);
        weekdayHint.setFont(mainFont);
        weekdayHint.setForeground(NightTheme.MUTED);
        weekdayHint.setVisible(weekdays.noneSelected());
        weekdayRow.add(weekdayHint);

        // 「跳過日期」原本由核心依寬度放在排程列或名稱列；改放到星期列，維持在每日排程裡
        if (slotRefs.skipDatesButton != null) {
            Container old = slotRefs.skipDatesButton.getParent();
            if (old != null) {
                old.remove(slotRefs.skipDatesButton);
            }
            weekdayRow.add(slotRefs.skipDatesButton);
            // 核心在排程列改變寬度時會把「跳過日期」搬回排程列或名稱列；搬動後再放回星期列
            slotRefs.skipDatesButton.addHierarchyListener(e -> {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.PARENT_CHANGED) != 0
                        && slotRefs.skipDatesButton.getParent() != weekdayRow) {
                    SwingUtilities.invokeLater(() -> {
                        Container parent = slotRefs.skipDatesButton.getParent();
                        if (parent != null && parent != weekdayRow) {
                            parent.remove(slotRefs.skipDatesButton);
                            weekdayRow.add(slotRefs.skipDatesButton);
                            parent.revalidate();
                            weekdayRow.revalidate();
                            weekdayRow.repaint();
                        }
                    });
                }
            });
        }
        int at = indexOf(settings, scheduleRow);
        settings.add(weekdayRow, at + 1);
        settings.revalidate();
    }

    private void onWeekdayChanged(java.time.DayOfWeek day, boolean selected) {
        if (suppressWeekdayUi) {
            return;
        }
        weekdays.setSelected(day, selected);
        weekdays.save(weekdaysFile());
        if (weekdayHint != null) {
            weekdayHint.setVisible(weekdays.noneSelected());
        }
        readConfigFromUi();
        SlotSettings slot = config.workIn;
        WorkSlot.Kind kind = WorkSlot.Kind.WORK_IN;
        CheckInTask task = schedulerService.getTask(kind.id);
        if (slot.enabled && task != null && task.getStatus() != TaskStatus.CANCELLED
                && task.getStatus() != TaskStatus.CHECKING_IN) {
            if (weekdays.noneSelected()) {
                scheduleSlot(kind, false);
            } else if (task.getStatus() == TaskStatus.PENDING
                    && NO_WEEKDAY_MESSAGE.equals(task.getResultMessage())) {
                // 之前因為沒勾任何星期而沒排：勾回一天就重新排
                scheduleSlot(kind, true);
            } else {
                scheduleSlot(kind, true, false, true);
            }
            persistTasks();
            heartbeatService.sendHeartbeat(appendLog, null);
        }
        refreshSlotCards();
        if (weekdayRow != null) {
            weekdayRow.revalidate();
            weekdayRow.repaint();
        }
    }

    javax.swing.JCheckBox weekdayBoxForTests(int index) {
        return weekdayBoxes[index];
    }

    Weekdays weekdaysForTests() {
        return weekdays;
    }

    /** #1917 把單次日期設成今天；跟月曆點選、手動輸入走同一條路（存成手動指定的日期）。 */
    void setDateToToday() {
        if (dateField == null || !dateField.isEnabled()) {
            return;
        }
        closeCalendar();
        onCalendarPicked(now().toLocalDate());
    }

    private void toggleCalendar() {
        if (calendarPopup != null && calendarPopup.isVisible()) {
            closeCalendar();
        } else {
            openCalendar();
        }
    }

    /** 開月曆：目前欄位的日期當選中；格式不對就以今天為準。 */
    void openCalendar() {
        if (dateField == null || !dateField.isEnabled()) {
            return;
        }
        closeCalendar();
        LocalDate selected = SlotOnce.parseDate(dateField.getText());
        calendarPopup = new MiniCalendarPopup(selected, now().toLocalDate(), this::onCalendarPicked);
        if (dateField.isShowing()) {
            calendarPopup.showBelow(dateField);
        }
    }

    private void closeCalendar() {
        if (calendarPopup != null) {
            calendarPopup.setVisible(false);
        }
    }

    /** 月曆點選：填入 YYYY-MM-DD，並當成手動輸入處理（跟打字同一條路）。 */
    void onCalendarPicked(LocalDate date) {
        if (dateField == null || date == null) {
            return;
        }
        dateField.setText(date.toString());
        onDateEdited(true);
    }

    /** 日曆小圖示：用按鈕前景色畫，跟著主題與停用狀態變色。 */
    static final class CalendarIcon implements javax.swing.Icon {
        @Override
        public void paintIcon(Component c, java.awt.Graphics g, int x, int y) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            java.awt.Color ink = c.getForeground();
            g2.setColor(c.isEnabled() ? ink : new java.awt.Color(ink.getRed(), ink.getGreen(), ink.getBlue(), 110));
            g2.drawRect(x, y + 2, 13, 11);
            g2.fillRect(x, y + 2, 14, 3);
            g2.fillRect(x + 3, y, 2, 3);
            g2.fillRect(x + 9, y, 2, 3);
            for (int row = 0; row < 2; row++) {
                for (int col = 0; col < 3; col++) {
                    g2.fillRect(x + 2 + col * 4, y + 7 + row * 3, 2, 2);
                }
            }
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 14;
        }

        @Override
        public int getIconHeight() {
            return 14;
        }
    }

    /**
     * 「共用設定」裡 ID、瀏覽器、立即執行原本各佔一列（右邊大片空白）；
     * 改成排在「目標網址」下面的同一橫列，窄視窗放不下才自動折行。
     * 版面由核心的 PanelFactory 建好，這裡只在外掛端重新排，不動核心。
     */
    private void installCompactSharedRow() {
        JComponent id = slotRefs.buttonIdCombo;
        JComboBox<?> browser = slotRefs.browserCombo;
        JButton execute = slotRefs.executeNowButton;
        if (id == null || browser == null || execute == null || slotRefs.urlCombo == null
                || slotRefs.urlCombo.getParent() == null) {
            return;
        }
        Container shared = slotRefs.urlCombo.getParent().getParent();
        if (shared == null || !shared.isAncestorOf(id)) {
            return;
        }
        Component old = id;
        while (old.getParent() != shared) {
            old = old.getParent();
        }
        int at = indexOf(shared, old);
        java.awt.Font labelFont = slotRefs.workIn != null && slotRefs.workIn.hourCombo != null
                ? slotRefs.workIn.hourCombo.getFont() : id.getFont();

        java.awt.Dimension idSize = new java.awt.Dimension(92, Math.max(28, id.getPreferredSize().height));
        id.setPreferredSize(idSize);
        id.setMinimumSize(idSize);
        id.setMaximumSize(idSize);
        java.awt.Dimension browserSize = new java.awt.Dimension(
                Math.min(browser.getPreferredSize().width, 144),
                Math.max(28, browser.getPreferredSize().height));
        browser.setPreferredSize(browserSize);
        browser.setMinimumSize(browserSize);
        browser.setMaximumSize(browserSize);

        // 立即執行縮到剛好放得下四個字，三個控制項在 520px 寬的視窗也排得進同一列
        java.awt.Dimension runSize = new java.awt.Dimension(84, execute.getPreferredSize().height);
        execute.setPreferredSize(runSize);
        execute.setMinimumSize(runSize);
        execute.setMaximumSize(runSize);
        JPanel idGroup = labeledGroup(PanelFactory.labeled(labelFont, "ID："), id, 10);
        JPanel browserGroup = labeledGroup(PanelFactory.labeled(labelFont, "瀏覽器："), browser, 10);
        JPanel buttonGroup = new JPanel();
        buttonGroup.setOpaque(false);
        buttonGroup.setLayout(new javax.swing.BoxLayout(buttonGroup, javax.swing.BoxLayout.X_AXIS));
        buttonGroup.add(execute);
        JPanel row = PanelFactory.wrapFlowRow(0, 4, idGroup, browserGroup, buttonGroup);
        row.setName("shared-id-browser-run-row");
        row.setAlignmentX(Component.LEFT_ALIGNMENT);

        shared.remove(old);
        // 網址與這一列中間原本隔 14px，縮成 8px
        if (at > 0 && shared.getComponent(at - 1) instanceof javax.swing.Box.Filler) {
            java.awt.Dimension gap = new java.awt.Dimension(0, 8);
            ((javax.swing.Box.Filler) shared.getComponent(at - 1)).changeShape(gap, gap, gap);
        }
        shared.add(row, at);
        shared.revalidate();
        shared.repaint();
    }

    private static JPanel labeledGroup(JLabel label, JComponent field, int rightGap) {
        JPanel group = new JPanel();
        group.setOpaque(false);
        group.setLayout(new javax.swing.BoxLayout(group, javax.swing.BoxLayout.X_AXIS));
        label.setAlignmentY(Component.CENTER_ALIGNMENT);
        field.setAlignmentY(Component.CENTER_ALIGNMENT);
        group.add(label);
        group.add(field);
        group.add(javax.swing.Box.createHorizontalStrut(rightGap));
        return group;
    }

    private static int indexOf(Container parent, Component child) {
        for (int i = 0; i < parent.getComponentCount(); i++) {
            if (parent.getComponent(i) == child) {
                return i;
            }
        }
        return parent.getComponentCount();
    }


    // ---------- 舊檔轉移 ----------

    /**
     * #1717～1.2.x 的舊檔若是「單次」模式：當時共用槽位跑的是單次，把槽位的啟用、時、分、隨機搬到
     * 獨立的單次排程，每日排程改為停用（舊版兩者互斥）。舊檔是「每日」就只是讓單次排程維持停用。
     */
    private void migrateLegacyOnce() {
        if (!once.isLegacyPending()) {
            if (!onceFileHasNewFormat() && onceFile != null && java.nio.file.Files.isRegularFile(onceFile)) {
                // 舊檔是每日：寫成新格式，單次排程停用，時分沿用每日
                once.setEnabled(false);
                once.setTime(config.workIn.hour, config.workIn.minute);
                once.setUseRandomOffset(config.workIn.useRandomOffset);
                persistOnce();
            }
            return;
        }
        once.clearLegacyPending();
        once.setEnabled(config.workIn.enabled);
        once.setTime(config.workIn.hour, config.workIn.minute);
        once.setUseRandomOffset(config.workIn.useRandomOffset);
        if (config.workIn.enabled) {
            config.workIn.enabled = false;
            appendLog.accept("[定時] 舊版「單次」模式設定已轉成獨立的單次排程；每日排程維持停用");
        }
        persistOnce();
    }

    private boolean onceFileHasNewFormat() {
        if (onceFile == null || !java.nio.file.Files.isRegularFile(onceFile)) {
            return true;
        }
        try {
            return java.nio.file.Files.readString(onceFile).contains("\"enabled\"");
        } catch (java.io.IOException | RuntimeException e) {
            return true;
        }
    }

    // ---------- 畫面 ----------

    /** 把單次排程設定反映到畫面。 */
    private void applyOnceToUi() {
        if (oncePanel == null) {
            return;
        }
        OnceSchedulePanel p = oncePanel;
        suppressOnceUi = true;
        try {
            p.enabledCheckBox.setSelected(once.isEnabled());
            p.hourCombo.setSelectedIndex(clamp(once.hour(), 0, 23));
            p.minuteCombo.setSelectedIndex(clamp(once.minute(), 0, 59));
            p.randomOffsetCheckBox.setSelected(once.isUseRandomOffset());
            LocalDate shown = once.date() != null ? once.date()
                    : SlotOnce.defaultDate(once.hour(), once.minute(), now());
            if (!shown.toString().equals(dateField.getText())) {
                dateField.setText(shown.toString());
            }
            dateInvalid = false;
        } finally {
            suppressOnceUi = false;
        }
        syncOnceEditorsEnabled();
        updateOnceHint();
    }

    /** 單次排程啟用中鎖定日期、時分與隨機，避免誤改正在排程的設定。 */
    private void syncOnceEditorsEnabled() {
        if (oncePanel == null) {
            return;
        }
        boolean editable = !oncePanel.enabledCheckBox.isSelected();
        oncePanel.hourCombo.setEnabled(editable);
        oncePanel.minuteCombo.setEnabled(editable);
        oncePanel.randomOffsetCheckBox.setEnabled(editable);
        dateField.setEnabled(editable);
        calendarButton.setEnabled(editable);
        todayButton.setEnabled(editable);
        if (!editable) {
            closeCalendar();
        }
    }

    private void readOnceFromUi() {
        if (oncePanel == null) {
            return;
        }
        once.setTime(oncePanel.hourCombo.getSelectedIndex(), oncePanel.minuteCombo.getSelectedIndex());
        once.setUseRandomOffset(oncePanel.randomOffsetCheckBox.isSelected());
    }

    private void onDateEdited(boolean committed) {
        if (suppressUiSave || suppressOnceUi || dateField == null) {
            return;
        }
        String text = dateField.getText();
        LocalDate parsed = SlotOnce.parseDate(text);
        if (parsed == null) {
            dateInvalid = committed || text.trim().length() >= 10;
            updateOnceHint();
            return;
        }
        dateInvalid = false;
        boolean dateChanged = !parsed.equals(once.date());
        if (dateChanged || !once.isDateManual()) {
            once.setDate(parsed);
            once.setDateManual(true);
            persistOnce();
        }
        if (dateChanged) {
            // 手動輸入、小月曆與「今天」都走這裡：日期真的改了，就清掉上一次的結果
            clearStaleOnceStatus();
        }
        updateOnceHint();
        refreshSlotCards();
    }

    /** 時分改了而日期是自動預設的，日期跟著「今天／明天」重算。 */
    private void syncOnceDefaultDate() {
        if (oncePanel == null || once.isDateManual()) {
            return;
        }
        setOnceAutoDate(SlotOnce.defaultDate(once.hour(), once.minute(), now()));
    }

    private void setOnceAutoDate(LocalDate date) {
        if (date.equals(once.date()) && date.toString().equals(dateField.getText())) {
            return;
        }
        once.setDate(date);
        once.setDateManual(false);
        suppressOnceUi = true;
        try {
            dateField.setText(date.toString());
        } finally {
            suppressOnceUi = false;
        }
        persistOnce();
    }

    private void persistOnce() {
        once.save(onceFile);
    }

    private void updateOnceHint() {
        if (onceHint == null) {
            return;
        }
        String text = null;
        if (dateInvalid) {
            text = "日期格式請寫成 YYYY-MM-DD，例如 2026-12-31";
        } else if (!once.isEnabled()) {
            LocalDate date = SlotOnce.parseDate(dateField.getText());
            if (date != null && !date.atTime(once.hour(), once.minute()).isAfter(now())) {
                text = "這個單次日期時間已過，請改日期或時間後再勾選「啟用」";
            }
        }
        boolean visible = text != null;
        if (visible && !text.equals(onceHint.getText())) {
            onceHint.setText(text);
        }
        if (onceHint.isVisible() != visible) {
            onceHint.setVisible(visible);
            Container parent = onceHint.getParent();
            if (parent != null) {
                parent.revalidate();
                parent.repaint();
            }
        }
    }

    // ---------- 啟用與時間 ----------

    private void onOnceEnableChanged() {
        if (suppressUiSave || suppressOnceUi || oncePanel == null) {
            return;
        }
        readConfigFromUi();
        readOnceFromUi();
        boolean enable = oncePanel.enabledCheckBox.isSelected();
        if (enable && !isSharedSettingsReady()) {
            revertOnceEnable();
            showSharedSettingsRequiredMessage();
            return;
        }
        if (enable && !lockOnceTargetForEnable()) {
            revertOnceEnable();
            // 沒啟用成功：不要讓上一次的「[成功] 成功」留在卡片上，看起來像這次已經跑過
            if (clearStaleOnceStatus()) {
                refreshSlotCards();
            }
            return;
        }
        once.setEnabled(enable);
        persistOnce();
        syncOnceEditorsEnabled();
        CheckInTask task = ensureOnceTask();
        if (!enable) {
            if (task.getStatus() == TaskStatus.SCHEDULED || task.getStatus() == TaskStatus.CHECKING_IN) {
                schedulerService.cancelTask(ONCE_TASK_ID, "單次排程已停用");
                task.setResultMessage("單次排程已停用");
            }
            appendLog.accept("[停用] 【" + ONCE_TASK_NAME + "】已停用");
        } else {
            snapshotSharedSettingsToOnce(task);
            if (task.getStatus() == TaskStatus.CANCELLED) {
                task.setStatus(TaskStatus.PENDING);
                task.setResultMessage("");
            }
            scheduleOnce(true);
        }
        persistTasks();
        onSlotStateChanged.run();
        heartbeatService.sendHeartbeat(appendLog, null);
        refreshSlotCards();
    }

    private void revertOnceEnable() {
        suppressOnceUi = true;
        try {
            oncePanel.enabledCheckBox.setSelected(false);
        } finally {
            suppressOnceUi = false;
        }
        syncOnceEditorsEnabled();
        updateOnceHint();
    }

    private void onOnceTimingChanged() {
        if (suppressUiSave || suppressOnceUi || oncePanel == null) {
            return;
        }
        int beforeHour = once.hour();
        int beforeMinute = once.minute();
        boolean beforeRandom = once.isUseRandomOffset();
        readOnceFromUi();
        syncOnceDefaultDate();
        persistOnce();
        if (beforeHour != once.hour() || beforeMinute != once.minute() || beforeRandom != once.isUseRandomOffset()) {
            clearStaleOnceStatus();
        }
        updateOnceHint();
        refreshSlotCards();
    }

    /** 勾選「啟用」時鎖定單次日期；日期格式錯或已過就不啟用，只在卡片上提示，不彈窗。 */
    private boolean lockOnceTargetForEnable() {
        LocalDate parsed = SlotOnce.parseDate(dateField.getText());
        if (parsed == null) {
            dateInvalid = true;
            updateOnceHint();
            appendLog.accept("[定時] 單次日期格式不正確，未啟用（請寫成 YYYY-MM-DD）");
            return false;
        }
        if (!parsed.atTime(once.hour(), once.minute()).isAfter(now())) {
            updateOnceHint();
            appendLog.accept("[定時] 單次日期時間已過，未啟用");
            return false;
        }
        dateInvalid = false;
        if (!parsed.equals(once.date())) {
            once.setDate(parsed);
        }
        persistOnce();
        return true;
    }

    private void snapshotSharedSettingsToOnce(CheckInTask task) {
        SlotScheduleHelper.applySharedSettings(task, config);
        once.setLocked(task.getTargetUrl(), task.getButtonId(), task.getBrowserType());
        persistOnce();
        appendLog.accept(String.format("[鎖定] 【%s】已鎖定網址：%s，ID：%s",
                ONCE_TASK_NAME, task.getTargetUrl(), task.getButtonId()));
    }

    // ---------- 任務 ----------

    private CheckInTask ensureOnceTask() {
        CheckInTask task = schedulerService.getTask(ONCE_TASK_ID);
        if (task == null) {
            task = onceTask != null ? onceTask : new CheckInTask();
            task.setId(ONCE_TASK_ID);
            if (task.getName() == null || task.getName().isBlank()) {
                task.setName(ONCE_TASK_NAME);
            }
            schedulerService.addTaskRecord(task);
        }
        onceTask = task;
        return task;
    }

    /** 啟動時從 tasks.json 找回上次的單次排程任務（保留結果與已排定的觸發時間）。 */
    private void restoreOnceTask(List<CheckInTask> loaded) {
        migrateLegacyOnce();
        CheckInTask found = null;
        for (CheckInTask task : loaded) {
            if (isOnceTask(task)) {
                found = task;
                break;
            }
        }
        if (found == null) {
            found = new CheckInTask();
            found.setId(ONCE_TASK_ID);
            found.setName(ONCE_TASK_NAME);
            restoreOnceLastResult(found);
        }
        if (found.getName() == null || found.getName().isBlank()) {
            found.setName(ONCE_TASK_NAME);
        }
        if (!once.lockedUrl().isBlank() || !once.lockedButtonId().isBlank()) {
            found.setTargetUrl(once.lockedUrl());
            found.setButtonId(once.lockedButtonId());
            if (!once.lockedBrowser().isBlank()) {
                found.setBrowserType(once.lockedBrowser());
            }
        }
        onceTask = found;
        schedulerService.addTaskRecord(found);
    }

    /** tasks.json 沒有單次任務時，用 schedule-once.json 記住的上次結果補回來。 */
    private void restoreOnceLastResult(CheckInTask task) {
        String status = once.lastStatus();
        if (status == null || status.isBlank()) {
            return;
        }
        try {
            TaskStatus s = TaskStatus.valueOf(status);
            task.setStatus(s);
            task.setResultMessage(once.lastMessage());
            task.rememberLastResult();
        } catch (IllegalArgumentException ignored) {
            // 壞值就當作沒有上次結果
        }
    }

    /** 啟動時排單次排程：啟用中但原定時間已過就標過期並停用，不補執行。 */
    private void restoreOnceSchedule() {
        CheckInTask task = ensureOnceTask();
        if (!once.isEnabled()) {
            if (task.getStatus() == TaskStatus.SCHEDULED || task.getStatus() == TaskStatus.CHECKING_IN) {
                schedulerService.stopTimer(ONCE_TASK_ID);
                task.setStatus(TaskStatus.PENDING);
            }
            normalizeDisabledOnce(task, true);
            return;
        }
        LocalDateTime nowTime = now();
        LocalDateTime trigger = onceEffectiveTrigger(task, nowTime);
        if (SlotScheduleHelper.isExpiredOnRestart(task) || SlotOnce.isLate(trigger, nowTime)
                || (task.getStatus() != TaskStatus.SCHEDULED && !trigger.isAfter(nowTime))) {
            expireOnce(trigger);
            return;
        }
        if (!isSharedSettingsReady() && (task.getTargetUrl() == null || task.getTargetUrl().isBlank())) {
            once.setEnabled(false);
            persistOnce();
            applyOnceToUi();
            appendLog.accept("[警告] 【" + ONCE_TASK_NAME + "】目標網址或 ID 未設定，已取消「啟用」");
            return;
        }
        if (scheduleOnce(false)) {
            appendLog.accept("[成功] 已設定單次排程");
            if (task.getStatus() == TaskStatus.SCHEDULED) {
                appendLog.accept(String.format("[定時] 【%s】下次觸發：%s", ONCE_TASK_NAME, task.getFormattedActualTime()));
            }
        }
    }

    /** 單次目前生效的觸發時間：已排程就用實際觸發（含隨機偏移），否則用原定日期時間。 */
    private LocalDateTime onceEffectiveTrigger(CheckInTask task, LocalDateTime nowTime) {
        if (task != null && task.getStatus() == TaskStatus.SCHEDULED && task.hasComputedSchedule()) {
            return task.getActualTriggerTime();
        }
        if (task != null && SlotScheduleHelper.isExpiredOnRestart(task) && task.getActualTriggerTime() != null) {
            return task.getActualTriggerTime();
        }
        return once.target(once.hour(), once.minute(), nowTime);
    }

    private boolean scheduleOnce(boolean logChanges) {
        CheckInTask task = ensureOnceTask();
        LocalDateTime nowTime = now();
        LocalDateTime target = once.target(once.hour(), once.minute(), nowTime);
        LocalDateTime persisted = task.getActualTriggerTime();
        boolean preserve = task.getStatus() == TaskStatus.SCHEDULED && task.hasComputedSchedule()
                && persisted.isAfter(nowTime)
                && SlotScheduleHelper.isTriggerValidForSlot(persisted, target, once.isUseRandomOffset());
        if (!preserve && !target.isAfter(nowTime)) {
            expireOnce(target);
            return false;
        }
        schedulerService.stopTimer(ONCE_TASK_ID);
        task.setTargetTime(target);
        task.setUseRandomOffset(once.isUseRandomOffset());
        if (preserve) {
            task.setRandomOffsetSeconds(SlotScheduleHelper.offsetSeconds(target, persisted));
        } else {
            task.setActualTriggerTime(null);
            task.setRandomOffsetSeconds(0);
        }
        task.setResultMessage("");
        task.setStatus(TaskStatus.PENDING);
        if (!preserve) {
            int offset = 0;
            if (once.isUseRandomOffset()) {
                long max = SlotScheduleHelper.RANDOM_OFFSET_MAX_SECONDS;
                // 隨機提前也不能讓實際觸發落到「現在」之前
                long min = Math.max(-max, java.time.Duration.between(target, nowTime.plusSeconds(5)).getSeconds());
                offset = (int) java.util.concurrent.ThreadLocalRandom.current().nextLong(min, max + 1);
            }
            task.setRandomOffsetSeconds(offset);
            task.setActualTriggerTime(target.plusSeconds(offset));
        }
        boolean ok = schedulerService.scheduleTask(
                task,
                t -> SwingUtilities.invokeLater(onSlotStateChanged),
                logChanges ? appendLog : null,
                this::executeCheckInForTask,
                null);
        onSlotStateChanged.run();
        return ok;
    }

    /**
     * 單次排程停用時，使用者改了日期、時分或隨機，或勾選「啟用」因日期格式錯／時間已過而被退回：
     * 若卡片還停在上一次的成功／失敗／取消，就清回「[待命] 待命中」並清掉舊結果，
     * 避免看起來像這次一啟用就成功。使用者還沒改設定前（含重啟後）仍保留上次結果。
     *
     * @return 有清掉任何舊狀態或舊結果時回傳 true
     */
    private boolean clearStaleOnceStatus() {
        if (once.isEnabled()) {
            return false;
        }
        boolean cleared = false;
        CheckInTask task = schedulerService.getTask(ONCE_TASK_ID);
        if (task == null) {
            task = onceTask;
        }
        if (task != null) {
            TaskStatus status = task.getStatus();
            boolean terminal = status == TaskStatus.SUCCESS || status == TaskStatus.FAILED
                    || status == TaskStatus.CANCELLED;
            boolean staleLast = task.getLastResultStatus() != null || !task.getLastResultMessage().isBlank();
            if (terminal || staleLast) {
                if (terminal) {
                    task.setStatus(TaskStatus.PENDING);
                }
                task.setResultMessage("");
                // 結果欄在當次訊息空白時會退回顯示上次結果，所以一併清掉
                task.setLastResultStatus(null);
                task.setLastResultMessage("");
                cleared = true;
            }
            if (task.getStatus() == TaskStatus.PENDING || task.getStatus() == null) {
                // 尚未重新啟用：清掉上一次排程的時間，新選的設定只留在 schedule-once.json，
                // 勾選「啟用」時才由 scheduleOnce 寫入並排程。
                if (task.getTargetTime() != null || task.hasComputedSchedule()) {
                    clearOnceTaskTime(task);
                    cleared = true;
                }
                if (DISABLED_PAST_MESSAGE.equals(task.getResultMessage())) {
                    task.setResultMessage("");
                    cleared = true;
                }
            }
        }
        if (notBlank(once.lastStatus()) || notBlank(once.lastMessage()) || notBlank(once.lastTrigger())) {
            once.setLast("", "", "");
            persistOnce();
            cleared = true;
        }
        if (cleared) {
            persistTasks();
            heartbeatService.sendHeartbeat(appendLog, null);
        }
        return cleared;
    }

    /** 每日排程停用、且仍是待命：時間已過就說明未啟用。 */
    private boolean normalizeDisabledDaily(CheckInTask task, SlotSettings slot) {
        if (task == null || slot == null || slot.enabled || task.getStatus() != TaskStatus.PENDING) {
            return false;
        }
        LocalDateTime planned = task.getActualTriggerTime();
        String current = task.getResultMessage() == null ? "" : task.getResultMessage();
        if (planned != null && !planned.isAfter(now()) && current.isEmpty()) {
            task.setResultMessage(DISABLED_PAST_MESSAGE);
            return true;
        }
        return false;
    }

    private static void clearOnceTaskTime(CheckInTask task) {
        task.setTargetTime(null);
        task.setActualTriggerTime(null);
        task.setRandomOffsetSeconds(0);
    }

    /**
     * 單次排程未啟用時同步網頁看到的說明。只使用既有狀態：
     * 停用中的 PENDING 說明為「未啟用」；舊版留下的過期紀錄改成「已錯過，未執行」。
     */
    private boolean normalizeDisabledOnce(CheckInTask task, boolean startup) {
        if (task == null || once.isEnabled()) {
            return false;
        }
        boolean changed = false;
        if (task.getStatus() == TaskStatus.CANCELLED && LEGACY_ONCE_EXPIRED_MESSAGE.equals(task.getResultMessage())) {
            task.setStatus(TaskStatus.CANCELLED);
            task.setResultMessage(ONCE_EXPIRED_MESSAGE);
            changed = true;
        }
        if (LEGACY_ONCE_EXPIRED_MESSAGE.equals(once.lastMessage())) {
            once.setLast(once.lastStatus(), ONCE_EXPIRED_MESSAGE, once.lastTrigger());
            changed = true;
        }
        if (task.getStatus() != TaskStatus.PENDING) {
            return changed;
        }
        LocalDateTime target = task.getTargetTime();
        if (startup && target != null && once.date() != null) {
            LocalDateTime selected = once.date().atTime(once.hour(), once.minute());
            // 舊版清除結果後仍留著上次時間；與目前選的設定不同，代表只是尚未啟用的草稿
            if (!target.equals(selected)) {
                clearOnceTaskTime(task);
                changed = true;
            }
        }
        LocalDateTime planned = task.getActualTriggerTime();
        if (planned == null) {
            if (DISABLED_PAST_MESSAGE.equals(task.getResultMessage())) {
                task.setResultMessage("");
                changed = true;
            }
            return changed;
        }
        String wanted = !planned.isAfter(now()) ? DISABLED_PAST_MESSAGE : "";
        String current = task.getResultMessage() == null ? "" : task.getResultMessage();
        // 剛在畫面上清除結果時可保留空白說明；時間已過或啟動還原時一定要說明未啟用。
        if (!current.equals(wanted)
                && (current.isEmpty() || current.equals(DISABLED_PAST_MESSAGE))) {
            task.setResultMessage(wanted);
            changed = true;
        }
        return changed;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private void rememberOnceResult(CheckInTask task) {
        once.setLast(task.getStatus() == null ? "" : task.getStatus().name(),
                task.getResultMessage(), task.getFormattedActualTime());
        persistOnce();
    }

    /** 單次錯過了：標「單次已過期」、只取消單次排程的「啟用」，不執行；每日排程不受影響。 */
    private void expireOnce(LocalDateTime missed) {
        once.setEnabled(false);
        CheckInTask task = ensureOnceTask();
        schedulerService.cancelTask(ONCE_TASK_ID, ONCE_EXPIRED_MESSAGE);
        task.setStatus(TaskStatus.CANCELLED);
        task.setResultMessage(ONCE_EXPIRED_MESSAGE);
        rememberOnceResult(task);
        setOnceEnabledProgrammatically(false);
        persistTasks();
        appendLog.accept(String.format("[定時] 【%s】單次排程已過期（原定 %s），未執行，已取消單次排程的「啟用」",
                ONCE_TASK_NAME, missed == null ? "未知時間" : missed.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))));
        onSlotStateChanged.run();
    }

    /** 程式變更單次排程「啟用」時不觸發事件。 */
    private void setOnceEnabledProgrammatically(boolean enabled) {
        once.setEnabled(enabled);
        persistOnce();
        if (oncePanel == null) {
            return;
        }
        suppressOnceUi = true;
        try {
            oncePanel.enabledCheckBox.setSelected(enabled);
        } finally {
            suppressOnceUi = false;
        }
        syncOnceEditorsEnabled();
    }

    /** 每秒刷新時檢查：單次啟用中卻已錯過（電腦休眠、排程沒跑成）就過期處理。 */
    private boolean expireOnceIfMissed() {
        CheckInTask task = schedulerService.getTask(ONCE_TASK_ID);
        if (!once.isEnabled() || task == null || task.getStatus() == TaskStatus.CHECKING_IN) {
            return false;
        }
        LocalDateTime nowTime = now();
        LocalDateTime trigger;
        boolean missed;
        if (task.getStatus() == TaskStatus.SCHEDULED && task.hasComputedSchedule()) {
            trigger = task.getActualTriggerTime();
            missed = SlotOnce.isLate(trigger, nowTime);
        } else {
            trigger = once.target(once.hour(), once.minute(), nowTime);
            missed = !trigger.isAfter(nowTime);
        }
        if (!missed) {
            return false;
        }
        expireOnce(trigger);
        return true;
    }

    /** 排程計時器醒來時已經晚太多（例如電腦休眠或排隊太久）：不補執行，標過期並取消單次的「啟用」。 */
    private void skipLateOnce(CheckInTask task, Runnable onComplete) {
        LocalDateTime missed = task.getActualTriggerTime();
        task.setStatus(TaskStatus.CANCELLED);
        task.setResultMessage(ONCE_EXPIRED_MESSAGE);
        once.setEnabled(false);
        rememberOnceResult(task);
        appendLog.accept(String.format("[定時] 【%s】單次排程已過期（原定 %s），醒來時已超過時限，未執行，已取消單次排程的「啟用」",
                ONCE_TASK_NAME,
                missed == null ? "未知時間" : missed.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))));
        if (onComplete != null) {
            onComplete.run();
        }
        onEdt(() -> {
            setOnceEnabledProgrammatically(false);
            persistTasks();
            refreshSlotCards();
            onSlotStateChanged.run();
        });
        heartbeatService.sendHeartbeat(appendLog, null);
    }

    /** 單次跑完（成功或失敗都算跑過）：結果欄標「單次已完成」並自動取消單次的「啟用」；每日排程照常。 */
    private void completeOnce(CheckInTask task) {
        once.setEnabled(false);
        boolean ok = task.getStatus() == TaskStatus.SUCCESS;
        String raw = task.getResultMessage() == null ? "" : task.getResultMessage();
        task.setResultMessage((ok ? "單次已完成" : "單次已執行（失敗）") + (raw.isBlank() ? "" : "｜" + raw));
        task.rememberLastResult();
        rememberOnceResult(task);
        appendLog.accept(String.format("[定時] 【%s】單次工作%s，已自動取消單次排程的「啟用」，每日排程不受影響",
                ONCE_TASK_NAME, ok ? "已完成" : "已執行但失敗"));
        onEdt(() -> setOnceEnabledProgrammatically(false));
    }

    /** 每秒刷新：單次排程卡片的狀態、倒數、預計觸發、結果與鎖定設定。 */
    private void refreshOnceCard() {
        if (oncePanel == null) {
            return;
        }
        OnceSchedulePanel p = oncePanel;
        CheckInTask task = schedulerService.getTask(ONCE_TASK_ID);
        if (expireOnceIfMissed()) {
            task = schedulerService.getTask(ONCE_TASK_ID);
        } else if (!once.isEnabled() && task != null && normalizeDisabledOnce(task, false)) {
            persistTasks();
            heartbeatService.sendHeartbeat(appendLog, null);
        }
        if (!once.isEnabled() && !once.isDateManual() && !dateInvalid && !dateField.isFocusOwner()) {
            setOnceAutoDate(SlotOnce.defaultDate(once.hour(), once.minute(), now()));
        }
        updateOnceHint();
        if (task == null) {
            setWrappedMetricLabel(p.statusLabel, once.isEnabled() ? null : TaskStatus.PENDING.getBadge());
            setWrappedMetricLabel(p.countdownLabel, null);
            setWrappedMetricLabel(p.triggerLabel, null);
            setWrappedMetricLabel(p.resultLabel, null);
            setWrappedMetricLabel(p.lockedSettingsLabel, null);
            return;
        }
        setWrappedMetricLabel(p.statusLabel, task.getStatus() == null ? null : task.getStatus().getBadge());
        setWrappedMetricLabel(p.countdownLabel, task.getCountdownLabel());
        if (task.getStatus() == TaskStatus.SCHEDULED && task.hasComputedSchedule()) {
            String offset = task.isUseRandomOffset()
                    ? String.format(" (%s%ds)", task.getRandomOffsetSeconds() >= 0 ? "+" : "", task.getRandomOffsetSeconds())
                    : " (精準)";
            setWrappedMetricLabel(p.triggerLabel, task.getFormattedActualTime() + offset);
        } else {
            LocalDateTime target = once.target(once.hour(), once.minute(), now());
            setWrappedMetricLabel(p.triggerLabel, !once.isEnabled() && target.isAfter(now())
                    ? target.format(FMT) + " (單次)" : null);
        }
        setWrappedMetricLabel(p.resultLabel, WorkSlot.screenText(task.getDisplayResultMessage()));
        if (!once.isEnabled()) {
            p.lockedSettingsLabel.setText("—");
            p.lockedSettingsLabel.setToolTipText("未啟用；下次勾選「啟用」時會鎖定上方共用設定");
        } else {
            String url = nullToDash(task.getTargetUrl());
            String selector = nullToDash(task.getButtonId());
            if ("—".equals(url) && "—".equals(selector)) {
                setWrappedMetricLabel(p.lockedSettingsLabel, null);
            } else {
                String summary = formatLockedSummary(url, selector);
                setMetricLabelWithTooltip(p.lockedSettingsLabel, summary, "網址：" + url + "\nID：" + selector
                        + "\n瀏覽器：" + nullToDash(task.getBrowserType()));
            }
        }
    }

    /** 網頁後台取消單次排程任務：只停用單次排程。 */
    private void disableOnceFromRemote(String reason) {
        CheckInTask task = ensureOnceTask();
        String prev = task.getStatus() != null ? task.getStatus().getDisplayName() : "未知";
        boolean timerStopped = schedulerService.cancelTask(ONCE_TASK_ID, reason);
        setOnceEnabledProgrammatically(false);
        appendLog.accept(String.format("[取消] 【遠端指令】取消【%s】(%s)，取消前狀態：%s，計時器：%s，已取消單次排程的「啟用」",
                ONCE_TASK_NAME, ONCE_TASK_ID, prev, timerStopped ? "已停止" : "當時沒有在跑"));
    }

    private String slotLabel(WorkSlot.Kind kind) {
        CheckInTask task = schedulerService.getTask(kind.id);
        return WorkSlot.normalizeName(kind, task == null ? null : task.getName());
    }

    private static final int METRIC_LABEL_MAX_CHARS = 36;
    private static final int LOCKED_SUMMARY_MAX_CHARS = 56;

    private void refreshLockedSettingsLabel(PanelFactory.SlotCardRefs refs, CheckInTask task, SlotSettings slot) {
        if (!slot.enabled) {
            refs.lockedSettingsLabel.setText("—");
            refs.lockedSettingsLabel.setToolTipText("未啟用；下次勾選「啟用」時會鎖定上方共用設定");
            return;
        }
        String url = nullToDash(task.getTargetUrl());
        String selector = nullToDash(task.getButtonId());
        if ("—".equals(url) && "—".equals(selector)) {
            setWrappedMetricLabel(refs.lockedSettingsLabel, null);
            return;
        }
        String summary = formatLockedSummary(url, selector);
        setMetricLabelWithTooltip(refs.lockedSettingsLabel, summary, buildLockedSettingsTooltip(task));
    }

    private static String formatLockedSummary(String url, String selector) {
        if ("—".equals(selector)) {
            return truncateForDisplay(url, LOCKED_SUMMARY_MAX_CHARS);
        }
        if ("—".equals(url)) {
            return selector;
        }
        String suffix = "｜" + selector;
        if (url.length() + suffix.length() <= LOCKED_SUMMARY_MAX_CHARS) {
            return url + suffix;
        }
        int urlBudget = LOCKED_SUMMARY_MAX_CHARS - suffix.length() - 1;
        if (urlBudget < 6) {
            return truncateForDisplay(selector, LOCKED_SUMMARY_MAX_CHARS);
        }
        return url.substring(0, urlBudget) + "…" + suffix;
    }

    private String buildLockedSettingsTooltip(CheckInTask task) {
        String url = nullToDash(task.getTargetUrl());
        String selector = nullToDash(task.getButtonId());
        String browser = nullToDash(task.getBrowserType());
        String draftUrl = config.targetUrl;
        String draftSelector = config.buttonId;
        StringBuilder tooltip = new StringBuilder();
        tooltip.append("網址：").append(url)
                .append("\nID：").append(selector)
                .append("\n瀏覽器：").append(browser);
        boolean draftDiffers = (draftUrl != null && !draftUrl.isBlank() && !draftUrl.equals(task.getTargetUrl()))
                || (draftSelector != null && !draftSelector.isBlank() && !draftSelector.equals(task.getButtonId()));
        if (draftDiffers) {
            tooltip.append("\n\n上方欄位目前：").append(nullToDash(draftUrl))
                    .append("｜").append(nullToDash(draftSelector))
                    .append("\n（與鎖定值不同，需取消啟用後再啟用才會更新）");
        } else {
            tooltip.append("\n\n啟用時鎖定，改上方共用欄位不影響此槽位");
        }
        return tooltip.toString();
    }

    private static String truncateForDisplay(String text, int maxChars) {
        if (text == null || text.isBlank()) {
            return "—";
        }
        if (text.length() <= maxChars) {
            return text;
        }
        return text.substring(0, maxChars - 1) + "…";
    }

    private void setMetricLabelWithTooltip(JLabel label, String displayText, String tooltip) {
        label.setText(displayText);
        label.setToolTipText(tooltip);
    }

    private static String nullToDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private void setWrappedMetricLabel(JLabel label, String text) {
        if (text == null || text.isBlank()) {
            label.setText("—");
            label.setToolTipText(null);
            return;
        }
        if (text.length() > METRIC_LABEL_MAX_CHARS) {
            label.setText(text.substring(0, METRIC_LABEL_MAX_CHARS - 1) + "…");
        } else {
            label.setText(text);
        }
        label.setToolTipText(text);
    }

    private void applySlotToUi(PanelFactory.SlotCardRefs refs, SlotSettings slot) {
        refs.enabledCheckBox.setSelected(slot.enabled);
        refs.hourCombo.setSelectedIndex(clamp(slot.hour, 0, 23));
        refs.minuteCombo.setSelectedIndex(clamp(slot.minute, 0, 59));
        refs.randomOffsetCheckBox.setSelected(slot.useRandomOffset);
        syncSlotEditorsEnabled(refs);
    }

    private void readSlotFromUi(PanelFactory.SlotCardRefs refs, SlotSettings slot) {
        slot.enabled = refs.enabledCheckBox.isSelected();
        slot.hour = refs.hourCombo.getSelectedIndex();
        slot.minute = refs.minuteCombo.getSelectedIndex();
        slot.useRandomOffset = refs.randomOffsetCheckBox.isSelected();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
