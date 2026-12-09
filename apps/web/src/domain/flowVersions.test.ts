import { describe, expect, it } from 'vitest';
import { type FlowGraph, NEW_FLOW_RUNS, newBox, runsOf } from './flows';
import { nextVersion, versionChanges } from './flowVersions';

const source = newBox('src', 'SOURCE', 40, 120, { source: { sourceId: 's1', folder: null } });
const agent = newBox('ag', 'AGENT', 300, 120, { agent: { agentId: 'a1', version: 1 } });
const live: FlowGraph = { runs: NEW_FLOW_RUNS, boxes: [source, agent], lines: [{ from: 'src', to: 'ag' }] };

describe('versionChanges', () => {
  it('names boxes added, removed and changed, lines and when it runs', () => {
    const save = newBox('save', 'SAVE', 560, 120);
    const draft: FlowGraph = {
      runs: runsOf('BY_HAND'),
      boxes: [source, { ...agent, agent: { agentId: 'a1', version: 2 } }, save],
      lines: [{ from: 'ag', to: 'save' }],
    };
    expect(versionChanges(live, draft)).toEqual([
      { kind: 'changed', box: draft.boxes[1] },
      { kind: 'added', box: save },
      { kind: 'lines', added: 1, removed: 1 },
      { kind: 'runs' },
    ]);
    expect(versionChanges(live, { ...live, boxes: [source], lines: [] })).toEqual([
      { kind: 'removed', box: agent }, { kind: 'lines', added: 0, removed: 1 },
    ]);
  });

  it('does not count where boxes sit, nor the order of keys or a key missing instead of null', () => {
    expect(versionChanges(live, { ...live, boxes: [{ ...source, x: 400, y: 20 }, agent] })).toEqual([]);
    const sent = { ...source, source: { connectionId: null, folder: null, sourceId: 's1' } };
    expect(versionChanges({ ...live, boxes: [sent, agent] }, live)).toEqual([]);
  });

  it('lists every box as added before the first version', () => {
    expect(versionChanges(null, live).map((change) => change.kind)).toEqual(['added', 'added', 'lines']);
    expect(nextVersion(0)).toBe(1);
  });
});
