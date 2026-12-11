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
 * #1717 定時槽位的「每日／單次」模式與單次日期。
 *
 * <p>主程式的槽位設定（{@code SlotSettings}）沒有這些欄位，外掛自己存在主程式設定檔旁的
 * {@value #FILE_NAME}。檔案不存在、讀不出來或沒有 mode 欄位時一律當成「每日」，舊設定完全相容。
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
    }

    private boolean once;
    private LocalDate date;
    private boolean dateManual;

    boolean isOnce() {
        return once;
    }

    void setOnce(boolean once) {
        this.once = once;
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
            result.once = MODE_ONCE.equals(disk.mode);
            result.date = parseDate(disk.date);
            result.dateManual = disk.dateManual && result.date != null;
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
        disk.mode = once ? MODE_ONCE : MODE_DAILY;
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
