package com.example.plugin.schedule;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import com.example.ui.ClassicBevel;
import com.example.ui.NightTheme;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * 在真的 X 畫面（Xvfb）上開視窗截圖，驗證「共用設定」單橫列與單次月曆浮層。
 * 只有帶 {@code -Dverify.out=資料夾} 時才跑；需單獨執行：
 * {@code xvfb-run -a mvn -pl plugins/schedule test -Dtest=ScheduleVerifyShotsTest -Dverify.out=/workspace}
 */
public class ScheduleVerifyShotsTest {

    static {
        if (System.getProperty("verify.out") != null) {
            System.setProperty("java.awt.headless", "false");
        }
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void shots() throws Exception {
        String out = System.getProperty("verify.out");
        Assume.assumeTrue(out != null && !out.isBlank());
        SlotOnceLayoutTest layout = new SlotOnceLayoutTest();
        layout.tmp = tmp;

        JFrame[] frame = new JFrame[1];
        SlotOnceLayoutTest.Built[] built = new SlotOnceLayoutTest.Built[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                NightTheme.installLook(); // 跟真的 App 一樣先裝主題，月曆才會吃到深色
                built[0] = layout.build(false);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            built[0].tab.setOpaque(true);
            built[0].tab.setBackground(ClassicBevel.FACE);
            frame[0] = new JFrame("verify");
            frame[0].setUndecorated(true);
            frame[0].setContentPane(built[0].tab);
            frame[0].setBounds(40, 40, 520, 800);
            frame[0].setVisible(true);
        });
        Robot robot = new Robot();
        Thread.sleep(1200);
        capture(robot, frame[0], new File(out, "verify-schedule-layout.png"));

        SwingUtilities.invokeAndWait(() -> {
            built[0].controller.modeComboForTests().setSelectedIndex(1);
            built[0].controller.dateFieldForTests().setText("2090-01-03");
        });
        Thread.sleep(500);
        SwingUtilities.invokeAndWait(() -> built[0].controller.calendarButtonForTests().doClick());
        Thread.sleep(1200);
        capture(robot, frame[0], new File(out, "verify-schedule-calendar.png"));
        SwingUtilities.invokeAndWait(() -> {
            frame[0].dispose();
            built[0].scheduler.shutdown();
        });
    }

    private static void capture(Robot robot, JFrame frame, File target) throws Exception {
        Rectangle r = new Rectangle(frame.getLocationOnScreen(), frame.getSize());
        BufferedImage img = robot.createScreenCapture(r);
        ImageIO.write(img, "png", target);
    }
}
