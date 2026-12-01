import {
  type FlowGraph, addBox, connect, draftBlockedBy, fileNameProblem, flowProblems, freeSpot, newBox, placed, removeBox,
  startSettings,
} from './flows';

const start = newBox('b1', 'START', 40, 120, { start: startSettings('BY_HAND') });
const agent = newBox('b2', 'AGENT', 300, 120, { agent: { agentId: 'a1', version: 2 } });
const other = newBox('b3', 'AGENT', 560, 120, { agent: { agentId: 'a1', version: 1 } });
const save = newBox('b4', 'SAVE', 820, 120);
const graph: FlowGraph = { boxes: [start, agent, other, save], lines: [] };

function drawn(...pairs: [string, string][]): FlowGraph {
  return pairs.reduce<FlowGraph>((each, [from, to]) => {
    const next = connect(each, from, to);
    if (typeof next === 'string') throw new Error(next);
    return next;
  }, graph);
}

describe('flows', () => {
  it('connects a start to agents and an agent to a save', () => {
    expect(drawn(['b1', 'b2'], ['b2', 'b3'], ['b3', 'b4']).lines).toHaveLength(3);
  });

  it('refuses the lines the API refuses, with the reason', () => {
    expect(connect(graph, 'b2', 'b2')).toBe('self');
    expect(connect(graph, 'b2', 'b1')).toBe('into-start');
    expect(connect(graph, 'b4', 'b2')).toBe('out-of-save');
    expect(connect(graph, 'b1', 'b4')).toBe('start-to-save');
    expect(connect(drawn(['b2', 'b3']), 'b2', 'b3')).toBe('twice');
    expect(connect(drawn(['b2', 'b4']), 'b3', 'b4')).toBe('save-takes-one');
    expect(connect(drawn(['b2', 'b3']), 'b3', 'b2')).toBe('loop');
    expect(connect(graph, 'b1', 'gone')).toBe('unknown-box');
    const full: FlowGraph = { ...graph, lines: Array.from({ length: 120 }, (_, index) => ({ from: `x${index}`, to: `y${index}` })) };
    expect(connect(full, 'b1', 'b2')).toBe('too-many');
  });

  it('lists what to fix, as the API does', () => {
    const agents = [{ id: 'a1', status: 'ACTIVE' as const, publishedVersion: 1 }];
    expect(flowProblems({ boxes: [], lines: [] }, agents)).toEqual([{ code: 'start-missing', boxId: null }]);
    const drawnOnce = drawn(['b1', 'b2'], ['b2', 'b4']);
    expect(flowProblems(drawnOnce, agents)).toEqual([
      { code: 'agent-unavailable', boxId: 'b2' },
      { code: 'nothing-in', boxId: 'b3' },
      { code: 'folder-not-picked', boxId: 'b4' },
    ]);
    // Without the agents, their check is the API's.
    expect(flowProblems(drawnOnce, null).map((problem) => problem.code)).not.toContain('agent-unavailable');
    const twoStarts = addBox(graph, newBox('b9', 'START', 0, 400, { start: startSettings('FILE_LANDS') }));
    expect(flowProblems(twoStarts, agents)).toEqual(expect.arrayContaining([
      { code: 'start-twice', boxId: 'b9' }, { code: 'folder-not-picked', boxId: 'b9' },
    ]));
  });

  it('removes a box with its lines', () => {
    expect(removeBox(drawn(['b1', 'b2'], ['b2', 'b3']), 'b2')).toEqual({ boxes: [start, other, save], lines: [] });
  });

  it('snaps boxes to the grid on the canvas and finds room for a new one', () => {
    expect(placed(-30)).toBe(0);
    expect(placed(51)).toBe(60);
    expect(placed(99999)).toBe(4000);
    expect(freeSpot({ boxes: [], lines: [] }, undefined)).toEqual({ x: 40, y: 120 });
    expect(freeSpot(graph, start)).toEqual({ x: 300, y: 240 });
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
