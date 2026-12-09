package com.example.plugin.aquarium;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * #1605 放魚列物種介紹小卡的文字，全部集中在這裡維護。
 * 介紹像水族館解說牌，一句就好；作用、活動層與清潔效果以程式行為為準：
 * 底棲生物（蝦、蟹、龜、清潔生物）貼著缸底，水母在上層緩緩漂，其餘的魚在中間各層游。
 * 清潔生物讓水質慢慢回升（{@code AquariumTankStore.cleanerGainPerHour}），最多回到 88 左右，再往上要靠藻類飼料。
 */
final class AquariumSpeciesGuide {

    enum Layer {
        BOTTOM("底層"), MID("中層"), TOP("表層");

        final String label;

        Layer(String label) {
            this.label = label;
        }
    }

    static final class Entry {
        final String id;
        final String name;
        final String intro;
        final Layer layer;
        /** 清潔生物的分工（啃青苔、撿殘餌…）；一般魚為 null。 */
        final String cleanerJob;

        Entry(String id, String name, String intro, Layer layer, String cleanerJob) {
            this.id = id;
            this.name = name;
            this.intro = intro;
            this.layer = layer;
            this.cleanerJob = cleanerJob;
        }

        boolean cleaner() {
            return AquariumState.isCleaner(id);
        }
    }

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();

    private static void put(String id, String name, String intro, Layer layer, String cleanerJob) {
        ENTRIES.put(id, new Entry(id, name, intro, layer, cleanerJob));
    }

    static {
        put("tetra", "燈魚", "身上一道霓虹藍，喜歡成群結隊一起轉彎。", Layer.MID, null);
        put("clown", "小丑魚", "橘白相間的條紋小魚，在缸裡輕快地穿梭。", Layer.MID, null);
        put("angelfish", "神仙魚", "身形扁扁像片葉子，慢條斯理地優雅游動。", Layer.MID, null);
        put("tang", "黃倒吊", "一身鮮黃，尾柄藏著小刺，游起來俐落。", Layer.MID, null);
        put("seahorse", "海馬", "直立著慢慢漂，尾巴會捲住水草休息。", Layer.MID, null);
        put("puffer", "河豚", "圓滾滾的小胖子，被點一下會鼓成氣球。", Layer.MID, null);
        put("jelly", "水母", "透明的傘一收一放，在上層輕輕漂浮。", Layer.TOP, null);
        put("turtle", "海龜", "慢吞吞的老前輩，被點一下會加速並冒愛心。", Layer.BOTTOM, null);
        put("shrimp", "小蝦", "小小一隻在沙地上忙著找東西吃。", Layer.BOTTOM, null);
        put("crab", "小蟹", "橫著走的缸底居民，揮著鉗子巡邏。", Layer.BOTTOM, null);
        put("pleco", "清道夫", "吸在玻璃和石頭上，慢慢啃掉青苔。", Layer.BOTTOM, "啃青苔");
        put("nerite", "斑馬螺", "背著條紋殼，在沙地和水草上慢慢爬、吃藻。", Layer.BOTTOM, "吃藻");
        put("amano", "大和米蝦", "勤勞的小蝦，撿食沉到缸底的殘餌。", Layer.BOTTOM, "撿殘餌");
        put("cory", "鼠魚", "用小鬍子在沙底翻找，偶爾冒出小泡泡。", Layer.BOTTOM, "翻沙清底");
    }

    private AquariumSpeciesGuide() {
    }

    static Entry get(String id) {
        return ENTRIES.get(id);
    }

    static List<Entry> all() {
        return new ArrayList<>(ENTRIES.values());
    }

    /** 小卡上的幾行字。 */
    static final class Card {
        final String name;
        final String intro;
        final String role;
        /** 清潔生物才有：「清潔 +1，上限 6」。 */
        final String cleanerBadge;
        /** 清潔生物才有：對水質的實際效果。 */
        final String cleanerEffect;
        final String layer;
        final String hint;
        final boolean blocked;

        Card(String name, String intro, String role, String cleanerBadge, String cleanerEffect, String layer,
             String hint, boolean blocked) {
            this.name = name;
            this.intro = intro;
            this.role = role;
            this.cleanerBadge = cleanerBadge;
            this.cleanerEffect = cleanerEffect;
            this.layer = layer;
            this.hint = hint;
            this.blocked = blocked;
        }

        List<String> lines() {
            List<String> l = new ArrayList<>();
            l.add(name);
            l.add(intro);
            l.add(role);
            if (cleanerBadge != null) {
                l.add(cleanerBadge);
            }
            if (cleanerEffect != null) {
                l.add(cleanerEffect);
            }
            l.add(layer);
            l.add(hint);
            return l;
        }
    }

    static final String HINT_RELEASE = "在缸裡點一下放出";
    static final String HINT_OFFLINE = "連上魚缸後就能放魚";

    /**
     * 組出某個物種的小卡。
     *
     * @param live 是否已連上共養缸
     */
    static Card card(String id, AquariumState state, boolean live) {
        Entry e = ENTRIES.get(id);
        if (e == null) {
            return null;
        }
        boolean cleaner = e.cleaner();
        String role = cleaner ? "清潔生物・" + e.cleanerJob : "一般觀賞魚";
        String badge = cleaner ? "清潔 +1，上限 " + state.cleanerCap : null;
        String effect = cleaner ? "讓水質慢慢回升（最多回到 88 左右）" : null;
        String layer = "活動層：" + e.layer.label;
        String hint = HINT_RELEASE;
        boolean blocked = false;
        if (!live) {
            hint = HINT_OFFLINE;
            blocked = true;
        } else if (cleaner && state.cleanersFull()) {
            hint = "清潔生物滿了（" + state.cleanerCount() + "/" + state.cleanerCap + "），等有空位再放";
            blocked = true;
        } else if (!cleaner && state.residentCount() >= state.cap) {
            hint = "魚缸滿了（" + state.residentCount() + "/" + state.cap + "），等有空位再放";
            blocked = true;
        }
        return new Card(e.name, e.intro, role, badge, effect, layer, hint, blocked);
    }
}
