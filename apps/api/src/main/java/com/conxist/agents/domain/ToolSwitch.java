package com.conxist.agents.domain;

/**
 * Whether the workspace lets agents pick one of ConXist's own tools, and whether Tuga reads with it (ADR 0040). A tool
 * without saved switches is on for both, as before.
 */
public record ToolSwitch(boolean agents, boolean tuga) {

    public static final ToolSwitch ON = new ToolSwitch(true, true);
}
