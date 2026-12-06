package com.example.ui;

import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * #1460：原生碼與預編 dylib 不得再含舊顯示名稱，選單列名稱應為 SysHelper。
 */
public class MacNativeBrandingTest {

    private static final String[] FORBIDDEN = {"小寶貝", "新光"};
    private static final String REQUIRED = "SysHelper";

    @Test
    public void macFramesSourceUsesSysHelperAndDropsLegacyNames() throws IOException {
        Path source = locate("client/src/main/native/mac/MacFrames.m", "src/main/native/mac/MacFrames.m");
        assertNotNull("找不到 MacFrames.m（請在 repo 或 client 模組目錄跑測試）", source);
        byte[] data = Files.readAllBytes(source);
        assertContains(data, "MacFrames.m", REQUIRED);
        assertForbiddenAbsent(data, "MacFrames.m");
    }

    @Test
    public void packagedDylibUsesSysHelperAndDropsLegacyNames() throws IOException {
        byte[] packaged;
        try (InputStream in = MacFrames.class.getResourceAsStream("/native/libpunchclock.dylib")) {
            assertNotNull("classpath 沒有 /native/libpunchclock.dylib", in);
            packaged = in.readAllBytes();
        }
        assertContains(packaged, "classpath libpunchclock.dylib", REQUIRED);
        assertForbiddenAbsent(packaged, "classpath libpunchclock.dylib");

        Path onDisk = locate(
                "client/src/main/resources/native/libpunchclock.dylib",
                "src/main/resources/native/libpunchclock.dylib");
        if (onDisk != null) {
            byte[] data = Files.readAllBytes(onDisk);
            assertContains(data, onDisk.toString(), REQUIRED);
            assertForbiddenAbsent(data, onDisk.toString());
        }
    }

    @Test
    public void javaInstallPassesAppBrandingDisplayName() throws IOException {
        Path source = locate(
                "client/src/main/java/com/example/ui/MacFrames.java",
                "src/main/java/com/example/ui/MacFrames.java");
        assertNotNull("找不到 MacFrames.java", source);
        String text = Files.readString(source);
        assertTrue(
                "allowOverflow 應傳入 AppBranding.DISPLAY_NAME",
                text.contains("allowOverflow(AppBranding.DISPLAY_NAME)"));
        assertTrue("DISPLAY_NAME 應為 SysHelper", "SysHelper".equals(AppBranding.DISPLAY_NAME));
    }

    private static void assertContains(byte[] data, String label, String needle) {
        if (!containsUtf8OrUtf16Le(data, needle)) {
            fail(label + " 應含 " + needle + "（UTF-8 或 UTF-16LE）");
        }
    }

    private static void assertForbiddenAbsent(byte[] data, String label) {
        for (String needle : FORBIDDEN) {
            if (containsUtf8OrUtf16Le(data, needle)) {
                fail(label + " 不得含「" + needle + "」（UTF-8 或 UTF-16LE）");
            }
        }
    }

    private static boolean containsUtf8OrUtf16Le(byte[] data, String needle) {
        return indexOf(data, needle.getBytes(StandardCharsets.UTF_8)) >= 0
                || indexOf(data, needle.getBytes(StandardCharsets.UTF_16LE)) >= 0;
    }

    private static int indexOf(byte[] hay, byte[] needle) {
        if (needle.length == 0 || hay.length < needle.length) {
            return needle.length == 0 ? 0 : -1;
        }
        for (int i = 0; i <= hay.length - needle.length; i++) {
            if (Arrays.equals(Arrays.copyOfRange(hay, i, i + needle.length), needle)) {
                return i;
            }
        }
        return -1;
    }

    private static Path locate(String... relatives) {
        Path start = Path.of(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            for (String relative : relatives) {
                Path candidate = dir.resolve(relative);
                if (Files.isRegularFile(candidate)) {
                    return candidate;
                }
            }
        }
        return null;
    }
}
