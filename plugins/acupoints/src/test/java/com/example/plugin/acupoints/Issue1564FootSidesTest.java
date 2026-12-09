package com.example.plugin.acupoints;

import org.junit.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** #1564 足內側與足外側要是不同的兩張圖，穴點各自對在內側（腳趾朝左）與外側（腳趾朝右）。 */
public class Issue1564FootSidesTest {

    private static final AcupointData DATA = AcupointData.load();

    private static BufferedImage image(String view) throws Exception {
        try (InputStream in = AcupointData.class.getResourceAsStream(DATA.view(view).file())) {
            return ImageIO.read(in);
        }
    }

    private static double x(String code, String view) {
        for (AcupointData.Mark m : DATA.find(code).marks()) {
            if (m.on(view)) {
                return m.x();
            }
        }
        throw new AssertionError(code + " 不在 " + view);
    }

    private static double y(String code, String view) {
        for (AcupointData.Mark m : DATA.find(code).marks()) {
            if (m.on(view)) {
                return m.y();
            }
        }
        throw new AssertionError(code + " 不在 " + view);
    }

    @Test
    public void innerAndOuterUseDifferentImages() throws Exception {
        assertNotEquals(DATA.view("foot-inner").file(), DATA.view("foot-outer").file());
        BufferedImage a = image("foot-inner");
        BufferedImage b = image("foot-outer");
        assertEquals(a.getWidth(), b.getWidth());
        assertEquals(a.getHeight(), b.getHeight());
        long diff = 0;
        for (int yy = 0; yy < a.getHeight(); yy += 4) {
            for (int xx = 0; xx < a.getWidth(); xx += 4) {
                int pa = a.getRGB(xx, yy);
                int pb = b.getRGB(xx, yy);
                int d = Math.abs(((pa >> 16) & 255) - ((pb >> 16) & 255))
                        + Math.abs(((pa >> 8) & 255) - ((pb >> 8) & 255))
                        + Math.abs((pa & 255) - (pb & 255));
                if (d > 60) {
                    diff++;
                }
            }
        }
        long total = (long) (a.getWidth() / 4) * (a.getHeight() / 4);
        assertTrue("兩張圖差異太小 " + diff + "/" + total, diff > total / 10);
    }

    @Test
    public void pointsSitOnTheirOwnSide() {
        for (String code : new String[] {"KI3", "KI7", "KI9", "SP6", "SP5", "LR4", "SP4", "SP1"}) {
            assertTrue("內側 " + code, DATA.find(code).hasMark("foot-inner"));
            assertFalse("內側的穴不要放外側 " + code, DATA.find(code).hasMark("foot-outer"));
        }
        for (String code : new String[] {"BL60", "GB40", "ST41", "GB39", "GB37", "BL58", "BL67", "GB44", "ST45", "ST44"}) {
            assertTrue("外側 " + code, DATA.find(code).hasMark("foot-outer"));
            assertFalse("外側的穴不要放內側 " + code, DATA.find(code).hasMark("foot-inner"));
        }
    }

    @Test
    public void ankleGeometryMatchesAnatomy() {
        // 內側圖腳趾朝左、腳跟在右：太谿在內踝後（偏右）、商丘在內踝前下、築賓高於復溜高於太谿。
        assertTrue(x("KI3", "foot-inner") > x("SP5", "foot-inner"));
        assertTrue(y("SP5", "foot-inner") > y("SP6", "foot-inner"));
        assertTrue(y("KI3", "foot-inner") > y("KI7", "foot-inner"));
        assertTrue(y("KI7", "foot-inner") > y("KI9", "foot-inner"));
        assertTrue(x("SP1", "foot-inner") < x("SP4", "foot-inner"));
        // 外側圖腳趾朝右、腳跟在左：崑崙在外踝後（偏左），丘墟在外踝前下（偏右、偏下），光明高於懸鐘。
        assertTrue(x("BL60", "foot-outer") < x("GB40", "foot-outer"));
        assertTrue(y("GB40", "foot-outer") > y("BL60", "foot-outer"));
        assertTrue(y("GB39", "foot-outer") > y("GB37", "foot-outer"));
        assertTrue(x("BL67", "foot-outer") > x("GB40", "foot-outer"));
    }
}
