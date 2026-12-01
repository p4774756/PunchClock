package com.example.ui.hud;

/** 首頁全幅插畫（設定裡可選場景）。 */
public enum HomeIllustration {
    CHERRY_PARK_D("d", "櫻花公園"),
    OVERTIME_F("f", "加班夜景"),
    CHEER_RED_H("h", "加油女孩（紅衣）");

    /** 內建圖清單的預設／後援（已移除的舊 id 也會落到這裡）。 */
    public static final HomeIllustration DEFAULT = CHERRY_PARK_D;

    private final String id;
    private final String label;

    HomeIllustration(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    public String resourcePath() {
        return "/hud/anime/home-" + id + ".jpg";
    }

    public static HomeIllustration fromId(String id) {
        if (id == null || id.isBlank()) {
            return DEFAULT;
        }
        String key = id.trim();
        for (HomeIllustration value : values()) {
            if (value.id.equalsIgnoreCase(key)) {
                return value;
            }
        }
        return DEFAULT;
    }

    /** 依列舉順序輪到下一張；最後一張之後回到第一張。 */
    public HomeIllustration next() {
        HomeIllustration[] all = values();
        return all[(ordinal() + 1) % all.length];
    }

    public static HomeIllustration fromLabel(String label) {
        if (label == null || label.isBlank()) {
            return DEFAULT;
        }
        String key = label.trim();
        for (HomeIllustration value : values()) {
            if (value.label.equals(key)) {
                return value;
            }
        }
        return fromId(key);
    }
}
