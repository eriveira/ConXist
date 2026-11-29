package com.conxist.runs.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import com.conxist.runs.domain.DraftingSettings;

/** How each workspace set up Tuga's drafting (ADR 0029); a workspace without a row never changed it (revision 0). */
public interface DraftingSettingsRepository {

    Optional<Saved> find(UUID workspaceId);

    /**
     * Saves the settings only if the workspace's are still at {@code revision}, in one statement.
     *
     * @return false when they changed since, so nothing was saved
     */
    boolean save(UUID workspaceId, DraftingSettings settings, long revision, Instant at);

    /** The settings as saved, with the revision a change must name. */
    record Saved(DraftingSettings settings, long revision) {
    }
}
