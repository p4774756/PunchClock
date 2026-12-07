package com.example.plugin.acupoints;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * #1506 十四經的走向（流注）：十二經脈依序銜接成一圈，任脈、督脈沿正中線往上走。
 * 資料裡的穴位清單不一定照走向排（例如任脈是由上往下列），這裡負責排成「氣血流動的順序」，
 * 並提供走向說明、起止穴與前後交接的經絡。
 */
final class MeridianFlow {

    /** 一條經的走向說明。 */
    static final class Info {
        final String id;
        /** 例如「從胸走手」。 */
        final String direction;
        final String startName;
        final String endName;
        /** 上一條與下一條經的 id；任督互為前後。 */
        final String prevId;
        final String nextId;
        /** 這一條銜接到下一條的部位，例如「食指端」。 */
        final String junction;

        Info(String id, String direction, String startName, String endName, String prevId, String nextId,
             String junction) {
            this.id = id;
            this.direction = direction;
            this.startName = startName;
            this.endName = endName;
            this.prevId = prevId;
            this.nextId = nextId;
            this.junction = junction;
        }
    }

    private static final Map<String, Info> INFOS = new LinkedHashMap<>();

    /** 十二經脈的流注順序（肺→大腸→胃→脾→心→小腸→膀胱→腎→心包→三焦→膽→肝→回到肺）。 */
    static final List<String> TWELVE = List.of("LU", "LI", "ST", "SP", "HT", "SI", "BL", "KI", "PC", "TE", "GB", "LR");

    static {
        add("LU", "從胸走手", "中府", "少商", "食指端");
        add("LI", "從手走頭", "商陽", "迎香", "鼻翼旁");
        add("ST", "從頭走足", "承泣", "厲兌", "足大趾");
        add("SP", "從足走腹胸", "隱白", "大包", "心中");
        add("HT", "從胸走手", "極泉", "少衝", "小指端");
        add("SI", "從手走頭", "少澤", "聽宮", "目內眥");
        add("BL", "從頭走足", "睛明", "至陰", "足小趾下");
        add("KI", "從足走腹胸", "湧泉", "俞府", "胸中");
        add("PC", "從胸走手", "天池", "中衝", "無名指端");
        add("TE", "從手走頭", "關衝", "絲竹空", "目外眥");
        add("GB", "從頭走足", "瞳子髎", "足竅陰", "足大趾");
        add("LR", "從足走腹胸", "大敦", "期門", "肺中");
        INFOS.put("CV", new Info("CV", "沿前正中線由下往上走", "會陰", "承漿", "GV", "GV", "會陰與口唇處"));
        INFOS.put("GV", new Info("GV", "從尾骨沿背部正中線往上，繞過頭頂到上唇", "長強", "齦交", "CV", "CV", "會陰與口唇處"));
    }

    private static void add(String id, String direction, String start, String end, String junction) {
        int i = TWELVE.indexOf(id);
        String prev = TWELVE.get((i + TWELVE.size() - 1) % TWELVE.size());
        String next = TWELVE.get((i + 1) % TWELVE.size());
        INFOS.put(id, new Info(id, direction, start, end, prev, next, junction));
    }

    private MeridianFlow() {
    }

    /** 這條經有走向就回說明；經外奇穴等沒有固定走向的回 null。 */
    static Info info(String meridianId) {
        return meridianId == null ? null : INFOS.get(meridianId);
    }

    /** 穴位編號的數字部分（LU11→11、GV24+→24）；沒有數字回 0。 */
    static int number(String code) {
        int i = 0;
        while (i < code.length() && !Character.isDigit(code.charAt(i))) {
            i++;
        }
        int j = i;
        while (j < code.length() && Character.isDigit(code.charAt(j))) {
            j++;
        }
        return i == j ? 0 : Integer.parseInt(code.substring(i, j));
    }

    /**
     * 這條經照走向排好的穴位路線。多數經只有一條；膀胱經背部外側那條線（BL41～BL54）另成一條，
     * 最後在委中和主線會合。沒有走向的經回空清單。
     */
    static List<List<AcupointData.Point>> paths(AcupointData data, AcupointData.Group meridian) {
        if (meridian == null || info(meridian.id()) == null) {
            return Collections.emptyList();
        }
        List<AcupointData.Point> sorted = new ArrayList<>();
        for (String code : meridian.allCodes()) {
            AcupointData.Point p = data.find(code);
            if (p != null) {
                sorted.add(p);
            }
        }
        sorted.sort((a, b) -> Integer.compare(number(a.code()), number(b.code())));
        List<List<AcupointData.Point>> out = new ArrayList<>();
        if ("BL".equals(meridian.id())) {
            List<AcupointData.Point> trunk = new ArrayList<>();
            List<AcupointData.Point> outer = new ArrayList<>();
            AcupointData.Point weizhong = null;
            for (AcupointData.Point p : sorted) {
                int n = number(p.code());
                if (n >= 41 && n <= 54) {
                    outer.add(p);
                } else {
                    trunk.add(p);
                    if (n == 40) {
                        weizhong = p;
                    }
                }
            }
            out.add(trunk);
            if (!outer.isEmpty()) {
                if (weizhong != null) {
                    outer.add(weizhong);
                }
                out.add(outer);
            }
        } else {
            out.add(sorted);
        }
        return out;
    }

    /** 走向說明第一行，例如「手太陰肺經：從胸走手，起於中府，止於少商」。 */
    static String summary(AcupointData data, AcupointData.Group meridian) {
        if (meridian == null) {
            return "";
        }
        Info info = info(meridian.id());
        if (info == null) {
            return meridian.full() + "：不在十四經上，沒有固定走向";
        }
        return meridian.full() + "：" + info.direction + "，起於" + info.startName
                + "，止於" + info.endName;
    }

    /** 走向說明第二行：上一條與下一條經（含交接部位）。沒有走向的回空字串。 */
    static String links(AcupointData data, AcupointData.Group meridian) {
        Info info = meridian == null ? null : info(meridian.id());
        if (info == null) {
            return "";
        }
        AcupointData.Group prev = data.meridian(info.prevId);
        AcupointData.Group next = data.meridian(info.nextId);
        if (prev == null || next == null) {
            return "";
        }
        Info prevInfo = info(info.prevId);
        if ("CV".equals(info.id) || "GV".equals(info.id)) {
            return "相接：" + next.full() + "（在" + info.junction + "相連）";
        }
        return "上一條：" + prev.full() + "（" + prevInfo.junction + "交接）　下一條：" + next.full()
                + "（" + info.junction + "交接）";
    }
}
