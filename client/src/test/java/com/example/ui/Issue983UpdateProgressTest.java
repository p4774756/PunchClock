package com.example.ui;

import com.example.service.TransferIo;
import org.junit.Test;

import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * #983：下載進度的百分比要跟看得見的填色一致，完成時要對齊 100%。
 */
public class Issue983UpdateProgressTest {

    @Test
    public void copyReportsZeroBeforeFirstChunk() throws Exception {
        List<long[]> reports = new ArrayList<>();
        byte[] payload = new byte[100_000];
        TransferIo.copy(new ByteArrayInputStream(payload), new ByteArrayOutputStream(),
                payload.length, (done, total) -> reports.add(new long[] {done, total}));
        assertFalse(reports.isEmpty());
        assertEquals(0L, reports.get(0)[0]);
        assertEquals(payload.length, reports.get(0)[1]);
        assertEquals(payload.length, reports.get(reports.size() - 1)[0]);
    }

    @Test
    public void completeProgressSnapsFillAndPercentToHundred() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            bar.setSize(380, 40);
            bar.doLayout();
            javax.swing.JLabel detail = new javax.swing.JLabel(" ");
            TransferProgressDialog.applyProgress(bar, detail, 80_000L, 1_000_000L);
            TransferProgressDialog.completeProgress(bar, detail, 80_000L, 1_000_000L);
            assertEquals(1000, bar.getValue());
            assertEquals("100%", bar.getString());
            assertFalse(bar.isIndeterminate());
        });
    }

    @Test
    public void knownSizeStartsAtZeroDeterminate() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            bar.setSize(380, 40);
            bar.doLayout();
            javax.swing.JLabel detail = new javax.swing.JLabel(" ");
            TransferProgressDialog.applyProgress(bar, detail, 0L, 10_000_000L);
            assertFalse(bar.isIndeterminate());
            assertEquals(0, bar.getValue());
            assertTrue(bar.isStringPainted());
            assertEquals("0%", bar.getString());
            assertEquals("0 B / 9.5 MB", detail.getText());
        });
    }

    @Test
    public void applyProgressDetailOmitsConflictingPercent() {
        assertEquals("4.6 MB / 9.5 MB", TransferProgressDialog.formatDetail(4_800_000L, 10_000_000L));
        assertFalse(TransferProgressDialog.formatDetail(4_800_000L, 10_000_000L).contains("%"));
        assertEquals("0 B / 9.5 MB", TransferProgressDialog.formatDetail(0L, 10_000_000L));
    }

    @Test
    public void finishAndAwaitSnapsToComplete() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            bar.setSize(380, 40);
            bar.doLayout();
            javax.swing.JLabel detail = new javax.swing.JLabel(" ");
            TransferProgressDialog.applyProgress(bar, detail, 1_000_000L, 10_000_000L);
            TransferProgressDialog.completeProgress(bar, detail, 1_000_000L, 10_000_000L);
            assertEquals(1000, bar.getValue());
            assertEquals("100%", bar.getString());
            assertEquals("9.5 MB / 9.5 MB", detail.getText());
        });
    }
}
