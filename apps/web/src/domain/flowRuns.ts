import type { FlowGraph } from './flows';

/** Flow runs (ADR 0054), as the API keeps them: Run now, the flow's runs, and one run with its log. */

/** WAITING: nothing runs until a person answers a gate (ADR 0059). */
export type RunStatus = 'RUNNING' | 'WAITING' | 'DONE' | 'FAILED' | 'STOPPED';
/** ASKING: a gate waiting for a person. */
export type BoxState = 'WAITING' | 'RUNNING' | 'ASKING' | 'DONE' | 'FAILED' | 'NOT_RUN';
export type RunEventKind = 'RUN_STARTED' | 'RUN_CUT_SHORT' | 'RUN_CONTINUED' | 'SOURCE_READ' | 'BOX_STARTED' | 'BOX_WAITING' | 'TOOLS_LEFT_OUT'
  | 'TOOL_CALLED' | 'REQUESTS_FOUND' | 'FILE_SAVED' | 'BOX_DONE' | 'BOX_FAILED' | 'BOX_NOT_RUN' | 'STOP_ASKED'
  | 'GATE_ASKED' | 'RUN_WAITING' | 'GATE_APPROVED' | 'GATE_REJECTED' | 'GATE_EXPIRED' | 'RUN_ENDED';
/** How a gate was answered: EXPIRED when no one answered in time, CANCELLED when its run stopped. */
export type GateDecision = 'APPROVED' | 'REJECTED' | 'EXPIRED' | 'CANCELLED';
/** How a run's gates went, for the Runs list: the one that says most. */
export type GateOutcome = 'ASKING' | 'EXPIRED' | 'REJECTED' | 'APPROVED_EDITED' | 'APPROVED';

export interface RunSummary {
  id: string;
  status: RunStatus;
  startedBy: string;
  startedAt: string;
  endedAt: string | null;
  /** What it ran on, such as the newest meeting's title; null until a source read it. */
  ranOn: string | null;
  /** The flow version it ran (ADR 0058), or null when a person ran the draft. */
  version: number | null;
  done: number;
  failed: number;
  boxes: number;
  /** How long it waited at gates for a person, apart from its working time. */
  waitedMillis: number;
  /** Null when no gate asked. */
  gates: GateOutcome | null;
}

/** A gate of a run: when it asked, until when it waits, and how it was answered. No customer data. */
export interface GateState {
  boxId: string;
  askedAt: string;
  waitsUntil: string;
  decision: GateDecision | null;
  edited: boolean;
  decidedAt: string | null;
}

/** A gate for the person who checks it, with what came into it (customer data). */
export interface GateView {
  boxId: string;
  name: string;
  lookFor: string;
  askedAt: string;
  waitsUntil: string;
  decision: GateDecision | null;
  decidedAt: string | null;
  text: string | null;
  /** The person's edit, when they approved one. */
  answer: string | null;
  reason: string | null;
}

/** A gate asking a person, in the Waiting for approval list. */
export interface WaitingGate {
  flowId: string;
  flowName: string;
  runId: string;
  version: number | null;
  ranOn: string | null;
  boxId: string;
  gateName: string;
  askedAt: string;
  waitsUntil: string;
}

export interface BoxRun {
  boxId: string;
  state: BoxState;
  startedAt: string | null;
  endedAt: string | null;
  failure: string | null;
  message: string | null;
  toolCalls: number;
  /** Whether the box kept what it gave, to show on request. */
  answered: boolean;
}

/** One line of the log: what ConXist did, never what a model said. */
export interface RunEvent {
  seq: number;
  at: string;
  boxId: string | null;
  kind: RunEventKind;
  detail: Record<string, unknown>;
}

export interface RunView {
  run: RunSummary;
  /** The drawing as it ran. */
  graph: FlowGraph;
  /** What each agent box was called when it ran, such as "Summary v2". */
  labels: Record<string, string>;
  boxes: BoxRun[];
  gates: GateState[];
  events: RunEvent[];
}

/** How a line looks while a run shows: carrying work now, delivered, held at a gate asking a person, or not used. */
export type LinePaint = 'live' | 'done' | 'held' | 'off';

/** A newer read of a run, joined to what the app has: the boxes and summary replaced, the new log lines added. */
export function mergeRun(before: RunView | null, next: RunView): RunView {
  if (!before || before.run.id !== next.run.id) return next;
  const seen = new Set(before.events.map((event) => event.seq));
  const events = [...before.events, ...next.events.filter((event) => !seen.has(event.seq))]
    .sort((a, b) => a.seq - b.seq);
  return { ...next, events };
}

/** The last log line's number, to ask only for what came after it. */
export function lastSeq(view: RunView | null): number {
  return view && view.events.length > 0 ? view.events[view.events.length - 1].seq : 0;
}

export function stateOf(view: RunView, boxId: string): BoxState {
  return view.boxes.find((box) => box.boxId === boxId)?.state ?? 'WAITING';
}

/** A line moves into the box working on what it carries, is solid once its answer arrived, and grey otherwise. */
export function linePaint(view: RunView, from: string, to: string): LinePaint {
  const source = stateOf(view, from);
  const target = stateOf(view, to);
  if (source === 'ASKING') return 'held';
  if (source !== 'DONE') return 'off';
  if (target === 'RUNNING') return 'live';
  return target === 'NOT_RUN' ? 'off' : 'done';
}

/** The boxes a waiting box still waits for, from the last time part of what it needs arrived. */
export function waitingFor(view: RunView, boxId: string): string[] {
  const last = [...view.events].reverse().find((event) => event.boxId === boxId && event.kind === 'BOX_WAITING');
  const named = last && Array.isArray(last.detail.for) ? (last.detail.for as string[]) : [];
  return named.filter((id) => stateOf(view, id) !== 'DONE');
}

/** The tools a box called so far. */
export function toolsSoFar(view: RunView, boxId: string): number {
  return view.events.filter((event) => event.boxId === boxId && event.kind === 'TOOL_CALLED').length;
}

/** How long a box or a run took, in whole seconds; null while it has not ended. */
export function seconds(startedAt: string | null, endedAt: string | null): number | null {
  if (!startedAt || !endedAt) return null;
  return Math.max(0, Math.round((Date.parse(endedAt) - Date.parse(startedAt)) / 1000));
}

/**
 * A run cut short when ConXist restarted (ADR 0056): stopped, and nothing ended it since it last started or continued.
 * A run a person stopped, or that ended by itself, ends with RUN_ENDED. Mirrors the API's CutShort.
 */
export function cutShort(view: RunView): boolean {
  if (view.run.status !== 'STOPPED') return false;
  const last = [...view.events].reverse().find((event) => ['RUN_ENDED', 'RUN_STARTED', 'RUN_CONTINUED', 'RUN_CUT_SHORT']
    .includes(event.kind));
  return last !== undefined && last.kind !== 'RUN_ENDED';
}

/** Whether a box was running when the restart cut its run short. */
export function wasRunning(view: RunView, boxId: string): boolean {
  if (!cutShort(view) || stateOf(view, boxId) !== 'NOT_RUN') return false;
  const cut = [...view.events].reverse().find((event) => event.kind === 'RUN_CUT_SHORT');
  return cut !== undefined && Array.isArray(cut.detail.running) && (cut.detail.running as unknown[]).includes(boxId);
}

/**
 * The boxes a run cut short starts with when it continues: those that had not finished, and that get everything they
 * need from boxes that had. Mirrors what the API starts first.
 */
export function continuesFrom(view: RunView): string[] {
  const finished = (id: string) => stateOf(view, id) === 'DONE';
  return view.graph.boxes.map((box) => box.id).filter((id) => {
    const state = stateOf(view, id);
    if (state === 'DONE' || state === 'FAILED') return false;
    const into = view.graph.lines.filter((line) => line.to === id).map((line) => line.from);
    return into.every(finished);
  });
}

/** The boxes of a run that finished. */
export function finishedBoxes(view: RunView): string[] {
  return view.graph.boxes.map((box) => box.id).filter((id) => stateOf(view, id) === 'DONE');
}

/** Whether a run goes on: it runs, or waits at a gate for a person. */
export function goesOn(status: RunStatus): boolean {
  return status === 'RUNNING' || status === 'WAITING';
}

export function gateOf(view: RunView, boxId: string): GateState | undefined {
  return view.gates.find((gate) => gate.boxId === boxId);
}

/**
 * The boxes a gate's lines lead to: they get the text next if it is approved, and don't run if it is rejected. Worked
 * out from the drawing, with no model (ADR 0059).
 */
export function afterGate(graph: FlowGraph, gateId: string): string[] {
  return graph.lines.filter((line) => line.from === gateId).map((line) => line.to);
}

/** Whole hours left until `until`, from `now`; 0 once it passed. */
export function hoursLeft(until: string, now: number): number {
  return Math.max(0, Math.ceil((Date.parse(until) - now) / 3_600_000));
}
