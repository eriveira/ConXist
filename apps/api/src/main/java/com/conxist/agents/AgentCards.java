package com.conxist.agents;

import java.util.List;
import java.util.UUID;

/** Lets another module list the current workspace's agents by name and how far each is published (flows, ADR 0043). */
public interface AgentCards {

    /** Every agent of the current workspace, archived ones too, by name. */
    List<AgentCard> all();

    /**
     * @param publishedVersion the newest version, or 0 when it was never published
     * @param archived         whether it is archived; a flow can't use it then
     */
    record AgentCard(UUID id, String name, int publishedVersion, boolean archived) {
    }
}
