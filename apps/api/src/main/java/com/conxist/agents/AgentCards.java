package com.conxist.agents;

import java.util.List;
import java.util.UUID;

/** Lets another module list the current workspace's agents by name and whether each can run (flows, ADR 0043). */
public interface AgentCards {

    /** Every agent of the current workspace, archived ones too, by name. */
    List<AgentCard> all();

    /**
     * @param ready    whether nothing stops it from running (ADR 0066)
     * @param archived whether it is archived; a flow can't use it then
     */
    record AgentCard(UUID id, String name, boolean ready, boolean archived) {
    }
}
