import {
  type FlowGraph, NEW_FLOW_RUNS, addAfter, addBox, changeBox, connect, draftBlockedBy, draftOf, fileNameProblem, flowProblems,
  freeSpot, makeRoom, newBox, outPort, placed, readableKey, removeBox, runsOf, sameSource, saveFolderProblem, flowOrder,
} from './flows';

const start = newBox('b1', 'SOURCE', 40, 120, { source: { sourceId: 's1', folder: null } });
const agent = newBox('b2', 'AGENT', 300, 120, { agent: { agentId: 'a2' } });
const other = newBox('b3', 'AGENT', 560, 120, { agent: { agentId: 'a1' } });
const save = newBox('b4', 'SAVE', 820, 120);
const graph: FlowGraph = { runs: NEW_FLOW_RUNS, boxes: [start, agent, other, save], lines: [] };
const EMPTY: FlowGraph = { runs: NEW_FLOW_RUNS, boxes: [], lines: [] };

function drawn(...pairs: [string, string][]): FlowGraph {
  return pairs.reduce<FlowGraph>((each, [from, to]) => {
    const next = connect(each, from, to);
    if (typeof next === 'string') throw new Error(next);
    return next;
  }, graph);
}

describe('flows', () => {
  it('connects a source to agents and an agent to a save', () => {
    expect(drawn(['b1', 'b2'], ['b2', 'b3'], ['b3', 'b4']).lines).toHaveLength(3);
  });

  it('refuses the lines the API refuses, with the reason', () => {
    expect(connect(graph, 'b2', 'b2')).toBe('self');
    expect(connect(graph, 'b2', 'b1')).toBe('into-source');
    expect(connect(graph, 'b4', 'b2')).toBe('out-of-save');
    expect(connect(graph, 'b1', 'b4')).toBe('source-to-save');
    expect(connect(drawn(['b2', 'b3']), 'b2', 'b3')).toBe('twice');
    expect(connect(drawn(['b2', 'b4']), 'b3', 'b4')).toBe('save-takes-one');
    expect(connect(drawn(['b2', 'b3']), 'b3', 'b2')).toBe('loop');
    expect(connect(graph, 'b1', 'gone')).toBe('unknown-box');
    const full: FlowGraph = { ...graph, lines: Array.from({ length: 120 }, (_, index) => ({ from: `x${index}`, to: `y${index}` })) };
    expect(connect(full, 'b1', 'b2')).toBe('too-many');
  });

  it('lists what to fix, as the API does', () => {
    const agents = [{ id: 'a1', status: 'ACTIVE' as const, ready: true }];
    expect(flowProblems(EMPTY, agents)).toEqual([{ code: 'source-missing', boxId: null }]);
    const drawnOnce = drawn(['b1', 'b2'], ['b2', 'b4']);
    expect(flowProblems(drawnOnce, agents)).toEqual([
      { code: 'agent-unavailable', boxId: 'b2' },
      { code: 'nothing-in', boxId: 'b3' },
      { code: 'folder-not-picked', boxId: 'b4' },
    ]);
    // An agent that is there but needs attention is named so.
    expect(flowProblems(drawnOnce, [...agents, { id: 'a2', status: 'ACTIVE' as const, ready: false }]))
      .toContainEqual({ code: 'agent-not-ready', boxId: 'b2' });
    // Without the agents, their check is the API's.
    expect(flowProblems(drawnOnce, null).map((problem) => problem.code)).not.toContain('agent-unavailable');
    // A source flows can't read (gone, or only uploads) is to fix; without the list it is the API's to check.
    expect(flowProblems(drawnOnce, agents, ['s2']).map((problem) => problem.code)).toContain('source-unavailable');
    expect(flowProblems(drawnOnce, agents, ['s1']).map((problem) => problem.code)).not.toContain('source-unavailable');
    // Two sources are fine: each reads its own, and their lines meet at an agent.
    const twoSources = addBox(drawnOnce, newBox('b9', 'SOURCE', 0, 400, { source: { sourceId: null, folder: 'inbox/' } }));
    expect(flowProblems(twoSources, agents).map((problem) => problem.boxId)).not.toContain('b9');
    // A folder or a live connection is checked by its key like a kept source.
    const live = addBox(twoSources, newBox('b10', 'SOURCE', 0, 600, { source: { sourceId: null, folder: null, connectionId: 'c1' } }));
    const unavailable = (readable: string[]) => flowProblems(live, agents, readable)
      .filter((problem) => problem.code === 'source-unavailable').map((problem) => problem.boxId);
    expect(unavailable(['s1', 'inbox/', 'c1'])).toEqual([]);
    expect(unavailable(['s1'])).toEqual(['b9', 'b10']);
  });

  it('puts a gate after an agent, never straight after a source, with one answer in and somewhere to go', () => {
    const gate = newBox('b5', 'GATE', 560, 300);
    expect(gate.gate).toEqual({ name: 'Check the answer', lookFor: '', waitHours: 48 });
    const withGate = addBox(graph, gate);
    expect(connect(withGate, 'b1', 'b5')).toBe('source-to-gate');
    const checked = connect(withGate, 'b2', 'b5');
    if (typeof checked === 'string') throw new Error(checked);
    expect(connect(checked, 'b3', 'b5')).toBe('gate-takes-one');
    const agents = [{ id: 'a1', status: 'ACTIVE' as const, ready: true }];
    expect(flowProblems(checked, agents).filter((problem) => problem.boxId === 'b5'))
      .toEqual([{ code: 'nothing-after', boxId: 'b5' }]);
    const onToSave = connect(checked, 'b5', 'b4');
    if (typeof onToSave === 'string') throw new Error(onToSave);
    expect(flowProblems(onToSave, agents).filter((problem) => problem.boxId === 'b5')).toEqual([]);
    const long = changeBox(withGate, 'b5', { gate: { name: 'x'.repeat(81), lookFor: '', waitHours: 48 } });
    expect(draftBlockedBy({ name: 'Requirements', description: '', graph: long })).toBe('flows.gate.fix');
  });

  it('makes room for a box open in place: the boxes to its right slide over, nothing else moves', () => {
    const roomy = makeRoom(graph, graph, 'b2', 140);
    expect(roomy.boxes.map((box) => box.x)).toEqual([40, 300, 700, 960]);
    expect(makeRoom(graph, graph, 'b2', 140, 'b4').boxes.map((box) => box.x)).toEqual([40, 300, 700, 820]);
    expect(makeRoom(graph, graph, null, 140)).toBe(graph);
    expect(makeRoom(graph, graph, 'b2', 0)).toBe(graph);
    expect(outPort(agent, 340)).toEqual({ x: 640, y: 120 + 38 });
  });

  it('removes a box with its lines', () => {
    expect(removeBox(drawn(['b1', 'b2'], ['b2', 'b3']), 'b2')).toEqual({ runs: NEW_FLOW_RUNS, boxes: [start, other, save], lines: [] });
  });

  it('snaps boxes to the grid on the canvas and finds room for a new one', () => {
    expect(placed(-30)).toBe(0);
    expect(placed(51)).toBe(60);
    expect(placed(99999)).toBe(4000);
    expect(freeSpot(EMPTY, undefined)).toEqual({ x: 80, y: 120 });
    expect(freeSpot(graph, start)).toEqual({ x: 340, y: 240 });
  });

  it('adds a box after another, connected when the line can work', () => {
    const next = newBox('b5', 'AGENT', 0, 0, { agent: { agentId: 'a1' } });
    expect(addAfter(graph, next, 'b1')).toEqual({
      graph: { ...graph, boxes: [...graph.boxes, next], lines: [{ from: 'b1', to: 'b5' }] }, connected: true,
    });
    const saveNext = newBox('b5', 'SAVE', 0, 0);
    expect(addAfter(graph, saveNext, 'b1').connected).toBe(false);
    expect(addAfter(graph, saveNext).graph.boxes).toHaveLength(5);
  });

  it('keeps when the flow runs, with a schedule only when it runs on one', () => {
    expect(runsOf('SCHEDULE', '2027-03-31')).toEqual({ on: 'SCHEDULE', schedule: { repeats: 'WEEKDAYS', at: '09:00' }, until: '2027-03-31' });
    expect(runsOf('BY_HAND')).toEqual({ on: 'BY_HAND', schedule: null, until: null });
    const view = {
      id: 'f1', name: 'F', description: '', revision: 1, problems: [], createdAt: '', updatedAt: '',
      graph: { ...EMPTY, runs: { on: 'SCHEDULE' as const, schedule: { repeats: 'DAILY' as const, at: '08:30:00' }, until: null } },
    };
    expect(draftOf(view).graph.runs.schedule).toEqual({ repeats: 'DAILY', at: '08:30' });
  });

  it('holds a draft the API would refuse, saying why', () => {
    const draft = { name: 'Requirements', description: '', graph };
    expect(draftBlockedBy(draft)).toBeNull();
    expect(draftBlockedBy({ ...draft, name: '  ' })).toBe('flows.name.required');
    expect(draftBlockedBy({ ...draft, name: 'x'.repeat(61) })).toBe('flows.name.tooLong');
    expect(fileNameProblem('{date} notes.md')).toBeNull();
    expect(fileNameProblem('a/b.md')).toBe('invalid');
    expect(fileNameProblem('.hidden')).toBe('invalid');
    expect(fileNameProblem('report\u202Egpj.md')).toBe('invalid');
    expect(fileNameProblem('x'.repeat(121))).toBe('too-long');
    const badSave = addBox(graph, newBox('b8', 'SAVE', 0, 0, { save: { folder: 'out/', fileName: 'a\\b', ifTaken: 'KEEP_BOTH' } }));
    expect(draftBlockedBy({ ...draft, graph: badSave })).toBe('flows.fileName.fix');
  });
});

describe('saveFolderProblem', () => {
  it('takes any folder of the storage or a new one, but not a source’s, ConXist’s or a path that climbs out', () => {
    const closed = ['meetings/', '.conxist/'];
    expect(saveFolderProblem('', closed)).toBeNull();
    expect(saveFolderProblem(' answers ', closed)).toBeNull();
    expect(saveFolderProblem('answers/weekly/', closed)).toBeNull();
    expect(saveFolderProblem('meetings/notes', closed)).toBe('closed');
    expect(saveFolderProblem('../elsewhere', closed)).toBe('invalid');
    expect(saveFolderProblem('.ConXist/memories', [])).toBe('invalid');
    expect(saveFolderProblem(`${'a'.repeat(301)}`, [])).toBe('invalid');
  });
});

describe('flowOrder', () => {
  it('works out a chain one step after another', () => {
    const order = flowOrder(drawn(['b1', 'b2'], ['b2', 'b3'], ['b3', 'b4']));
    expect([...order].map(([id, each]) => [id, each.step])).toEqual([['b1', 1], ['b2', 2], ['b3', 3], ['b4', 4]]);
    expect(order.get('b3')).toEqual({ step: 3, after: ['b2'], alongside: [] });
  });

  it('runs branches side by side, and a box two lines go into waits for both', () => {
    const order = flowOrder(drawn(['b1', 'b2'], ['b1', 'b3'], ['b2', 'b4']));
    expect(order.get('b2')).toEqual({ step: 2, after: ['b1'], alongside: ['b3'] });
    expect(order.get('b3')?.alongside).toEqual(['b2']);
    const joined = addBox(drawn(['b1', 'b2'], ['b2', 'b3']), newBox('b5', 'AGENT', 820, 300, { agent: { agentId: 'a1' } }));
    const join = connect(connect(joined, 'b1', 'b5') as FlowGraph, 'b5', 'b3') as FlowGraph;
    // b3 waits for b2 (step 2) and b5 (step 2), so it comes third.
    expect(flowOrder(join).get('b3')).toEqual({ step: 3, after: ['b2', 'b5'], alongside: [] });
  });

  it('leaves out what nothing reaches, and what comes after it', () => {
    const order = flowOrder(drawn(['b2', 'b3'], ['b3', 'b4']));
    expect(order.get('b1')?.step).toBe(1);
    expect(order.has('b2')).toBe(false);
    expect(order.has('b3')).toBe(false);
    expect(order.has('b4')).toBe(false);
    expect(flowOrder(EMPTY).size).toBe(0);
  });
});

describe('repository boxes (ADR 0068)', () => {
  const repo = (name: string | null, reads: 'PULL_REQUESTS' | 'COMMITS' = 'PULL_REQUESTS', branch: string | null = null) => (
    { sourceId: null, folder: null, connectionId: 'gh', repository: { name, reads, branch } });

  it('reads a repository once for its pull requests and once for the commits of each branch', () => {
    expect(sameSource(repo('acme/web-app'), repo('acme/web-app'))).toBe(true);
    expect(sameSource(repo('acme/web-app'), repo('acme/web-app', 'COMMITS'))).toBe(false);
    expect(sameSource(repo('acme/web-app', 'COMMITS', 'main'), repo('acme/web-app', 'COMMITS', 'dev'))).toBe(false);
    expect(sameSource(repo('acme/web-app', 'PULL_REQUESTS', 'main'), repo('acme/web-app'))).toBe(true);
    expect(sameSource(repo('acme/web-app'), { sourceId: null, folder: null, connectionId: 'gh' })).toBe(false);
  });

  it('needs a repository picked and a connection that plays Repository', () => {
    const graph: FlowGraph = { runs: NEW_FLOW_RUNS, boxes: [newBox('src', 'SOURCE', 0, 0, { source: repo(null) })], lines: [] };
    expect(flowProblems(graph, [], ['gh'])).toEqual([
      { code: 'source-unavailable', boxId: 'src' }, { code: 'repository-not-picked', boxId: 'src' }]);
    expect(flowProblems(graph, [], ['repo:gh'])).toEqual([{ code: 'repository-not-picked', boxId: 'src' }]);
    expect(readableKey(repo('acme/web-app'))).toBe('repo:gh');
  });
});
