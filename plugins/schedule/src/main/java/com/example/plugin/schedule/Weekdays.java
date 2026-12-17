package com.example.plugin.schedule;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * #1929 每日排程要在星期幾執行。外掛自己存在主程式設定檔旁的 {@value #FILE_NAME}，
 * 不動主程式的設定格式；檔案不存在、壞掉或沒有紀錄時，預設週一到週五（與舊版固定跳過週末相同）。
 */
final class Weekdays {

    static final String FILE_NAME = "schedule-weekdays.json";
    static final String[] LABELS = {"一", "二", "三", "四", "五", "六", "日"};
    /** 預設：週一到週五。 */
    static final int DEFAULT_MASK = 0b0011111;
    static final int ALL_MASK = 0b1111111;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final class Disk {
        List<Integer> weekdays;
    }

    private int mask = DEFAULT_MASK;

    int mask() {
        return mask;
    }

    void setMask(int mask) {
        this.mask = mask & ALL_MASK;
    }

    boolean isSelected(DayOfWeek day) {
        return day != null && (mask & bit(day)) != 0;
    }

    void setSelected(DayOfWeek day, boolean selected) {
        if (day == null) {
            return;
        }
        mask = selected ? (mask | bit(day)) : (mask & ~bit(day));
        mask &= ALL_MASK;
    }

    boolean noneSelected() {
        return (mask & ALL_MASK) == 0;
    }

    /** 這一天的星期沒有勾選。 */
    boolean blocks(LocalDate date) {
        return date != null && !isSelected(date.getDayOfWeek());
    }

    private static int bit(DayOfWeek day) {
        return 1 << (day.getValue() - 1);
    }

    static Weekdays load(Path file) {
        Weekdays result = new Weekdays();
        if (file == null || !Files.isRegularFile(file)) {
            return result;
        }
        try {
            Disk disk = GSON.fromJson(Files.readString(file), Disk.class);
            if (disk == null || disk.weekdays == null) {
                return result;
            }
            int mask = 0;
            for (Integer day : disk.weekdays) {
                if (day != null && day >= 1 && day <= 7) {
                    mask |= 1 << (day - 1);
                }
            }
            result.mask = mask;
        } catch (IOException | RuntimeException e) {
            return new Weekdays();
        }
        return result;
    }

    /** 原子寫入；失敗回傳 false（只影響下次開啟時的勾選，不影響目前排程）。 */
    boolean save(Path file) {
        if (file == null) {
            return false;
        }
        Disk disk = new Disk();
        disk.weekdays = new ArrayList<>();
        for (int day = 1; day <= 7; day++) {
            if ((mask & (1 << (day - 1))) != 0) {
                disk.weekdays.add(day);
            }
        }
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
