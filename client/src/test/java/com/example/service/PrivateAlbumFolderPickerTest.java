package com.example.service;

import org.junit.Test;

import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PrivateAlbumFolderPickerTest {

    @Test
    public void startDirectoryUsesConfiguredPathWithoutCreatingIt() throws Exception {
        Path dir = Files.createTempDirectory("album-picker-start");
        Path missing = dir.resolve("photos");
        File start = PrivateAlbumFolderPicker.startDirectory(missing.toString());
        assertEquals(missing.toFile().getAbsolutePath(), start.getAbsolutePath());
        assertFalse(Files.exists(missing));
    }

    @Test
    public void blankConfiguredPathStartsAtDefaultUnderOverriddenHome() throws Exception {
        Path home = Files.createTempDirectory("album-picker-home");
        String previous = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        try {
            File start = PrivateAlbumFolderPicker.startDirectory("  ");
            assertEquals(home.resolve(".sklbaby").resolve("album").toFile().getAbsolutePath(),
                    start.getAbsolutePath());
            assertFalse("選擇器起始路徑不得建立真實或測試用的 .sklbaby",
                    Files.exists(home.resolve(".sklbaby")));
        } finally {
            if (previous == null) {
                System.clearProperty("user.home");
            } else {
                System.setProperty("user.home", previous);
            }
        }
    }

    @Test
    public void approvedDirectoryReturnsAbsolutePath() throws Exception {
        Path dir = Files.createTempDirectory("album-picker-approve");
        assertEquals(
                dir.toFile().getAbsolutePath(),
                PrivateAlbumFolderPicker.approvedPath(true, dir.toFile()).orElseThrow());
    }

    @Test
    public void cancelOrNullSelectionChangesNothing() throws Exception {
        Path dir = Files.createTempDirectory("album-picker-cancel");
        assertFalse(PrivateAlbumFolderPicker.approvedPath(false, dir.toFile()).isPresent());
        assertFalse(PrivateAlbumFolderPicker.approvedPath(true, null).isPresent());
        assertFalse(PrivateAlbumFolderPicker.approvedPath(false, null).isPresent());
    }

    @Test
    public void approvedFileUsesParentDirectory() throws Exception {
        Path dir = Files.createTempDirectory("album-picker-file");
        Path file = dir.resolve("note.txt");
        Files.writeString(file, "x");
        assertEquals(
                dir.toFile().getAbsolutePath(),
                PrivateAlbumFolderPicker.approvedPath(true, file.toFile()).orElseThrow());
    }

    @Test
    public void applyingApprovedPathFillsFieldAndCancelLeavesIt() throws Exception {
        Path dir = Files.createTempDirectory("album-picker-field");
        JTextField field = new JTextField();
        AtomicInteger edits = new AtomicInteger();
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                edits.incrementAndGet();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                edits.incrementAndGet();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                edits.incrementAndGet();
            }
        });

        String original = "already-set";
        field.setText(original);
        int afterSetup = edits.get();

        PrivateAlbumFolderPicker.approvedPath(false, dir.toFile())
                .ifPresent(field::setText);
        assertEquals(original, field.getText());
        assertEquals(afterSetup, edits.get());

        PrivateAlbumFolderPicker.approvedPath(true, dir.toFile())
                .ifPresent(field::setText);
        assertEquals(dir.toFile().getAbsolutePath(), field.getText());
        assertTrue(edits.get() > afterSetup);
    }
}
