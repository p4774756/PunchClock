package com.example.plugin;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.Set;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PluginFolderStateTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void officialRemovalApprovedSkippedAndForgetCustom() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolderState state = new PluginFolderState(dir);

        state.markOfficialRemoved("pdf-tagger");
        assertTrue(state.removedOfficialIds().contains("pdf-tagger"));
        assertTrue(state.officialRemoved("pdf-tagger", false));

        state.clearOfficialRemoved("pdf-tagger");
        assertFalse(state.officialRemoved("pdf-tagger", false));

        state.approve("custom-a");
        assertTrue(state.approvedIds().contains("custom-a"));
        state.skip("custom-b");
        assertTrue(state.skippedIds().contains("custom-b"));
        state.approve("custom-b");
        assertFalse(state.skippedIds().contains("custom-b"));

        state.forgetCustom("custom-a");
        assertFalse(state.approvedIds().contains("custom-a"));
        assertFalse(state.knownIds().contains("custom-a"));
    }

    @Test
    public void approvalBaselineRunsOnceAndApprovesExistingJars() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolderState state = new PluginFolderState(dir);
        assertFalse(state.hasApprovalBaseline());

        state.ensureApprovalBaseline(Set.of("demo-widget", "pdf-tagger"));
        assertTrue(state.hasApprovalBaseline());
        assertTrue(state.approvedIds().containsAll(Set.of("demo-widget", "pdf-tagger")));

        state.ensureApprovalBaseline(Set.of("other"));
        assertFalse(state.approvedIds().contains("other"));
    }

    @Test
    public void shouldBlockSeedRespectsRemovedAndLegacyKnown() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolderState state = new PluginFolderState(dir);
        state.markKnown(Set.of("old"));
        assertTrue(state.shouldBlockSeed("old", false));
        state.markOfficialRemoved("off");
        assertTrue(state.shouldBlockSeed("off", false));
        assertFalse(state.shouldBlockSeed("fresh", false));
    }
}