package com.example.plugin.schedule;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;

/**
 * #1924 獨立的「單次排程」設定（啟用、時、分、±5 分隨機、日期）。
 *
 * <p>主程式的槽位設定（{@code SlotSettings}）只放每日排程，單次排程由外掛自己存在主程式設定檔旁的
 * {@value #FILE_NAME}。#1717～1.2.x 的舊檔只有 {@code mode}／{@code date}／{@code dateManual}：
 * 舊檔 mode 為 once 時記成「待轉移」，由控制器把當時共用槽位的啟用、時、分、隨機搬到單次排程，
 * 並把每日排程停用（舊版兩者互斥，原本跑的是單次）。
 */
final class SlotOnce {

    static final String FILE_NAME = "schedule-once.json";
    static final String MODE_DAILY = "daily";
    static final String MODE_ONCE = "once";

    /** 單次到點後超過這麼久才醒來（例如電腦休眠）就視為過期，不補執行。 */
    static final Duration LATE_GRACE = Duration.ofMinutes(2);

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** 磁碟格式。欄位刻意用字串，缺欄位／壞值都能退回預設。 */
    private static final class Disk {
        String mode;
        String date;
        boolean dateManual;
        // #1924 之後的新欄位；舊檔沒有 enabled，用 Boolean 分辨新舊格式
        Boolean enabled;
        Integer hour;
        Integer minute;
        Boolean useRandomOffset;
        String lastStatus;
        String lastMessage;
        String lastTrigger;
        String lockedUrl;
        String lockedButtonId;
        String lockedBrowser;
    }

    private boolean legacyOnce;
    private boolean legacyPending;
    private boolean enabled;
    private int hour = 18;
    private int minute = 0;
    private boolean useRandomOffset = true;
    private String lastStatus = "";
    private String lastMessage = "";
    private String lastTrigger = "";
    private String lockedUrl = "";
    private String lockedButtonId = "";
    private String lockedBrowser = "";
    private LocalDate date;
    private boolean dateManual;

    /** 舊格式相容：舊檔的 mode 是否為 once。 */
    boolean isOnce() {
        return legacyOnce;
    }

    /** 舊格式檔、而且 mode 是 once、還沒轉移到獨立單次排程。 */
    boolean isLegacyPending() {
        return legacyPending;
    }

    void clearLegacyPending() {
        legacyPending = false;
    }

    boolean isEnabled() {
        return enabled;
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    int hour() {
        return hour;
    }

    int minute() {
        return minute;
    }

    void setTime(int hour, int minute) {
        this.hour = Math.max(0, Math.min(23, hour));
        this.minute = Math.max(0, Math.min(59, minute));
    }

    boolean isUseRandomOffset() {
        return useRandomOffset;
    }

    void setUseRandomOffset(boolean useRandomOffset) {
        this.useRandomOffset = useRandomOffset;
    }

    String lastStatus() {
        return lastStatus;
    }

    String lastMessage() {
        return lastMessage;
    }

    String lastTrigger() {
        return lastTrigger;
    }

    void setLast(String status, String message, String trigger) {
        lastStatus = status == null ? "" : status;
        lastMessage = message == null ? "" : message;
        lastTrigger = trigger == null ? "" : trigger;
    }

    String lockedUrl() {
        return lockedUrl;
    }

    String lockedButtonId() {
        return lockedButtonId;
    }

    String lockedBrowser() {
        return lockedBrowser;
    }

    void setLocked(String url, String buttonId, String browser) {
        lockedUrl = url == null ? "" : url;
        lockedButtonId = buttonId == null ? "" : buttonId;
        lockedBrowser = browser == null ? "" : browser;
    }

    void setOnce(boolean once) {
        this.legacyOnce = once;
    }

    /** 使用者選的單次日期；還沒選過為 null。 */
    LocalDate date() {
        return date;
    }

    void setDate(LocalDate date) {
        this.date = date;
    }

    /** 日期是不是使用者自己改過；沒改過時，時分變動會讓日期跟著「今天／明天」預設走。 */
    boolean isDateManual() {
        return dateManual;
    }

    void setDateManual(boolean dateManual) {
        this.dateManual = dateManual;
    }

    /** 單次的原定日期時間；日期還沒選過就用預設日期。 */
    LocalDateTime target(int hour, int minute, LocalDateTime now) {
        LocalDate day = date != null ? date : defaultDate(hour, minute, now);
        return day.atTime(hour, minute, 0);
    }

    /** 預設日期：今天；若今天這個時分已經過了就是明天。 */
    static LocalDate defaultDate(int hour, int minute, LocalDateTime now) {
        LocalDateTime today = now.toLocalDate().atTime(hour, minute, 0);
        return today.isAfter(now) ? now.toLocalDate() : now.toLocalDate().plusDays(1);
    }

    /** 觸發時間已經過了（含剛好現在）而且超過寬限，就算過期；醒來太晚不補跑。 */
    static boolean isLate(LocalDateTime trigger, LocalDateTime now) {
        return trigger != null && now != null && now.isAfter(trigger.plus(LATE_GRACE));
    }

    /** 嚴格 yyyy-MM-dd；空白、格式錯誤、不存在的日期回傳 null。 */
    static LocalDate parseDate(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.length() != 10) {
            return null;
        }
        try {
            return LocalDate.parse(trimmed);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static SlotOnce load(Path file) {
        SlotOnce result = new SlotOnce();
        if (file == null || !Files.isRegularFile(file)) {
            return result;
        }
        try {
            Disk disk = GSON.fromJson(Files.readString(file), Disk.class);
            if (disk == null) {
                return result;
            }
            result.legacyOnce = MODE_ONCE.equals(disk.mode);
            result.date = parseDate(disk.date);
            result.dateManual = disk.dateManual && result.date != null;
            if (disk.enabled == null) {
                // 舊格式：mode once 的要等控制器拿到共用槽位設定後再轉移
                result.legacyPending = result.legacyOnce;
            } else {
                result.enabled = disk.enabled;
                if (disk.hour != null) {
                    result.hour = Math.max(0, Math.min(23, disk.hour));
                }
                if (disk.minute != null) {
                    result.minute = Math.max(0, Math.min(59, disk.minute));
                }
                if (disk.useRandomOffset != null) {
                    result.useRandomOffset = disk.useRandomOffset;
                }
                result.setLast(disk.lastStatus, disk.lastMessage, disk.lastTrigger);
                result.setLocked(disk.lockedUrl, disk.lockedButtonId, disk.lockedBrowser);
            }
        } catch (IOException | RuntimeException e) {
            return new SlotOnce();
        }
        return result;
    }

    /** 原子寫入；失敗回傳 false（不影響排程本身，只是重開後會回到每日）。 */
    boolean save(Path file) {
        if (file == null) {
            return false;
        }
        Disk disk = new Disk();
        // 舊版外掛讀這個檔時：單次排程啟用中就當成舊的「單次」模式
        disk.mode = enabled ? MODE_ONCE : MODE_DAILY;
        disk.enabled = enabled;
        disk.hour = hour;
        disk.minute = minute;
        disk.useRandomOffset = useRandomOffset;
        disk.lastStatus = lastStatus;
        disk.lastMessage = lastMessage;
        disk.lastTrigger = lastTrigger;
        disk.lockedUrl = lockedUrl;
        disk.lockedButtonId = lockedButtonId;
        disk.lockedBrowser = lockedBrowser;
        disk.date = date == null ? "" : date.toString();
        disk.dateManual = dateManual;
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(disk));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
