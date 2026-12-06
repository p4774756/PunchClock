package com.example.plugin.aquarium;

import java.util.Random;

/**
 * #1473 缸底的小住民（對齊網頁 pixel-aquarium-hermit.js、pixel-aquarium-snail.js）：
 * 破罐裡的寄居蟹（飼料落在罐子附近會出來夾，被點或潛水艇靠近就縮回去），
 * 以及一隻會爬左右玻璃、啃青苔與剩飼料的蘋果螺。每位觀看者各養一份、不同步；
 * 用自己的亂數，不影響主模擬的決定性。
 */
final class AquariumCritters {

    static final int HERMIT_W = 12;
    static final int HERMIT_H = 8;
    static final double HERMIT_SPEED = 7;
    static final double HERMIT_RETURN_SPEED = 10;
    static final double HERMIT_EAT_TIME = 1.1;
    static final double HERMIT_WANDER_MIN = 45;
    static final double HERMIT_WANDER_SPAN = 45;
    static final double HERMIT_SCARE_HIDE = 4;
    static final double HERMIT_BLINK_TIME = 0.16;
    static final double HERMIT_LURE_FACTOR = 3.4;
    static final double HERMIT_LURE_MIN = 30;
    /** 潛水艇開到這麼近（水平）且夠低就嚇到寄居蟹。 */
    static final double SUB_SCARE_X = 22;
    static final double SUB_SCARE_Y = 30;

    static final double SNAIL_SPEED = 3;
    static final double SNAIL_EAT_TIME = 2.4;
    static final double SNAIL_ALGAE_TIME = 4.5;
    static final int SNAIL_WALL_INSET = 4;
    static final double SNAIL_WALL_REACH = 0.55;
    static final double SNAIL_FLOOR_ALGAE_REACH = 18;

    enum HermitMode { PEEK, HIDE, OUT, EAT, WANDER, FLEE, RETURN }

    enum SnailMode { CRAWL, FOOD, EAT, ALGAE, SCRUB, CLIMB }

    final Random rnd = new Random(1305);
    /** 測試只看魚和飼料時可以關掉（寄居蟹與螺會吃剩飼料）。 */
    boolean active = true;

    // ---------------------------------------------------------------- 寄居蟹
    HermitMode hermitMode = HermitMode.PEEK;
    double hermitX = Double.NaN;
    int hermitDir = -1;
    double hermitAnim;
    double hermitBlink;
    double hermitBlinkTimer = 1.5 + rnd.nextDouble() * 3;
    double hermitAntenna;
    double hermitIdle;
    double hermitWanderAfter = HERMIT_WANDER_MIN + rnd.nextDouble() * HERMIT_WANDER_SPAN;
    AquariumSim.Food hermitTarget;
    double hermitTargetX;
    double hermitPause;
    double hermitEating;
    double hermitHide;
    int hermitMeals;

    // ---------------------------------------------------------------- 蘋果螺
    SnailMode snailMode = SnailMode.CRAWL;
    boolean snailOnWall;
    int snailSide = -1;
    double snailX = Double.NaN;
    double snailY;
    int snailDir = 1;
    boolean snailUp = true;
    double snailAnim;
    Double snailTargetX;
    double snailTargetY;
    Object snailTarget;
    double snailTimer;
    double snailPause = 1 + rnd.nextDouble() * 2;
    double snailNextClimb = 50 + rnd.nextDouble() * 60;
    int snailMeals;
    int snailCleaned;
    private int lastW;

    /** 罐子洞口：{x, y, rx, ry, peekY}。 */
    static double[] home(AquariumSim sim) {
        AquariumBackdrop.Scene sc = sim.scene();
        AquariumBackdrop.Pot pot = sc.pot;
        double rx = pot.r * 0.46;
        double ry = pot.r * 0.5;
        double x = pot.cx - pot.r * 0.2;
        double y = pot.cy + pot.r * 0.18;
        return new double[] {x, y, rx, ry, Math.min(sim.floor() - 2, Math.round(y + ry * 0.45))};
    }

    static double lureRadius(AquariumSim sim) {
        return Math.max(HERMIT_LURE_MIN, sim.scene().pot.r * HERMIT_LURE_FACTOR);
    }

    /** 視窗大小改變：在洞外的等比例搬，螺回到地板或牆上。 */
    private void fitWidth(AquariumSim sim) {
        int w = sim.width();
        if (lastW == w) {
            return;
        }
        double sx = lastW == 0 ? 1 : w / (double) lastW;
        lastW = w;
        if (Double.isNaN(hermitX) || hermitMode == HermitMode.PEEK || hermitMode == HermitMode.HIDE) {
            hermitX = home(sim)[0];
        } else {
            hermitX = AquariumSim.clamp(hermitX * sx, 6, w - 6);
        }
        if (Double.isNaN(snailX)) {
            snailX = AquariumSim.clamp(w * (0.18 + rnd.nextDouble() * 0.2), 8, w - 8);
            snailY = sim.floor();
            snailDir = rnd.nextBoolean() ? 1 : -1;
        } else if (snailOnWall) {
            snailX = wallX(sim, snailSide);
        } else {
            snailX = AquariumSim.clamp(snailX * sx, 6, w - 6);
            snailY = sim.floor();
        }
        if (snailTargetX != null) {
            snailTargetX = AquariumSim.clamp(snailTargetX * sx, 6, w - 6);
        }
    }

    void step(AquariumSim sim, double dt, boolean withSnail) {
        fitWidth(sim);
        stepHermit(sim, dt);
        if (withSnail) {
            stepSnail(sim, dt);
        }
    }

    // ---------------------------------------------------------------- 寄居蟹

    AquariumSim.Food lurePellet(AquariumSim sim) {
        double[] h = home(sim);
        double radius = lureRadius(sim);
        AquariumBackdrop.Layout L = new AquariumBackdrop.Layout(sim.width(), sim.height());
        double floorZone = L.swimTop + (L.sandTop - L.swimTop) * 0.35;
        AquariumSim.Food best = null;
        double bd = Double.MAX_VALUE;
        for (AquariumSim.Food f : sim.food()) {
            if (!f.settled && f.y < floorZone) {
                continue;
            }
            if (Math.abs(f.x - h[0]) > radius) {
                continue;
            }
            double d = Math.abs(f.x - hermitX);
            if (d < bd) {
                bd = d;
                best = f;
            }
        }
        return best;
    }

    /** 嚇到寄居蟹：馬上縮回罐子，躲一陣子。 */
    void scareHermit() {
        hermitHide = HERMIT_SCARE_HIDE;
        releaseClaim();
        hermitTarget = null;
        hermitEating = 0;
        if (hermitMode == HermitMode.PEEK || hermitMode == HermitMode.HIDE) {
            hermitMode = HermitMode.HIDE;
        } else {
            hermitMode = HermitMode.FLEE;
        }
    }

    /** 點到寄居蟹露出來的部分了嗎。 */
    boolean hitHermit(AquariumSim sim, double x, double y) {
        fitWidth(sim);
        if (hermitMode == HermitMode.HIDE) {
            return false;
        }
        double[] h = home(sim);
        if (hermitMode == HermitMode.PEEK) {
            return Math.abs(x - h[0]) <= 5 && Math.abs(y - h[4]) <= 5;
        }
        int g = sim.floor();
        return Math.abs(x - hermitX) <= HERMIT_W / 2.0 + 1 && y >= g - HERMIT_H - 2 && y <= g + 2;
    }

    /** 魚雷離寄居蟹這麼近（格）就嚇到。 */
    static final double TORPEDO_SCARE_R = 20;

    /** 有沒有潛水艇或魚雷靠近寄居蟹（x 為牠露出來的位置）。 */
    static boolean threatNear(AquariumSim sim, double hx) {
        int g = sim.floor();
        for (AquariumSubmarine m : sim.allSubs()) {
            if (Math.abs(m.x - hx) < SUB_SCARE_X && m.y > g - SUB_SCARE_Y) {
                return true;
            }
        }
        for (AquariumTorpedo t : sim.torpedoes()) {
            if (Math.hypot(t.x - hx, t.y - (g - 4)) < TORPEDO_SCARE_R) {
                return true;
            }
        }
        return false;
    }

    private void claim(AquariumSim sim, AquariumSim.Food f) {
        if (hermitTarget != null && hermitTarget != f) {
            hermitTarget.hermitClaim = false;
        }
        hermitTarget = f;
        if (f != null && (f.settled || f.y >= sim.floor() - 16)) {
            f.hermitClaim = true;
        }
    }

    private void releaseClaim() {
        if (hermitTarget != null) {
            hermitTarget.hermitClaim = false;
        }
    }

    private boolean hermitToward(double tx, double speed, double dt) {
        double dx = tx - hermitX;
        double st = speed * dt;
        if (Math.abs(dx) <= st) {
            hermitX = tx;
            return true;
        }
        hermitDir = dx > 0 ? 1 : -1;
        hermitX += hermitDir * st;
        hermitAnim += dt * 6;
        return false;
    }

    private void stepHermit(AquariumSim sim, double dt) {
        double[] h = home(sim);
        int w = sim.width();
        hermitAntenna += dt * 3;
        if (hermitBlink > 0) {
            hermitBlink = Math.max(0, hermitBlink - dt);
        }
        hermitBlinkTimer -= dt;
        if (hermitBlinkTimer <= 0) {
            hermitBlink = HERMIT_BLINK_TIME;
            hermitBlinkTimer = 2 + rnd.nextDouble() * 4;
        }
        if (hermitHide > 0) {
            hermitHide = Math.max(0, hermitHide - dt);
        }
        // 任何一艘潛水艇（自己的或同缸別人的）開近、或泡泡魚雷飛近，就縮回去（#1469 多艇／#1468 魚雷）
        boolean exposed = hermitMode != HermitMode.HIDE;
        double hx = hermitMode == HermitMode.PEEK ? h[0] : hermitX;
        if (exposed && hermitMode != HermitMode.FLEE && threatNear(sim, hx)) {
            scareHermit();
        }
        AquariumSim.Food lure = hermitHide > 0 ? null : lurePellet(sim);
        switch (hermitMode) {
            case HIDE:
                hermitX = h[0];
                if (hermitHide <= 0) {
                    hermitMode = HermitMode.PEEK;
                }
                break;
            case PEEK:
                hermitX = h[0];
                hermitIdle += dt;
                if (lure != null) {
                    hermitMode = HermitMode.OUT;
                    claim(sim, lure);
                    hermitIdle = 0;
                } else if (hermitIdle >= hermitWanderAfter) {
                    hermitMode = HermitMode.WANDER;
                    hermitIdle = 0;
                    int side = rnd.nextDouble() < 0.5 ? -1 : 1;
                    hermitTargetX = AquariumSim.clamp(h[0] + side * (10 + rnd.nextDouble() * 16), 8, w - 8);
                    hermitWanderAfter = HERMIT_WANDER_MIN + rnd.nextDouble() * HERMIT_WANDER_SPAN;
                }
                break;
            case OUT:
                if (hermitTarget == null || !sim.food().contains(hermitTarget)) {
                    hermitTarget = null;
                    claim(sim, lure);
                    if (hermitTarget == null) {
                        hermitMode = HermitMode.RETURN;
                        break;
                    }
                } else {
                    claim(sim, hermitTarget);
                }
                if (hermitToward(hermitTarget.x, HERMIT_SPEED, dt) && hermitTarget.settled) {
                    hermitMode = HermitMode.EAT;
                    hermitEating = HERMIT_EAT_TIME;
                }
                break;
            case EAT:
                hermitEating -= dt;
                hermitAnim += dt * 2;
                if (hermitTarget != null && !sim.food().contains(hermitTarget)) {
                    hermitTarget = null;
                    claim(sim, lure);
                    hermitMode = lure != null ? HermitMode.OUT : HermitMode.RETURN;
                    break;
                }
                if (hermitEating <= 0) {
                    if (hermitTarget != null) {
                        sim.removeFood(hermitTarget);
                    }
                    hermitMeals++;
                    hermitTarget = null;
                    AquariumSim.Food next = lurePellet(sim);
                    hermitMode = next != null ? HermitMode.OUT : HermitMode.RETURN;
                    claim(sim, next);
                }
                break;
            case WANDER:
                if (lure != null) {
                    hermitMode = HermitMode.OUT;
                    claim(sim, lure);
                    break;
                }
                if (hermitPause > 0) {
                    hermitPause -= dt;
                    if (hermitPause <= 0) {
                        hermitMode = HermitMode.RETURN;
                    }
                    break;
                }
                if (hermitToward(hermitTargetX, HERMIT_SPEED * 0.8, dt)) {
                    hermitPause = 1.2 + rnd.nextDouble() * 1.5;
                }
                break;
            case FLEE:
                if (hermitToward(h[0], HERMIT_RETURN_SPEED * 1.8, dt)) {
                    hermitMode = HermitMode.HIDE;
                }
                break;
            case RETURN:
            default:
                if (lure != null) {
                    hermitMode = HermitMode.OUT;
                    claim(sim, lure);
                    break;
                }
                if (hermitToward(h[0], HERMIT_RETURN_SPEED, dt)) {
                    hermitMode = HermitMode.PEEK;
                    hermitIdle = 0;
                }
                break;
        }
    }

    // ---------------------------------------------------------------- 蘋果螺

    static double wallX(AquariumSim sim, int side) {
        return side < 0 ? SNAIL_WALL_INSET : sim.width() - SNAIL_WALL_INSET;
    }

    private AquariumSim.Food snailFood(AquariumSim sim) {
        AquariumSim.Food best = null;
        double bd = Double.MAX_VALUE;
        for (AquariumSim.Food f : sim.food()) {
            if (!f.settled || f.hermitClaim) {
                continue;
            }
            double d = Math.abs(f.x - snailX);
            if (d < bd) {
                bd = d;
                best = f;
            }
        }
        return best;
    }

    /** 爬得到的青苔：{surface 0 地板／1 牆, side, x, y}；爬不到回 null。 */
    static double[] reachable(AquariumSim sim, AquariumSim.Algae a) {
        AquariumBackdrop.Layout L = new AquariumBackdrop.Layout(sim.width(), sim.height());
        int floor = sim.floor();
        int w = sim.width();
        if (a.y >= floor - SNAIL_FLOOR_ALGAE_REACH && a.y <= floor + 2) {
            return new double[] {0, 0, AquariumSim.clamp(a.x, 6, w - 6), floor};
        }
        double minY = floor - (floor - L.swimTop) * SNAIL_WALL_REACH;
        if (a.y >= minY && a.y < floor) {
            if (a.x <= 14) {
                return new double[] {1, -1, wallX(sim, -1), a.y};
            }
            if (a.x >= w - 14) {
                return new double[] {1, 1, wallX(sim, 1), a.y};
            }
        }
        return null;
    }

    private boolean crawl(double tx, double dt, double speed) {
        double dx = tx - snailX;
        double st = speed * dt;
        snailAnim += dt * 2.5;
        if (Math.abs(dx) <= st) {
            snailX = tx;
            return true;
        }
        snailDir = dx > 0 ? 1 : -1;
        snailX += snailDir * st;
        return false;
    }

    private boolean climb(double ty, double dt, double speed) {
        double dy = ty - snailY;
        double st = speed * dt;
        snailAnim += dt * 2.5;
        if (Math.abs(dy) <= st) {
            snailY = ty;
            return true;
        }
        snailUp = dy < 0;
        snailY += (dy > 0 ? 1 : -1) * st;
        return false;
    }

    private boolean goFloor(AquariumSim sim, double tx, double dt) {
        int ground = sim.floor();
        if (snailOnWall) {
            if (climb(ground, dt, SNAIL_SPEED * 1.2)) {
                snailOnWall = false;
                snailY = ground;
            }
            return false;
        }
        snailY = ground;
        return crawl(tx, dt, SNAIL_SPEED);
    }

    private boolean goWall(AquariumSim sim, int side, double ty, double dt) {
        double wx = wallX(sim, side);
        if (snailOnWall && snailSide == side) {
            return climb(ty, dt, SNAIL_SPEED);
        }
        if (snailOnWall) {
            goFloor(sim, wx, dt);
            return false;
        }
        if (crawl(wx, dt, SNAIL_SPEED)) {
            snailOnWall = true;
            snailSide = side;
            snailDir = side;
        }
        return false;
    }

    private void stepSnail(AquariumSim sim, double dt) {
        int w = sim.width();
        int floor = sim.floor();
        AquariumBackdrop.Layout L = new AquariumBackdrop.Layout(sim.width(), sim.height());
        snailNextClimb -= dt;
        if (snailMode == SnailMode.EAT || snailMode == SnailMode.SCRUB) {
            boolean gone = snailTarget == null || (snailMode == SnailMode.EAT
                    ? !sim.food().contains(snailTarget) : !sim.algae().contains(snailTarget));
            if (gone) {
                snailMode = SnailMode.CRAWL;
                snailTarget = null;
                snailPause = 0.8;
                return;
            }
            snailTimer -= dt;
            snailAnim += dt * 0.8;
            if (snailTimer <= 0) {
                if (snailMode == SnailMode.EAT) {
                    sim.removeFood((AquariumSim.Food) snailTarget);
                    snailMeals++;
                } else {
                    sim.eatAlgae((AquariumSim.Algae) snailTarget);
                    snailCleaned++;
                }
                snailTarget = null;
                snailMode = SnailMode.CRAWL;
                snailPause = 1.5 + rnd.nextDouble() * 2;
            }
            return;
        }
        AquariumSim.Food food = snailFood(sim);
        if (food != null) {
            snailMode = SnailMode.FOOD;
            snailTarget = food;
            if (goFloor(sim, AquariumSim.clamp(food.x, 6, w - 6), dt) && Math.abs(food.x - snailX) <= 2) {
                snailMode = SnailMode.EAT;
                snailTimer = SNAIL_EAT_TIME;
            }
            return;
        }
        AquariumSim.Algae best = null;
        double[] spot = null;
        double bd = Double.MAX_VALUE;
        for (AquariumSim.Algae a : sim.algae()) {
            double[] sp = reachable(sim, a);
            if (sp == null) {
                continue;
            }
            double d = Math.abs(sp[2] - snailX) + Math.abs(sp[3] - snailY);
            if (d < bd) {
                bd = d;
                best = a;
                spot = sp;
            }
        }
        if (best != null) {
            snailMode = SnailMode.ALGAE;
            snailTarget = best;
            boolean arrived = spot[0] == 0 ? goFloor(sim, spot[2], dt) : goWall(sim, (int) spot[1], spot[3], dt);
            if (arrived) {
                snailMode = SnailMode.SCRUB;
                snailTimer = SNAIL_ALGAE_TIME;
            }
            return;
        }
        if (snailMode == SnailMode.FOOD || snailMode == SnailMode.ALGAE) {
            snailMode = SnailMode.CRAWL;
            snailTarget = null;
            snailPause = 0.6;
        }
        if (snailPause > 0) {
            snailPause -= dt;
            return;
        }
        if (snailMode == SnailMode.CLIMB) {
            if (goWall(sim, snailSide, snailTargetY, dt)) {
                snailMode = SnailMode.CRAWL;
                snailTargetX = AquariumSim.clamp(w * (0.15 + rnd.nextDouble() * 0.7), 8, w - 8);
                snailPause = 2 + rnd.nextDouble() * 3;
            }
            return;
        }
        if (snailNextClimb <= 0 && !snailOnWall) {
            snailNextClimb = 70 + rnd.nextDouble() * 80;
            snailMode = SnailMode.CLIMB;
            snailSide = snailX < w / 2.0 ? -1 : 1;
            snailTargetY = floor - (floor - L.swimTop) * (0.18 + rnd.nextDouble() * 0.22);
            return;
        }
        if (snailTargetX == null) {
            snailTargetX = AquariumSim.clamp(w * (0.12 + rnd.nextDouble() * 0.76), 8, w - 8);
        }
        if (goFloor(sim, snailTargetX, dt)) {
            snailTargetX = null;
            snailPause = 2 + rnd.nextDouble() * 4;
        }
    }

    boolean snailEating() {
        return snailMode == SnailMode.EAT || snailMode == SnailMode.SCRUB;
    }
}
