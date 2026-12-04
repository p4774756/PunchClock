package com.example.ui;

/** 按視窗 ✕ 時要做什麼（#1304）。 */
public enum CloseAction {
    ASK("ask", "每次詢問"),
    EXIT("exit", "結束程式"),
    MINI("mini", "收成桌鐘");

    private final String id;
    private final String label;

    CloseAction(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    /** 空白或不認得的值一律當作「每次詢問」。 */
    public static CloseAction fromId(String id) {
        if (id != null) {
            String key = id.trim();
            for (CloseAction value : values()) {
                if (value.id.equalsIgnoreCase(key)) {
                    return value;
                }
            }
        }
        return ASK;
    }

    public static CloseAction fromLabel(String label) {
        if (label != null) {
            String key = label.trim();
            for (CloseAction value : values()) {
                if (value.label.equals(key)) {
                    return value;
                }
            }
        }
        return ASK;
    }
}
