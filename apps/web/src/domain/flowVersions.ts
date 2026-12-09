import { type Box, type FlowGraph, type FlowRuns } from './flows';

/**
 * Flow versions (ADR 0057): Publish keeps the draft as the next numbered version, and the newest is live. Runs use the
 * live version; a person may run the draft to try it. A version is never changed; restoring one puts it in the draft.
 */

export const MAX_VERSION_NOTE = 200;

export interface VersionSummary {
  number: number;
  note: string;
  publishedAt: string;
  /** How many runs of this version are kept. */
  runs: number;
}

export interface VersionView {
  number: number;
  note: string;
  publishedAt: string;
  graph: FlowGraph;
}

/** One difference between the live version and the draft, as Publish lists it. */
export type VersionChange =
  | { kind: 'added' | 'removed' | 'changed'; box: Box }
  | { kind: 'lines'; added: number; removed: number }
  | { kind: 'runs' };

/**
 * What the draft changes from `live`: boxes added, removed or with other settings, lines drawn or taken away, and when
 * it runs. Where a box sits is not a change, as for the API.
 */
export function versionChanges(live: FlowGraph | null, draft: FlowGraph): VersionChange[] {
  const before = new Map((live?.boxes ?? []).map((box) => [box.id, box]));
  const after = new Map(draft.boxes.map((box) => [box.id, box]));
  const changes: VersionChange[] = [];
  for (const box of draft.boxes) {
    const was = before.get(box.id);
    if (!was) changes.push({ kind: 'added', box });
    else if (settingsOf(was) !== settingsOf(box)) changes.push({ kind: 'changed', box });
  }
  for (const box of live?.boxes ?? []) {
    if (!after.has(box.id)) changes.push({ kind: 'removed', box });
  }
  const linesBefore = new Set((live?.lines ?? []).map(lineKey));
  const linesAfter = new Set(draft.lines.map(lineKey));
  const added = [...linesAfter].filter((line) => !linesBefore.has(line)).length;
  const removed = [...linesBefore].filter((line) => !linesAfter.has(line)).length;
  if (added + removed > 0) changes.push({ kind: 'lines', added, removed });
  if (live && runsKey(live.runs) !== runsKey(draft.runs)) changes.push({ kind: 'runs' });
  return changes;
}

/** The next version Publish makes. */
export const nextVersion = (liveVersion: number) => liveVersion + 1;

function settingsOf(box: Box): string {
  return JSON.stringify({ ...box, x: 0, y: 0, gate: box.gate ?? null });
}

const lineKey = (line: { from: string; to: string }) => `${line.from}\u0000${line.to}`;

function runsKey(runs: FlowRuns): string {
  return JSON.stringify({ ...runs, schedule: runs.schedule && { ...runs.schedule, at: runs.schedule.at.slice(0, 5) } });
}
