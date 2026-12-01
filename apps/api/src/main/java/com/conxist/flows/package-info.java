/**
 * Flows (ADR 0043, ADR 0044): a workspace's flows, each drawn on a canvas as boxes joined by lines. Source boxes say
 * what it reads, agent boxes run a published version of an agent on what came in and on what the agents before them
 * gave back, and Save to a folder boxes keep an answer as a file; when the flow runs is set on the flow. This first slice keeps the drawing (the draft); running it
 * comes next. Agents are read through {@link com.conxist.agents.AgentCards}; an agent a flow uses can't be deleted
 * ({@link com.conxist.agents.AgentUsers}).
 */
package com.conxist.flows;
