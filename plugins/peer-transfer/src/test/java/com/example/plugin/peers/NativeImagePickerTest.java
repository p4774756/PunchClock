package com.example.plugin.peers;

import org.junit.After;
import org.junit.Test;

import java.awt.FileDialog;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.FilenameFilter;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** 大頭照改走系統原生選檔視窗：過濾器、模式、owner 與無頭安全。 */
public class NativeImagePickerTest {

    @After
    public void restore() {
        NativeImagePicker.setOpenerForTests(null);
    }

    @Test
    public void acceptsOnlyImageExtensionsCaseInsensitively() {
        for (String ok : new String[] {"a.jpg", "A.JPG", "b.jpeg", "c.PNG", "d.gif", "e.webp", "my.photo.Png"}) {
            assertTrue(ok, NativeImagePicker.accepts(ok));
        }
        for (String bad : new String[] {"a.txt", "b.pdf", "c", "d.", ".jpg.bak", "e.bmp", "", null}) {
            assertFalse(String.valueOf(bad), NativeImagePicker.accepts(bad));
        }
    }

    @Test
    public void filenameFilterFollowsAccepts() {
        FilenameFilter filter = NativeImagePicker.filter();
        File dir = new File(".");
        assertTrue(filter.accept(dir, "me.png"));
        assertFalse(filter.accept(dir, "notes.docx"));
    }

    @Test
    public void nativeDialogIsLoadModeWithFilterAndTitle() {
        if (GraphicsEnvironment.isHeadless()) {
            return; // FileDialog 需要圖形環境；無頭時只驗證 pickReturnsNullWhenHeadless
        }
        FilenameFilter filter = NativeImagePicker.filter();
        FileDialog dialog = NativeImagePicker.create(null, "選擇大頭照", null, filter);
        assertEquals(FileDialog.LOAD, dialog.getMode());
        assertEquals("選擇大頭照", dialog.getTitle());
        assertSame(filter, dialog.getFilenameFilter());
        assertFalse(dialog.isMultipleMode());
    }

    @Test
    public void pickDelegatesToOpenerWithFilter() {
        AtomicReference<String> title = new AtomicReference<>();
        AtomicReference<FilenameFilter> seen = new AtomicReference<>();
        File chosen = new File("me.png");
        NativeImagePicker.setOpenerForTests((owner, t, start, filter) -> {
            title.set(t);
            seen.set(filter);
            return chosen;
        });
        assertSame(chosen, NativeImagePicker.pick(null, "選擇大頭照", null));
        assertEquals("選擇大頭照", title.get());
        assertTrue(seen.get().accept(new File("."), "x.JPEG"));
        assertFalse(seen.get().accept(new File("."), "x.zip"));
    }

    @Test
    public void pickReturnsNullWhenHeadless() {
        if (!GraphicsEnvironment.isHeadless()) {
            return;
        }
        assertNull(NativeImagePicker.pick(null, "選擇大頭照", null));
    }

    @Test
    public void avatarPickerNoLongerUsesSwingFileChooser() throws Exception {
        java.nio.file.Path src = java.nio.file.Paths.get(
                "src/main/java/com/example/plugin/peers/FriendsController.java");
        String text = new String(java.nio.file.Files.readAllBytes(src), java.nio.charset.StandardCharsets.UTF_8);
        int at = text.indexOf("private void choosePeerAvatar()");
        String body = text.substring(at, text.indexOf("private void clearPeerAvatar()"));
        assertTrue(body.contains("NativeImagePicker.pick("));
        assertFalse(body.contains("JFileChooser"));
    }
}
