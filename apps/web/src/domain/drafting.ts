import type { AgentDefinition, AgentModel } from './agents';
import type { SkillDefinition } from './skills';

/** Settings › Tuga › Assisted creation (ADR 0029): whether and how Tuga drafts agents and skills. */
export interface DraftingSettings {
  /** What a save sends back, so a save made from older values is refused instead of undoing a newer change. */
  revision: number;
  enabled: boolean;
  /** Whether New agent can offer "Draft with Tuga" now: drafting is on, agents are ticked and the model can run. */
  agentsReady: boolean;
  skillsReady: boolean;
  /** What Tuga drafts on: the model picked for drafting, else Tuga's own. */
  model: AgentModel;
  /** False while drafting uses Tuga's own model. */
  modelPicked: boolean;
  draftAgents: boolean;
  draftSkills: boolean;
  /** The rules every draft follows: the workspace's own, or ConXist's suggested ones. */
  writingRules: string;
  /** Whether the workspace saved its own writing rules; if not, `writingRules` are ConXist's suggestions. */
  writingRulesEdited: boolean;
  /** ConXist's suggested writing rules, which Reset puts back. */
  suggestedWritingRules: string;
  /** More writing rules a person may add, one press each. */
  moreWritingRules: string[];
  /** What a person edits: the workspace's version of the writing guide, or ConXist's when it has none. */
  guide: string;
  /** ConXist's current writing guide, which Restore puts back. */
  conxistGuide: string;
  guideEdited: boolean;
  /** When the workspace saved its own guide, as an ISO date, or null. */
  guideChangedAt: string | null;
  maxWritingRules: number;
  maxGuide: number;
  /** The most characters a brief may hold. */
  maxBrief: number;
}

/**
 * Everything a save sends: a null provider drafts on Tuga's model, a null guide restores ConXist's, and null writing
 * rules put back ConXist's suggested ones.
 */
export interface DraftingChange {
  revision: number;
  enabled: boolean;
  provider: string | null;
  model: string | null;
  effort: string | null;
  draftAgents: boolean;
  draftSkills: boolean;
  writingRules: string | null;
  guide: string | null;
}

/** The change that keeps everything as saved, for a card to change only its own part. */
export function unchangedDrafting(saved: DraftingSettings): DraftingChange {
  const model = saved.modelPicked ? saved.model : null;
  return {
    revision: saved.revision,
    enabled: saved.enabled,
    provider: model?.provider ?? null,
    model: model?.model ?? null,
    effort: model?.effort ?? null,
    draftAgents: saved.draftAgents,
    draftSkills: saved.draftSkills,
    writingRules: saved.writingRulesEdited ? saved.writingRules : null,
    guide: saved.guideEdited ? saved.guide : null,
  };
}

/** A skill of the workspace that Tuga picked for the agent, at its newest published version. */
export interface PickedSkill {
  id: string;
  name: string;
  version: number;
  why: string;
}

/** A skill the workspace lacks, which Tuga can draft too when the person ticks it. */
export interface MissingSkill {
  name: string;
  brief: string;
}

/** Tuga's draft of an agent. Nothing exists until the person presses Create draft. */
export interface AgentDraft {
  purpose: string;
  instructions: string;
  skills: PickedSkill[];
  missingSkills: MissingSkill[];
}

/** Tuga's draft of a skill. */
export interface SkillDraft {
  description: string;
  instructions: string;
}

/**
 * The agent's draft once Tuga's draft is accepted: its purpose, instructions and the ticked skills, keeping the
 * name, model and tools the new agent was created with.
 */
export function draftedAgent(created: AgentDefinition, draft: AgentDraft, ticked: ReadonlySet<string>): AgentDefinition {
  return {
    ...created,
    purpose: draft.purpose,
    instructions: draft.instructions,
    skills: draft.skills.filter((skill) => ticked.has(skill.id)).map((skill) => ({ skillId: skill.id, version: skill.version })),
  };
}

/** The skill's draft once Tuga's draft is accepted, keeping the name and needs it was created with. */
export function draftedSkill(created: SkillDefinition, draft: SkillDraft): SkillDefinition {
  return { ...created, description: draft.description, instructions: draft.instructions };
}
