package com.example.plugin.peers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 直傳比較久時，在進度卡上顯示的「遊戲讀條＋吐槽」小語。純邏輯，方便單元測試。
 *
 * <ul>
 *   <li>開始後未滿 5 秒：不顯示（短時間完成的傳輸保持乾淨）。</li>
 *   <li>依進度分三段：0–39% 前段、40–79% 中段、80–99% 後段。</li>
 *   <li>超過 30 秒：把兩句「傳超久彩蛋」混進目前階段的句子裡輪流出現。</li>
 *   <li>每 9 秒換一句，不連續重複同一句。</li>
 * </ul>
 */
public final class TransferCaptions {

    public static final long SHOW_AFTER_MS = 5_000L;
    public static final long ROTATE_MS = 9_000L;
    public static final long LONG_AFTER_MS = 30_000L;

    public static final List<String> EARLY = Collections.unmodifiableList(Arrays.asList(
            "正在詠唱大型傳送術，請勿打斷施法…",
            "小兵已派出，正在把封包扛去前線",
            "偵測到大型 Boss 檔案，先喝瓶藍水再說",
            "提示：盯著進度條並不會讓傳輸速度 +1%"));

    public static final List<String> MID = Collections.unmodifiableList(Arrays.asList(
            "已抵達中繼存檔點，趁現在可以去倒杯水",
            "進度條沒有卡死，它只是在回耐力",
            "經驗條穩定推進中，剩下那半條理論上差不多久",
            "伺服器正在爆氣連打，請勿拍打螢幕"));

    public static final List<String> LATE = Collections.unmodifiableList(Arrays.asList(
            "Boss 殘血了！這次真的不會卡 99%",
            "終點傳送門已開啟，手先離開關閉鍵",
            "正在結算戰利品，馬上送達"));

    public static final List<String> LONG = Collections.unmodifiableList(Arrays.asList(
            "讀條時間快超過一場團戰…要不要先轉轉肩膀伸展一下？",
            "還在跑，至少比以前 56K 撥接下載快一點"));

    private TransferCaptions() {
    }

    /** 進度百分比對應的階段：early／mid／late；不知道進度（percent &lt; 0）當前段。 */
    public static String stage(int percent) {
        if (percent >= 80) {
            return "late";
        }
        if (percent >= 40) {
            return "mid";
        }
        return "early";
    }

    /** 目前可用的句子：階段句子；滿 30 秒後在最後面接上彩蛋。 */
    public static List<String> pool(int percent, long elapsedMs) {
        String stage = stage(percent);
        List<String> pool = new ArrayList<>("late".equals(stage) ? LATE : "mid".equals(stage) ? MID : EARLY);
        if (elapsedMs >= LONG_AFTER_MS) {
            pool.addAll(LONG);
        }
        return pool;
    }

    /** 每個傳輸各自一個的輪播狀態。 */
    public static final class Rotation {
        String slot = "";
        String text = "";

        public void reset() {
            slot = "";
            text = "";
        }
    }

    /**
     * 依已過時間與進度百分比算出此刻要顯示的小語；未滿 5 秒回傳空字串。
     * 同一個 9 秒輪播格內句子固定；跨格或換階段時才換句，且不和上一句相同。
     */
    public static String next(Rotation state, int percent, long elapsedMs) {
        if (elapsedMs < SHOW_AFTER_MS) {
            state.reset();
            return "";
        }
        long slot = (elapsedMs - SHOW_AFTER_MS) / ROTATE_MS;
        String key = slot + ":" + stage(percent) + (elapsedMs >= LONG_AFTER_MS ? "+long" : "");
        if (!state.text.isEmpty() && key.equals(state.slot)) {
            return state.text;
        }
        List<String> pool = pool(percent, elapsedMs);
        int idx = (int) (slot % pool.size());
        if (pool.get(idx).equals(state.text) && pool.size() > 1) {
            idx = (idx + 1) % pool.size();
        }
        state.slot = key;
        state.text = pool.get(idx);
        return state.text;
    }
}
