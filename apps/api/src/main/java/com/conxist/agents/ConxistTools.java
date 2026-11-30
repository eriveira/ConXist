package com.conxist.agents;

import java.util.Arrays;
import java.util.List;
import com.conxist.agents.domain.AgentTool;

/**
 * Which of ConXist's own tools the current workspace lets Tuga read with (ADR 0040), answered by the agents module,
 * which keeps every ConXist tool's switches. Agents get only the tools switched on for them, checked on their drafts.
 */
public interface ConxistTools {

    /** The full names of the tools Tuga may use, such as {@code conxist.get_transcript}. */
    List<String> forTuga();

    /** For a workspace that never switched any off. */
    static ConxistTools all() {
        return () -> Arrays.stream(AgentTool.values()).map(AgentTool::toolName).toList();
    }
}
