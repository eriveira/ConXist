import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { AgentSummary } from '../../domain/agents';
import type { RunView, WaitingGate } from '../../domain/flowRuns';
import { DEFAULT_FILE_NAME, type FlowView, NEW_FLOW_RUNS } from '../../domain/flows';
import { stubApi } from '../../testing';
import { FlowPage } from './FlowPage';
import { FlowsPage } from './FlowsPage';

const FLOW_ID = '33333333-3333-3333-3333-333333333333';
const RUN_ID = '44444444-4444-4444-4444-444444444444';
const ANALYST: AgentSummary = {
  id: '11111111-1111-1111-1111-111111111111', name: 'Requirements analyst', purpose: 'Finds requirements.',
  status: 'ACTIVE', publishedVersion: 2, draftPublished: true, model: null, skills: [], updatedAt: '2026-11-20T10:00:00Z',
};
const PLAUD = { id: '66666666-6666-6666-6666-666666666666', category: 'CAPTURE', provider: 'PLAUD', name: 'Plaud (Alex)', accountLabel: 'alex@acme.test', addedAt: '2026-11-17T10:00:00Z' };
const GRAPH = { runs: NEW_FLOW_RUNS, boxes: [
  { id: 'src', kind: 'SOURCE' as const, x: 40, y: 120, source: { sourceId: PLAUD.id, folder: null }, agent: null, save: null },
  { id: 'ag', kind: 'AGENT' as const, x: 300, y: 120, source: null, agent: { agentId: ANALYST.id, version: 2 }, save: null },
  { id: 'gate', kind: 'GATE' as const, x: 560, y: 120, source: null, agent: null, save: null,
    gate: { name: 'Check the requirements', lookFor: 'Every requirement names who asked for it', waitHours: 48 } },
  { id: 'save', kind: 'SAVE' as const, x: 820, y: 120, source: null, agent: null,
    save: { folder: 'requirements/', fileName: DEFAULT_FILE_NAME, ifTaken: 'KEEP_BOTH' as const } },
], lines: [{ from: 'src', to: 'ag' }, { from: 'ag', to: 'gate' }, { from: 'gate', to: 'save' }] };
const FLOW: FlowView = {
  id: FLOW_ID, name: 'Client requirements', description: '', draft: GRAPH, revision: 3, problems: [], liveVersion: 5,
  live: GRAPH, changed: false, createdAt: '2026-12-01T10:00:00Z', updatedAt: '2026-12-01T10:00:00Z',
};
const box = (boxId: string, state: string) => ({ boxId, state, startedAt: '2026-12-08T10:42:00Z',
  endedAt: state === 'DONE' ? '2026-12-08T10:42:38Z' : null, failure: null, message: null, toolCalls: 0, answered: state === 'DONE' });
const LATER = new Date(Date.now() + 47 * 3_600_000).toISOString();
const WAITING_RUN = {
  run: { id: RUN_ID, status: 'WAITING', startedBy: 'BY_HAND', startedAt: '2026-12-08T10:42:00Z', endedAt: null,
    ranOn: 'Sprint 14 planning', version: 5, done: 2, failed: 0, boxes: 4, waitedMillis: 0, gates: 'ASKING' },
  graph: GRAPH, labels: { ag: 'Requirements analyst v3' },
  boxes: [box('src', 'DONE'), box('ag', 'DONE'), box('gate', 'ASKING'), box('save', 'WAITING')],
  gates: [{ boxId: 'gate', askedAt: '2026-12-08T10:42:38Z', waitsUntil: LATER, decision: null, edited: false, decidedAt: null }],
  events: [
    { seq: 1, at: '2026-12-08T10:42:00Z', boxId: null, kind: 'RUN_STARTED', detail: { by: 'BY_HAND' } },
    { seq: 2, at: '2026-12-08T10:42:38Z', boxId: 'gate', kind: 'GATE_ASKED', detail: { until: LATER } },
    { seq: 3, at: '2026-12-08T10:42:38Z', boxId: null, kind: 'RUN_WAITING', detail: { gates: ['gate'] } },
  ],
} as unknown as RunView;
const ANSWER = 'Requirements from Sprint 14 planning\n1. Export invoices as CSV. Asked by Dana.';

function stubRun(after: () => RunView) {
  let answered = false;
  return stubApi({
    [`GET /api/flows/${FLOW_ID}`]: () => ({ body: FLOW }),
    'GET /api/agents': () => ({ body: [ANALYST] }),
    'GET /api/sources': () => ({ body: [PLAUD] }),
    'GET /api/mcps': () => ({ body: [] }),
    'GET /api/storage/reading': () => ({ body: [] }),
    'GET /api/storage': () => ({ body: null }),
    'GET /api/storage/files?path=': () => ({ body: { path: '', folders: [], files: [] } }),
    [`GET /api/flows/${FLOW_ID}/runs/${RUN_ID}?after=0`]: () => ({ body: answered ? after() : WAITING_RUN }),
    [`GET /api/flows/${FLOW_ID}/runs/${RUN_ID}?after=3`]: () => ({ body: answered ? after() : { ...WAITING_RUN, events: [] } }),
    [`GET /api/flows/${FLOW_ID}/runs/${RUN_ID}/gates/gate`]: () => ({ body: {
      boxId: 'gate', name: 'Check the requirements', lookFor: 'Every requirement names who asked for it',
      askedAt: '2026-12-08T10:42:38Z', waitsUntil: LATER, decision: null, decidedAt: null, text: ANSWER, answer: null, reason: null,
    } }),
    [`POST /api/flows/${FLOW_ID}/runs/${RUN_ID}/gates/gate`]: () => { answered = true; return { status: 204, body: null }; },
    'GET /api/flows/waiting': () => ({ body: [] }),
  });
}

describe('Gates that work', () => {
  beforeEach(() => { window.location.hash = `#/flows/${FLOW_ID}/runs/${RUN_ID}`; });
  afterEach(() => vi.unstubAllGlobals());

  it('opens a run waiting at a gate from its address, and approves it as it came in', async () => {
    const done = { ...WAITING_RUN, run: { ...WAITING_RUN.run, status: 'DONE', gates: 'APPROVED', done: 4 },
      boxes: [box('src', 'DONE'), box('ag', 'DONE'), box('gate', 'DONE'), box('save', 'DONE')],
      gates: [{ ...WAITING_RUN.gates[0], decision: 'APPROVED', decidedAt: '2026-12-08T13:52:10Z' }],
      events: [{ seq: 4, at: '2026-12-08T13:52:10Z', boxId: 'gate', kind: 'GATE_APPROVED', detail: { edited: false } }] } as RunView;
    const calls = stubRun(() => done);
    const { container } = render(<FlowPage flowId={FLOW_ID} />);

    expect(await screen.findByText('Waiting for a person · 47 h left')).toBeInTheDocument();
    expect(screen.getAllByText('Waiting for approval').length).toBeGreaterThan(0);
    expect(screen.getByRole('button', { name: 'Stop' })).toBeEnabled();
    expect(screen.queryByRole('button', { name: /Run v5/ })).not.toBeInTheDocument();
    expect(screen.getByText(/Waiting for a person, until/)).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(screen.getByRole('button', { name: 'Check it: Check the requirements' }));
    const dialog = await screen.findByRole('dialog', { name: 'Check the requirements' });
    expect(await within(dialog).findByText(/Export invoices as CSV/)).toBeInTheDocument();
    expect(within(dialog).getByText('Every requirement names who asked for it')).toBeInTheDocument();
    // What each choice does next comes from the drawing: the box the gate's line leads to.
    expect(within(dialog).getByText('Next: Save to requirements/ gets this text.')).toBeInTheDocument();
    expect(within(dialog).getByText('The run stops here: Save to requirements/ doesn’t run.')).toBeInTheDocument();
    expect(await accessibilityViolations(dialog)).toEqual([]);

    await userEvent.click(within(dialog).getByRole('button', { name: 'Approve' }));
    expect(await screen.findByText('You approved “Check the requirements”. The run goes on.')).toBeInTheDocument();
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    const sent = calls.find((call) => call.key === `POST /api/flows/${FLOW_ID}/runs/${RUN_ID}/gates/gate`);
    expect(JSON.parse(String(sent?.init?.body))).toEqual({ decision: 'APPROVE' });
    expect(await screen.findByText('Approved')).toBeInTheDocument();
  });

  it('approves an edit of the answer, or rejects it with a reason', async () => {
    const calls = stubRun(() => WAITING_RUN);
    render(<FlowPage flowId={FLOW_ID} />);
    await userEvent.click(await screen.findByRole('button', { name: 'Check it: Check the requirements' }));
    let dialog = await screen.findByRole('dialog', { name: 'Check the requirements' });
    await within(dialog).findByText(/Export invoices as CSV/);

    await userEvent.click(within(dialog).getByRole('button', { name: 'Edit, then approve' }));
    const edit = within(dialog).getByLabelText('The answer to pass on');
    expect(edit).toHaveValue(ANSWER);
    expect(edit).toHaveFocus();
    await userEvent.type(edit, ' Owner: Priya.');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Approve edited answer' }));
    await waitFor(() => expect(calls.some((call) => call.key.startsWith('POST'))).toBe(true));
    const edited = calls.find((call) => call.key.startsWith('POST'));
    expect(JSON.parse(String(edited?.init?.body))).toEqual({ decision: 'APPROVE', text: `${ANSWER} Owner: Priya.` });

    await userEvent.click(await screen.findByRole('button', { name: 'Check it: Check the requirements' }));
    dialog = await screen.findByRole('dialog', { name: 'Check the requirements' });
    await within(dialog).findByText(/Export invoices as CSV/);
    await userEvent.click(within(dialog).getByRole('button', { name: 'Reject…' }));
    expect(within(dialog).getByText('The run stops at this gate. Save to requirements/ doesn’t run, and nothing is saved.')).toBeInTheDocument();
    await userEvent.type(within(dialog).getByLabelText(/Why \(optional/), 'Two requirements have no owner.');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Reject' }));
    await waitFor(() => expect(calls.filter((call) => call.key.startsWith('POST'))).toHaveLength(2));
    expect(JSON.parse(String(calls.filter((call) => call.key.startsWith('POST'))[1].init?.body)))
      .toEqual({ decision: 'REJECT', reason: 'Two requirements have no owner.' });
  });

  it('lists what waits for approval at the top of Flows, oldest first, each opening its run', async () => {
    window.location.hash = '#/flows';
    const waiting: WaitingGate[] = [{ flowId: FLOW_ID, flowName: 'Client requirements', runId: RUN_ID, version: 5,
      ranOn: 'Sprint 14 planning', boxId: 'gate', gateName: 'Check the requirements',
      askedAt: new Date(Date.now() - 12 * 60_000).toISOString(), waitsUntil: LATER }];
    stubApi({
      'GET /api/flows': () => ({ body: [{ id: FLOW_ID, name: 'Client requirements', description: '', runs: 'BY_HAND', sources: 1,
        agents: 1, problems: 0, liveVersion: 5, changed: false, revision: 3, updatedAt: '2026-12-01T10:00:00Z' }] }),
      'GET /api/flows/waiting': () => ({ body: waiting }),
    });
    const { container } = render(<FlowsPage />);

    const list = await screen.findByRole('region', { name: /Waiting for approval/ });
    expect(within(list).getByText('Check the requirements')).toBeInTheDocument();
    expect(within(list).getByText(/Client requirements · on “Sprint 14 planning” · v5 · waiting 12 min 0 s · 47 h left/))
      .toBeInTheDocument();
    expect(within(list).getByRole('link', { name: 'Check Check the requirements in Client requirements' }))
      .toHaveAttribute('href', `#/flows/${FLOW_ID}/runs/${RUN_ID}`);
    expect(await screen.findByRole('link', { name: /Client requirements.*1 waiting for approval/ })).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });
});
