package com.example.plugin.openrct2;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ParkSaveManagerTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void listSavesFiltersParkAndSv6AndSortsNewestFirst() throws Exception {
        Path saveDir = temp.newFolder("save").toPath();
        Path oldSave = saveDir.resolve("Classic.sv6");
        Path newSave = saveDir.resolve("MegaPark.park");
        Path ignored = saveDir.resolve("notes.txt");
        Path backupsDir = saveDir.resolve("backups");
        Files.createDirectories(backupsDir);
        Files.writeString(backupsDir.resolve("Nested.park"), "ignored", StandardCharsets.UTF_8);

        Files.writeString(oldSave, "old", StandardCharsets.UTF_8);
        Files.writeString(newSave, "newer-content", StandardCharsets.UTF_8);
        Files.writeString(ignored, "text", StandardCharsets.UTF_8);

        Files.setLastModifiedTime(oldSave, FileTime.from(Instant.parse("2026-12-01T10:00:00Z")));
        Files.setLastModifiedTime(newSave, FileTime.from(Instant.parse("2026-12-18T08:00:00Z")));

        List<ParkSaveManager.ParkSaveEntry> entries = ParkSaveManager.listSaves(saveDir);
        assertEquals(2, entries.size());
        assertEquals("MegaPark.park", entries.get(0).fileName());
        assertEquals("Classic.sv6", entries.get(1).fileName());
        assertEquals("13 B", entries.get(0).formattedSize());
    }

    @Test
    public void backupSaveCreatesTimestampedCopyWithoutOverwriting() throws Exception {
        Path saveDir = temp.newFolder("save-backup").toPath();
        Path park = saveDir.resolve("Forest.park");
        Files.writeString(park, "park-bytes-v1", StandardCharsets.UTF_8);

        Instant now = Instant.parse("2026-12-18T00:30:45Z");
        Path first = ParkSaveManager.backupSave(park, saveDir, now, ZoneOffset.UTC);
        assertEquals("Forest-20261218-003045.park", first.getFileName().toString());
        assertEquals(saveDir.resolve("backups"), first.getParent());
        assertEquals("park-bytes-v1", Files.readString(first, StandardCharsets.UTF_8));

        Files.writeString(park, "park-bytes-v2", StandardCharsets.UTF_8);
        Path second = ParkSaveManager.backupSave(park, saveDir, now, ZoneOffset.UTC);
        assertEquals("Forest-20261218-003045-1.park", second.getFileName().toString());
        assertTrue(Files.isRegularFile(first));
        assertEquals("park-bytes-v1", Files.readString(first, StandardCharsets.UTF_8));
        assertEquals("park-bytes-v2", Files.readString(second, StandardCharsets.UTF_8));
    }
}
