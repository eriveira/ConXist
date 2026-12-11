import type { McpToolPick } from './mcps';
import type { FollowedSkill } from './skills';
import type { AgentStorageAccess } from './storage';

export const EFFORTS = ['LOW', 'MEDIUM', 'HIGH'] as const;
export type Effort = (typeof EFFORTS)[number];
export type AgentStatus = 'ACTIVE' | 'ARCHIVED';

/** What an agent runs on (ADR 0014): a provider connected in Settings, one of its models, and how hard it thinks. */
export interface AgentModel {
  provider: string;
  model: string;
  effort: Effort;
}

/**
 * Everything the agent is, as it is saved: what is saved is what runs (ADR 0066). Style, what it takes in and gives back, Knowledge and
 * its own limits left the agent in ADR 0023; run limits belong to the workspace.
 */
export interface AgentDefinition {
  name: string;
  purpose: string;
  instructions: string;
  /** The ids of the skills it follows, as each is saved now. */
  skills: string[];
  tools: string[];
  /** Tools of the workspace's MCP servers (ADR 0017). */
  mcpTools: McpToolPick[];
  /** Its tools and folders in the workspace's own storage (ADR 0037); absent in older answers, read as none. */
  storage?: AgentStorageAccess;
  /** Null only for an agent saved before agents picked their own model, until someone picks one. */
  model: AgentModel | null;
}

/** An agent as its page shows it. */
export interface Agent {
  id: string;
  status: AgentStatus;
  revision: number;
  definition: AgentDefinition;
  /** Stable codes of what stops it from running; empty when it is ready. */
  problems: string[];
  /** The skills it follows that this workspace can use; a skill missing here is gone. */
  skills: FollowedSkill[];
  createdAt: string;
  updatedAt: string;
}

/**
 * Something that uses an agent or a skill; while anything does, it can't be deleted: an agent that follows a skill, or
 * a flow that runs an agent.
 */
export interface AgentUse {
  /** An agent that hands work to it, or a flow with a box that runs it (ADR 0043). */
  kind: 'AGENT' | 'FLOW';
  id: string;
  name: string;
  archived: boolean;
}

export interface AgentSummary {
  id: string;
  name: string;
  purpose: string;
  status: AgentStatus;
  /** Whether nothing stops it from running. */
  ready: boolean;
  /** What it runs on, so Settings can show who uses each model. */
  model: AgentModel | null;
  /** The ids of the skills it follows, so a skill can show who uses it. */
  skills: string[];
  updatedAt: string;
}

export interface AgentToolInfo {
  id: string;
  toolName: string;
  readOnly: boolean;
}

/** An agent that uses one of ConXist's own tools (ADR 0038). */
export interface AgentToolUse {
  tool: string;
  agentId: string;
  agentName: string;
  archived: boolean;
}

/** Whether agents may pick one of ConXist's own tools, and whether Tuga reads with it (ADR 0040). */
export interface ConxistToolSwitch {
  tool: string;
  toolName: string;
  readOnly: boolean;
  agents: boolean;
  tuga: boolean;
}

export const MAX_NAME_LENGTH = 60;
export const MAX_PURPOSE_LENGTH = 200;
export const MAX_INSTRUCTIONS_LENGTH = 8_000;

/** Problems found while editing, before the server has seen the change, so the page reacts at once. */
export function localProblems(draft: AgentDefinition): string[] {
  const problems: string[] = [];
  if (!draft.name.trim()) problems.push('name-required');
  if (!draft.instructions.trim()) problems.push('instructions-required');
  if (!draft.model) problems.push('model-required');
  return problems;
}

/** Adds the item if it is missing, or takes it out, keeping the order of `all`. */
export function toggled<T>(selected: readonly T[], item: T, all: readonly T[]): T[] {
  const next = selected.includes(item) ? selected.filter((entry) => entry !== item) : [...selected, item];
  return all.filter((entry) => next.includes(entry));
}

/** Active agents first, each group most recently changed first. */
export function sortAgents(agents: readonly AgentSummary[]): AgentSummary[] {
  return [...agents].sort((a, b) =>
    Number(a.status === 'ARCHIVED') - Number(b.status === 'ARCHIVED') || Date.parse(b.updatedAt) - Date.parse(a.updatedAt));
}
