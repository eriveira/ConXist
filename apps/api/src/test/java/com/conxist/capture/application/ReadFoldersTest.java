package com.conxist.capture.application;

import static org.assertj.core.api.Assertions.assertThat;
import java.time.Instant;
import java.util.UUID;
import com.conxist.testing.FixedWorkspace;
import com.conxist.testing.ImmediateUnitOfWork;
import com.conxist.testing.RecordedEvents;
import com.conxist.testing.TestClock;
import org.junit.jupiter.api.Test;

/** The folders agents can read, as a flow's Add menu lists them (ADR 0045). Turning folders on and off is covered by
 * {@code ReadingFoldersIntegrationTest}, against real storage. */
class ReadFoldersTest {

    private final FixedWorkspace workspace = FixedWorkspace.standard();
    private final CaptureFakes.Folders folders = new CaptureFakes.Folders();
    // Listing reads only the folders: storage, new sources and the upload policy are not reached.
    private final ReadFolders read = new ReadFolders(folders, new CaptureFakes.Documents(), null, new CaptureFakes.Sources(),
            null, null, new CaptureFakes.Extractor(),
            new CaptureContext(workspace, new RecordedEvents(), new ImmediateUnitOfWork(), TestClock.fixed()));

    @Test
    void lists_only_the_folders_that_are_on_in_this_workspace_by_path() {
        save(workspace.id(), "notes/", true);
        save(workspace.id(), "contracts/", true);
        save(workspace.id(), "old/", false);
        save(UUID.randomUUID(), "elsewhere/", true);

        assertThat(read.reading()).extracting(ReadFolders.ReadingFolder::folder).containsExactly("contracts/", "notes/");
    }

    private void save(UUID workspaceId, String folder, boolean reading) {
        folders.save(new ReadingFolderRepository.Folder(UUID.randomUUID(), workspaceId, folder, reading), Instant.EPOCH);
    }
}
