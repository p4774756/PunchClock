package com.example.plugin.aquarium;

import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.AlphaComposite;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * 把魚缸畫在模擬座標上：背景與造景用網頁同一套產生器，生物貼預先匯出的精靈。
 */
final class AquariumArt {

    private static final Color SHAFT = new Color(0xA8E1FF);
    private static final Color SURFACE_HI = new Color(0xD9F4FF);
    private static final Color SURFACE_MID = new Color(0x8FD0F2);
    private static final Color SURFACE_LO = new Color(0x3A8FC0);
    private static final Color BUBBLE_RIM = new Color(0xA8E4FF);
    private static final Color BUBBLE_HI = Color.WHITE;
    private static final Color FLAKE = new Color(0xF2C45A);
    private static final Color FLAKE_HI = new Color(0xFFF0B0);
    private static final Color FLAKE_LO = new Color(0xC98A3C);
    private static final Color SHRIMP_FOOD = new Color(0xF25A5A);
    private static final Color SHRIMP_FOOD_HI = new Color(0xFFD0C0);
    private static final Color ALGAE_FOOD = new Color(0x2F6A1E);
    private static final Color ALGAE_FOOD_MID = new Color(0x4F8A2E);
    private static final Color ALGAE_FOOD_HI = new Color(0x8FCB4E);
    /** 混濁水色：偏綠的褐色薄霧（#1435）。 */
    static final Color MURK = new Color(0x66, 0x58, 0x24);
    /** 水質 0 時的最大透明度；80 以上為 0，魚還要看得見。 */
    static final int MURK_MAX_ALPHA = 80;
    private static final Color JELLY_OUTLINE = new Color(0x8A5FD6);
    private static final Color JELLY_FILL = new Color(0xC4A3FF);
    private static final Color JELLY_LIGHT = new Color(0xF2E6FF);
    private static final Color JELLY_ARM = new Color(0xE7A8FF);
    private static final Color KELP_DARK = new Color(0x24431F);
    private static final Color KELP = new Color(0x3F6E2A);
    private static final Color KELP_LIGHT = new Color(0x79B046);
    private static final Color KELP_BACK_DARK = new Color(0x1C3527);
    private static final Color KELP_BACK = new Color(0x2A4D33);
    private static final Color KELP_BACK_LIGHT = new Color(0x3D6A3C);
    private static final Color GRASS = new Color(0x5F9A34);
    private static final Color GRASS_LIGHT = new Color(0x8FCA4E);
    private static final Color GRASS_DARK = new Color(0x3A6A24);

    private static AquariumBackdrop.Frames frames;
    private static int framesW;
    private static int framesH;

    private AquariumArt() {
    }

    static synchronized AquariumBackdrop.Frames framesFor(int w, int h) {
        if (frames == null || framesW != w || framesH != h) {
            frames = AquariumBackdrop.build(w, h);
            framesW = w;
            framesH = h;
        }
        return frames;
    }

    static void paint(Graphics2D g, AquariumSim sim, AquariumState state, double time) {
        paint(g, sim, state, time, null, null);
    }

    /** light 為 null 時不畫 #1471 的日夜光影；depth 為 null 時不畫 #1472 的視差遠近景（舊行為）。 */
    static void paint(Graphics2D g, AquariumSim sim, AquariumState state, double time, AquariumLight light,
                      AquariumDepth depth) {
        paint(g, sim, state, time, light, depth, null);
    }

    /** #1534 camera 不為 null 時，各層依鏡頭深度以自己潛水艇的位置為錨點縮放（視差）。 */
    static void paint(Graphics2D g, AquariumSim sim, AquariumState state, double time, AquariumLight light,
                      AquariumDepth depth, AquariumCamera camera) {
        int w = sim.width();
        int h = sim.height();
        java.awt.geom.AffineTransform base = g.getTransform();
        boolean cam = camera != null && !camera.idle();
        layer(g, base, cam ? camera : null, AquariumCamera.BACKDROP, w, h);
        AquariumBackdrop.Frames art = framesFor(w, h);
        AquariumBackdrop.Layout L = art.layout;
        AquariumBackdrop.Scene scene = art.scene;
        AquariumSprites.ensureLoaded();

        g.drawImage(art.background, 0, 0, null);
        layer(g, base, cam ? camera : null, AquariumCamera.FAR, w, h);
        double ox = Math.sin(time * 0.08) * 3;
        double oy = Math.sin(time * 0.05) * 1;
        double px = depth == null ? 0 : depth.farX;
        double py = depth == null ? 0 : depth.farY;
        for (int i = 0; i < art.far.length; i++) {
            int dx = -AquariumBackdrop.FAR_MARGIN + (int) Math.round((ox + px) * art.farPar[i]);
            int dy = (int) Math.round((oy + py) * art.farPar[i]);
            g.drawImage(art.far[i], dx, dy, null);
        }
        if (depth != null) {
            depth.drawFarFish(g);
        }
        AquariumSim.DecorFx fx = sim.decorFx();
        double boost = light == null ? 1 : light.shaftBoost();
        if (light != null) {
            light.drawCaustics(g, fx.night);
        }
        drawShafts(g, L, scene, time, true, boost);
        if (light != null) {
            light.drawRays(g, fx.night);
        }
        layer(g, base, cam ? camera : null, AquariumCamera.MID, w, h);
        for (AquariumBackdrop.Frond f : scene.fronds) {
            if (f.back) {
                drawFrond(g, L, f, time);
            }
        }
        // #1516 游到深處（z ≥ DEEP）的魚與潛水艇畫在擺飾、岩石與水草後面
        boolean reduced = depth != null && depth.reduced();
        drawBand(g, sim, time, 2, reduced);
        g.drawImage(art.scenery, 0, 0, null);
        drawDecor(g, scene, fx, time);

        for (AquariumSim.Food f : sim.food()) {
            paintFood(g, f, time);
        }
        for (AquariumSim.Bubble b : sim.bubbles()) {
            int x = (int) b.x;
            int y = (int) b.y;
            int r = Math.max(1, b.size);
            Composite old = g.getComposite();
            if (b.gold) {
                // #1470 金泡泡：實心小金點帶亮點
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.9f));
                int sz = b.size >= 2 ? 3 : 2;
                g.setColor(GOLD_BUBBLE);
                g.fillRect(x, y, sz, sz);
                g.setColor(GOLD_BUBBLE_HI);
                g.fillRect(x, y, 1, 1);
                g.setComposite(old);
                continue;
            }
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.7f));
            g.setColor(BUBBLE_RIM);
            g.drawRect(x - r, y - r, r * 2, r * 2);
            g.setColor(BUBBLE_HI);
            g.fillRect(x - r + 1, y - r + 1, 1, 1);
            g.setComposite(old);
        }

        for (AquariumSim.Swimmer s : sim.swimmers()) {
            if (onFloor(s)) {
                creature(g, s, time, sim.floor(), reduced);
            }
        }
        AquariumCrittersArt.drawHermit(g, sim, time);
        AquariumCrittersArt.drawSnail(g, sim, false);
        // #1516 中間深度：在擺飾前、前排水草後
        drawBand(g, sim, time, 1, reduced);
        for (AquariumBackdrop.Frond f : scene.fronds) {
            if (!f.back) {
                drawFrond(g, L, f, time);
            }
        }
        drawTufts(g, L, scene, time);
        // #1473 青苔與爬玻璃的螺貼在玻璃上，在水草前面（點得到、看得到）
        AquariumCrittersArt.drawAlgae(g, sim);
        AquariumCrittersArt.drawSnail(g, sim, true);
        drawBand(g, sim, time, 0, reduced);
        // #1513 對戰血量（像素愛心）／和平泡泡罩：畫在所有景深層之後，深處的艇也看得到
        for (AquariumSubmarine m : sim.allSubs()) {
            AquariumBattleArt.drawHearts(g, m, time);
        }
        if (depth != null) {
            layer(g, base, cam ? camera : null, AquariumCamera.NEAR, w, h);
            depth.drawNear(g);
            layer(g, base, cam ? camera : null, AquariumCamera.MID, w, h);
        }
        if (light != null) {
            light.drawDust(g, fx.night);
        }
        drawPearls(g, fx, time);
        drawHearts(g, sim);
        drawShafts(g, L, scene, time, false, boost);
        drawSurface(g, L, time);
        drawNightShade(g, scene, fx, w, h);
        // #1469 頭燈畫在夜燈調暗之後，夜裡才看得出光錐
        drawHeadlights(g, sim, time, h);
        // #1517 護盾罩與雷射蓄力光畫在頭燈之後（不然被光錐蓋住）
        for (AquariumSubmarine m : sim.allSubs()) {
            AquariumBattleArt.drawAura(g, m, time);
        }
        g.setTransform(base);
        int murk = murkAlpha(state);
        if (murk > 0) {
            g.setColor(new Color(MURK.getRed(), MURK.getGreen(), MURK.getBlue(), murk));
            g.fillRect(0, 0, w, h);
        }
    }

    /** 把 g 的轉換設成 base 再套上鏡頭某層的縮放（camera 為 null 時就是 base）。 */
    static void layer(Graphics2D g, java.awt.geom.AffineTransform base, AquariumCamera camera, double weight,
                      int w, int h) {
        g.setTransform(base);
        if (camera != null) {
            g.transform(camera.layer(weight, w, h));
        }
    }

    /**
     * 混濁濃度：水質 80 以上為 0，越低越濁，與網頁同一公式。
     * 沒有數字且標記為不清澈時，當作中等混濁。
     */
    static int murkAlpha(AquariumState state) {
        if (state == null || state.clear) {
            return 0;
        }
        double clarity = state.hasClarity() ? state.clarity : 40;
        return murkAlpha(clarity);
    }

    static int murkAlpha(double clarity) {
        if (Double.isNaN(clarity) || clarity >= AquariumState.CLEAR_AT) {
            return 0;
        }
        double c = Math.max(0, Math.min(100, clarity));
        return (int) Math.round((AquariumState.CLEAR_AT - c) / AquariumState.CLEAR_AT * MURK_MAX_ALPHA);
    }

    /** #1435：三種飼料不同像素外形。薄片扁、豐年蝦會擺尾、海藻錠較大。 */
    static void paintFood(Graphics2D g, AquariumSim.Food f, double time) {
        int x = (int) Math.round(f.x);
        int y = (int) Math.round(f.y);
        if (AquariumSim.ALGAE.equals(f.type)) {
            // 深綠圓錠：比較大，3×4 帶圓角
            g.setColor(ALGAE_FOOD);
            g.fillRect(x - 1, y, 4, 3);
            g.fillRect(x, y - 1, 2, 1);
            g.setColor(ALGAE_FOOD_MID);
            g.fillRect(x, y, 2, 2);
            g.setColor(ALGAE_FOOD_HI);
            g.fillRect(x - 1, y, 1, 1);
            return;
        }
        if (AquariumSim.SHRIMP.equals(f.type)) {
            // 粉紅小蝦 3×2，下沉時左右擺尾
            boolean flip = Math.sin((time + f.phase) * 8) >= 0;
            g.setColor(SHRIMP_FOOD);
            g.fillRect(x, y, 3, 1);
            g.fillRect(x + (flip ? 0 : 2), y + 1, 1, 1);
            g.setColor(SHRIMP_FOOD_HI);
            g.fillRect(x + 1, y, 1, 1);
            return;
        }
        // 淺黃扁片：寬大於高，略帶一點厚度或傾斜
        g.setColor(FLAKE);
        if (f.variant == 1) {
            g.fillRect(x, y, 3, 1);
            g.setColor(FLAKE_LO);
            g.fillRect(x + 1, y + 1, 2, 1);
        } else if (f.variant == 2) {
            g.fillRect(x, y, 4, 1);
            g.setColor(FLAKE_LO);
            g.fillRect(x + 1, y + 1, 2, 1);
        } else {
            g.fillRect(x, y, 3, 1);
            g.setColor(FLAKE_LO);
            g.fillRect(x, y + 1, 3, 1);
        }
        g.setColor(FLAKE_HI);
        g.fillRect(x, y, 1, 1);
    }

    // ---------------------------------------------------------------- #1470 擺飾互動、愛心、夜燈

    static final Color GOLD_BUBBLE = new Color(0xFFD86A);
    static final Color GOLD_BUBBLE_HI = new Color(0xFFF6C8);
    static final Color LAMP_GLOW = new Color(0xFFE08A);
    static final Color CORAL_GLOW = new Color(0xFF8AD8);
    static final Color HEART = new Color(0xFF3D6E);
    static final Color HEART_HI = new Color(0xFFB0C4);
    static final Color PEARL = new Color(0xF4FBFF);
    static final Color PEARL_MID = new Color(0xCDEFF7);
    static final Color PEARL_GLOW = new Color(0x9CF6FF);
    static final Color NIGHT_SHADE = new Color(0x020A1E);
    /** 夜燈整缸調暗的濃度（對齊網頁 NIGHT_SHADE_ALPHA）。 */
    static final float NIGHT_SHADE_ALPHA = 0.42f;
    private static final String[] HEART_GRID = {".r.r.", "rhrrr", ".rrr.", "..r.."};

    private static void drawDecor(Graphics2D g, AquariumBackdrop.Scene scene, AquariumSim.DecorFx fx, double t) {
        // 貝殼燈：平常淡淡光暈，夜燈時更亮更大
        BufferedImage lamp = AquariumSprites.sprite("shell_lamp", Math.sin(t * 2.2) > 0 ? 1 : 0, 1);
        if (lamp != null) {
            double k = fx.night ? 1.6 : 0.95;
            drawPixelHalo(g, LAMP_GLOW, scene.lampX, scene.lampY - lamp.getHeight() / 2 - 2,
                    lamp.getWidth() * k, lamp.getHeight() * k, fx.night ? 0.42 : 0.22);
            AquariumSprites.blitFeet(g, lamp, scene.lampX, scene.lampY);
        }
        BufferedImage chest = AquariumSprites.sprite("treasure_chest", fx.chestOpen > 0 ? 1 : 0, 1);
        if (chest != null) {
            if (fx.chestOpen > 0) {
                drawPixelHalo(g, GOLD_BUBBLE, scene.chestX, scene.chestY - chest.getHeight() + 4,
                        chest.getWidth() * 0.7, 5, 0.3);
            }
            AquariumSprites.blitFeet(g, chest, scene.chestX, scene.chestY);
        }
        BufferedImage coral = AquariumSprites.sprite("glowing_coral",
                Math.sin(t * (fx.coralPulse > 0 ? 9 : 1.4)) > 0 ? 1 : 0, 1);
        if (coral != null) {
            double pulse = fx.coralPulse > 0 ? Math.sin(fx.coralPulse / AquariumSim.CORAL_PULSE_TIME * Math.PI) : 0;
            drawPixelHalo(g, CORAL_GLOW, scene.coralX, scene.coralY - coral.getHeight() / 2,
                    coral.getWidth() * (0.85 + pulse * 0.9), coral.getHeight() * (0.8 + pulse * 0.9), 0.2 + pulse * 0.3);
            AquariumSprites.blitFeet(g, coral, scene.coralX, scene.coralY);
        }
    }

    /** 像素光暈：疊 4 層由大到小的橢圓，越近中心越亮（與網頁 drawPixelHalo 的 4 階同一效果）。 */
    static void drawPixelHalo(Graphics2D g, Color color, double cx, double cy, double rx, double ry, double maxAlpha) {
        int ox = (int) Math.round(cx);
        int oy = (int) Math.round(cy);
        int hr = Math.max(2, (int) Math.round(rx));
        int vr = Math.max(2, (int) Math.round(ry));
        Composite old = g.getComposite();
        g.setColor(color);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,
                (float) Math.max(0, Math.min(1, maxAlpha / 4.0))));
        for (int band = 0; band < 4; band++) {
            double lim = 1 - band / 4.0;
            for (int y = -vr; y <= vr; y++) {
                double yy = y / (double) vr;
                double span = lim * lim - yy * yy;
                if (span < 0) {
                    continue;
                }
                int half = (int) Math.floor(Math.sqrt(span) * hr);
                g.fillRect(ox - half, oy + y, half * 2 + 1, 1);
            }
        }
        g.setComposite(old);
    }

    private static void drawPearls(Graphics2D g, AquariumSim.DecorFx fx, double t) {
        if (fx.pearls.isEmpty()) {
            return;
        }
        Composite old = g.getComposite();
        boolean twinkle = ((int) (t * 4) & 1) == 1;
        for (AquariumSim.Pearl p : fx.pearls) {
            float a = (float) Math.max(0, 1 - p.age / p.life);
            int x = (int) Math.round(p.x);
            int y = (int) Math.round(p.y);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a * 0.5f));
            g.setColor(PEARL_GLOW);
            g.fillRect(x - 2, y - 1, 5, 3);
            g.fillRect(x - 1, y - 2, 3, 5);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
            g.setColor(PEARL_MID);
            g.fillRect(x - 1, y - 1, 3, 3);
            g.setColor(PEARL);
            g.fillRect(x - 1, y - 1, 1, 1);
            if (twinkle) {
                g.fillRect(x, y - 3, 1, 1);
            }
        }
        g.setComposite(old);
    }

    private static void drawHearts(Graphics2D g, AquariumSim sim) {
        if (sim.hearts().isEmpty()) {
            return;
        }
        Composite old = g.getComposite();
        for (AquariumSim.Heart ht : sim.hearts()) {
            float a = (float) Math.max(0, Math.min(1, 1 - ht.age / ht.life));
            if (a <= 0.02f) {
                continue;
            }
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
            int x0 = (int) Math.round(ht.x) - 2;
            int y0 = (int) Math.round(ht.y) - 2;
            for (int y = 0; y < HEART_GRID.length; y++) {
                String row = HEART_GRID[y];
                for (int x = 0; x < row.length(); x++) {
                    char c = row.charAt(x);
                    if (c == '.') {
                        continue;
                    }
                    g.setColor(c == 'h' ? HEART_HI : HEART);
                    g.fillRect(x0 + x, y0 + y, 1, 1);
                }
            }
        }
        g.setComposite(old);
    }

    /** 夜燈：整缸調暗，只留貝殼燈一圈暖光（只影響自己的畫面）。 */
    private static void drawNightShade(Graphics2D g, AquariumBackdrop.Scene scene, AquariumSim.DecorFx fx, int w, int h) {
        if (!fx.night) {
            return;
        }
        Composite old = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, NIGHT_SHADE_ALPHA));
        g.setColor(NIGHT_SHADE);
        g.fillRect(0, 0, w, h);
        g.setComposite(old);
        drawPixelHalo(g, LAMP_GLOW, scene.lampX, scene.lampY - 9, 12 * 2.4, 9 * 2.2, 0.28);
    }

    /** 活著的底棲生物貼著缸底；遺體會浮起來，不算。 */
    private static boolean onFloor(AquariumSim.Swimmer s) {
        return !s.creature.dead() && (s.creature.bottomDweller() || "snail".equals(s.creature.species));
    }

    private static void creature(Graphics2D g, AquariumSim.Swimmer s, double time, int floor, boolean reduced) {
        String kind = s.creature.species;
        int x = (int) Math.round(s.x);
        int y = (int) Math.round(s.y);
        int frame = (int) Math.floor(time * 4 + s.phase) & 1;
        if (s.creature.dead()) {
            corpse(g, s, time);
            return;
        }
        if ("jelly".equals(kind)) {
            jelly(g, x, y, ("fry".equals(s.creature.stage) ? 0.7 : 1) * s.depthScale(), time + s.phase);
            return;
        }
        if ("snail".equals(kind) && AquariumSprites.sprite(kind, frame, s.dir) == null) {
            return;
        }
        // #1440 階段外觀：幼魚小而淡、長老魚稍大而深、帶斑點與鬍鬚
        String look = s.creature.look();
        double scale = s.creature.stageScale();
        boolean onFloor = s.creature.bottomDweller() || "snail".equals(kind);
        // #1472 明暗後製＋4 格擺尾；#1516 游動的魚依連續深度 z 變小、帶藍霧（省電時霧只分三階）
        double z = onFloor ? 0 : s.z;
        int fogStep = AquariumZ.fogStep(z, reduced);
        scale *= AquariumZ.scale(z);
        int tick = (int) Math.floor(time * 4 + s.phase);
        BufferedImage img = AquariumSprites.creatureAtFog(kind, tick, s.dir, look, fogStep);
        if (img == null) {
            img = AquariumSprites.creatureAtFog("tetra", tick, s.dir, look, fogStep);
        }
        double squash = onFloor ? 1 : AquariumZ.turnSquash(s.vz, AquariumZ.FISH_RATE, reduced);
        // #1474 河豚被逗鼓氣、從陶罐游出時由小變大
        scale *= pokeScale(s);
        if (img != null && z < AquariumZ.DEEP && (s.creature.visitor || s.creature.shiny)) {
            // 稀客淡青、閃亮長老淡金的像素光暈
            double gw = img.getWidth() * scale;
            double gh = img.getHeight() * scale;
            int gy = onFloor ? (int) Math.round(floor + 1 - gh / 2) : y;
            drawPixelHalo(g, s.creature.visitor ? VISITOR_GLOW : SHINY_GLOW, x, gy, gw * 0.95, gh * 1.05,
                    0.34 + 0.08 * Math.sin(time * 2.4 + s.phase));
        }
        int drawY = y;
        if (onFloor && s.lift > 0) {
            // #1572 清道夫貼在左右玻璃上往上爬：頭朝上、肚子貼著玻璃
            BufferedImage up = AquariumSprites.onGlass(img, s.wallSide);
            int ux = s.wallSide < 0 ? x - 1 + (int) Math.round(up.getWidth() * scale / 2)
                    : x + 1 - (int) Math.round(up.getWidth() * scale / 2);
            AquariumSprites.blitCenteredScaledXY(g, up, ux, y, scale, scale);
            drawY = y;
        } else if (onFloor) {
            AquariumSprites.blitFeetScaled(g, img, x, floor + 1, scale);
            drawY = floor + 1 - (img == null ? 0 : (int) Math.round(img.getHeight() * scale / 2));
        } else if ("seahorse".equals(kind)) {
            drawY = y + (int) Math.round(Math.sin(time * 2.6 + s.phase) * 2);
            AquariumSprites.blitCenteredScaledXY(g, img, x, drawY, scale * squash, scale);
        } else {
            AquariumSprites.blitCenteredScaledXY(g, img, x, y, scale * squash, scale);
        }
        if (img != null && "dark".equals(look)) {
            drawWhiskers(g, s.dir, x, drawY, (int) Math.round(img.getWidth() * scale), (int) Math.round(img.getHeight() * scale));
        }
        if (s.creature.shiny && ((int) (time * 4) + s.creature.variantSeed) % 3 == 0 && img != null) {
            g.setColor(new Color(255, 246, 200));
            g.fillRect(x - img.getWidth() / 2 + 1, y - img.getHeight() / 2, 1, 2);
        }
    }

    static final Color VISITOR_GLOW = new Color(0x9CF6FF);
    static final Color SHINY_GLOW = new Color(0xFFF0A8);

    /** 影子用的圖：有精靈用淡色幼魚，沒有（例如水母）就用物種圖示。 */
    static BufferedImage ghostImage(String species) {
        BufferedImage img = AquariumSprites.sprite(species, 0, 1, "pale");
        return img != null ? img : AquariumIcons.speciesImage(species);
    }

    /** 放魚模式：半透明的魚影子（畫在放大後的視圖座標上，zoom 為視圖相對畫布的放大倍率）。 */
    static void paintPlacementGhost(Graphics2D g, String species, int x, int y, double time, double zoom) {
        BufferedImage img = ghostImage(species);
        if (img == null) {
            return;
        }
        double bob = Math.sin(time * 3.2) * 1.5;
        java.awt.Composite prev = g.getComposite();
        g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER, 0.42f));
        double scale = 0.85 * Math.max(1.0, zoom);
        AquariumSprites.blitCenteredScaledXY(g, img, x, (int) Math.round(y + bob), scale, scale);
        g.setComposite(prev);
    }

    /** #1474 鼓氣（快速鼓起、慢慢消）與進場（0.7 → 1）的縮放倍率。 */
    static double pokeScale(AquariumSim.Swimmer s) {
        double k = 1;
        if (s.puff > 0 && "puffer".equals(s.creature.species)) {
            double t = AquariumSim.PUFF_TIME - s.puff;
            double env = Math.min(1, Math.min(t / 0.15, s.puff / 0.35));
            k *= 1 + (AquariumSim.PUFF_SCALE - 1) * Math.max(0, env);
        }
        if (s.enter > 0) {
            k *= 0.7 + 0.3 * (1 - s.enter / AquariumSim.ENTER_TIME);
        }
        return k;
    }

    static final Color WHISKER = new Color(0xD6DCE6);
    static final Color BONE = new Color(0xECE6D2);
    static final Color BONE_SHADE = new Color(0x9A927A);
    static final Color BONE_EYE = new Color(0x3A362C);

    /** #1440 長老魚的細鬍鬚：嘴邊兩根淡色小像素。 */
    static void drawWhiskers(Graphics2D g, int dir, int cx, int cy, int w, int h) {
        int d = dir < 0 ? -1 : 1;
        int hx = cx + d * (w / 2 - 1);
        int hy = cy + (int) Math.round(h * 0.12);
        g.setColor(WHISKER);
        g.fillRect(d > 0 ? hx : hx - 1, hy, 2, 1);
        g.fillRect(d > 0 ? hx + 1 : hx - 3, hy + 2, 2, 1);
    }

    /** #1440 遺體：翻白肚（灰白、上下顛倒）浮上水面，之後變成骨頭沉到沙上。 */
    private static void corpse(Graphics2D g, AquariumSim.Swimmer s, double time) {
        AquariumState.Creature c = s.creature;
        int x = (int) Math.round(s.x);
        int y = (int) Math.round(s.y);
        if (AquariumState.PHASE_BONES.equals(c.phase)) {
            drawBones(g, x, y, boneWidth(c, s.dir), s.dir);
            return;
        }
        if (AquariumState.PHASE_SURFACE.equals(c.phase)) {
            y += (int) Math.round(Math.sin(time * 1.3 + s.phase) * 0.9);
        }
        double scale = c.stageScale() * s.depthScale();
        if ("jelly".equals(c.species)) {
            drawJellyCorpse(g, x, y, scale);
            return;
        }
        BufferedImage img = AquariumSprites.sprite(c.species, 0, s.dir, "ghost");
        if (img == null) {
            img = AquariumSprites.sprite("tetra", 0, s.dir, "ghost");
        }
        AquariumSprites.blitCenteredScaled(g, img, x, y, scale, s.flip >= 0.5);
        if (s.flip < 1) {
            g.setColor(new Color(0xBFE9FF));
            g.fillRect(x + s.dir * 3, (int) Math.round(y - 4 - s.flip * 6), 1, 1);
        }
    }

    /** 骨頭的像素寬度（依精靈寬度與階段倍率）。 */
    static int boneWidth(AquariumState.Creature c, int dir) {
        BufferedImage img = "jelly".equals(c.species) ? null : AquariumSprites.sprite(c.species, 0, dir);
        int w = img == null ? 10 : img.getWidth();
        return Math.max(7, Math.min(22, (int) Math.round(w * c.stageScale() * 0.95)));
    }

    /**
     * 畫一副像素魚骨（頭骨、脊椎、肋骨、尾鰭），與網頁 drawBones 同一個形狀；dir 為頭朝向。
     * 回傳畫了幾個像素矩形（測試用）。
     */
    static int drawBones(Graphics2D g, int cx, int cy, int width, int dir) {
        int d = dir < 0 ? -1 : 1;
        int w = Math.max(7, width);
        int x0 = cx - w / 2;
        int[] n = {0};
        java.util.function.Consumer<Object[]> px = a -> {
            int gx = (Integer) a[1];
            int gy = (Integer) a[2];
            int gw = (Integer) a[3];
            int gh = (Integer) a[4];
            int rx = d > 0 ? x0 + gx : x0 + w - gx - gw;
            g.setColor((Color) a[0]);
            g.fillRect(rx, cy + gy, gw, gh);
            n[0]++;
        };
        px.accept(new Object[] {BONE_SHADE, 1, 2, w - 2, 1});
        px.accept(new Object[] {BONE, 3, 0, w - 7, 1});
        for (int i = 4; i < w - 4; i += 2) {
            px.accept(new Object[] {BONE, i, -1, 1, 1});
            px.accept(new Object[] {BONE, i, 1, 1, 1});
        }
        px.accept(new Object[] {BONE, w - 4, -1, 3, 3});
        px.accept(new Object[] {BONE_EYE, w - 3, 0, 1, 1});
        px.accept(new Object[] {BONE, w - 1, 0, 1, 1});
        px.accept(new Object[] {BONE, 0, -1, 1, 1});
        px.accept(new Object[] {BONE, 1, 0, 1, 1});
        px.accept(new Object[] {BONE, 0, 1, 1, 1});
        px.accept(new Object[] {BONE, 2, 0, 1, 1});
        return n[0];
    }

    private static void drawJellyCorpse(Graphics2D g, int cx, int cy, double scale) {
        double sc = scale > 0 ? scale : 1;
        int w = Math.max(5, (int) Math.round(9 * sc));
        int x = cx - w / 2;
        Composite old = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.75f));
        g.setColor(new Color(0xD4DBE6));
        g.fillRect(x, cy, w, 1);
        g.setColor(new Color(0xBCC6D4));
        g.fillRect(x + 1, cy + 1, w - 2, 1);
        g.fillRect(x + 1, cy - 1, 1, 1);
        g.fillRect(x + w - 2, cy - 1, 1, 1);
        g.fillRect(x + w / 2, cy - 2, 1, 2);
        g.setComposite(old);
    }

    /**
     * #1516 畫某一層深度（0 前、1 中、2 深）的游動生物、潛水艇與魚雷：同一層依 z 由深到淺排序，
     * 深的先畫、被淺的擋住。最多十幾隻，排序很便宜。
     */
    private static void drawBand(Graphics2D g, AquariumSim sim, double time, int band, boolean reduced) {
        List<Object> items = new ArrayList<>();
        for (AquariumSim.Swimmer s : sim.swimmers()) {
            // 遺體一律畫在最前層（浮到水面、沉到沙上都看得到）
            int b = s.creature.dead() ? 0 : AquariumZ.band(s.z);
            if (!onFloor(s) && b == band) {
                items.add(s);
            }
        }
        for (AquariumSubmarine m : sim.remoteSubs()) {
            if (AquariumZ.band(m.z) == band) {
                items.add(m);
            }
        }
        AquariumSubmarine own = sim.sub();
        if (AquariumZ.band(own.z) == band) {
            items.add(own);
        }
        items.sort((a, b) -> Double.compare(zOf(b, own), zOf(a, own)));
        for (Object o : items) {
            if (o instanceof AquariumSim.Swimmer) {
                creature(g, (AquariumSim.Swimmer) o, time, sim.floor(), reduced);
            } else {
                drawOneSub(g, (AquariumSubmarine) o, time, reduced);
            }
        }
        List<AquariumTorpedo> torps = new ArrayList<>();
        for (AquariumTorpedo t : sim.torpedoes()) {
            if ((Double.isFinite(t.z) ? AquariumZ.band(t.z) : 0) == band) {
                torps.add(t);
            }
        }
        AquariumTorpedo.paint(g, torps, time);
        if (AquariumZ.band(own.z) == band && own.mode == AquariumSubmarine.Mode.DRIVE && !sim.remoteSubs().isEmpty()) {
            // 同缸有別人的艇時，在自己那台上方點一個小白箭頭
            int x = (int) Math.round(own.drawX());
            int top = (int) Math.round(own.drawY(time) - AquariumSubmarine.H / 2 * AquariumZ.scale(own.z)) - 4;
            g.setColor(new Color(0xF4FBFF));
            g.fillRect(x - 2, top, 5, 1);
            g.fillRect(x - 1, top + 1, 3, 1);
            g.fillRect(x, top + 2, 1, 1);
        }
    }

    /** 排序用的深度；同深度時自己那台畫在最上面。 */
    private static double zOf(Object o, AquariumSubmarine own) {
        if (o instanceof AquariumSim.Swimmer) {
            return ((AquariumSim.Swimmer) o).z;
        }
        AquariumSubmarine m = (AquariumSubmarine) o;
        return m == own ? m.z - 1e-6 : m.z;
    }

    private static void drawOneSub(Graphics2D g, AquariumSubmarine sub, double time, boolean reduced) {
        int x = (int) Math.round(sub.drawX());
        int y = (int) Math.round(sub.drawY(time));
        int dir = sub.dir < 0 ? -1 : 1;
        // #1573 潛水員踢蛙鞋：游快踢得快，停著也慢慢踢水
        int frame = (int) Math.floor(time * (sub.speed() > 14 ? 10 : 4)) & 3;
        // #1516 深處的艇變小、帶水色的霧；前後潛時微微壓扁像斜著潛
        BufferedImage img = AquariumZ.subSprite(frame, dir, sub.slot, AquariumZ.fogStep(sub.z, reduced));
        if (sub.sunk) {
            // #1573 被擊中：頭朝上、不踢水，跟著氧氣瓶的泡泡往上飄
            img = AquariumBattleArt.floatingUp(AquariumZ.subSprite(1, dir, sub.slot, AquariumZ.fogStep(sub.z, reduced)), dir);
        }
        double k = AquariumZ.scale(sub.z);
        if (k > 0.999 && Math.abs(sub.vz) < 1e-3) {
            AquariumSprites.blitCentered(g, img, x, y);
            return;
        }
        double sq = AquariumZ.turnSquash(sub.vz, AquariumZ.SUB_RATE, reduced);
        AquariumSprites.blitCenteredScaledXY(g, img, x, y, k * sq, k);
    }

    static final Color BEAM_WARM = new Color(0xFFD680);
    static final Color BEAM_SPOT = new Color(0xFFD98A);
    private static final java.util.Map<Integer, BufferedImage> BEAM_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * #1469 預先畫好的往右探照燈錐：越遠越淡越寬，外圈棋盤抖色（對齊網頁 buildSubArt）。
     * 依長度快取，之後每幀只 drawImage。
     */
    static BufferedImage beamImage(int len) {
        return BEAM_CACHE.computeIfAbsent(len, AquariumArt::buildBeam);
    }

    private static BufferedImage buildBeam(int len) {
        int hh = (int) Math.round(1 + len * 0.32) * 2 + 3;
        int mid = (hh - 1) / 2;
        BufferedImage img = new BufferedImage(len, hh, BufferedImage.TYPE_INT_ARGB);
        int rgb = BEAM_WARM.getRGB() & 0xFFFFFF;
        for (int i = 0; i < len; i++) {
            int half = (int) Math.round(1 + (i + 1) * 0.32);
            double fade = 1 - (i + 1) / (double) len;
            for (int dy = -half; dy <= half; dy++) {
                double edge = Math.abs(dy) / (double) Math.max(1, half);
                if (edge > 0.55 && ((i + dy) & 1) != 0) {
                    continue;
                }
                int y = mid + dy;
                if (y < 0 || y >= hh) {
                    continue;
                }
                int a = (int) Math.round(255 * fade * (1 - edge * 0.6));
                img.setRGB(i, y, (a << 24) | rgb);
            }
        }
        return img;
    }

    /** 每台艇的頭燈光錐（白天淡、夜間亮），碰到沙地時打出三排暖色光斑。 */
    private static void drawHeadlights(Graphics2D g, AquariumSim sim, double time, int h) {
        int len = sim.beamLength();
        BufferedImage beam = beamImage(len);
        int mid = (beam.getHeight() - 1) / 2;
        int top = AquariumBackdrop.SURFACE + 1;
        int floorY = sim.floor() + 1;
        java.awt.Shape oldClip = g.getClip();
        Composite old = g.getComposite();
        g.clipRect(0, top, sim.width(), Math.max(1, floorY + 3 - top));
        for (AquariumSubmarine m : sim.allSubs()) {
            double a = sim.beamStrength(m);
            if (!(a > 0) || m.sunk) {
                continue;
            }
            int dir = m.dir < 0 ? -1 : 1;
            int nx = (int) Math.round(m.drawX() + dir * (AquariumSubmarine.W / 2));
            int ny = (int) Math.round(m.drawY(time) + 1);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.min(0.9, a * 1.15)));
            if (dir > 0) {
                g.drawImage(beam, nx, ny - mid, null);
            } else {
                g.drawImage(beam, nx, ny - mid, nx - len, ny - mid + beam.getHeight(),
                        0, 0, len, beam.getHeight(), null);
            }
            // 光錐打在沙地上的暖色亮斑
            int reach = (int) Math.round(nx + dir * len * 0.62);
            if (Math.abs(floorY - ny) < beam.getHeight() * 0.7) {
                g.setColor(BEAM_SPOT);
                for (int k = 0; k < 3; k++) {
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,
                            (float) Math.max(0, Math.min(0.5, a * (0.5 - k * 0.14)))));
                    int half = 9 - k * 3;
                    g.fillRect(reach - half, floorY + k, half * 2, 1);
                }
            }
        }
        g.setComposite(old);
        g.setClip(oldClip);
    }

    private static void jelly(Graphics2D g, int cx, int top, double scale, double t) {
        double pulse = 0.5 + 0.5 * Math.sin(t * 2.2);
        int bw = Math.max(5, (int) Math.round((15 - Math.round(pulse * 4)) * scale));
        int bh = Math.max(3, (int) Math.round((7 + Math.round(pulse * 3)) * scale));
        int[] rows = new int[bh];
        for (int r = 0; r < bh; r++) {
            double u = (bh - r - 0.5) / bh;
            rows[r] = Math.max(1, (int) Math.round((bw / 2.0) * Math.sqrt(Math.max(0, 1 - u * u * 0.92))));
        }
        Composite old = g.getComposite();
        int rimY = top + bh;
        int[] strands = scale < 0.8 ? new int[] {-3, -1, 1, 3} : new int[] {-5, -3, -1, 1, 3, 5};
        for (int i = 0; i < strands.length; i++) {
            int sx = strands[i];
            int len = (int) Math.round((13 + ((i * 5) % 8)) * scale) - (int) Math.round(pulse * 3 * scale);
            for (int k = 0; k < len; k++) {
                int wave = (int) Math.round(Math.sin(t * 2.2 + i * 1.3 + k * 0.35) * (k / (double) Math.max(1, len)) * 3.6);
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,
                        (float) Math.max(0.15, 0.85 - (k / (double) Math.max(1, len)) * 0.65)));
                g.setColor(k % 4 == 0 ? JELLY_LIGHT : JELLY_FILL);
                g.fillRect(cx + sx + wave, rimY + k, 1, 1);
            }
        }
        for (int i = 0; i < 2; i++) {
            int sx = i == 0 ? -1 : 1;
            int len = (int) Math.round(9 * scale) - (int) Math.round(pulse * 2);
            for (int k = 0; k < len; k++) {
                int wave = (int) Math.round(Math.sin(t * 1.2 + i * 2 + k * 0.4) * (k / (double) Math.max(1, len)) * 1.5);
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.7f));
                g.setColor(JELLY_ARM);
                g.fillRect(cx + sx + wave - (sx < 0 ? 1 : 0), rimY + k, 2, 1);
            }
        }
        for (int r = 0; r < bh; r++) {
            int hw = rows[r];
            int y = top + r;
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.78f));
            g.setColor(JELLY_FILL);
            g.fillRect(cx - hw, y, hw * 2, 1);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.95f));
            g.setColor(JELLY_OUTLINE);
            g.fillRect(cx - hw, y, 1, 1);
            g.fillRect(cx + hw - 1, y, 1, 1);
            if (r == 0) {
                g.fillRect(cx - hw, y, hw * 2, 1);
            }
            if (r == 1 || r == 2) {
                g.setColor(JELLY_LIGHT);
                g.fillRect(cx - hw + 2, y, Math.max(1, (int) Math.round(hw * 0.6)), 1);
            }
        }
        g.setComposite(old);
    }

    private static void drawFrond(Graphics2D g, AquariumBackdrop.Layout L, AquariumBackdrop.Frond f, double t) {
        int base = L.sandTop + 2;
        Color dark = f.back ? KELP_BACK_DARK : KELP_DARK;
        Color main = f.back ? KELP_BACK : KELP;
        Color light = f.back ? KELP_BACK_LIGHT : KELP_LIGHT;
        for (int k = 0; k < f.h; k++) {
            double u = k / (double) f.h;
            double sway = Math.sin(t * 0.8 + f.phase + k * 0.09) * Math.pow(u, 1.3) * f.amp
                    + Math.sin(t * 1.7 + k * 0.2 + f.phase) * 0.6 * u;
            int x = (int) Math.round(f.x + sway);
            int y = base - k;
            int thick = k > f.h - 6 ? 1 : f.thick;
            g.setColor(main);
            g.fillRect(x, y, thick, 1);
            g.setColor(dark);
            g.fillRect(x + thick, y, 1, 1);
            if (thick > 1) {
                g.setColor(light);
                g.fillRect(x, y, 1, 1);
            }
            if (k > 3 && k < f.h - 3 && k % 5 == 0) {
                boolean side = ((k / 5) % 2) == 0;
                g.setColor(main);
                if (side) {
                    g.fillRect(x + thick + 1, y - 1, 2, 1);
                    g.setColor(light);
                    g.fillRect(x + thick + 1, y - 2, 1, 1);
                } else {
                    g.fillRect(x - 2, y - 1, 2, 1);
                    g.setColor(light);
                    g.fillRect(x - 2, y - 2, 1, 1);
                }
            }
        }
    }

    private static void drawTufts(Graphics2D g, AquariumBackdrop.Layout L, AquariumBackdrop.Scene scene, double t) {
        int base = L.sandTop + 3;
        for (AquariumBackdrop.Tuft tuft : scene.tufts) {
            for (int b = 0; b < tuft.blades; b++) {
                int bx = tuft.x + b * 2 - tuft.blades;
                int bh = tuft.h + ((b * 3) % 4);
                for (int k = 0; k < bh; k++) {
                    double u = k / (double) bh;
                    int sway = (int) Math.round(Math.sin(t * 1.1 + tuft.phase + b) * u * 1.6
                            + (b - tuft.blades / 2.0) * u * 0.8);
                    g.setColor(k > bh - 2 ? GRASS_LIGHT : k < 2 ? GRASS_DARK : GRASS);
                    g.fillRect(bx + sway, base - k, 1, 1);
                }
            }
        }
    }

    private static void drawShafts(Graphics2D g, AquariumBackdrop.Layout L, AquariumBackdrop.Scene scene,
                                   double t, boolean back, double boost) {
        Composite old = g.getComposite();
        for (AquariumBackdrop.Shaft s : scene.shafts) {
            if (back) {
                double sway = Math.sin(t * 0.12 + s.phase * 1.3) * 6;
                double flicker = 0.8 + 0.2 * Math.sin(t * 0.3 + s.phase);
                for (int y = L.surface; y < L.sandTop; y += 3) {
                    double fade = 1 - (y - L.surface) / (double) (L.sandTop - L.surface);
                    float a = (float) Math.min(1, fade * 0.11 * flicker * boost);
                    if (a <= 0.01f) {
                        continue;
                    }
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
                    g.setColor(SHAFT);
                    int x = (int) Math.round(s.x + 7 + sway + (y - L.surface) * s.slant * 0.7);
                    g.fillRect(x, y, Math.max(2, (int) Math.round(s.width * 1.8)), 3);
                }
            } else {
                double flicker = 0.75 + 0.25 * Math.sin(t * 0.5 + s.phase);
                double sway = Math.sin(t * 0.21 + s.phase) * 4;
                for (int y = L.surface; y < L.sandTop; y += 2) {
                    double fade = 1 - (y - L.surface) / (double) (L.sandTop - L.surface);
                    float a = (float) Math.min(1, fade * fade * 0.2 * flicker * boost);
                    if (a <= 0.01f) {
                        continue;
                    }
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
                    g.setColor(SHAFT);
                    int x = (int) Math.round(s.x + sway + (y - L.surface) * s.slant);
                    g.fillRect(x, y, s.width, 2);
                }
            }
        }
        g.setComposite(old);
    }

    private static void drawSurface(Graphics2D g, AquariumBackdrop.Layout L, double t) {
        Composite old = g.getComposite();
        for (int y = 0; y <= L.surface; y++) {
            for (int x = 0; x < L.width; x++) {
                double v = Math.sin(x * 0.42 + t * 2.1 + y * 0.9) + Math.sin(x * 0.17 - t * 1.3 + y * 1.7);
                if (y == L.surface) {
                    if (v > 1.25) {
                        g.setColor(SURFACE_MID);
                        g.fillRect(x, y, 1, 1);
                    }
                    continue;
                }
                Color col = SURFACE_LO;
                if (v > 1.3) {
                    col = SURFACE_HI;
                } else if (v > 0.45) {
                    col = SURFACE_MID;
                }
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,
                        y == 0 ? 0.95f : (float) (0.85 - y * 0.08)));
                g.setColor(col);
                g.fillRect(x, y, 1, 1);
            }
        }
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.45f));
        g.setColor(SURFACE_HI);
        for (int i = 0; i < 14; i++) {
            int x = Math.floorMod(i * 37 + (int) Math.floor(t * 6 + i * 3), Math.max(1, L.width));
            int y = L.surface + 2 + ((i * 13) % 9);
            if (Math.sin(t * 3 + i * 1.7) > 0.55) {
                g.fillRect(x, y, 2, 1);
            }
        }
        g.setComposite(old);
    }
}
