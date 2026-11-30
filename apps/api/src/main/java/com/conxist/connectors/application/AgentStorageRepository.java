package com.conxist.connectors.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.conxist.connectors.domain.AgentFolder;
import com.conxist.connectors.domain.StorageTool;

/** What a workspace lets agents do in its own storage (ADR 0037): the tools it allows and the folders they reach. */
public interface AgentStorageRepository {

    /** The tools it allows; empty when it never ticked any, and {@link StorageTool#DEFAULT} applies. */
    Optional<List<StorageTool>> tools(UUID workspaceId);

    void saveTools(UUID workspaceId, List<StorageTool> tools, Instant at);

    /** The tools Tuga may read with (ADR 0040); none when it never turned any on. */
    List<StorageTool> tugaTools(UUID workspaceId);

    void saveTugaTools(UUID workspaceId, List<StorageTool> tools, Instant at);

    /** Its folders, by path. */
    List<AgentFolder> folders(UUID workspaceId);

    /** Adds the folder, or changes whether agents may write in it. */
    void saveFolder(UUID workspaceId, AgentFolder folder, Instant at);

    /** False when it was not there. */
    boolean deleteFolder(UUID workspaceId, String path);
}
