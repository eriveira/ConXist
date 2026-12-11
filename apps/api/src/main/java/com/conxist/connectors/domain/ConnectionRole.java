package com.conxist.connectors.domain;

/** What a connection does for its workspace (ADR 0032, ADR 0065). One service may play several; it plays at
 * least one. */
public enum ConnectionRole {
    /** ConXist reads from it: it shows on Home, and its view opens there. */
    SOURCE,
    /** Its repositories show in Sources (ADR 0065): code, pull requests and commits, read live. */
    REPOSITORY,
    /** The workspace keeps its files there. */
    STORAGE,
    /** Agents may use the tools a person ticked. */
    TOOL
}
