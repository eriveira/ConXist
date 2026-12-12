import { folderPath } from './storage';

/**
 * A flow (ADR 0043, simplified in ADR 0044): boxes on a canvas joined by lines. Source boxes say what it reads, agent
 * boxes run an agent as it is saved (ADR 0066), a gate holds an answer until a person checks it (owner, 2026-12-07), and
 * Save to a folder keeps an answer as a file. When it runs is set once,
 * on the flow. Agents give back plain text (ADR 0023), so a line always carries text and only its two ends are
 * checked; {@link refusal} mirrors the API's check, so the canvas explains a line at once, and the API checks again.
 */

export const RUN_ONS = ['NEW_ITEMS', 'SCHEDULE', 'BY_HAND'] as const;
export type RunOn = (typeof RUN_ONS)[number];
export const REPEATS = ['HOURLY', 'WEEKDAYS', 'DAILY', 'WEEKLY', 'MONTHLY'] as const;
export type Repeats = (typeof REPEATS)[number];
export const IF_TAKEN = ['KEEP_BOTH', 'REPLACE'] as const;
export type IfTaken = (typeof IF_TAKEN)[number];
export type BoxKind = 'SOURCE' | 'AGENT' | 'SAVE' | 'GATE';

export interface Schedule {
  repeats: Repeats;
  /** "09:00", in the workspace's time zone. */
  at: string;
}

/** When the whole flow runs: on each new meeting or file of its sources, on a schedule, or when someone presses Run. */
export interface FlowRuns {
  on: RunOn;
  schedule: Schedule | null;
  /** The last day it runs, "2027-03-31", or null for no end. */
  until: string | null;
}

export const REPOSITORY_READS = ['PULL_REQUESTS', 'COMMITS'] as const;
export type RepositoryReads = (typeof REPOSITORY_READS)[number];

/**
 * What a source box reads from a repository of a connection that plays Repository (ADR 0068): its newest open pull
 * request, or the newest commits of a branch. `name` ("owner/name") is null until the person picks one in the box.
 */
export interface RepositoryRead {
  name: string | null;
  reads: RepositoryReads;
  /** For commits, the branch read, or null for the repository's own; none for pull requests. */
  branch: string | null;
}

/** A repository box as the Add menu puts it on the canvas: the repository is picked in the box. */
export const NO_REPOSITORY: RepositoryRead = { name: null, reads: 'PULL_REQUESTS', branch: null };

/**
 * What a source box reads, one of three (ADR 0045): a source ConXist keeps, a connection read live (the meetings of
 * one that plays Source, such as Plaud, or with `repository` a repository of one that plays Repository, ADR 0068), or
 * a folder of the workspace's storage that agents can read.
 */
export interface SourceSettings {
  sourceId: string | null;
  /** A folder of the workspace's storage, ending in "/". */
  folder: string | null;
  connectionId?: string | null;
  repository?: RepositoryRead | null;
}

/** What a source box reads, as one key: a source's or a connection's id, or a folder's path. */
export function sourceKey(source: SourceSettings): string {
  return source.sourceId ?? source.connectionId ?? source.folder ?? '';
}

/** How `readable` names what a source box reads: a repository's connection is one that plays Repository. */
/** The key a connection that plays Repository is known by among what flows may read. */
export function repositoryKey(connectionId: string): string {
  return `repo:${connectionId}`;
}

export function readableKey(source: SourceSettings): string {
  return source.repository ? repositoryKey(source.connectionId ?? '') : sourceKey(source);
}

/**
 * Whether two source boxes read the same thing, which a flow refuses (`flow.source-twice`): a repository is read once
 * for its pull requests and once for the commits of each branch, as the API compares them.
 */
export function sameSource(a: SourceSettings, b: SourceSettings): boolean {
  if (sourceKey(a) !== sourceKey(b) || Boolean(a.repository) !== Boolean(b.repository)) return false;
  if (!a.repository || !b.repository) return true;
  const branch = (read: RepositoryRead) => (read.reads === 'COMMITS' ? read.branch : null);
  return a.repository.name === b.repository.name && a.repository.reads === b.repository.reads
    && branch(a.repository) === branch(b.repository);
}

export interface AgentStep {
  agentId: string | null;
}

export interface SaveSettings {
  folder: string | null;
  fileName: string;
  ifTaken: IfTaken;
}

/**
 * A gate: when flows run, the run stops here until a person approves the answer, edits it then approves, or rejects it;
 * after `waitHours` with no answer it stops there, never going on by itself. `lookFor` is shown to the person, never to
 * a model.
 */
export interface GateSettings {
  name: string;
  lookFor: string;
  waitHours: number;
}

export interface Box {
  id: string;
  kind: BoxKind;
  x: number;
  y: number;
  source: SourceSettings | null;
  agent: AgentStep | null;
  save: SaveSettings | null;
  /** Only on a gate; drawings saved before gates have none. */
  gate?: GateSettings | null;
}

export interface Line {
  from: string;
  to: string;
}

export interface FlowGraph {
  runs: FlowRuns;
  boxes: Box[];
  lines: Line[];
}

export interface FlowProblem {
  code: string;
  boxId: string | null;
}

/** A flow as its page shows it. */
export interface FlowView {
  id: string;
  name: string;
  description: string;
  graph: FlowGraph;
  revision: number;
  problems: FlowProblem[];
  createdAt: string;
  updatedAt: string;
}

/** A flow as the list shows it. */
export interface FlowSummary {
  id: string;
  name: string;
  description: string;
  runs: RunOn;
  sources: number;
  agents: number;
  problems: number;
  revision: number;
  updatedAt: string;
}

/** What the flow page edits and saves on its own: the name, what it does and the drawing. */
export interface FlowDraft {
  name: string;
  description: string;
  graph: FlowGraph;
}

export const MAX_FLOW_NAME = 60;
export const MAX_FLOW_DESCRIPTION = 500;
export const MAX_BOXES = 60;
export const MAX_LINES = 120;
export const DEFAULT_FILE_NAME = '{date} {meeting}.md';
export const MAX_GATE_NAME = 80;
export const MAX_GATE_LOOK_FOR = 500;
/** How long a gate may wait, as the card offers it: from 1 hour to 7 days. */
export const GATE_WAITS = [1, 4, 8, 24, 48, 72, 120, 168] as const;
export const DEFAULT_GATE: GateSettings = { name: 'Check the answer', lookFor: '', waitHours: 48 };
export const MAX_FILE_NAME = 120;
export const BOX_WIDTH = 200;
export const BOX_HEIGHT = 76;
/** How far down a box its dots are: the middle of its fixed height. */
export const PORT_Y = BOX_HEIGHT / 2;
export const MAX_POSITION = 4000;
/** One step of a box moved with the arrow keys, and the grid boxes snap to. */
export const GRID = 20;

export type Refusal = 'self' | 'into-source' | 'out-of-save' | 'source-to-save' | 'source-to-gate' | 'twice'
  | 'save-takes-one' | 'gate-takes-one' | 'loop' | 'too-many' | 'unknown-box';

/** Why a line from `from` to `to` can't be drawn on this canvas, or null when it can. Mirrors the API. */
export function refusal(graph: FlowGraph, from: Box, to: Box): Refusal | null {
  if (from.id === to.id) return 'self';
  if (to.kind === 'SOURCE') return 'into-source';
  if (from.kind === 'SAVE') return 'out-of-save';
  if (from.kind === 'SOURCE' && to.kind === 'SAVE') return 'source-to-save';
  if (from.kind === 'SOURCE' && to.kind === 'GATE') return 'source-to-gate';
  if (graph.lines.some((line) => line.from === from.id && line.to === to.id)) return 'twice';
  if (to.kind === 'SAVE' && graph.lines.some((line) => line.to === to.id)) return 'save-takes-one';
  if (to.kind === 'GATE' && graph.lines.some((line) => line.to === to.id)) return 'gate-takes-one';
  if (reaches(graph, to.id, from.id)) return 'loop';
  if (graph.lines.length >= MAX_LINES) return 'too-many';
  return null;
}

function reaches(graph: FlowGraph, from: string, to: string): boolean {
  const seen = new Set<string>();
  const next = [from];
  while (next.length > 0) {
    const id = next.pop() as string;
    if (id === to) return true;
    if (seen.has(id)) continue;
    seen.add(id);
    graph.lines.filter((line) => line.from === id).forEach((line) => next.push(line.to));
  }
  return false;
}

/** The graph with a line from `from` to `to`, or the reason it can't be drawn. */
export function connect(graph: FlowGraph, fromId: string, toId: string): FlowGraph | Refusal {
  const from = boxOf(graph, fromId);
  const to = boxOf(graph, toId);
  if (!from || !to) return 'unknown-box';
  const why = refusal(graph, from, to);
  return why ?? { ...graph, lines: [...graph.lines, { from: fromId, to: toId }] };
}

export function disconnect(graph: FlowGraph, line: Line): FlowGraph {
  return { ...graph, lines: graph.lines.filter((each) => each.from !== line.from || each.to !== line.to) };
}

export function boxOf(graph: FlowGraph, id: string): Box | undefined {
  return graph.boxes.find((box) => box.id === id);
}

/** A new box's settings, as the API starts them. */
export function newBox(id: string, kind: BoxKind, x: number, y: number, settings: Partial<Box> = {}): Box {
  return {
    id, kind, x: placed(x), y: placed(y),
    source: null,
    agent: kind === 'AGENT' ? { agentId: null } : null,
    save: kind === 'SAVE' ? { folder: null, fileName: DEFAULT_FILE_NAME, ifTaken: 'KEEP_BOTH' } : null,
    ...(kind === 'GATE' ? { gate: { ...DEFAULT_GATE } } : {}),
    ...settings,
  };
}

/** When a flow runs, set to `on` with nothing else picked yet: weekdays at 9 for a schedule. */
export function runsOf(on: RunOn, until: string | null = null): FlowRuns {
  return { on, schedule: on === 'SCHEDULE' ? { repeats: 'WEEKDAYS', at: '09:00' } : null, until };
}

export const NEW_FLOW_RUNS: FlowRuns = runsOf('NEW_ITEMS');

/** Snapped to the grid and kept on the canvas. */
export function placed(value: number): number {
  return Math.min(MAX_POSITION, Math.max(0, Math.round(value / GRID) * GRID));
}

/** An id no box of the graph has: b1, b2… */
export function nextBoxId(graph: FlowGraph): string {
  let number = graph.boxes.length + 1;
  while (graph.boxes.some((box) => box.id === `b${number}`)) number += 1;
  return `b${number}`;
}

export function addBox(graph: FlowGraph, box: Box): FlowGraph {
  return { ...graph, boxes: [...graph.boxes, box] };
}

export function changeBox(graph: FlowGraph, id: string, change: Partial<Box>): FlowGraph {
  return { ...graph, boxes: graph.boxes.map((box) => box.id === id ? { ...box, ...change } : box) };
}

/** The graph without the box and its lines. */
export function removeBox(graph: FlowGraph, id: string): FlowGraph {
  return {
    ...graph,
    boxes: graph.boxes.filter((box) => box.id !== id),
    lines: graph.lines.filter((line) => line.from !== id && line.to !== id),
  };
}

/**
 * Where a new box goes: to the right of `after` when it follows one, else after the right-most box, in the first free
 * row; the first box goes near the top left.
 */
export function freeSpot(graph: FlowGraph, after: Box | undefined): { x: number; y: number } {
  const anchor = after ?? [...graph.boxes].sort((a, b) => b.x - a.x)[0];
  const x = anchor ? anchor.x + BOX_WIDTH + 100 : 80;
  let y = anchor ? anchor.y : 120;
  while (graph.boxes.some((box) => Math.abs(box.x - x) < BOX_WIDTH && Math.abs(box.y - y) < BOX_HEIGHT + 20)) {
    y += BOX_HEIGHT + 40;
  }
  return { x: placed(x), y: placed(y) };
}

/**
 * The graph with `box` added after the box `afterId`, connected to it; with no `afterId`, or a line that can't be
 * drawn, it is only added.
 */
export function addAfter(graph: FlowGraph, box: Box, afterId?: string): { graph: FlowGraph; connected: boolean } {
  const added = addBox(graph, box);
  if (!afterId) return { graph: added, connected: false };
  const next = connect(added, afterId, box.id);
  return typeof next === 'string' ? { graph: added, connected: false } : { graph: next, connected: true };
}

/** A smooth line from a box's right dot to another's left dot, as an SVG path. */
export function curve(from: { x: number; y: number }, to: { x: number; y: number }): string {
  const dx = Math.max(40, Math.abs(to.x - from.x) / 2);
  return `M${from.x} ${from.y} C${from.x + dx} ${from.y} ${to.x - dx} ${to.y} ${to.x} ${to.y}`;
}

export const outPort = (box: Box, width = BOX_WIDTH) => ({ x: box.x + width, y: box.y + PORT_Y });

/** How wide a box grows when it opens in place into its settings (ADR 0049). */
export const OPEN_BOX_WIDTH = 340;

/**
 * Makes room for the box open in place (ADR 0049): every box to the right of it, by where it is saved, slides over by
 * `by` pixels, so the box can grow without covering them. `still` (a box being dragged) stays under the pointer.
 * Only how the canvas shows the flow while the box is open: nothing of it is saved.
 */
export function makeRoom(graph: FlowGraph, shown: FlowGraph, openId: string | null, by: number, still?: string): FlowGraph {
  const open = openId === null ? undefined : boxOf(graph, openId);
  if (!open || by <= 0) return shown;
  return {
    ...shown,
    boxes: shown.boxes.map((box) => {
      const saved = boxOf(graph, box.id);
      return box.id !== open.id && box.id !== still && saved !== undefined && saved.x > open.x ? { ...box, x: box.x + by } : box;
    }),
  };
}
export const inPort = (box: Box) => ({ x: box.x, y: box.y + PORT_Y });

/** How big the canvas must be to hold every box with room to add more. */
export function canvasSize(graph: FlowGraph): { width: number; height: number } {
  const right = Math.max(0, ...graph.boxes.map((box) => box.x + BOX_WIDTH));
  const bottom = Math.max(0, ...graph.boxes.map((box) => box.y + BOX_HEIGHT));
  // Room after the last box for its "+" and card; the canvas also fills the window (flows.css).
  return { width: right + 400, height: bottom + 300 };
}

/** Whether two drafts are the same as the API keeps them. */
export function sameDraft(a: FlowDraft, b: FlowDraft): boolean {
  return a.name.trim() === b.name.trim() && a.description.trim() === b.description.trim()
    && JSON.stringify(a.graph) === JSON.stringify(b.graph);
}

/** The draft as the API answered, with times as "09:00" whatever precision it sends. */
export function draftOf(view: FlowView): FlowDraft {
  return {
    name: view.name,
    description: view.description,
    graph: {
      runs: runsWithTime(view.graph.runs ?? NEW_FLOW_RUNS),
      boxes: view.graph.boxes,
      lines: view.graph.lines,
    },
  };
}

function runsWithTime(runs: FlowRuns): FlowRuns {
  return { ...runs, schedule: runs.schedule && { ...runs.schedule, at: runs.schedule.at.slice(0, 5) } };
}

/** What a box's agent must be for the flow to use it: still there, not archived, and with nothing to fix. */
export interface AgentCard {
  id: string;
  status: 'ACTIVE' | 'ARCHIVED';
  ready: boolean;
}

/**
 * What to fix before the flow can run, as the API lists it (`FlowGraph.problems` and `FlowBook.problems`), so the
 * page says it at once while the person draws. Without the agents, or what flows can read (`readable`: the kept sources
 * but uploads, the connections that play Source and the folders agents can read, by `sourceKey`, and the connections
 * that play Repository, by {@link readableKey}), their check is left
 * to the API.
 */
export function flowProblems(graph: FlowGraph, agents: AgentCard[] | null, readable: string[] | null = null): FlowProblem[] {
  const problems: FlowProblem[] = [];
  if (!graph.boxes.some((box) => box.kind === 'SOURCE')) problems.push({ code: 'source-missing', boxId: null });
  for (const box of graph.boxes) {
    if (box.source && readable && !readable.includes(readableKey(box.source))) {
      problems.push({ code: 'source-unavailable', boxId: box.id });
    }
    if (box.source?.repository && !box.source.repository.name) {
      problems.push({ code: 'repository-not-picked', boxId: box.id });
    }
    if (box.kind !== 'SOURCE' && !graph.lines.some((line) => line.to === box.id)) {
      problems.push({ code: 'nothing-in', boxId: box.id });
    }
    if (box.kind === 'AGENT') {
      const step = box.agent;
      if (!step?.agentId) {
        problems.push({ code: 'agent-not-picked', boxId: box.id });
      } else if (agents) {
        const agent = agents.find((each) => each.id === step.agentId);
        if (!agent || agent.status === 'ARCHIVED') {
          problems.push({ code: 'agent-unavailable', boxId: box.id });
        } else if (!agent.ready) {
          problems.push({ code: 'agent-not-ready', boxId: box.id });
        }
      }
    }
    if (box.kind === 'SAVE' && !box.save?.folder) {
      problems.push({ code: 'folder-not-picked', boxId: box.id });
    }
    if (box.kind === 'GATE' && !graph.lines.some((line) => line.from === box.id)) {
      problems.push({ code: 'nothing-after', boxId: box.id });
    }
  }
  return problems;
}

/** Why a file name can't be kept, as the API says it, or null. "{date}" and "{meeting}" fill in when it saves. */
export function fileNameProblem(fileName: string): 'required' | 'too-long' | 'invalid' | null {
  const name = fileName.trim();
  if (!name) return 'required';
  if (name.length > MAX_FILE_NAME) return 'too-long';
  if (/[/\\]/.test(name) || name.startsWith('.') || /[\p{Cc}\p{Cf}]/u.test(name)) return 'invalid';
  return null;
}

/** A field the API would refuse, so the draft waits on screen until it is fixed: its message key, or null. */
export function draftBlockedBy(draft: FlowDraft): string | null {
  const name = [...draft.name.trim()].length;
  if (name === 0) return 'flows.name.required';
  if (name > MAX_FLOW_NAME) return 'flows.name.tooLong';
  if ([...draft.description.trim()].length > MAX_FLOW_DESCRIPTION) return 'flows.description.tooLong';
  if (draft.graph.boxes.some((box) => box.save && fileNameProblem(box.save.fileName))) return 'flows.fileName.fix';
  if (draft.graph.boxes.some((box) => box.gate && ([...box.gate.name.trim()].length > MAX_GATE_NAME
    || [...box.gate.lookFor.trim()].length > MAX_GATE_LOOK_FOR))) return 'flows.gate.fix';
  return null;
}

/**
 * Why a folder typed for Save to a folder can't be used (ADR 0046), as the API checks it (`Folders`): `invalid` for
 * "..", ".conxist/", control characters or a name too long; `closed` for a source's folder or ConXist's own, which only
 * ConXist writes. Empty is no problem: nothing is picked yet.
 */
export function saveFolderProblem(typed: string, closed: readonly string[]): 'invalid' | 'closed' | null {
  const path = folderPath(typed);
  if (!path) return null;
  const parts = path.slice(0, -1).split('/');
  // eslint-disable-next-line no-control-regex
  if (path.length > 300 || /[\u0000-\u001f\u007f-\u009f\\]/.test(path) || parts.some((part) => part === '.' || part === '..')
    || path.toLowerCase().startsWith('.conxist/') || parts.some((part) => part.length > 255)) {
    return 'invalid';
  }
  return closed.some((folder) => path.startsWith(folder)) ? 'closed' : null;
}

/**
 * Where a box comes in the order ConXist works out from the lines (ADR 0053): nobody picks "in a row" or "side by
 * side". A source starts; any other box runs once every box with a line into it has finished, so its step is one more
 * than the latest of those. Boxes on the same step run side by side. A box that something it needs never reaches
 * (nothing comes in, or a box before it gets nothing) is left out: it won't run until that is fixed.
 */
export interface OrderStep {
  step: number;
  /** The boxes with a line into it, in the order of the lines. */
  after: string[];
  /** Other boxes on the same step, which run at the same time as this one. */
  alongside: string[];
}

export function flowOrder(graph: FlowGraph): Map<string, OrderStep> {
  const into = new Map<string, string[]>();
  graph.lines.forEach((line) => into.set(line.to, [...(into.get(line.to) ?? []), line.from]));
  const steps = new Map<string, number>();
  const stepOf = (id: string, seen: Set<string>): number | null => {
    if (steps.has(id)) return steps.get(id) as number;
    const box = boxOf(graph, id);
    if (!box || seen.has(id)) return null;
    if (box.kind === 'SOURCE') {
      steps.set(id, 1);
      return 1;
    }
    const before = into.get(id) ?? [];
    if (before.length === 0) return null;
    let latest = 0;
    for (const each of before) {
      const step = stepOf(each, new Set([...seen, id]));
      if (step === null) return null;
      latest = Math.max(latest, step);
    }
    steps.set(id, latest + 1);
    return latest + 1;
  };
  graph.boxes.forEach((box) => stepOf(box.id, new Set()));
  const order = new Map<string, OrderStep>();
  graph.boxes.forEach((box) => {
    const step = steps.get(box.id);
    if (step === undefined) return;
    const alongside = graph.boxes.filter((other) => other.id !== box.id && steps.get(other.id) === step).map((other) => other.id);
    order.set(box.id, { step, after: into.get(box.id) ?? [], alongside });
  });
  return order;
}
