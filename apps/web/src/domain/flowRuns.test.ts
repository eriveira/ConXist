import { describe, expect, it } from 'vitest';
import {
  type RunView, afterGate, goesOn, hoursLeft, continuesFrom, cutShort, finishedBoxes, lastSeq, linePaint, mergeRun, seconds, toolsSoFar, waitingFor,
  wasRunning,
} from './flowRuns';

const view = (over: Partial<RunView> = {}): RunView => ({
  run: { id: 'r1', status: 'RUNNING', startedBy: 'BY_HAND', startedAt: '2026-12-08T10:42:00Z', endedAt: null,
    ranOn: 'Kickoff', version: 1, done: 1, failed: 0, boxes: 4, waitedMillis: 0, gates: null },
  graph: { runs: { on: 'BY_HAND', schedule: null, until: null }, boxes: [], lines: [] },
  labels: {},
  gates: [],
  boxes: [
    { boxId: 'src', state: 'DONE', startedAt: null, endedAt: null, failure: null, message: null, toolCalls: 0, answered: true },
    { boxId: 'a', state: 'RUNNING', startedAt: null, endedAt: null, failure: null, message: null, toolCalls: 0, answered: false },
    { boxId: 'b', state: 'DONE', startedAt: null, endedAt: null, failure: null, message: null, toolCalls: 0, answered: true },
    { boxId: 'join', state: 'WAITING', startedAt: null, endedAt: null, failure: null, message: null, toolCalls: 0, answered: false },
  ],
  events: [
    { seq: 1, at: '2026-12-08T10:42:00Z', boxId: null, kind: 'RUN_STARTED', detail: { by: 'BY_HAND' } },
    { seq: 2, at: '2026-12-08T10:42:01Z', boxId: 'a', kind: 'TOOL_CALLED', detail: { name: 'list_files', ok: true } },
    { seq: 3, at: '2026-12-08T10:42:02Z', boxId: 'join', kind: 'BOX_WAITING', detail: { for: ['a'] } },
  ],
  ...over,
});

describe('flow runs', () => {
  it('paints a line moving into the box working on it, solid once delivered, grey when not used', () => {
    expect(linePaint(view(), 'src', 'a')).toBe('live');
    expect(linePaint(view(), 'b', 'join')).toBe('done');
    expect(linePaint(view(), 'src', 'b')).toBe('done');
    expect(linePaint(view(), 'a', 'join')).toBe('off');
  });

  it('says what a box still waits for and how many tools a box called so far', () => {
    expect(waitingFor(view(), 'join')).toEqual(['a']);
    expect(toolsSoFar(view(), 'a')).toBe(1);
  });

  it('adds only new log lines when a run is read again', () => {
    const next = view({ events: [{ seq: 3, at: '2026-12-08T10:42:02Z', boxId: 'join', kind: 'BOX_WAITING', detail: {} },
      { seq: 4, at: '2026-12-08T10:42:03Z', boxId: 'a', kind: 'BOX_DONE', detail: {} }] });
    const merged = mergeRun(view(), next);
    expect(merged.events.map((event) => event.seq)).toEqual([1, 2, 3, 4]);
    expect(lastSeq(merged)).toBe(4);
    expect(mergeRun(null, next)).toBe(next);
  });

  it('tells a run a restart cut short from one a person stopped, and times in whole seconds', () => {
    expect(cutShort(view({ run: { ...view().run, status: 'STOPPED' } }))).toBe(true);
    expect(cutShort(view({ run: { ...view().run, status: 'STOPPED' },
      events: [{ seq: 1, at: '', boxId: null, kind: 'RUN_STARTED', detail: {} },
        { seq: 2, at: '', boxId: null, kind: 'STOP_ASKED', detail: {} },
        { seq: 3, at: '', boxId: null, kind: 'RUN_ENDED', detail: { status: 'STOPPED' } }] }))).toBe(false);
    // Continued, then cut short again: it can go on once more.
    expect(cutShort(view({ run: { ...view().run, status: 'STOPPED' },
      events: [{ seq: 1, at: '', boxId: null, kind: 'RUN_STARTED', detail: {} },
        { seq: 2, at: '', boxId: null, kind: 'RUN_CUT_SHORT', detail: {} },
        { seq: 3, at: '', boxId: null, kind: 'RUN_CONTINUED', detail: {} },
        { seq: 4, at: '', boxId: null, kind: 'RUN_CUT_SHORT', detail: {} }] }))).toBe(true);
    expect(seconds('2026-12-08T10:42:00Z', '2026-12-08T10:42:36.4Z')).toBe(36);
    expect(seconds('2026-12-08T10:42:00Z', null)).toBeNull();
  });

  it('names what a run cut short kept, which box was running, and where it continues from', () => {
    const graph = { runs: { on: 'BY_HAND' as const, schedule: null, until: null },
      boxes: ['src', 'a', 'b', 'join'].map((id) => ({ id, kind: 'AGENT' as const, x: 0, y: 0 })),
      lines: [{ from: 'src', to: 'a' }, { from: 'src', to: 'b' }, { from: 'a', to: 'join' }, { from: 'b', to: 'join' }] };
    const cut = view({ run: { ...view().run, status: 'STOPPED' }, graph: graph as unknown as RunView['graph'],
      boxes: view().boxes.map((box) => (box.state === 'DONE' ? box : { ...box, state: 'NOT_RUN' as const })),
      events: [{ seq: 1, at: '', boxId: null, kind: 'RUN_STARTED', detail: {} },
        { seq: 2, at: '', boxId: null, kind: 'RUN_CUT_SHORT', detail: { running: ['a'] } }] });
    expect(finishedBoxes(cut)).toEqual(['src', 'b']);
    expect(continuesFrom(cut)).toEqual(['a']);
    expect(wasRunning(cut, 'a')).toBe(true);
    expect(wasRunning(cut, 'join')).toBe(false);
  });

  it('holds the line out of a gate asking a person, and names the boxes its lines lead to (ADR 0059)', () => {
    const asking = view({
      graph: { runs: { on: 'BY_HAND', schedule: null, until: null }, boxes: [],
        lines: [{ from: 'a', to: 'gate' }, { from: 'gate', to: 'save' }, { from: 'gate', to: 'notify' }] },
      boxes: [
        { boxId: 'a', state: 'DONE', startedAt: null, endedAt: null, failure: null, message: null, toolCalls: 0, answered: true },
        { boxId: 'gate', state: 'ASKING', startedAt: null, endedAt: null, failure: null, message: null, toolCalls: 0, answered: false },
        { boxId: 'save', state: 'WAITING', startedAt: null, endedAt: null, failure: null, message: null, toolCalls: 0, answered: false },
      ],
    });
    expect(linePaint(asking, 'a', 'gate')).toBe('done');
    expect(linePaint(asking, 'gate', 'save')).toBe('held');
    expect(afterGate(asking.graph, 'gate')).toEqual(['save', 'notify']);
    expect(goesOn('WAITING')).toBe(true);
    expect(goesOn('STOPPED')).toBe(false);
    const now = Date.parse('2026-12-08T10:00:00Z');
    expect(hoursLeft('2026-12-10T10:00:00Z', now)).toBe(48);
    expect(hoursLeft('2026-12-08T10:20:00Z', now)).toBe(1);
    expect(hoursLeft('2026-12-08T09:00:00Z', now)).toBe(0);
  });
});
