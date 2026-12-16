/** Knowledge search (ADR 0070): the workspace's settings, where its index stands, and answers with their passages. */

export interface KnowledgeLimits {
  minPassageTokens: number;
  maxPassageTokens: number;
  maxOverlapTurns: number;
  minResults: number;
  maxResults: number;
  maxQuestion: number;
}

export interface KnowledgeSettings {
  model: string;
  passageTokens: number;
  overlapTurns: number;
  results: number;
  lowestMatch: number;
  titleInFront: boolean;
  revision: number;
  /** The embedding models a workspace may pick. */
  models: string[];
  limits: KnowledgeLimits;
}

export type KnowledgeChange = Pick<KnowledgeSettings,
  'model' | 'passageTokens' | 'overlapTurns' | 'results' | 'lowestMatch' | 'titleInFront' | 'revision'>;

export function changeOf(settings: KnowledgeSettings): KnowledgeChange {
  const { model, passageTokens, overlapTurns, results, lowestMatch, titleInFront, revision } = settings;
  return { model, passageTokens, overlapTurns, results, lowestMatch, titleInFront, revision };
}

/** Whether a change makes ConXist cut and embed every meeting again: its model or how meetings are cut. */
export function reindexes(saved: KnowledgeChange, change: KnowledgeChange): boolean {
  return saved.model !== change.model || saved.passageTokens !== change.passageTokens
    || saved.overlapTurns !== change.overlapTurns || saved.titleInFront !== change.titleInFront;
}

export function changed(saved: KnowledgeChange, change: KnowledgeChange): boolean {
  return reindexes(saved, change) || saved.results !== change.results || saved.lowestMatch !== change.lowestMatch;
}

/** Each value inside the limits the API keeps. */
export function settingsValid(change: KnowledgeChange, limits: KnowledgeLimits): boolean {
  const whole = (value: number, min: number, max: number) => Number.isInteger(value) && value >= min && value <= max;
  return whole(change.passageTokens, limits.minPassageTokens, limits.maxPassageTokens)
    && whole(change.overlapTurns, 0, limits.maxOverlapTurns)
    && whole(change.results, limits.minResults, limits.maxResults)
    && Number.isFinite(change.lowestMatch) && change.lowestMatch >= 0 && change.lowestMatch <= 1;
}

export interface KnowledgeSourceStatus {
  sourceId: string;
  name: string;
  searched: boolean;
  meetings: number;
  indexed: number;
  passages: number;
}

export interface KnowledgeFailed {
  sourceId: string;
  meetingId: string;
  title: string;
  problem: string;
}

export interface KnowledgeStatus {
  /** Whether the workspace has the key its embedding model needs. */
  ready: boolean;
  model: string;
  meetings: number;
  indexed: number;
  waiting: number;
  failed: KnowledgeFailed[];
  /** Why the last pass stopped, such as a refused key; null when it did not. */
  stopped: string | null;
  sources: KnowledgeSourceStatus[];
}

/** Whether the index has something to say: meetings still to index, or a pass that stopped. */
export function indexing(status: KnowledgeStatus): boolean {
  return status.ready && (status.waiting > 0 || status.stopped !== null);
}

export interface KnowledgePassage {
  sourceId: string;
  meetingId: string;
  title: string;
  recordedAt: string | null;
  /** hh:mm:ss of its first transcript line, or empty. */
  from: string;
  to: string;
  text: string;
  score: number;
}

export interface KnowledgeAnswer {
  outcome: 'ANSWERED' | 'DECLINED' | 'CUT_OFF' | 'STEP_LIMIT' | 'TOOL_LIMIT' | 'TIME_LIMIT';
  /** Null when nothing was found or the model stopped without one. */
  answer: string | null;
  /** Number n in the answer is passages[n - 1]. */
  passages: KnowledgePassage[];
  requestsFound: { request: string; foundIn: string }[];
  model: string | null;
  millis: number;
}

/** One line of an answer, cut into text and the passage numbers it points to. */
export type AnswerPart = { text: string } | { cite: number };

/**
 * An answer's text with each [n] that names a passage it was given turned into a citation; any other bracket stays
 * as written, so a made-up number never links anywhere.
 */
export function citationsOf(answer: string, passages: number): AnswerPart[] {
  const parts: AnswerPart[] = [];
  let last = 0;
  for (const match of answer.matchAll(/\[(\d{1,2})\]/g)) {
    const number = Number(match[1]);
    if (number < 1 || number > passages) continue;
    if (match.index > last) parts.push({ text: answer.slice(last, match.index) });
    parts.push({ cite: number });
    last = match.index + match[0].length;
  }
  if (last < answer.length) parts.push({ text: answer.slice(last) });
  return parts;
}

/** A passage's place in its meeting: "00:12:04–00:14:30", or empty when it has no times. */
export function rangeOf(passage: KnowledgePassage): string {
  if (!passage.from) return '';
  return passage.from === passage.to ? passage.from : `${passage.from}–${passage.to}`;
}

/** The person's recent questions, newest first, kept in this browser per workspace. */
const RECENT_KEY = 'conxist.knowledge.recent.';
export const MAX_RECENT = 5;

export function recentQuestions(workspaceId: string, storage: Storage = window.localStorage): string[] {
  try {
    const kept: unknown = JSON.parse(storage.getItem(RECENT_KEY + workspaceId) ?? '[]');
    return Array.isArray(kept) ? kept.filter((item): item is string => typeof item === 'string').slice(0, MAX_RECENT) : [];
  } catch {
    return [];
  }
}

export function rememberQuestion(workspaceId: string, question: string, storage: Storage = window.localStorage): string[] {
  const asked = question.trim();
  const next = [asked, ...recentQuestions(workspaceId, storage).filter((item) => item !== asked)].slice(0, MAX_RECENT);
  try {
    storage.setItem(RECENT_KEY + workspaceId, JSON.stringify(next));
  } catch {
    // A browser that keeps nothing still asks; it only forgets.
  }
  return next;
}
