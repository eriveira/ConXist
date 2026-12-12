package com.conxist.flows.domain;

/**
 * Something to fix before the flow can run. The flow is still saved as it is: it may be unfinished.
 *
 * @param code  stable, so the app words it in the person's language
 * @param boxId the box to fix, or null when it is about the whole flow
 */
public record FlowProblem(String code, String boxId) {

    public static final String SOURCE_MISSING = "source-missing";
    public static final String SOURCE_UNAVAILABLE = "source-unavailable";
    public static final String NOTHING_IN = "nothing-in";
    public static final String AGENT_NOT_PICKED = "agent-not-picked";
    public static final String AGENT_UNAVAILABLE = "agent-unavailable";
    /** The agent is there but can't run as it is saved, for example without instructions (ADR 0066). */
    public static final String AGENT_NOT_READY = "agent-not-ready";
    /** A repository box with no repository picked yet (ADR 0068). */
    public static final String REPOSITORY_NOT_PICKED = "repository-not-picked";
    public static final String FOLDER_NOT_PICKED = "folder-not-picked";
    /** A folder on the computer ConXist runs on that it can't reach now, or may no longer save in (ADR 0067). */
    public static final String FOLDER_UNAVAILABLE = "folder-unavailable";
    /** A gate with nothing after it holds nothing back. */
    public static final String NOTHING_AFTER = "nothing-after";
}
