/**
 * Agents: saved job descriptions a person configures in plain language (ADR 0010), and the skills they follow: ways of
 * working written once (ADR 0011). Neither has versions (ADR 0066): what is saved is what runs. This module only keeps
 * what each agent and skill is; the {@code runs} module runs them (ADR 0012), reading one through
 * {@link com.conxist.agents.AgentBriefs}.
 */
package com.conxist.agents;
