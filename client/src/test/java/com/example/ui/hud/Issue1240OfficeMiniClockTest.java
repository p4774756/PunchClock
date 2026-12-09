package com.example.ui.hud;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * #1240 迷你時鐘辦公室低調化：日期標題、無角色圖／底部狀態列、真實心跳燈號、純文字 tooltip。
 * 全程離屏 {@link BufferedImage}，不跳出 GUI 視窗；截圖寫到 /tmp/oki-1240-mini-clock-*.png（不進 git）。
 */
public class Issue1240OfficeMiniClockTest {

    private static final int W = ShellDimensions.MINI_WIDTH;
    private static final int H = ShellDimensions.MINI_HEIGHT;
    private static final File OK_PNG = new File(System.getProperty("java.io.tmpdir"), "oki-1240-mini-clock-ok.png");
    private static final File ERROR_PNG = new File(System.getProperty("java.io.tmpdir"), "oki-1240-mini-clock-error.png");

    @Test
    public void dateTitleUsesMonthDayAndChineseWeekday() {
        assertEquals("12/02 (三)", CollapsedDesktopClock.dateTitle(new GregorianCalendar(2026, Calendar.DECEMBER, 2)));
        assertEquals("12/06 (日)", CollapsedDesktopClock.dateTitle(new GregorianCalendar(2026, Calendar.DECEMBER, 6)));
        assertEquals("01/01 (五)", CollapsedDesktopClock.dateTitle(new GregorianCalendar(2027, Calendar.JANUARY, 1)));
        assertEquals("12/05 (六)", CollapsedDesktopClock.dateTitle(new GregorianCalendar(2026, Calendar.DECEMBER, 5)));
    }

    @Test
    public void titleFollowsTheCalendarDateAcrossMidnight() {
        Rectangle titleText = new Rectangle(
                CollapsedDesktopClock.dotBounds().x + 20, CollapsedDesktopClock.FRAME + 6, 80, 28);
        BufferedImage before = CollapsedDesktopClock.render(W, H,
                view(new GregorianCalendar(2026, Calendar.DECEMBER, 2, 23, 59, 59),
                        CollapsedDesktopClock.Heartbeat.CONNECTED));
        BufferedImage after = CollapsedDesktopClock.render(W, H,
                view(new GregorianCalendar(2026, Calendar.DECEMBER, 3, 0, 0, 0),
                        CollapsedDesktopClock.Heartbeat.CONNECTED));
        assertTrue("date text should be painted and change after midnight",
                regionDiff(before, after, titleText) > 20);
        BufferedImage sameDay = CollapsedDesktopClock.render(W, H,
                view(new GregorianCalendar(2026, Calendar.DECEMBER, 2, 8, 0, 0),
                        CollapsedDesktopClock.Heartbeat.CONNECTED));
        assertEquals("same date must render the same title", 0, regionDiff(before, sameDay, titleText));
    }

    @Test
    public void noAnimeGirlBrandingOrBottomStatusStrip() {
        BufferedImage img = CollapsedDesktopClock.render(W, H,
                view(new GregorianCalendar(2026, Calendar.DECEMBER, 2, 10, 10, 35),
                        CollapsedDesktopClock.Heartbeat.CONNECTED));
        // 原本趴姿小女孩佔據的標題列左側下方：只剩平整灰面板（扣掉 ▶／燈／日期所在的標題列）。
        int top = CollapsedDesktopClock.FRAME + CollapsedDesktopClock.TITLE_HEIGHT + 4;
        assertUniform(img, new Rectangle(8, top, 36, 36));
        // 原本底部狀態列（含 sunken 邊線與文字）的位置：左右下角都應是同一片面板灰，沒有分隔線／文字。
        int bottom = H - CollapsedDesktopClock.FRAME - 30;
        assertUniform(img, new Rectangle(8, bottom, 36, 24));
        assertUniform(img, new Rectangle(W - 44, bottom, 36, 24));
        // 標題列右側日期後方到釘選鈕前沒有任何其他文字（沒有「小寶貝」）。
        Rectangle pin = CollapsedDesktopClock.pinButtonBounds(W, H);
        Rectangle gap = new Rectangle(pin.x - 36, CollapsedDesktopClock.FRAME + 8, 28, 22);
        assertRowsUniform(img, gap);
    }

    @Test
    public void heartbeatStatesMapFromBriefLabels() {
        assertEquals(CollapsedDesktopClock.Heartbeat.DISABLED,
                CollapsedDesktopClock.Heartbeat.of(false, "已連上"));
        assertEquals(CollapsedDesktopClock.Heartbeat.DISABLED,
                CollapsedDesktopClock.Heartbeat.of(false, "未啟用"));
        assertEquals(CollapsedDesktopClock.Heartbeat.DISABLED,
                CollapsedDesktopClock.Heartbeat.of(true, "未啟用"));
        assertEquals(CollapsedDesktopClock.Heartbeat.CONNECTED,
                CollapsedDesktopClock.Heartbeat.of(true, "已連上"));
        assertEquals(CollapsedDesktopClock.Heartbeat.CONNECTED,
                CollapsedDesktopClock.Heartbeat.of(true, "[正常] HTTP POST 正常"));
        assertEquals(CollapsedDesktopClock.Heartbeat.ERROR,
                CollapsedDesktopClock.Heartbeat.of(true, "連線異常"));
        assertEquals(CollapsedDesktopClock.Heartbeat.ERROR,
                CollapsedDesktopClock.Heartbeat.of(true, "未連線"));
        assertEquals(CollapsedDesktopClock.Heartbeat.ERROR,
                CollapsedDesktopClock.Heartbeat.of(true, "雲端連線中斷"));
        assertEquals(CollapsedDesktopClock.Heartbeat.CONNECTING,
                CollapsedDesktopClock.Heartbeat.of(true, "連線中"));
        assertEquals(CollapsedDesktopClock.Heartbeat.CONNECTING,
                CollapsedDesktopClock.Heartbeat.of(true, ""));
        assertEquals(CollapsedDesktopClock.Heartbeat.CONNECTING,
                CollapsedDesktopClock.Heartbeat.of(true, null));
    }

    @Test
    public void dotColorsAreDistinctPerState() {
        Calendar t = new GregorianCalendar(2026, Calendar.DECEMBER, 2, 10, 10, 35);
        Color ok = dotColor(t, CollapsedDesktopClock.Heartbeat.CONNECTED);
        Color err = dotColor(t, CollapsedDesktopClock.Heartbeat.ERROR);
        Color busy = dotColor(t, CollapsedDesktopClock.Heartbeat.CONNECTING);
        Color off = dotColor(t, CollapsedDesktopClock.Heartbeat.DISABLED);
        assertEquals(CollapsedDesktopClock.DOT_ONLINE, ok);
        assertEquals(CollapsedDesktopClock.DOT_ERROR, err);
        assertEquals(CollapsedDesktopClock.DOT_CONNECTING, busy);
        assertEquals(CollapsedDesktopClock.DOT_DISABLED, off);
        assertTrue("connected should be green", ok.getGreen() > ok.getRed() && ok.getGreen() > ok.getBlue());
        assertTrue("error should be orange-red", err.getRed() > 200 && err.getRed() > err.getGreen() + 60
                && err.getBlue() < 100);
        assertTrue("disabled should be neutral gray",
                Math.abs(off.getRed() - off.getGreen()) < 8 && Math.abs(off.getGreen() - off.getBlue()) < 8);
        assertNotEquals(ok, err);
        assertNotEquals(ok, busy);
        assertNotEquals(err, busy);
        assertNotEquals(ok, off);
        assertNotEquals(err, off);
    }

    @Test
    public void shellDotFollowsRealHeartbeatLabelNotJustCloudCheckbox() {
        Color connected = shellDot(true, "已連上");
        Color errorState = shellDot(true, "連線異常");
        Color offline = shellDot(true, "未連線");
        Color connecting = shellDot(true, "連線中");
        Color disabled = shellDot(false, "未啟用");
        assertEquals(CollapsedDesktopClock.DOT_ONLINE, connected);
        assertEquals("cloud checkbox on but heartbeat failing must not look green",
                CollapsedDesktopClock.DOT_ERROR, errorState);
        assertEquals(CollapsedDesktopClock.DOT_ERROR, offline);
        assertEquals(CollapsedDesktopClock.DOT_CONNECTING, connecting);
        assertEquals(CollapsedDesktopClock.DOT_DISABLED, disabled);
    }

    @Test
    public void plainStatusStripsHtmlAndTooltipIsPlainText() {
        String raw = "<html>正常 HTTP POST 正常</html> · <html>共 4 位好友 · 4 位在線</html>";
        String plain = CollapsedDesktopClock.plainStatus(raw);
        assertEquals("正常 HTTP POST 正常 · 共 4 位好友 · 4 位在線", plain);
        assertFalse(plain.contains("<"));
        assertEquals("a b", CollapsedDesktopClock.plainStatus("<HTML>a<br/>b</HTML>"));
        assertEquals("", CollapsedDesktopClock.plainStatus(null));
        assertEquals("點一下展開", CollapsedDesktopClock.hoverToolTip(""));
        assertEquals("點一下展開 · " + plain, CollapsedDesktopClock.hoverToolTip(raw));

        AnimeShell shell = miniShell(true, "已連上");
        shell.setMiniStatusText(raw);
        String tip = shell.getToolTipText(new MouseEvent(shell, MouseEvent.MOUSE_MOVED, 0L, 0, W / 2, H / 2, 0, false));
        assertEquals("點一下展開 · " + plain, tip);
        assertFalse(tip.contains("<html>"));
        assertFalse(tip.contains("HTTP POST 正常</html>"));
        Rectangle pin = CollapsedDesktopClock.pinButtonBounds(W, H);
        String pinTip = shell.getToolTipText(new MouseEvent(shell, MouseEvent.MOUSE_MOVED, 0L, 0,
                pin.x + 3, pin.y + 3, 0, false));
        assertEquals(CollapsedDesktopClock.pinToolTip(false), pinTip);
    }

    @Test
    public void renderOkAndErrorOffscreenPngs() throws Exception {
        Calendar t = new GregorianCalendar(2026, Calendar.DECEMBER, 2, 10, 10, 35);
        BufferedImage ok = CollapsedDesktopClock.render(W, H, view(t, CollapsedDesktopClock.Heartbeat.CONNECTED));
        BufferedImage err = CollapsedDesktopClock.render(W, H, view(t, CollapsedDesktopClock.Heartbeat.ERROR));
        ImageIO.write(ok, "png", OK_PNG);
        ImageIO.write(err, "png", ERROR_PNG);
        assertTrue(OK_PNG.isFile() && OK_PNG.length() > 1000);
        assertTrue(ERROR_PNG.isFile() && ERROR_PNG.length() > 1000);
    }

    private static CollapsedDesktopClock.View view(Calendar time, CollapsedDesktopClock.Heartbeat heartbeat) {
        CollapsedDesktopClock.View v = new CollapsedDesktopClock.View();
        v.time = time;
        v.heartbeat = heartbeat;
        return v;
    }

    private static Color dotColor(Calendar t, CollapsedDesktopClock.Heartbeat heartbeat) {
        return sampleDot(CollapsedDesktopClock.render(W, H, view(t, heartbeat)));
    }

    private static Color sampleDot(BufferedImage img) {
        Rectangle dot = CollapsedDesktopClock.dotBounds();
        return new Color(img.getRGB(dot.x + dot.width / 2, dot.y + dot.height / 2) & 0xFFFFFF);
    }

    private static AnimeShell miniShell(boolean cloudOn, String label) {
        JTabbedPane pane = new JTabbedPane();
        pane.addTab("", new JPanel());
        AnimeShell shell = new AnimeShell(null, pane);
        shell.setSize(W, H);
        shell.setHomeActions(new AnimeShell.HomeActions() {
            @Override
            public HomeBrief read() {
                return HomeBrief.collect(List.of(), List.of(), 0, "", "", null, false, cloudOn, label);
            }

            @Override
            public String moodLine() {
                return "";
            }

            @Override
            public HomeMoodPool.Band moodBand() {
                return HomeMoodPool.Band.NOON;
            }

            @Override
            public List<com.example.model.CheckInTask> tasks() {
                return List.of();
            }

            @Override
            public void openLog() {
            }

            @Override
            public void runTask() {
            }

            @Override
            public void openChat() {
            }

            @Override
            public void openRecentFriend() {
            }

            @Override
            public void sendFile() {
            }

            @Override
            public String paintKey() {
                return cloudOn + label;
            }
        });
        shell.setMiniMode(true);
        return shell;
    }

    private static Color shellDot(boolean cloudOn, String label) {
        AnimeShell shell = miniShell(cloudOn, label);
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        try {
            shell.paint(g);
        } finally {
            g.dispose();
        }
        return sampleDot(img);
    }

    private static void assertUniform(BufferedImage img, Rectangle box) {
        int first = img.getRGB(box.x, box.y);
        for (int y = box.y; y < box.y + box.height; y++) {
            for (int x = box.x; x < box.x + box.width; x++) {
                assertEquals("pixel (" + x + "," + y + ") should match its neighbours", first, img.getRGB(x, y));
            }
        }
    }

    /** 標題列有垂直漸層：每一列內左右一致即可。 */
    private static void assertRowsUniform(BufferedImage img, Rectangle box) {
        for (int y = box.y; y < box.y + box.height; y++) {
            int first = img.getRGB(box.x, y);
            for (int x = box.x; x < box.x + box.width; x++) {
                assertEquals("row " + y + " should be uniform at x=" + x, first, img.getRGB(x, y));
            }
        }
    }

    private static int regionDiff(BufferedImage a, BufferedImage b, Rectangle box) {
        int diff = 0;
        for (int y = box.y; y < box.y + box.height; y++) {
            for (int x = box.x; x < box.x + box.width; x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    diff++;
                }
            }
        }
        return diff;
    }
}
