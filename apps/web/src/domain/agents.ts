import type { McpToolPick } from './mcps';
import type { PinnedSkill, SkillPin } from './skills';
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
 * The draft or a published version: everything the agent is. Style, what it takes in and gives back, Knowledge and
 * its own limits left the agent in ADR 0023; run limits belong to the workspace.
 */
export interface AgentDefinition {
  name: string;
  purpose: string;
  instructions: string;
  /** The skills it follows, each at a fixed version. */
  skills: SkillPin[];
  tools: string[];
  /** Tools of the workspace's MCP servers (ADR 0017). */
  mcpTools: McpToolPick[];
  /** Its tools and folders in the workspace's own storage (ADR 0037); absent in older answers, read as none. */
  storage?: AgentStorageAccess;
  /** Null only for an agent saved before agents picked their own model, until someone picks one. */
  model: AgentModel | null;
}

export interface VersionInfo {
  number: number;
  publishedAt: string;
}

/** An agent as its page shows it. */
export interface Agent {
  id: string;
  status: AgentStatus;
  revision: number;
  draft: AgentDefinition;
  publishedVersion: number;
  draftPublished: boolean;
  /** Stable codes of what stops the draft from being published; empty when it is ready. */
  problems: string[];
  /** The skills the saved draft follows that this workspace can use; a pin missing here is gone. */
  skills: PinnedSkill[];
  versions: VersionInfo[];
  createdAt: string;
  updatedAt: string;
}

/**
 * Something that uses an agent or a skill; while anything does, it can't be deleted. For now only agents use things
 * (a skill they follow); flows and schedules will use agents. `where` says which of the agent's draft and live
 * version follow it.
 */
export interface AgentUse {
  /** An agent that hands work to it, or a flow with a box that runs it (ADR 0043). */
  kind: 'AGENT' | 'FLOW';
  id: string;
  name: string;
  where: 'DRAFT' | 'LIVE' | 'BOTH';
  archived: boolean;
}

export interface AgentSummary {
  id: string;
  name: string;
  purpose: string;
  status: AgentStatus;
  publishedVersion: number;
  draftPublished: boolean;
  /** What its draft runs on, so Settings can show who uses each model. */
  model: AgentModel | null;
  /** The skills its draft follows, so a skill can show who uses it. */
  skills: SkillPin[];
  updatedAt: string;
}

export interface AgentVersion {
  agentId: string;
  number: number;
  definition: AgentDefinition;
  publishedAt: string;
}

export interface AgentToolInfo {
  id: string;
  toolName: string;
  readOnly: boolean;
}

/** An agent that uses one of ConXist's own tools, in its draft, its live version or both (ADR 0038). */
export interface AgentToolUse {
  tool: string;
  agentId: string;
  agentName: string;
  where: 'DRAFT' | 'LIVE' | 'BOTH';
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

/** Where an agent stands, as one label: archived, never published, published with changes waiting, or live. */
export type AgentState = 'archived' | 'draft' | 'changed' | 'live';

export function stateOf(agent: Pick<AgentSummary, 'status' | 'publishedVersion' | 'draftPublished'>): AgentState {
  if (agent.status === 'ARCHIVED') return 'archived';
  if (agent.publishedVersion === 0) return 'draft';
  return agent.draftPublished ? 'live' : 'changed';
}

/** Problems found while editing, before the server has seen the change, so Publish reacts at once. */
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
