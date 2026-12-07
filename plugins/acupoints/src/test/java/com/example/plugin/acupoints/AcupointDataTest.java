package com.example.plugin.acupoints;

import org.junit.BeforeClass;
import org.junit.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1462 穴位資料：筆數、講義 12 區分區、經絡排序、每個點都在圖內且落在人身上、搜尋（含注音）。 */
public class AcupointDataTest {

    private static AcupointData data;
    private static BufferedImage front;
    private static BufferedImage back;

    @BeforeClass
    public static void load() throws Exception {
        data = AcupointData.load();
        front = read("figure-front.jpg");
        back = read("figure-back.jpg");
    }

    private static final Map<String, BufferedImage> IMAGES = new LinkedHashMap<>();

    private static BufferedImage image(String view) {
        return IMAGES.computeIfAbsent(view, v -> {
            try {
                return read(data.view(v).file());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static BufferedImage read(String name) throws Exception {
        try (InputStream in = AcupointData.class.getResourceAsStream(name)) {
            assertNotNull(name, in);
            return ImageIO.read(in);
        }
    }

    @Test
    public void countsMatchOldData() {
        assertEquals("舊經絡頁 164 穴", 164, data.points().size());
        assertEquals("十四經＋奇穴", 15, data.meridians().size());
        assertEquals(12, data.regions().size());
        int inMeridians = 0;
        for (AcupointData.Group g : data.meridians()) {
            inMeridians += g.codes().size();
        }
        assertEquals("每個穴位都屬於一條經（或奇穴）", 164, inMeridians);
        Set<String> codes = new HashSet<>();
        for (AcupointData.Point p : data.points()) {
            assertTrue("代碼不重複 " + p.code(), codes.add(p.code()));
        }
    }

    @Test
    public void regionsFollowHandoutTwelveSplit() {
        Map<String, List<String>> expected = new LinkedHashMap<>();
        expected.put("頭頸部", Arrays.asList("百會", "上星", "印堂", "水溝", "承漿", "廉泉", "天突", "攢竹", "睛明", "迎香", "陽白",
                "魚腰", "承泣", "四白", "巨髎", "地倉", "人迎", "絲竹空", "太陽", "瞳子髎", "顴髎", "耳門", "聽宮", "聽會", "頰車",
                "翳風", "肩井", "缺盆", "風府", "風池", "瘂門", "天柱", "大椎"));
        expected.put("胸部", Arrays.asList("膻中", "神封", "乳中", "天池", "天谿"));
        expected.put("腹部", Arrays.asList("巨闕", "神闕", "肓俞", "天樞", "大橫", "帶脈"));
        expected.put("背部", Arrays.asList("厥陰俞", "膏肓", "天宗", "肩貞"));
        expected.put("腰部", Arrays.asList("命門", "腎俞", "志室"));
        expected.put("臀部", Arrays.asList("腰俞", "下髎", "白環俞", "秩邊"));
        expected.put("肩關節", Arrays.asList("肩髃", "肩髎", "臑俞"));
        expected.put("肘關節", Arrays.asList("尺澤", "曲澤", "少海", "曲池", "天井", "小海"));
        expected.put("腕關節", Arrays.asList("太淵", "大陵", "神門", "陽谿", "陽池", "陽谷"));
        expected.put("髖關節", Arrays.asList("環跳", "衝門"));
        expected.put("膝關節", Arrays.asList("犢鼻", "陽陵泉", "委中", "陰陵泉", "曲泉", "陰谷"));
        expected.put("踝關節", Arrays.asList("解谿", "丘墟", "崑崙", "中封", "商丘", "太谿"));
        List<String> names = new ArrayList<>();
        int total = 0;
        for (AcupointData.Group g : data.regions()) {
            names.add(g.name());
            assertEquals(g.name(), expected.get(g.name()), names(g.codes()));
            total += g.codes().size();
        }
        assertEquals(new ArrayList<>(expected.keySet()), names);
        assertEquals("講義 12 區 84 個基準穴", 84, total);
        assertEquals(33, data.region("head-neck").codes().size());

        AcupointData.Group backRegion = data.region("back");
        assertEquals("背俞依口訣「大風肺厥心督膈；肝膽脾胃三焦腎」",
                Arrays.asList("大杼", "風門", "肺俞", "厥陰俞", "心俞", "督俞", "膈俞", "肝俞", "膽俞", "脾俞", "胃俞", "三焦俞", "腎俞"),
                names(backRegion.extraCodes()));
        assertTrue(backRegion.extraTitle().contains("大風肺厥心督膈"));
        assertEquals("厥陰俞重複只亮一次：4＋13－1", 16, backRegion.allCodes().size());
        for (AcupointData.Group g : data.regions()) {
            assertTrue(g.extraCodes().isEmpty() || g.id().equals("back"));
        }
    }

    @Test
    public void meridiansInHandoutOrder() {
        List<String> ids = new ArrayList<>();
        for (AcupointData.Group g : data.meridians()) {
            ids.add(g.id());
        }
        assertEquals(Arrays.asList("LU", "LI", "ST", "SP", "HT", "SI", "BL", "KI", "PC", "TE", "GB", "LR", "CV", "GV", "EX"), ids);
        assertEquals("胃經", data.meridian("ST").name());
        assertEquals("足陽明胃經", data.meridian("ST").full());
        for (AcupointData.Group g : data.meridians()) {
            double last = -1;
            for (String code : g.codes()) {
                AcupointData.Point p = data.find(code);
                assertEquals(g.id(), p.meridianId());
                Double n = handoutNumber(p.handout());
                if (n != null) {
                    assertTrue(g.id() + " 依講義編號排序：" + code, n >= last);
                    last = n;
                }
            }
        }
        // 督脈、任脈的講義順序和代碼相反（講義從水溝、承漿開始）
        assertEquals("水溝", data.find(data.meridian("GV").codes().get(0)).name());
        assertEquals("承漿", data.find(data.meridian("CV").codes().get(0)).name());
        assertEquals("中府", data.find(data.meridian("LU").codes().get(0)).name());
    }

    @Test
    public void everyPointHasMarksInsideTheFigureOnTheBody() {
        for (AcupointData.Point p : data.points()) {
            assertFalse(p.code() + " 至少一個點", p.marks().isEmpty());
            assertFalse(p.code() + " 取穴文字", p.loc().isEmpty());
            for (AcupointData.Mark m : p.marks()) {
                assertNotNull(p.code() + " view " + m.view(), data.view(m.view()));
                assertTrue(p.code() + " x 在圖內", m.x() > 0.02 && m.x() < 0.98);
                assertTrue(p.code() + " y 在圖內", m.y() > 0.01 && m.y() < 0.99);
                BufferedImage img = image(m.view());
                int x = (int) Math.round(m.x() * (img.getWidth() - 1));
                int y = (int) Math.round(m.y() * (img.getHeight() - 1));
                assertFalse(p.code() + " " + p.name() + " 不能落在白底上（" + m.view() + " " + x + "," + y + "）",
                        nearWhite(img.getRGB(x, y)));
            }
        }
    }

    @Test
    public void bilateralPointsHaveTwoMarksAndSidesMakeSense() {
        assertEquals(2, data.find("ST36").marks().size());
        assertEquals("百會：背面＋頭頸側面", 2, data.find("GV20").marks().size());
        assertTrue("委中在背面", !data.find("BL40").marks().get(0).front());
        assertTrue("足三里在正面", data.find("ST36").marks().get(0).front());
        assertTrue("神門（掌側）在正面", data.find("HT7").marks().get(0).front());
        assertTrue("陽池（手背）在背面", !data.find("TE4").marks().get(0).front());
        // 粗略的上下關係：頭 < 肚臍 < 膝 < 踝
        assertTrue(y("GV20") < y("CV8") && y("CV8") < y("ST35") && y("ST35") < y("KI3"));
    }

    @Test
    public void searchByNameZhuyinAndCode() {
        assertEquals("百會", data.search("百會").get(0).name());
        assertEquals("GV20", data.search("gv20").get(0).code());
        assertEquals("注音不打聲調也找得到", "百會", data.search("ㄅㄞ ㄏㄨㄟ").get(0).name());
        assertEquals("百會", data.search("ㄅㄞˇ ㄏㄨㄟˋ").get(0).name());
        assertTrue(names(codes(data.search("三里"))).containsAll(Arrays.asList("足三里", "手三里")));
        assertTrue(data.search("ST").size() >= 20);
        assertTrue(data.search("   ").isEmpty());
        assertTrue(data.search("不存在的穴").isEmpty());
        assertEquals("精確相符排第一", "LU1", data.search("LU1").get(0).code());
    }

    private static double y(String code) {
        return data.find(code).marks().get(0).y();
    }

    private static boolean nearWhite(int rgb) {
        int r = (rgb >> 16) & 0xff;
        int g = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;
        return Math.min(r, Math.min(g, b)) > 232 && Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) < 10;
    }

    private static Double handoutNumber(String handout) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("講義\\s*(\\d+)(?:-(\\d+))?").matcher(handout);
        if (!m.find()) {
            return null;
        }
        return Integer.parseInt(m.group(1)) + (m.group(2) == null ? 0 : Integer.parseInt(m.group(2)) / 10.0);
    }

    private static List<String> codes(List<AcupointData.Point> points) {
        List<String> out = new ArrayList<>();
        for (AcupointData.Point p : points) {
            out.add(p.code());
        }
        return out;
    }

    private static List<String> names(List<String> codes) {
        List<String> out = new ArrayList<>();
        for (String c : codes) {
            AcupointData.Point p = data.find(c);
            assertNotNull("找不到 " + c, p);
            out.add(p.name());
        }
        return out;
    }
}
