package com.conxist.flows.domain;

/**
 * What a box on the canvas is: a source the flow reads, an agent it runs, where it saves an answer as a file, or a gate
 * where a person checks the answer before it goes on.
 */
public enum BoxKind {
    SOURCE, AGENT, SAVE, GATE
}
