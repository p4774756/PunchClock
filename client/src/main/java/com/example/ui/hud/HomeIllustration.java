package com.example.ui.hud;

import java.util.List;
import java.util.Objects;

/**
 * 首頁全幅插畫（#1368 起由伺服器圖庫提供，使用者在「設定 → 首頁插圖」勾選後下載）。
 *
 * <p>主程式不再內建圖檔；這裡只保留 id 與名稱。下面四個常數是原本內建、現在種在伺服器圖庫裡的插圖，
 * 用來對應泡泡位置（{@link HomeBubbleAnchor}）與舊設定檔的 id。伺服器新增的插圖用 {@link #of} 建立。
 */
public final class HomeIllustration {

    public static final HomeIllustration CHEER_RED_H = new HomeIllustration("h", "加油女孩（紅衣）");
    public static final HomeIllustration STAGE_GREEN_R22 = new HomeIllustration("r2-2", "墨綠舞衣（回眸）");
    public static final HomeIllustration STAGE_WINE_R24 = new HomeIllustration("r2-4", "酒紅舞衣（旋轉）");
    public static final HomeIllustration STAGE_MINT_R44 = new HomeIllustration("r4-4", "薄荷上衣（舞台）");

    /** 泡泡位置的預設參考（已移除的舊 id d／f 與未知值也落到這裡）。 */
    public static final HomeIllustration DEFAULT = CHEER_RED_H;

    private static final List<HomeIllustration> KNOWN =
            List.of(CHEER_RED_H, STAGE_GREEN_R22, STAGE_WINE_R24, STAGE_MINT_R44);

    private final String id;
    private final String label;

    private HomeIllustration(String id, String label) {
        this.id = id;
        this.label = label;
    }

    /** 伺服器圖庫的一張插圖；已知 id 回傳同一個常數。 */
    public static HomeIllustration of(String id, String label) {
        String key = id == null ? "" : id.trim();
        for (HomeIllustration known : KNOWN) {
            if (known.id.equalsIgnoreCase(key)) {
                return label == null || label.isBlank() || label.equals(known.label)
                        ? known : new HomeIllustration(known.id, label.trim());
            }
        }
        return new HomeIllustration(key, label == null || label.isBlank() ? key : label.trim());
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    /** 原本內建的四張（現在是伺服器圖庫的種子）。 */
    public static List<HomeIllustration> builtIns() {
        return KNOWN;
    }

    /** 舊設定檔 id → 已知插圖；未知或已移除的 id 回傳 {@link #DEFAULT}。 */
    public static HomeIllustration fromId(String id) {
        if (id == null || id.isBlank()) {
            return DEFAULT;
        }
        String key = id.trim();
        for (HomeIllustration value : KNOWN) {
            if (value.id.equalsIgnoreCase(key)) {
                return value;
            }
        }
        return DEFAULT;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof HomeIllustration && ((HomeIllustration) o).id.equals(id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return id + ":" + label;
    }
}
