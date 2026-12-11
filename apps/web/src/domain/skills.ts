import type { AgentStatus, AgentSummary } from './agents';

/** Where a skill comes from: written in ConXist, or imported from a SKILL.md. Both belong to the team. */
export const SKILL_SOURCES = ['YOURS', 'IMPORTED'] as const;
export type SkillSource = (typeof SKILL_SOURCES)[number];

/** A way of working written once: when to use it and the steps. It holds no tools: only an agent does (ADR 0053). */
export interface SkillDefinition {
  name: string;
  description: string;
  instructions: string;
}

/** A skill as its page shows it. What is saved is what agents follow (ADR 0066). */
export interface Skill {
  id: string;
  source: SkillSource;
  status: AgentStatus;
  revision: number;
  definition: SkillDefinition;
  /** Stable codes of what stops agents from following it; empty when it is ready. */
  problems: string[];
  createdAt: string;
  updatedAt: string;
}

export interface SkillSummary {
  id: string;
  name: string;
  description: string;
  source: SkillSource;
  status: AgentStatus;
  /** Whether agents can follow it: it says when to use it and what to do. */
  ready: boolean;
  updatedAt: string;
}

/** A skill an agent follows, as it is saved now. */
export interface FollowedSkill {
  skillId: string;
  name: string;
  description: string;
  source: SkillSource;
  ready: boolean;
}

export const MAX_SKILL_NAME_LENGTH = 64;
export const MAX_DESCRIPTION_LENGTH = 1_024;
export const MAX_SKILL_INSTRUCTIONS_LENGTH = 20_000;
export const MAX_SKILLS = 10;
/** A SKILL.md larger than this is refused before it is sent. */
export const MAX_SKILL_FILE_BYTES = 64 * 1024;

export const SKILL_FILTERS = ['ALL', ...SKILL_SOURCES] as const;
export type SkillFilter = (typeof SKILL_FILTERS)[number];

/** Problems found while editing, before the server has seen the change, so the page reacts at once. */
export function localSkillProblems(draft: SkillDefinition): string[] {
  const problems: string[] = [];
  if (!draft.name.trim()) problems.push('name-required');
  if (!draft.description.trim()) problems.push('description-required');
  if (!draft.instructions.trim()) problems.push('instructions-required');
  return problems;
}

/**
 * The skill as a SKILL.md, the format Claude Code, Codex and other tools read: front matter with the name and when to
 * use it, then the instructions.
 */
export function skillMarkdown(draft: SkillDefinition): string {
  const name = slug(draft.name) || 'untitled';
  const description = draft.description.trim().replace(/\s+/g, ' ');
  return `---\nname: ${name}\ndescription: ${JSON.stringify(description)}\n---\n\n${draft.instructions.trimEnd()}\n`;
}

export function slug(name: string): string {
  return name.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase()
    .replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 64);
}

/** Active skills before archived ones, each group most recently changed first. */
export function sortSkills(skills: readonly SkillSummary[]): SkillSummary[] {
  return [...skills].sort((a, b) =>
    Number(a.status === 'ARCHIVED') - Number(b.status === 'ARCHIVED')
    || Date.parse(b.updatedAt) - Date.parse(a.updatedAt));
}

/** The agents that follow the skill. */
export function usersOf(skillId: string, agents: readonly AgentSummary[]): AgentSummary[] {
  return agents.filter((agent) => agent.skills.includes(skillId));
}

/** One row of an agent's Skills section: the skill's id, and what is known about it, or null when it is gone. */
export interface SkillRow {
  skillId: string;
  skill: FollowedSkill | null;
}

/**
 * What the agent follows. The server describes the skills it saved; a skill just added is described from the list of
 * skills.
 */
export function skillRows(ids: readonly string[], saved: readonly FollowedSkill[], list: readonly SkillSummary[]): SkillRow[] {
  return ids.map((skillId) => {
    const known = saved.find((skill) => skill.skillId === skillId);
    if (known) return { skillId, skill: known };
    const summary = list.find((skill) => skill.id === skillId);
    return {
      skillId,
      skill: summary ? {
        skillId: summary.id, name: summary.name, description: summary.description, source: summary.source,
        ready: summary.ready,
      } : null,
    };
  });
}

export const SKILL_MISSING = 'skill-missing';
export const SKILL_NOT_READY = 'skill-not-ready';
/** The agent problems that come from its skills, which the agent page works out again from what is on screen. */
export const SKILL_PROBLEMS: readonly string[] = [SKILL_MISSING, SKILL_NOT_READY];

/** What the skills an agent follows still need before it can run: skills that are gone, then ones not ready. */
export function skillRowProblems(rows: readonly SkillRow[]): string[] {
  const problems: string[] = [];
  if (rows.some((row) => row.skill === null)) problems.push(SKILL_MISSING);
  if (rows.some((row) => row.skill !== null && !row.skill.ready)) problems.push(SKILL_NOT_READY);
  return problems;
}
