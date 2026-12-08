import type { AgentSummary } from '../../domain/agents';
import { type FlowGraph, NEW_FLOW_RUNS, newBox } from '../../domain/flows';
import type { Source } from '../../domain/model';
import { translator } from '../../i18n/i18n';
import { addChoices } from './FlowAddMenu';

const t = translator('en');
const agent = (id: string, publishedVersion: number, status: AgentSummary['status'] = 'ACTIVE'): AgentSummary => ({
  id, name: `Agent ${id}`, purpose: '', status, publishedVersion, draftPublished: true, model: null, skills: [], updatedAt: '',
});
const source = (id: string, provider: Source['provider']): Source => ({
  id, category: 'CAPTURE', provider, name: `Source ${id}`, accountLabel: '', addedAt: '',
});
const context = {
  agents: [agent('a1', 2), agent('a2', 0), agent('a3', 4, 'ARCHIVED')],
  sources: [source('s1', 'PLAUD'), source('s2', 'UPLOAD')],
  connections: [{ id: 'c1', name: 'Plaud (live)', icon: null }],
  readingFolders: [{ folder: 'inbox/', name: 'Inbox' }, { folder: '0b6f…/', name: 'Old uploads' }],
};
const empty: FlowGraph = { runs: NEW_FLOW_RUNS, boxes: [], lines: [] };
const keys = (graph: FlowGraph, after?: ReturnType<typeof newBox>) =>
  addChoices(graph, context, after, t).choices.map((choice) => choice.key);

describe('addChoices', () => {
  it('offers every source once (kept, read live, folders agents can read), published active agents and Save', () => {
    expect(keys(empty)).toEqual(['s:s1', 'c:c1', 'f:inbox/', 'f:0b6f…/', 'a:a1', 'gate', 'save']);
    // A folder shows by the name people know it by, with the same mark as on the Sources page.
    const folder = addChoices(empty, context, undefined, t).choices.find((choice) => choice.key === 'f:0b6f…/');
    expect(folder).toMatchObject({ name: 'Old uploads', mark: { icon: 'storage' } });
    expect(addChoices(empty, context, undefined, t).notes).toEqual(['1 agent isn’t published yet.']);
    const withSources = { ...empty, boxes: [
      newBox('b1', 'SOURCE', 0, 0, { source: { sourceId: 's1', folder: null } }),
      newBox('b2', 'SOURCE', 0, 200, { source: { sourceId: null, folder: null, connectionId: 'c1' } })] };
    expect(keys(withSources)).toEqual(['f:inbox/', 'f:0b6f…/', 'a:a1', 'gate', 'save']);
  });

  it('after a box offers only what can follow it', () => {
    const src = newBox('b1', 'SOURCE', 0, 0, { source: { sourceId: 's1', folder: null } });
    const step = newBox('b2', 'AGENT', 0, 0, { agent: { agentId: 'a1', version: 2 } });
    expect(keys(empty, src)).toEqual(['a:a1']);
    expect(keys(empty, step)).toEqual(['a:a1', 'gate', 'save']);
    // A gate checks an agent's answer, so it follows an agent or another gate, never a source.
    expect(keys(empty, newBox('b3', 'GATE', 0, 0))).toEqual(['a:a1', 'gate', 'save']);
    expect(addChoices(empty, context, step, t).choices.find((choice) => choice.kind === 'GATE'))
      .toMatchObject({ name: 'Gate', sub: 'A person approves, edits or rejects the answer before it goes on' });
  });

  it('says how to get something to add when there is none', () => {
    const bare = addChoices(empty, { agents: [], sources: [], connections: [], readingFolders: [] }, undefined, t);
    expect(bare.choices.map((choice) => choice.kind)).toEqual(['GATE', 'SAVE']);
    expect(bare.notes).toEqual(['Publish an agent to add it here.', expect.stringMatching(/^Connect a source/)]);
  });
});
