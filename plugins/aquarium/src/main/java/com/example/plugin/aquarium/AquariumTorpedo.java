package com.example.plugin.aquarium;

import java.awt.Color;
import java.awt.Graphics2D;
import java.util.List;

/**
 * #1468 泡泡魚雷（純邏輯）：從潛水艇艇鼻往前直直飛，帶一串尾跡泡泡，有射程。
 * 不傷魚、不刪魚：打到魚只把魚嚇散；打到別的潛水艇把它震開並冒一團泡泡；碰到缸壁、水面或沙地就爆成泡泡。
 */
final class AquariumTorpedo {

    /** 飛行速度（缸格／秒）。 */
    static final double SPEED = 78;
    /** 射程（秒）：飛這麼久還沒打到東西就自己爆開。 */
    static final double LIFE_S = 2.4;
    /** 發射後這段時間內不會打到自己（遠端魚雷不知道是哪台發的，也靠這個避開發射的艇）。 */
    static final double ARM_S = 0.18;
    /** 本機冷卻（毫秒）：伺服器另有限速。 */
    static final long COOLDOWN_MS = 900;
    /** 打到魚的距離與嚇散半徑。 */
    static final double FISH_HIT = 6;
    static final double SCATTER_RADIUS = 26;
    /** 打到潛水艇的推力（缸格／秒）與晃動時間。 */
    static final double SUB_KNOCK = 36;
    static final double SUB_WOBBLE_S = 0.6;
    /** 同時最多幾顆在飛。 */
    static final int MAX_LIVE = 8;

    double x;
    double y;
    final int dir;
    double age;
    double trailClock;
    /** 發射的那台（本機發的是自己那台；遠端的為 null）。 */
    final AquariumSubmarine owner;
    boolean done;
    /** #1516 發射時那台的深度；遠端魚雷不知道深度時為 NaN（不擋）。 */
    double z = Double.NaN;
    /** #1513 對戰中穿過魚時已經嚇過一次。 */
    boolean scared;

    AquariumTorpedo(double x, double y, int dir, AquariumSubmarine owner) {
        this.x = x;
        this.y = y;
        this.dir = dir < 0 ? -1 : 1;
        this.owner = owner;
    }

    boolean armed() {
        return age >= ARM_S;
    }

    static final Color BODY = new Color(0xBFEFFF);
    static final Color RIM = new Color(0x2E7FA8);
    static final Color TIP = new Color(0xFFFFFF);
    static final Color GLOW = new Color(0xFFE08A);

    /** 像素風泡泡魚雷：淡藍膠囊、白色彈頭、尾端一點暖光。 */
    static void paint(Graphics2D g, List<AquariumTorpedo> list, double time) {
        for (AquariumTorpedo t : list) {
            int x = (int) Math.round(t.x);
            int y = (int) Math.round(t.y);
            int d = t.dir;
            // #1573 泡泡槍的子彈：5×5 的圓泡泡（外圈、淡藍內芯、左上白亮點），後面拖兩顆小泡
            g.setColor(RIM);
            g.fillRect(x - 1, y - 2, 3, 1);
            g.fillRect(x - 1, y + 2, 3, 1);
            g.fillRect(x - 2, y - 1, 1, 3);
            g.fillRect(x + 2, y - 1, 1, 3);
            g.setColor(BODY);
            g.fillRect(x - 1, y - 1, 3, 3);
            g.setColor(TIP);
            g.fillRect(x - 1, y - 1, 1, 1);
            int wob = ((int) Math.floor(time * 12 + t.age * 10) & 1);
            g.setColor(RIM);
            g.fillRect(x - d * 4, y + wob, 1, 1);
            g.setColor(BODY);
            g.fillRect(x - d * 6, y - 1 + wob, 1, 1);
        }
    }
}
