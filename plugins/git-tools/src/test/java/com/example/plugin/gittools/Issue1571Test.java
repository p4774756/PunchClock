package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import javax.swing.text.DefaultStyledDocument;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1571：參數切分、mvnw 偵測、歷史保存、實際執行與停止（用假的 mvn 腳本）。 */
public class Issue1571Test {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void splitArgs() {
        assertEquals(Arrays.asList("clean", "package", "-DskipTests", "-pl", "xxx", "-am"),
                MavenRunner.splitArgs("clean package -DskipTests -pl xxx -am"));
        assertEquals(Arrays.asList("-Dmsg=a b", "x"), MavenRunner.splitArgs("-Dmsg=\"a b\"  x"));
        assertEquals(Arrays.asList("-Dq=it's"), MavenRunner.splitArgs("\"-Dq=it's\""));
        assertEquals(Arrays.asList("a b", ""), MavenRunner.splitArgs("'a b' \"\""));
        assertEquals(Arrays.asList("say \"hi\""), MavenRunner.splitArgs("\"say \\\"hi\\\"\""));
        assertEquals(Arrays.asList("-Dname=中文"), MavenRunner.splitArgs("  -Dname=中文  "));
        assertEquals(Collections.emptyList(), MavenRunner.splitArgs("   "));
        assertEquals(Arrays.asList("a;rm", "-rf"), MavenRunner.splitArgs("a;rm -rf"));
        try {
            MavenRunner.splitArgs("\"open");
            fail();
        } catch (IllegalArgumentException expected) {
            // ok
        }
        assertNull(MavenRunner.checkWindowsArgs(Arrays.asList("clean", "-Dx=1")));
        assertNotNull(MavenRunner.checkWindowsArgs(Arrays.asList("clean", "a&calc")));
        assertNotNull(MavenRunner.checkWindowsArgs(Arrays.asList("%PATH%")));
    }

    @Test
    public void wrapperDetection() throws Exception {
        Path root = tmp.newFolder("proj").toPath();
        Path sub = Files.createDirectories(root.resolve("module-a/inner"));
        assertNull(MavenRunner.findWrapper(sub, root, false));
        assertEquals(Arrays.asList("mvn", "clean"),
                MavenRunner.command(sub, root, "", Arrays.asList("clean"), false));
        assertEquals(Arrays.asList("mvn.cmd", "clean"),
                MavenRunner.command(sub, root, null, Arrays.asList("clean"), true));
        assertEquals(Arrays.asList("/opt/maven/bin/mvn", "test"),
                MavenRunner.command(sub, root, " /opt/maven/bin/mvn ", Arrays.asList("test"), false));
        Files.write(root.resolve("mvnw"), new byte[0]);
        Files.write(root.resolve("mvnw.cmd"), new byte[0]);
        assertEquals(root.resolve("mvnw"), MavenRunner.findWrapper(sub, root, false));
        assertEquals(root.resolve("mvnw.cmd"), MavenRunner.findWrapper(sub, root, true));
        assertEquals(root.resolve("mvnw").toString(),
                MavenRunner.command(sub, root, "/opt/mvn", Arrays.asList("clean"), false).get(0));
        Files.write(root.resolve("module-a/mvnw"), new byte[0]);
        assertEquals(root.resolve("module-a/mvnw"), MavenRunner.findWrapper(sub, root, false));
        // 不會往專案外面找
        Path outside = tmp.getRoot().toPath();
        Files.write(outside.resolve("mvnw"), new byte[0]);
        Path other = tmp.newFolder("other").toPath();
        assertNull(MavenRunner.findWrapper(other, other, false));
        assertEquals("mvnw clean \"a b\"", MavenRunner.display(Arrays.asList("/x/y/mvnw", "clean", "a b")));
        assertEquals("[INFO] ok", MavenRunner.stripAnsi("\u001B[1;34m[INFO]\u001B[m ok"));
    }

    @Test
    public void historyPerProjectMax20() {
        Map<String, String> map = new HashMap<>();
        GitToolsPrefs prefs = GitToolsPrefs.memory(map);
        Path a = java.nio.file.Paths.get("/work/a");
        Path b = java.nio.file.Paths.get("/work/b");
        for (int i = 0; i < 25; i++) {
            MavenRunner.addHistory(prefs, a, "clean package -Dn=" + i);
        }
        List<String> h = MavenRunner.loadHistory(prefs, a);
        assertEquals(20, h.size());
        assertEquals("clean package -Dn=24", h.get(0));
        assertEquals("clean package -Dn=5", h.get(19));
        MavenRunner.addHistory(prefs, a, "clean package -Dn=10");
        h = MavenRunner.loadHistory(prefs, a);
        assertEquals("clean package -Dn=10", h.get(0));
        assertEquals(20, h.size());
        assertEquals(1, Collections.frequency(h, "clean package -Dn=10"));
        assertTrue(MavenRunner.loadHistory(prefs, b).isEmpty());
        MavenRunner.addHistory(prefs, b, "install");
        assertEquals(Arrays.asList("install"), MavenRunner.loadHistory(prefs, b));
        assertTrue(MavenRunner.historyKey(a).length() < 80);
        assertFalse(MavenRunner.historyKey(a).equals(MavenRunner.historyKey(b)));
    }

    @Test
    public void colorsAndTrim() throws Exception {
        assertEquals(MavenPanel.ERROR_FG, MavenPanel.colorOf("[ERROR] Failed to execute goal"));
        assertEquals(MavenPanel.WARN_FG, MavenPanel.colorOf("[WARNING] deprecated"));
        assertEquals(MavenPanel.SUCCESS_FG, MavenPanel.colorOf("[INFO] BUILD SUCCESS"));
        assertEquals(MavenPanel.ERROR_FG, MavenPanel.colorOf("[INFO] BUILD FAILURE"));
        assertNull(MavenPanel.colorOf("[INFO] Building demo 1.0"));
        java.awt.Color white = java.awt.Color.WHITE;
        for (java.awt.Color c : new java.awt.Color[] {MavenPanel.ERROR_FG, MavenPanel.WARN_FG, MavenPanel.SUCCESS_FG}) {
            assertTrue(com.example.plugin.ui.StateColors.contrast(c, white) >= com.example.plugin.ui.StateColors.MIN_CONTRAST);
        }
        DefaultStyledDocument doc = new DefaultStyledDocument();
        for (int i = 0; i < MavenPanel.MAX_LINES + 300; i++) {
            doc.insertString(doc.getLength(), "line " + i + "\n", null);
            MavenPanel.trim(doc);
        }
        assertTrue(doc.getDefaultRootElement().getElementCount() <= MavenPanel.MAX_LINES + 1);
        String text = doc.getText(0, doc.getLength());
        assertFalse(text.startsWith("line 0\n"));
        assertTrue(text.contains("line " + (MavenPanel.MAX_LINES + 299)));
    }

    static boolean posix() {
        return !MavenRunner.isWindows();
    }

    /** 假的 mvn：跨平台的小 Java 程式（FakeMvn），用啟動腳本以目前測試 JVM 的 java 執行。 */
    static Path fakeMvn(Path dir) throws Exception {
        return fakeMvn(dir, null);
    }

    static Path fakeMvn(Path dir, Path pidFile) throws Exception {
        String javaBin = java.nio.file.Paths.get(System.getProperty("java.home"), "bin", posix() ? "java" : "java.exe")
                .toString();
        String cp = FakeMvn.class.getProtectionDomain().getCodeSource().getLocation().toURI().getPath();
        if (!posix() && cp.matches("^/[A-Za-z]:/.*")) {
            cp = cp.substring(1);
        }
        String main = FakeMvn.class.getName();
        if (!posix()) {
            Path f = dir.resolve("fake-mvn.cmd");
            String script = "@echo off\r\n"
                    + (pidFile == null ? "" : "set \"FAKE_MVN_CHILD_PID=" + pidFile + "\"\r\n")
                    + "\"" + javaBin + "\" -Dfile.encoding=UTF-8 -cp \"" + cp + "\" " + main + " %*\r\n";
            Files.write(f, script.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return f;
        }
        Path f = dir.resolve("fake-mvn.sh");
        String script = "#!/bin/sh\n"
                + (pidFile == null ? "" : "FAKE_MVN_CHILD_PID='" + pidFile + "'\nexport FAKE_MVN_CHILD_PID\n")
                + "exec '" + javaBin + "' -Dfile.encoding=UTF-8 -cp '" + cp + "' " + main + " \"$@\"\n";
        Files.write(f, script.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("rwxr-xr-x"));
        return f;
    }

    /** 有上限的輪詢等待；逾時丟出 AssertionError 並附說明。 */
    static void pollUntil(java.util.function.BooleanSupplier condition, long timeoutMs, String message)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError(message);
    }

    /** 讀假 mvn 寫下的子程序 pid；還沒寫好回 -1。 */
    static long readPid(Path pidFile) {
        try {
            String s = new String(Files.readAllBytes(pidFile), java.nio.charset.StandardCharsets.US_ASCII).trim();
            return s.isEmpty() ? -1 : Long.parseLong(s);
        } catch (Exception e) {
            return -1;
        }
    }

    @Test
    public void runAndStopProcessTree() throws Exception {
        Path dir = tmp.newFolder("p").toPath();
        Path mvn = fakeMvn(tmp.getRoot().toPath());
        List<String> lines = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger exit = new AtomicInteger(-99);
        List<String> cmd = MavenRunner.command(dir, dir, mvn.toString(), Arrays.asList("clean", "-Dx=a b"), false);
        MavenRunner.start(cmd, dir, "/opt/jdk-test", lines::add, c -> {
            exit.set(c);
            done.countDown();
        });
        assertTrue(done.await(20, TimeUnit.SECONDS));
        assertEquals(0, exit.get());
        assertTrue(lines.toString(), lines.get(0).contains("參數：clean -Dx=a b"));
        assertTrue(lines.toString(), lines.contains("[INFO] BUILD SUCCESS"));
        assertTrue(lines.toString(), lines.contains("[INFO] JAVA_HOME=/opt/jdk-test"));

        // 停止：整個程序樹都要結束。子程序 pid 由假 mvn 自己寫檔，不靠 descendants() 剛好在那個瞬間看得到。
        Path pidFile = tmp.getRoot().toPath().resolve("child.pid");
        Path mvnSleep = fakeMvn(tmp.newFolder("sleep").toPath(), pidFile);
        CountDownLatch done2 = new CountDownLatch(1);
        List<String> l2 = Collections.synchronizedList(new ArrayList<>());
        MavenRunner.Run run = MavenRunner.start(
                MavenRunner.command(dir, dir, mvnSleep.toString(), Arrays.asList("sleep"), false), dir, null, l2::add,
                c -> done2.countDown());
        pollUntil(() -> readPid(pidFile) > 0, 15000, "假 mvn 沒有寫下子程序 pid；輸出：" + l2);
        long childPid = readPid(pidFile);
        Optional<ProcessHandle> child = ProcessHandle.of(childPid);
        assertTrue("子程序應該活著：" + childPid, child.isPresent() && child.get().isAlive());
        run.stop();
        assertTrue(done2.await(10, TimeUnit.SECONDS));
        assertFalse(run.process.isAlive());
        pollUntil(() -> !child.get().isAlive(), 5000, "子程序還活著：" + childPid);
        pollUntil(() -> run.process.descendants().noneMatch(ProcessHandle::isAlive), 5000, "還有子孫程序活著");
        assertTrue(run.stopped);
    }

    @Test
    public void panelRunsOnePerProject() throws Exception {
        Path dir = tmp.newFolder("proj").toPath();
        Files.createDirectories(dir.resolve("module-a"));
        Path mvn = fakeMvn(tmp.getRoot().toPath());
        Map<String, String> map = new HashMap<>();
        GitToolsPrefs prefs = GitToolsPrefs.memory(map);
        prefs.put(MavenRunner.MVN_PATH_KEY, mvn.toString());
        MavenPanel[] holder = new MavenPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            holder[0] = new MavenPanel(prefs);
            holder[0].setWindowsForTest(false);
            holder[0].setProject(dir);
            assertEquals(null, holder[0].setWorkDir(dir.resolve("module-a")));
            assertEquals("只能選這個專案裡面的資料夾", holder[0].setWorkDir(tmp.getRoot().toPath()));
            holder[0].runArgs("sleep");
            assertTrue(holder[0].runningForTest());
            assertFalse(holder[0].runButtonForTest().isEnabled());
            assertTrue(holder[0].stopButtonForTest().isEnabled());
            holder[0].runArgs("clean"); // 同一個專案已在跑：不做事
        });
        MavenPanel p = holder[0];
        GitHistoryTest.waitUntil(() -> {
            p.flushForTest();
            return p.outputForTest().contains("長時間建置中");
        });
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(p.outputForTest(), p.outputForTest().contains("目錄：module-a"));
            assertFalse(p.outputForTest().contains("參數：clean"));
            p.stopCurrent();
        });
        GitHistoryTest.waitUntil(() -> !p.runningForTest());
        SwingUtilities.invokeAndWait(() -> assertTrue(p.statusForTest(), p.statusForTest().startsWith("已停止")));
        SwingUtilities.invokeAndWait(() -> p.runArgs("package fail"));
        GitHistoryTest.waitUntil(() -> !p.runningForTest());
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(p.statusForTest(), p.statusForTest().startsWith("失敗（exit 1"));
            assertEquals(Arrays.asList("package fail", "sleep"), MavenRunner.loadHistory(prefs, dir));
        });
    }
}
