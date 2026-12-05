package com.example.model;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 單筆打卡歷史紀錄（成功／失敗完成後寫入）
 */
public class CheckInHistoryEntry {

    private static final DateTimeFormatter DISPLAY_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private String at;
    private String slotName;
    private String status;
    private String message;
    private boolean immediate;
    /** 失敗時的原始錯誤文字（技術細節）；舊紀錄沒有這欄。 */
    private String detail;

    public CheckInHistoryEntry() {
    }

    public CheckInHistoryEntry(
            LocalDateTime at,
            String slotName,
            TaskStatus status,
            String message,
            boolean immediate) {
        this(at, slotName, status, message, immediate, "");
    }

    public CheckInHistoryEntry(
            LocalDateTime at,
            String slotName,
            TaskStatus status,
            String message,
            boolean immediate,
            String detail) {
        this.at = at != null ? at.format(DISPLAY_FMT) : "";
        this.slotName = slotName != null ? slotName : "";
        this.status = status != null ? status.name() : TaskStatus.FAILED.name();
        this.message = message != null ? message : "";
        this.immediate = immediate;
        this.detail = detail != null ? detail : "";
    }

    public String getAt() {
        return at != null ? at : "";
    }

    public void setAt(String at) {
        this.at = at;
    }

    public String getSlotName() {
        return slotName != null ? slotName : "";
    }

    public void setSlotName(String slotName) {
        this.slotName = slotName;
    }

    public String getStatus() {
        return status != null ? status : "";
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getMessage() {
        return message != null ? message : "";
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public boolean isImmediate() {
        return immediate;
    }

    public void setImmediate(boolean immediate) {
        this.immediate = immediate;
    }

    public TaskStatus statusEnum() {
        try {
            return TaskStatus.valueOf(status);
        } catch (Exception e) {
            return TaskStatus.FAILED;
        }
    }

    public String getDetail() {
        return detail != null ? detail : "";
    }

    public void setDetail(String detail) {
        this.detail = detail;
    }

    /** 列表欄位之間的分隔。畫面只畫四欄，其餘放在詳細資料與提示，所以整行都保留。 */
    public static final String DISPLAY_SEPARATOR = "  ｜  ";

    /** 來源欄的字：手動按「立即執行」或定時觸發。 */
    public String sourceText() {
        return immediate ? "手動" : "定時";
    }

    /**
     * 結果欄的字：去掉開頭的「[失敗]」標籤和重複的「執行失敗：」，狀態欄已經寫過了。
     * 舊版寫進去的紀錄也用同樣規則整理。
     */
    public String resultText() {
        String text = WorkSlot.screenText(getMessage()).trim();
        text = text.replaceFirst("^\\[[^\\]]{1,4}\\]\\s*", "");
        for (String prefix : new String[] {"執行失敗：", "執行成功！", "打卡失敗：", "打卡成功！"}) {
            if (text.startsWith(prefix)) {
                text = text.substring(prefix.length()).trim();
                break;
            }
        }
        if (text.startsWith("執行失敗")) {
            text = text.substring("執行失敗".length()).trim();
        }
        return text;
    }

    /** 列表列文字：時間、名稱、狀態、來源、結果、技術細節，以 {@link #DISPLAY_SEPARATOR} 隔開。 */
    public String toDisplayLine() {
        return String.join(DISPLAY_SEPARATOR,
                getAt(),
                WorkSlot.screenText(getSlotName()),
                statusEnum().getDisplayName(),
                sourceText(),
                resultText(),
                WorkSlot.screenText(getDetail()));
    }
}
