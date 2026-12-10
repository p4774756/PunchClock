package com.example.ui;

/** 按視窗 ✕ 時要做什麼（#1304）；#1640 移除收合桌鐘後，「收成桌鐘」改為「最小化」。 */
public enum CloseAction {
    ASK("ask", "每次詢問"),
    EXIT("exit", "結束程式"),
    MINIMIZE("minimize", "最小化");

    /** 舊設定檔的「收成桌鐘」id；讀到時當作最小化（#1640）。 */
    static final String LEGACY_MINI_ID = "mini";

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

    /** 空白或不認得的值一律當作「每次詢問」；舊版的 {@code mini} 當作最小化。 */
    public static CloseAction fromId(String id) {
        if (id != null) {
            String key = id.trim();
            if (key.equalsIgnoreCase(LEGACY_MINI_ID)) {
                return MINIMIZE;
            }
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
