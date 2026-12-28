package com.example.plugin.schedule;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 台灣國定假日（內建資料，離線可用）。
 * <p>
 * 來源：行政院人事行政總處「政府行政機關辦公日曆表」
 * 115 年（2026）與 116 年（2027）CSV（政府資料開放平臺資料集 14718）。
 * 只收錄落在星期一至星期五、且有備註的放假日（放假之紀念日及節日、補假），
 * 一般的星期六、星期日不列入，避免清單被週末塞滿。
 */
public final class TaiwanNationalHolidays {

    /** 日期 → 假日名稱，依日期排序。 */
    private static final Map<LocalDate, String> HOLIDAYS = build();

    private TaiwanNationalHolidays() {
    }

    private static Map<LocalDate, String> build() {
        String[][] rows = {
                // 115 年（2026）
                {"2026-01-01", "開國紀念日"},
                {"2026-02-16", "農曆除夕"},
                {"2026-02-17", "春節"},
                {"2026-02-18", "春節"},
                {"2026-02-19", "春節"},
                {"2026-02-20", "春節補假"},
                {"2026-02-27", "和平紀念日補假"},
                {"2026-04-03", "兒童節補假"},
                {"2026-04-06", "清明節補假"},
                {"2026-05-01", "勞動節"},
                {"2026-06-19", "端午節"},
                {"2026-09-25", "中秋節"},
                {"2026-09-28", "孔子誕辰紀念日/教師節"},
                {"2026-10-09", "國慶日補假"},
                {"2026-10-26", "臺灣光復暨金門古寧頭大捷紀念日補假"},
                {"2026-12-25", "行憲紀念日"},
                // 116 年（2027）
                {"2027-01-01", "開國紀念日"},
                {"2027-02-04", "小年夜"},
                {"2027-02-05", "農曆除夕"},
                {"2027-02-08", "春節"},
                {"2027-02-09", "春節補假"},
                {"2027-02-10", "春節補假"},
                {"2027-03-01", "和平紀念日補假"},
                {"2027-04-05", "清明節"},
                {"2027-04-06", "兒童節補假"},
                {"2027-04-30", "勞動節補假"},
                {"2027-06-09", "端午節"},
                {"2027-09-15", "中秋節"},
                {"2027-09-28", "孔子誕辰紀念日/教師節"},
                {"2027-10-11", "國慶日補假"},
                {"2027-10-25", "臺灣光復暨金門古寧頭大捷紀念日"},
                {"2027-12-24", "行憲紀念日補假"},
                {"2027-12-31", "開國紀念日補假"},
        };
        Map<LocalDate, String> map = new LinkedHashMap<>();
        for (String[] row : rows) {
            map.put(LocalDate.parse(row[0]), row[1]);
        }
        return Collections.unmodifiableMap(map);
    }

    /** 全部內建假日（含已過去的），依日期排序。 */
    public static List<LocalDate> all() {
        return new ArrayList<>(HOLIDAYS.keySet());
    }

    /** 假日名稱；不是內建假日則回傳 null。 */
    public static String nameOf(LocalDate date) {
        return date == null ? null : HOLIDAYS.get(date);
    }

    /** 今天（含）以後的內建假日，依日期排序。 */
    public static List<LocalDate> upcoming(LocalDate today) {
        List<LocalDate> result = new ArrayList<>();
        for (LocalDate date : HOLIDAYS.keySet()) {
            if (today == null || !date.isBefore(today)) {
                result.add(date);
            }
        }
        return result;
    }

    /**
     * 把今天（含）以後、尚未在清單中的假日加進 existing，回傳合併後由舊到新排序的清單。
     * 不會移除使用者原本的日期。
     */
    public static List<LocalDate> mergeUpcoming(Collection<LocalDate> existing, LocalDate today) {
        TreeSet<LocalDate> merged = new TreeSet<>();
        if (existing != null) {
            for (LocalDate date : existing) {
                if (date != null) {
                    merged.add(date);
                }
            }
        }
        merged.addAll(upcoming(today));
        return new ArrayList<>(merged);
    }

    /** 資料自我檢查用：是否全部落在平日。 */
    static boolean allOnWeekdays() {
        for (LocalDate date : HOLIDAYS.keySet()) {
            DayOfWeek day = date.getDayOfWeek();
            if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) {
                return false;
            }
        }
        return true;
    }
}
