package com.example.ui.hud;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 底部分頁列 Win98 風格像素圖示（16×16 原稿，整數倍 nearest-neighbor 繪製）。
 */
final class TabNavIcon {

    static final int ICON_SIZE = 16;
    static final int ICON_GAP = 4;
    private static final int SOURCE = 16;

    private static final int T = 0x00000000;
    private static final int K = 0xFF000000;
    private static final int D = 0xFF404040;
    private static final int M = 0xFF808080;
    private static final int L = 0xFFC0C0C0;
    private static final int W = 0xFFFFFFFF;

    private static final String[] NAV_ICON_IDS = {
            "home", "calendar-clock", "folder-up", "image", "notebook-text", "settings"
    };

    private static final Map<String, TabNavIcon> CACHE = new ConcurrentHashMap<>();
    private static final Map<String, String[]> PIXELS = buildPixelMaps();

    private final BufferedImage image;
    private final int opaquePixels;

    private TabNavIcon(BufferedImage image, int opaquePixels) {
        this.image = image;
        this.opaquePixels = opaquePixels;
    }

    static String navIconId(int index) {
        if (index < 0 || index >= NAV_ICON_IDS.length) {
            return "";
        }
        return NAV_ICON_IDS[index];
    }

    static TabNavIcon load(String id) {
        return load(id, false);
    }

    static TabNavIcon loadActive(String id) {
        return load(id, true);
    }

    static TabNavIcon load(String id, boolean active) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        String key = active ? id + "\0active" : id;
        return CACHE.computeIfAbsent(key, k -> bake(id, active));
    }

    boolean ready() {
        return opaquePixels > 0;
    }

    int partCount() {
        return opaquePixels;
    }

    int pixelDigest() {
        int hash = 0;
        for (int y = 0; y < SOURCE; y++) {
            for (int x = 0; x < SOURCE; x++) {
                hash = 31 * hash + image.getRGB(x, y);
            }
        }
        return hash;
    }

    static void draw(Graphics2D g, String id, int x, int y, int size, boolean active) {
        TabNavIcon icon = load(id, active);
        if (icon == null || !icon.ready() || size < 8) {
            return;
        }
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        Object interp = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int drawW = size;
        int drawH = size;
        if (size % SOURCE == 0) {
            drawW = size;
            drawH = size;
        } else {
            int scale = Math.max(1, size / SOURCE);
            drawW = scale * SOURCE;
            drawH = scale * SOURCE;
        }
        g.drawImage(icon.image, x, y, drawW, drawH, null);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
        if (interp != null) {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interp);
        }
    }

    private static TabNavIcon bake(String id, boolean active) {
        String key = pixelKey(id, active);
        String[] rows = PIXELS.get(key);
        if (rows == null) {
            return new TabNavIcon(emptyImage(), 0);
        }
        BufferedImage img = new BufferedImage(SOURCE, SOURCE, BufferedImage.TYPE_INT_ARGB);
        int count = 0;
        for (int y = 0; y < SOURCE && y < rows.length; y++) {
            String row = rows[y];
            for (int x = 0; x < SOURCE && x < row.length(); x++) {
                int argb = colorAt(row.charAt(x));
                img.setRGB(x, y, argb);
                if ((argb >>> 24) != 0) {
                    count++;
                }
            }
        }
        return new TabNavIcon(img, count);
    }

    private static BufferedImage emptyImage() {
        return new BufferedImage(SOURCE, SOURCE, BufferedImage.TYPE_INT_ARGB);
    }

    private static String pixelKey(String id, boolean active) {
        return active ? id + "-active" : id;
    }

    // #1809 BBS 深黑底上黑色輪廓會消失：輪廓改青、細節改黃、灰色填色改深石板，亮部維持亮白。
    private static final boolean BBS = com.example.ui.UiTheme.bbs();
    static final int BBS_K = 0xFF00D7D7;
    static final int BBS_D = 0xFFF5E050;
    static final int BBS_M = 0xFF94A3B8;
    static final int BBS_L = 0xFF1E293B;
    static final int BBS_W = 0xFFF1F5F9;

    static int colorAt(char ch) {
        switch (ch) {
            case 'k':
                return BBS ? BBS_K : K;
            case 'd':
                return BBS ? BBS_D : D;
            case 'm':
                return BBS ? BBS_M : M;
            case 'l':
                return BBS ? BBS_L : L;
            case 'w':
                return BBS ? BBS_W : W;
            case '.':
            case ' ':
            default:
                return T;
        }
    }

    private static Map<String, String[]> buildPixelMaps() {
        Map<String, String[]> map = new HashMap<>();
        map.put("home", home(false));
        map.put("home-active", home(true));
        map.put("calendar-clock", calendar(false));
        map.put("calendar-clock-active", calendar(true));
        map.put("folder-up", folderUp(false));
        map.put("folder-up-active", folderUp(true));
        map.put("image", image(false));
        map.put("image-active", image(true));
        map.put("notebook-text", notebook(false));
        map.put("notebook-text-active", notebook(true));
        map.put("settings", settings(false));
        map.put("settings-active", settings(true));
        map.put("id-card", idCard(false));
        map.put("id-card-active", idCard(true));
        map.put("plugin", plugin(false));
        map.put("plugin-active", plugin(true));
        map.put("puzzle", puzzle(false));
        map.put("puzzle-active", puzzle(true));
        // #1368 工具頁每個外掛各有自己的像素圖示（外掛本身沒指定圖示時用）
        putBoth(map, "fish", fish());
        putBoth(map, "git-branch", gitBranch());
        putBoth(map, "braces", braces());
        putBoth(map, "pdf-tag", pdfTag());
        // #1641 穴位查找：針灸針扎在穴點上；行情：K 線圖
        putBoth(map, "acupoint", acupoint());
        putBoth(map, "candlestick", candlestick());
        putBoth(map, "terminal", terminal());
        putBoth(map, "gamepad", gamepad());
        // #1803 計算機：上方深色螢幕、下方白色按鍵格
        putBoth(map, "calculator", calculator());
        return Map.copyOf(map);
    }

    private static void putBoth(Map<String, String[]> map, String id, String[] rows) {
        map.put(id, rows);
        map.put(id + "-active", rows);
    }

    /** 外掛 id → 內建像素圖示；外掛沒自己指定圖示（"plugin"）時用。 */
    static String iconForPlugin(String pluginId, String declaredIcon) {
        if (declaredIcon != null && !declaredIcon.isEmpty() && !"plugin".equals(declaredIcon)) {
            return declaredIcon;
        }
        switch (pluginId == null ? "" : pluginId) {
            case "git-tools":
                return "git-branch";
            case "json-sql-formatter":
                return "braces";
            case "pdf-tagger":
                return "pdf-tag";
            case "acupoints":
                return "acupoint";
            case "quote":
                return "candlestick";
            case "bbs":
                return "terminal";
            case "calculator":
                return "calculator";
            default:
                return "plugin";
        }
    }

    private static String[] fish() {
        return rows(
                "................",
                "................",
                "................",
                ".....kkkk.......",
                "...kkwwwwkk...k.",
                "..kwwwwwwwwk.kk.",
                ".kwkwwwwmmwwkwk.",
                ".kwwwwwwmmwwwwk.",
                ".kwwwwwwmmwwwwk.",
                "..kwwwwwwwwk.kk.",
                "...kkwwwwkk...k.",
                ".....kkkk.......",
                "................",
                "..m....m....m...",
                "................",
                "................");
    }

    private static String[] gitBranch() {
        return rows(
                "................",
                "...kkk..........",
                "..kwwwk.....kkk.",
                "..kwwwk....kwwwk",
                "...kkk.....kwwwk",
                "....k.......kkk.",
                "....k........k..",
                "....k.......k...",
                "....k......k....",
                "....k.....k.....",
                "....k...kk......",
                "....kkkk........",
                "...kkk..........",
                "..kwwwk.........",
                "..kwwwk.........",
                "...kkk..........");
    }

    private static String[] braces() {
        return rows(
                "................",
                "................",
                "....kk....kk....",
                "...k........k...",
                "...k........k...",
                "...k........k...",
                "...k...mm...k...",
                "..k....mm....k..",
                "...k........k...",
                "...k...mm...k...",
                "...k...mm...k...",
                "...k........k...",
                "....kk....kk....",
                "................",
                "................",
                "................");
    }

    private static String[] pdfTag() {
        return rows(
                "................",
                "..kkkkkkkk......",
                "..kwwwwwwkk.....",
                "..kwwwwwwkwk....",
                "..kwmmmmwkkkk...",
                "..kwwwwwwwwwk...",
                "..kwmmmmmmwwk...",
                "..kwwwwwwwwwk...",
                "..kwmmmmmmwwk...",
                "..kwwwwwkkkkkkk.",
                "..kwwwwwkddddddk",
                "..kwwwwwkdwwwddk",
                "..kkkkkkkddddddk",
                "........kkkkkkk.",
                "................",
                "................");
    }

    /** #1656 BBS 終端機：有標題列的終端機視窗，裡面是 &gt;_ 提示字元。 */
    private static String[] terminal() {
        return rows(
                "................",
                "................",
                ".kkkkkkkkkkkkkk.",
                ".kmmmmmmmmmmmmk.",
                ".kmwmwmwmmmmmmk.",
                ".kkkkkkkkkkkkkk.",
                ".kddddddddddddk.",
                ".kdwddddddddddk.",
                ".kddwdddddddddk.",
                ".kdddwddddddddk.",
                ".kddwdddddddddk.",
                ".kdwddwwwwddddk.",
                ".kddddddddddddk.",
                ".kkkkkkkkkkkkkk.",
                "................",
                "................");
    }

    /** #1701 遊戲外掛（#1726 起為重裝武力）：遊戲手把（左邊十字鍵、右邊四顆按鈕）。 */
    private static String[] gamepad() {
        return rows(
                "................",
                "................",
                "................",
                "................",
                "...kkkkkkkkkk...",
                "..kllllllllllk..",
                ".klldllllllmllk.",
                ".kldddllllmlmlk.",
                ".klldllllllmllk.",
                ".kllllllllllllk.",
                ".klllkkkkkklllk.",
                ".kllk......kllk.",
                "..kk........kk..",
                "................",
                "................",
                "................");
    }

  /** 小屋 */
    private static String[] home(boolean active) {
        if (active) {
            return rows(
                    "......kkkk......",
                    ".....kwwwwk.....",
                    "....kwwwwwwk....",
                    "...kwwwwwwwwk...",
                    "...kwkkkkkwwk...",
                    "...kwlwwwlwwk...",
                    "...kwlwwwlwwk...",
                    "...kwkkkkkwwk...",
                    "....kwwwwwwk....",
                    ".....kk..kk.....",
                    ".....k....k.....",
                    ".....kkkkkk.....",
                    "................",
                    "................",
                    "................",
                    "................");
        }
        return rows(
                "......kkkk......",
                ".....kllllk.....",
                "....kllllllk....",
                "...kllllllllk...",
                "...klkkkklllk...",
                "...klwwwwlllk...",
                "...klwwwwlllk...",
                "...klkkkklllk...",
                "....kllllllk....",
                ".....kk..kk.....",
                ".....k....k.....",
                ".....kkkkkk.....",
                "................",
                "................",
                "................",
                "................");
    }

    /** 日曆 */
    private static String[] calendar(boolean active) {
        if (active) {
            return rows(
                    "...kkkkkkkkkk...",
                    "...kwwwwwwwwk...",
                    "...kwwwwwwwwk...",
                    "...kkkkkkkkkk...",
                    "...kwkwkwkwkwk...",
                    "...kwdwdwdwdwk...",
                    "...kwkwkwkwkwk...",
                    "...kwdwdwdwdwk...",
                    "...kwkwkwkwkwk...",
                    "...kwdwdwdwdwk...",
                    "...kwkwkwkwkwk...",
                    "...kkkkkkkkkk...",
                    "................",
                    "................",
                    "................",
                    "................");
        }
        return rows(
                "...kkkkkkkkkk...",
                "...kmmmmmmmmk...",
                "...kmmmmmmmmk...",
                "...kkkkkkkkkk...",
                "...klmlmlmlmlk...",
                "...kmdmdmdmdmk...",
                "...klmlmlmlmlk...",
                "...kmdmdmdmdmk...",
                "...klmlmlmlmlk...",
                "...kmdmdmdmdmk...",
                "...klmlmlmlmlk...",
                "...kkkkkkkkkk...",
                "................",
                "................",
                "................",
                "................");
    }

    /** 資料夾上傳 */
    private static String[] folderUp(boolean active) {
        if (active) {
            return rows(
                    "................",
                    "......kkkk......",
                    ".....kwwwwk.....",
                    "....kwwwwwwk....",
                    "....kwwwwwwk....",
                    "...kkkkkkkkkk...",
                    "...kwkwkwkwkwk...",
                    "...kwwwwwwwwk...",
                    "...kwwwwwwwwk...",
                    "...kwwwwwwwwk...",
                    "...kkkkkkkkkk...",
                    "................",
                    ".....k....k.....",
                    ".....k....k.....",
                    "......kkkk......",
                    "................");
        }
        return rows(
                "................",
                "......kkkk......",
                ".....kllllk.....",
                "....kllllllk....",
                "....kllllllk....",
                "...kkkkkkkkkk...",
                "...klmlmlmlmlk...",
                "...kllllllllk...",
                "...kllllllllk...",
                "...kllllllllk...",
                "...kkkkkkkkkk...",
                "................",
                ".....k....k.....",
                ".....k....k.....",
                "......kkkk......",
                "................");
    }

    /** 相片 */
    private static String[] image(boolean active) {
        if (active) {
            return rows(
                    "................",
                    "...kkkkkkkkkk...",
                    "...kwwwwwwwwk...",
                    "...kwkwwwwkwk...",
                    "...kwwwwwwwwk...",
                    "...kwwkkkkwwk...",
                    "...kwwwwwwwwk...",
                    "...kwwwwwwwwk...",
                    "...kkkkkkkkkk...",
                    "................",
                    "................",
                    "................",
                    "................",
                    "................",
                    "................",
                    "................");
        }
        return rows(
                "................",
                "...kkkkkkkkkk...",
                "...kllllllllk...",
                "...klkllllklk...",
                "...kllllllllk...",
                "...kllkkkkllk...",
                "...kllllllllk...",
                "...kllllllllk...",
                "...kkkkkkkkkk...",
                "................",
                "................",
                "................",
                "................",
                "................",
                "................",
                "................");
    }

    /** 記事本 */
    private static String[] notebook(boolean active) {
        if (active) {
            return rows(
                    "....kkkkkkkk....",
                    "...kwwwwwwwwk...",
                    "...kwkkkkkkkwk...",
                    "...kwdddddddwk...",
                    "...kwdddddddwk...",
                    "...kwdddddddwk...",
                    "...kwdddddddwk...",
                    "...kwdddddddwk...",
                    "...kwdddddddwk...",
                    "...kwdddddddwk...",
                    "...kwwwwwwwwk...",
                    "....kkkkkkkk....",
                    "................",
                    "................",
                    "................",
                    "................");
        }
        return rows(
                "....kkkkkkkk....",
                "...kllllllllk...",
                "...klkkkkkkklk...",
                "...kldddddddlk...",
                "...kldddddddlk...",
                "...kldddddddlk...",
                "...kldddddddlk...",
                "...kldddddddlk...",
                "...kldddddddlk...",
                "...kldddddddlk...",
                "...kllllllllk...",
                "....kkkkkkkk....",
                "................",
                "................",
                "................",
                "................");
    }

    /** 齒輪 */
    private static String[] settings(boolean active) {
        if (active) {
            return rows(
                    "......kkkk......",
                    "....kkwwwwkk....",
                    "...kwwwwwwwwk...",
                    "...kwwkkkkwwk...",
                    "..kwwwkkkkwwwk..",
                    "..kwwwkkkkwwwk..",
                    "...kwwkkkkwwk...",
                    "...kwwwwwwwwk...",
                    "....kkwwwwkk....",
                    "......kkkk......",
                    "................",
                    "................",
                    "................",
                    "................",
                    "................",
                    "................");
        }
        return rows(
                "......kkkk......",
                "....kkllllkk....",
                "...kllllllllk...",
                "...kllkkkkllk...",
                "..klllklkklllk..",
                "..klllklkklllk..",
                "...kllkkkkllk...",
                "...kllllllllk...",
                "....kkllllkk....",
                "......kkkk......",
                "................",
                "................",
                "................",
                "................",
                "................",
                "................");
    }

    /** 身分證件：左上頭像、右側資料行。 */
    private static String[] idCard(boolean active) {
        if (active) {
            return rows(
                    "................",
                    ".kkkkkkkkkkkkkk.",
                    ".kwwwwwwwwwwwwk.",
                    ".kwkkkwwwwwwwwk.",
                    ".kwkwwkwwmmmwwk.",
                    ".kwkkkwwmmmwwwk.",
                    ".kwwwwwwwwwwwwk.",
                    ".kwwwwwwmmmmwwk.",
                    ".kwwwwwwmmmmwwk.",
                    ".kwwwwwwmmmmwwk.",
                    ".kwwwwwwwwwwwwk.",
                    ".kkkkkkkkkkkkkk.",
                    "................",
                    "................",
                    "................",
                    "................");
        }
        return rows(
                "................",
                ".kkkkkkkkkkkkkk.",
                ".kllllllllllllk.",
                ".klkkkllllllllk.",
                ".klkwwkllmmmllk.",
                ".klkkkllmmmlllk.",
                ".kllllllllllllk.",
                ".kllllllmmmmllk.",
                ".kllllllmmmmllk.",
                ".kllllllmmmmllk.",
                ".kllllllllllllk.",
                ".kkkkkkkkkkkkkk.",
                "................",
                "................",
                "................",
                "................");
    }

    /** #1641 穴位查找：針灸針斜扎進穴點，外圈淡灰標出穴位範圍。 */
    private static String[] acupoint() {
        return rows(
                "............kkk.",
                "...........kdddk",
                "...........kdddk",
                "............kdk.",
                "...........k....",
                "..........k.....",
                ".........k......",
                "...mmmmmk.......",
                "..mm...kmm......",
                "..m.wwkw.m......",
                "..m.wkkw.m......",
                "..m.wkkw.m......",
                "..m.wwww.m......",
                "..mm....mm......",
                "...mmmmmm.......",
                "................");
    }

    /** #1641 行情：座標軸上三根由低到高的 K 線（空心漲、實心跌）。 */
    private static String[] candlestick() {
        return rows(
                "................",
                "............k...",
                "...........kkk..",
                "...........kwk..",
                ".k.....k...kwk..",
                ".k.....k...kwk..",
                ".k....kkk..kwk..",
                ".k....kkk..kkk..",
                ".k..k.kkk...k...",
                ".k..k.kkk.......",
                ".k.kkk.k........",
                ".k.kwk.k........",
                ".k.kwk..........",
                ".k.kkk..........",
                ".kkkkkkkkkkkkkk.",
                "................");
    }

    /** #1803 計算機：直式計算機外框，上方深色液晶螢幕，下方 3×3 白色按鍵。 */
    private static String[] calculator() {
        return rows(
                "................",
                "..kkkkkkkkkkkk..",
                "..kllllllllllk..",
                "..klkkkkkkkklk..",
                "..klkddddddklk..",
                "..klkddddddklk..",
                "..klkkkkkkkklk..",
                "..kllllllllllk..",
                "..klwwlwwlwwlk..",
                "..kllllllllllk..",
                "..klwwlwwlwwlk..",
                "..kllllllllllk..",
                "..klwwlwwlwwlk..",
                "..kllllllllllk..",
                "..kkkkkkkkkkkk..",
                "................");
    }

    /** 通用外掛：四格小工具箱。 */
    private static String[] plugin(boolean active) {
        if (active) {
            return rows(
                    "................",
                    "..kkkk....kkkk..",
                    "..kwwk....kwwk..",
                    "..kwwkkkkkkwwk..",
                    "..kwwwwwwwwwwk..",
                    "..kkkkwwwwkkkk..",
                    "......kwwk......",
                    "..kkkkkwwkkkkk..",
                    "..kwwwwwwwwwwk..",
                    "..kwwkkkkkkwwk..",
                    "..kwwk....kwwk..",
                    "..kkkk....kkkk..",
                    "................",
                    "................",
                    "................",
                    "................");
        }
        return rows(
                "................",
                "..kkkk....kkkk..",
                "..kllk....kllk..",
                "..kllkkkkkkllk..",
                "..kllllllllllk..",
                "..kkkkllllkkkk..",
                "......kllk......",
                "..kkkkkllkkkkk..",
                "..kllllllllllk..",
                "..kllkkkkkkllk..",
                "..kllk....kllk..",
                "..kkkk....kkkk..",
                "................",
                "................",
                "................",
                "................");
    }

    /** 底部列「外掛」：拼圖片（管理、安裝外掛）。 */
    private static String[] puzzle(boolean active) {
        String f = active ? "w" : "l";
        String[] shape = {
                "................",
                "......kkkk......",
                ".....k" + f + f + f + f + "k.....",
                "..kkkk" + f + f + f + f + "kkkk..",
                "..k" + f + f + f + f + f + f + f + f + f + "kkk.",
                "..k" + f + f + f + f + f + f + f + f + f + f + f + "k.",
                "..k" + f + f + f + f + f + f + f + f + f + f + f + "k.",
                "..k" + f + f + f + f + f + f + f + f + f + "kkk.",
                "..kkkk" + f + f + f + f + "kkkk..",
                ".....k" + f + f + f + f + "k.....",
                "......kkkk......",
                "................",
                "................",
                "................",
                "................",
                "................"};
        return rows(shape);
    }

    private static String[] rows(String... lines) {
        String[] out = new String[SOURCE];
        for (int i = 0; i < SOURCE; i++) {
            out[i] = i < lines.length ? lines[i] : "................";
        }
        return out;
    }
}