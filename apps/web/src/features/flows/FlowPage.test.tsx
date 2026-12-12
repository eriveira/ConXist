import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { AgentSummary } from '../../domain/agents';
import { type FlowView, NEW_FLOW_RUNS } from '../../domain/flows';
import { stubApi, choose } from '../../testing';
import { FlowPage } from './FlowPage';

// The agent's own page is tested on its own; here it only has to open in the flow and close again.
vi.mock('../agents/AgentPage', () => ({
  AgentPage: ({ agentId, inFlow }: { agentId: string; inFlow?: { onClose: () => void } }) => (
    <section aria-label={`Agent ${agentId}`}><button type="button" onClick={inFlow?.onClose}>Back to the flow</button></section>
  ),
}));

const FLOW_ID = '33333333-3333-3333-3333-333333333333';
const ANALYST: AgentSummary = {
  id: '11111111-1111-1111-1111-111111111111', name: 'Requirements analyst', purpose: 'Finds requirements.',
  status: 'ACTIVE', ready: true, model: null, skills: [], updatedAt: '2026-11-20T10:00:00Z',
};
const DRAFTY: AgentSummary = { ...ANALYST, id: '22222222-2222-2222-2222-222222222222', name: 'Not yet', ready: false };
const PLAUD = { id: '66666666-6666-6666-6666-666666666666', category: 'CAPTURE', provider: 'PLAUD', name: 'Plaud (Alex)', accountLabel: 'alex@acme.test', addedAt: '2026-11-17T10:00:00Z' };
const UPLOADS = { ...PLAUD, id: '77777777-7777-7777-7777-777777777777', provider: 'UPLOAD', name: 'Old uploads' };
const EMPTY: FlowView = {
  id: FLOW_ID, name: 'Client requirements', description: '', graph: { runs: NEW_FLOW_RUNS, boxes: [], lines: [] }, revision: 1,
  problems: [{ code: 'source-missing', boxId: null }],
  createdAt: '2026-12-01T10:00:00Z', updatedAt: '2026-12-01T10:00:00Z',
};

const PLACES = [{ label: 'alex', path: '/Users/alex/' }, { label: 'Documents', path: '/Users/alex/Documents/' }];
const HOME = { path: '/Users/alex/', shown: '~/', parent: null, places: PLACES, cut: false, files: [],
  folders: [{ name: 'Documents', path: '/Users/alex/Documents/' }] };
const DOCUMENTS = { path: '/Users/alex/Documents/', shown: '~/Documents/', parent: '/Users/alex/', places: PLACES, cut: false,
  files: ['Q4 plan.docx'], folders: [{ name: 'Meeting notes', path: '/Users/alex/Documents/Meeting notes/' }] };
const CLIENT_ANSWERS = { ...DOCUMENTS, path: '/Users/alex/Documents/Client answers/', shown: '~/Documents/Client answers/',
  parent: '/Users/alex/Documents/', folders: [], files: [] };

function stubFlow(view: FlowView = EMPTY, save?: (body: Record<string, unknown>) => { status?: number; body: unknown },
  more: Parameters<typeof stubApi>[0] = {}) {
  return stubApi({
    [`GET /api/flows/${FLOW_ID}`]: () => ({ body: view }),
    [`PUT /api/flows/${FLOW_ID}`]: (init) => {
      const body = JSON.parse(String(init?.body)) as Record<string, unknown>;
      return save ? save(body) : {
        body: { ...view, name: body.name, description: body.description, graph: body.graph, revision: Number(body.revision) + 1, problems: [] },
      };
    },
    'GET /api/agents': () => ({ body: [ANALYST, DRAFTY] }),
    'GET /api/sources': () => ({ body: [PLAUD, UPLOADS] }),
    'GET /api/mcps': () => ({ body: [
      { id: '88888888-8888-8888-8888-888888888888', name: 'Plaud recorder', roles: ['SOURCE', 'TOOL'] },
      { id: '99999999-9999-9999-9999-999999999999', name: 'Linear', roles: ['TOOL'] },
    ] }),
    'GET /api/storage/reading': () => ({ body: [{ folder: 'contracts/', name: 'contracts/' }] }),
    'GET /api/storage': () => ({ body: { id: 's1', place: 'acme-conxist/uploads/' } }),
    'GET /api/storage/files?path=requirements%2F': () => ({
      body: { path: 'requirements/', place: 'acme-conxist/uploads/', source: null, writable: true, reading: false, next: null, files: [], folders: [] },
    }),
    'GET /api/computer/folders': () => ({ body: HOME }),
    'GET /api/computer/folders?path=%2FUsers%2Falex%2FDocuments%2F': () => ({ body: DOCUMENTS }),
    'POST /api/computer/folders': () => ({ body: CLIENT_ANSWERS }),
    'GET /api/computer/folders?path=%2FUsers%2Falex%2FDocuments%2FClient+answers%2F': () => ({ body: CLIENT_ANSWERS }),
    'GET /api/storage/files?path=': () => ({
      body: { path: '', place: 'acme-conxist/uploads/', source: null, writable: true, reading: false, next: null, files: [], folders: [
        { name: 'requirements', path: 'requirements/', kind: 'OWN', sourceId: null, label: null, reading: false },
        { name: 'meetings', path: 'meetings/', kind: 'SOURCE', sourceId: PLAUD.id, label: 'Plaud (Alex)', reading: false },
      ] },
    }),
    ...more,
  });
}

describe('FlowPage', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('starts on a blank canvas with Add, adds pieces already connected and saves the drawing on its own', async () => {
    const calls = stubFlow();
    const { container } = render(<FlowPage flowId={FLOW_ID} />);

    expect(await screen.findByRole('heading', { name: 'Client requirements', level: 1 })).toBeInTheDocument();
    // An empty flow has nothing to fix yet.
    expect(screen.queryByRole('heading', { name: 'Before this flow can run' })).not.toBeInTheDocument();
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Delete/ })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /^Add/ }));

    // Every source the Sources page lists: kept, read live and the folders agents can read; upload sources (read as their
    // folders), connections that only serve agents and folders agents can't read stay out.
    const menu = screen.getByRole('dialog', { name: 'Add' });
    expect(within(menu).getByRole('group', { name: 'Sources' })).toHaveTextContent(/Plaud \(Alex\).*Plaud recorder.*Read live.*contracts\//);
    expect(within(menu).queryByText('Old uploads')).not.toBeInTheDocument();
    expect(within(menu).queryByText('Linear')).not.toBeInTheDocument();
    expect(within(menu).queryByText('requirements/')).not.toBeInTheDocument();
    // Every active agent is offered, ready or not: the box says when one needs attention.
    expect(within(menu).getByText('Not yet')).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.type(within(menu).getByLabelText('Find a source or an agent'), 'plaud');
    expect(within(menu).queryByRole('group', { name: 'Agents' })).not.toBeInTheDocument();
    await userEvent.click(within(menu).getByRole('button', { name: /Plaud \(Alex\)/ }));
    expect(await screen.findByText('Plaud (Alex) added.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Source: Plaud (Alex)' })).toHaveFocus();

    // After a source, only what can follow it.
    await userEvent.click(screen.getByRole('button', { name: 'Add after Plaud (Alex)' }));
    const after = screen.getByRole('dialog', { name: 'Add after Plaud (Alex)' });
    expect(within(after).queryByRole('group', { name: 'Sources' })).not.toBeInTheDocument();
    expect(within(after).queryByRole('group', { name: 'Save the answer' })).not.toBeInTheDocument();
    await userEvent.click(within(after).getByRole('button', { name: /Requirements analyst/ }));
    expect(await screen.findByText('Requirements analyst added after Plaud (Alex).')).toBeInTheDocument();

    // Save to a folder opens its card: it says where it saves, and takes any folder of the storage but a source's.
    await userEvent.click(screen.getByRole('button', { name: 'Add after Requirements analyst' }));
    await userEvent.click(within(screen.getByRole('dialog', { name: 'Add after Requirements analyst' })).getByRole('button', { name: /Save to a folder/ }));
    const card = screen.getByRole('dialog', { name: 'Pick a folder' });
    expect(within(card).queryByLabelText('File name')).not.toBeInTheDocument();
    // Save to opens a Save-as window (owner, 2026-12-11): the storage's own folders open; a source's shows but can't be picked.
    expect(within(card).getByText('No location yet')).toBeInTheDocument();
    await userEvent.click(within(card).getByRole('button', { name: 'Choose…' }));
    const saveAs = await screen.findByRole('dialog', { name: 'Choose where to save' });
    expect(await within(saveAs).findByText('Plaud (Alex)’s folder')).toBeInTheDocument();
    expect(within(saveAs).queryByRole('button', { name: /meetings/ })).not.toBeInTheDocument();
    expect(within(saveAs).getByRole('button', { name: 'Save here' })).toBeDisabled();
    expect(await accessibilityViolations(container.ownerDocument.body)).toEqual([]);
    await userEvent.click(within(saveAs).getByRole('button', { name: 'requirements' }));
    await waitFor(() => expect(within(saveAs).getByRole('button', { name: 'Save here' })).toBeEnabled());
    await userEvent.click(within(saveAs).getByRole('button', { name: 'Save here' }));
    expect(screen.queryByRole('dialog', { name: 'Choose where to save' })).not.toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.click(within(screen.getByRole('dialog', { name: 'requirements/' })).getByRole('button', { name: 'Done' }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'End: requirements/' })).toHaveFocus();

    // An open box shows only its settings: lines are drawn on the canvas.
    await userEvent.click(screen.getByRole('button', { name: 'Source: Plaud (Alex)' }));
    expect(within(screen.getByRole('dialog', { name: 'Plaud (Alex)' })).queryByText(/Lines|Connect to/)).not.toBeInTheDocument();
    await userEvent.keyboard('{Escape}');

    // From a keyboard, L starts a line from a box, Enter on the next box ends it, and a line that can't work says why.
    screen.getByRole('button', { name: 'Source: Plaud (Alex)' }).focus();
    await userEvent.keyboard('l');
    expect(screen.getByText('Pick the box to connect Plaud (Alex) to: Tab to it and press Enter. Escape stops.')).toBeInTheDocument();
    screen.getByRole('button', { name: 'End: requirements/' }).focus();
    await userEvent.keyboard('{Enter}');
    expect(await screen.findByText(/Put an agent between the source and Save to a folder/)).toBeInTheDocument();
    expect(screen.queryByText(/Pick the box to connect/)).not.toBeInTheDocument();

    // Each line is reached with Tab and opens its own card.
    screen.getByRole('button', { name: 'Line from Plaud (Alex) to Requirements analyst' }).focus();
    await userEvent.keyboard('{Enter}');
    await userEvent.click(within(screen.getByRole('dialog', { name: /Plaud \(Alex\).*Requirements analyst/ })).getByRole('button', { name: 'Done' }));

    await waitFor(() => expect(screen.queryByRole('heading', { name: 'Before this flow can run' })).not.toBeInTheDocument());
    await waitFor(() => expect(screen.getByText('Saved')).toBeInTheDocument());
    const sent = JSON.parse(String(calls.filter((call) => call.key.startsWith('PUT')).at(-1)?.init?.body));
    expect(sent.graph.lines).toEqual([{ from: 'b1', to: 'b2' }, { from: 'b2', to: 'b3' }]);
    expect(sent.graph.boxes.map((box: { kind: string }) => box.kind)).toEqual(['SOURCE', 'AGENT', 'SAVE']);
    expect(sent.graph.boxes[0].source).toEqual({ sourceId: PLAUD.id, folder: null });
    expect(sent.graph.boxes[1].agent).toEqual({ agentId: ANALYST.id });
    expect(sent.graph.boxes[2].save).toEqual({ folder: 'requirements/', fileName: '{date} {meeting}.md', ifTaken: 'KEEP_BOTH', place: 'STORAGE' });
    expect(sent.graph.runs).toEqual({ on: 'NEW_ITEMS', schedule: null, until: null });
  });

  it('saves to a folder of this computer chosen in the Save-as window, and makes a new folder there', async () => {
    const drawnFlow: FlowView = { ...EMPTY, graph: { runs: NEW_FLOW_RUNS, lines: [{ from: 'b1', to: 'b2' }, { from: 'b2', to: 'b3' }], boxes: [
      { id: 'b1', kind: 'SOURCE', x: 80, y: 120, source: { sourceId: PLAUD.id, folder: null }, agent: null, save: null },
      { id: 'b2', kind: 'AGENT', x: 380, y: 120, source: null, agent: { agentId: ANALYST.id }, save: null },
      { id: 'b3', kind: 'SAVE', x: 680, y: 120, source: null, agent: null,
        save: { folder: null, fileName: '{date} {meeting}.md', ifTaken: 'KEEP_BOTH' } },
    ] }, problems: [{ code: 'folder-not-picked', boxId: 'b3' }] };
    const calls = stubFlow(drawnFlow);
    render(<FlowPage flowId={FLOW_ID} />);

    await userEvent.click(await screen.findByRole('button', { name: /^End: / }));
    const card = screen.getByRole('dialog', { name: 'Pick a folder' });
    await userEvent.click(within(card).getByRole('button', { name: 'Choose…' }));
    const saveAs = await screen.findByRole('dialog', { name: 'Choose where to save' });
    await userEvent.click(await within(saveAs).findByRole('button', { name: 'Documents' }));
    expect(await within(saveAs).findByText('Q4 plan.docx')).toBeInTheDocument();
    expect(within(saveAs).getByText('Saves as {date} {meeting}.md in ~/Documents/')).toBeInTheDocument();

    // A new folder is made on the computer and opened; Escape in its name only stops naming.
    await userEvent.click(within(saveAs).getByRole('button', { name: 'New folder' }));
    await userEvent.type(within(saveAs).getByLabelText('New folder name'), '.hidden');
    expect(within(saveAs).getByText(/doesn’t start with a dot/)).toBeInTheDocument();
    await userEvent.keyboard('{Escape}');
    expect(screen.getByRole('dialog', { name: 'Choose where to save' })).toBeInTheDocument();
    await userEvent.click(within(saveAs).getByRole('button', { name: 'New folder' }));
    await userEvent.type(within(saveAs).getByLabelText('New folder name'), 'Client answers{Enter}');
    expect(await within(saveAs).findByText('This folder is empty.')).toBeInTheDocument();
    expect(JSON.parse(String(calls.find((call) => call.key === 'POST /api/computer/folders')?.init?.body)))
      .toEqual({ parent: '/Users/alex/Documents/', name: 'Client answers' });
    await userEvent.click(within(saveAs).getByRole('button', { name: 'Save here' }));

    const named = screen.getByRole('dialog', { name: 'Client answers' });
    expect(within(named).getByText('This computer · ~/Documents/Client answers/')).toBeInTheDocument();
    expect(within(named).getByRole('button', { name: 'Change…' })).toBeInTheDocument();
    await waitFor(() => expect(calls.some((call) => call.key.startsWith('PUT'))).toBe(true));
    const sent = JSON.parse(String(calls.filter((call) => call.key.startsWith('PUT')).at(-1)?.init?.body));
    expect(sent.graph.boxes[2].save).toEqual({ folder: '/Users/alex/Documents/Client answers/', fileName: '{date} {meeting}.md',
      ifTaken: 'KEEP_BOTH', place: 'COMPUTER' });
  });

  it('adds a gate after an agent, opens its card to name it, and saves what the person is asked', async () => {
    const drawnFlow: FlowView = { ...EMPTY, graph: { runs: NEW_FLOW_RUNS, lines: [{ from: 'b1', to: 'b2' }], boxes: [
      { id: 'b1', kind: 'SOURCE', x: 80, y: 120, source: { sourceId: PLAUD.id, folder: null }, agent: null, save: null },
      { id: 'b2', kind: 'AGENT', x: 380, y: 120, source: null, agent: { agentId: ANALYST.id }, save: null },
    ] }, problems: [] };
    const calls = stubFlow(drawnFlow);
    const { container } = render(<FlowPage flowId={FLOW_ID} />);

    await userEvent.click(await screen.findByRole('button', { name: 'Add after Requirements analyst' }));
    const menu = screen.getByRole('dialog', { name: 'Add after Requirements analyst' });
    await userEvent.click(within(within(menu).getByRole('group', { name: 'A person' })).getByRole('button', { name: /Gate/ }));
    expect(await screen.findByText('Check the answer added after Requirements analyst.')).toBeInTheDocument();

    const card = screen.getByRole('dialog', { name: 'Check the answer' });
    const asked = within(card).getByLabelText('What the person is asked');
    await userEvent.clear(asked);
    await userEvent.type(asked, 'Check the requirements{Enter}');
    await userEvent.type(within(screen.getByRole('dialog', { name: 'Check the requirements' })).getByLabelText('What to look for (optional)'),
      'Every requirement names who asked for it');
    await choose(within(screen.getByRole('dialog', { name: 'Check the requirements' })).getByLabelText('Waits up to'), '1 day');
    expect(screen.getByText('Check the requirements leads nowhere, so it holds nothing back. Connect it to the next box.')).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.click(within(screen.getByRole('dialog', { name: 'Check the requirements' })).getByRole('button', { name: 'Done' }));
    expect(screen.getByRole('button', { name: 'Gate: Check the requirements' })).toHaveTextContent('waits up to 1 day');

    // A gate checks an agent's answer: from the source it can't be reached.
    screen.getByRole('button', { name: 'Source: Plaud (Alex)' }).focus();
    await userEvent.keyboard('l');
    screen.getByRole('button', { name: 'Gate: Check the requirements' }).focus();
    await userEvent.keyboard('{Enter}');
    expect(await screen.findByText(/Put an agent between the source and the gate/)).toBeInTheDocument();

    await waitFor(() => {
      const sent = JSON.parse(String(calls.filter((call) => call.key.startsWith('PUT')).at(-1)?.init?.body));
      expect(sent.graph.boxes[2]).toMatchObject({ kind: 'GATE',
        gate: { name: 'Check the requirements', lookFor: 'Every requirement names who asked for it', waitHours: 24 } });
      expect(sent.graph.lines).toEqual([{ from: 'b1', to: 'b2' }, { from: 'b2', to: 'b3' }]);
    });
  });

  it('opens a box in place: it grows into its settings and the boxes after it slide aside until Done', async () => {
    const drawnFlow: FlowView = { ...EMPTY, graph: { runs: NEW_FLOW_RUNS, lines: [{ from: 'b1', to: 'b2' }], boxes: [
      { id: 'b1', kind: 'SOURCE', x: 80, y: 120, source: { sourceId: PLAUD.id, folder: null }, agent: null, save: null },
      { id: 'b2', kind: 'AGENT', x: 380, y: 120, source: null, agent: { agentId: ANALYST.id }, save: null },
    ] }, problems: [] };
    stubFlow(drawnFlow);
    const { container } = render(<FlowPage flowId={FLOW_ID} />);
    const source = await screen.findByRole('button', { name: 'Source: Plaud (Alex)' });
    const box = (id: string) => container.querySelector<HTMLElement>(`[data-box="${id}"]`)!;

    await userEvent.click(source);
    const settings = within(box('b1')).getByRole('dialog', { name: 'Plaud (Alex)' });
    expect(settings).toBeInTheDocument();
    expect(source).toHaveAttribute('aria-expanded', 'true');
    expect(box('b1').style.width).toBe('340px');
    expect(box('b2').style.left).toBe('520px');

    await userEvent.click(within(settings).getByRole('button', { name: 'Done' }));
    expect(box('b1').style.width).toBe('200px');
    expect(box('b2').style.left).toBe('380px');
    expect(source).toHaveFocus();
  });

  it('opens an agent from its box inside the flow, and goes back to the box', async () => {
    const drawnFlow: FlowView = { ...EMPTY, graph: { runs: NEW_FLOW_RUNS, lines: [], boxes: [
      { id: 'b2', kind: 'AGENT', x: 380, y: 120, source: null, agent: { agentId: ANALYST.id }, save: null },
    ] }, problems: [] };
    const calls = stubFlow(drawnFlow);
    const { container } = render(<FlowPage flowId={FLOW_ID} />);
    await userEvent.click(await screen.findByRole('button', { name: /^Agent.*: Requirements analyst$/ }));
    const agentsLoads = () => calls.filter((call) => call.key === 'GET /api/agents').length;
    const before = agentsLoads();

    await userEvent.click(screen.getByRole('button', { name: 'Open Requirements analyst' }));
    const opened = screen.getByRole('dialog', { name: 'Agent Requirements analyst, open in this flow' });
    expect(within(opened).getByRole('region', { name: `Agent ${ANALYST.id}` })).toBeInTheDocument();
    expect(container.querySelector('.flow-build')).toHaveClass('agent-open');
    expect(screen.queryByRole('link', { name: 'Open Requirements analyst' })).not.toBeInTheDocument();

    await userEvent.click(within(opened).getByRole('button', { name: 'Back to the flow' }));
    expect(screen.queryByRole('dialog', { name: /open in this flow/ })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Open Requirements analyst' })).toHaveFocus();
    // What was changed while it was open shows on the box: the agents load again.
    await waitFor(() => expect(agentsLoads()).toBeGreaterThan(before));
  });

  it('shows the order ConXist works out from the lines only when asked, side by side and waiting for both', async () => {
    const agent = (id: string, x: number, y: number) => ({ id, kind: 'AGENT' as const, x, y, source: null, agent: { agentId: ANALYST.id }, save: null });
    const drawnFlow: FlowView = { ...EMPTY, problems: [], graph: { runs: NEW_FLOW_RUNS, boxes: [
      { id: 'b1', kind: 'SOURCE', x: 40, y: 200, source: { sourceId: PLAUD.id, folder: null }, agent: null, save: null },
      agent('b2', 300, 100), agent('b3', 300, 300), agent('b4', 560, 200), agent('b5', 560, 420),
    ], lines: [{ from: 'b1', to: 'b2' }, { from: 'b1', to: 'b3' }, { from: 'b2', to: 'b4' }, { from: 'b3', to: 'b4' }] } };
    stubFlow(drawnFlow);
    const { container } = render(<FlowPage flowId={FLOW_ID} />);

    const toggle = await screen.findByRole('button', { name: 'Show order' });
    expect(toggle).toHaveAttribute('aria-pressed', 'false');
    expect(screen.queryByText('1 · Starts here')).not.toBeInTheDocument();

    await userEvent.click(toggle);
    expect(screen.getByRole('button', { name: 'Hide order' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByText('1 · Starts here')).toBeInTheDocument();
    expect(screen.getAllByText('2 · Runs at the same time as Requirements analyst')).toHaveLength(2);
    expect(screen.getByText('3 · Waits for Requirements analyst and Requirements analyst')).toBeInTheDocument();
    expect(screen.getByText('Won’t run: nothing reaches it')).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(screen.getByRole('button', { name: 'Hide order' }));
    expect(screen.queryByText('1 · Starts here')).not.toBeInTheDocument();
  });

  it('runs now, shows each box and line at work with the log beside, and keeps the run in Runs', async () => {
    const graph = { runs: NEW_FLOW_RUNS, boxes: [
      { id: 'src', kind: 'SOURCE' as const, x: 40, y: 120, source: { sourceId: PLAUD.id, folder: null }, agent: null, save: null },
      { id: 'ag', kind: 'AGENT' as const, x: 300, y: 120, source: null, agent: { agentId: ANALYST.id }, save: null },
    ], lines: [{ from: 'src', to: 'ag' }] };
    const box = (boxId: string, state: string) => ({ boxId, state, startedAt: '2026-12-08T10:42:00Z',
      endedAt: state === 'DONE' ? '2026-12-08T10:42:36Z' : null, failure: null, message: null, toolCalls: 0, answered: state === 'DONE' });
    const summary = { id: 'r1', status: 'RUNNING', startedBy: 'BY_HAND', startedAt: '2026-12-08T10:42:00Z', endedAt: null,
      ranOn: 'Sprint 14 planning', done: 1, failed: 0, boxes: 2, waitedMillis: 0, gates: null };
    const started = { run: summary, graph, labels: { ag: 'Requirements analyst' }, gates: [],
      boxes: [box('src', 'DONE'), box('ag', 'RUNNING')], events: [
        { seq: 1, at: '2026-12-08T10:42:00Z', boxId: null, kind: 'RUN_STARTED', detail: { by: 'BY_HAND' } },
        { seq: 2, at: '2026-12-08T10:42:01Z', boxId: 'src', kind: 'SOURCE_READ', detail: { characters: 1200 } },
        { seq: 3, at: '2026-12-08T10:42:02Z', boxId: 'ag', kind: 'TOOL_CALLED', detail: { name: 'list_files', ok: true } },
        { seq: 4, at: '2026-12-08T10:42:03Z', boxId: 'ag', kind: 'TOOLS_LEFT_OUT', detail: { tools: ['storage_write_file'] } },
      ] };
    const ended = { ...started, run: { ...summary, status: 'DONE', endedAt: '2026-12-08T10:42:36Z', done: 2 },
      boxes: [box('src', 'DONE'), box('ag', 'DONE')], events: [
        { seq: 5, at: '2026-12-08T10:42:36Z', boxId: 'ag', kind: 'BOX_DONE', detail: { millis: 36000, toolCalls: 1 } },
        { seq: 6, at: '2026-12-08T10:42:36Z', boxId: null, kind: 'RUN_ENDED', detail: { status: 'DONE' } },
      ] };
    const drawn: FlowView = { ...EMPTY, problems: [], graph };
    stubFlow(drawn);
    const routes = vi.mocked(fetch).getMockImplementation();
    vi.stubGlobal('fetch', vi.fn(async (path: string, init?: RequestInit) => {
      const key = `${init?.method ?? 'GET'} ${path}`;
      const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
      if (key === `POST /api/flows/${FLOW_ID}/runs`) return json(started, 201);
      if (key === `GET /api/flows/${FLOW_ID}/runs/r1?after=4`) return json(ended);
      if (key === `GET /api/flows/${FLOW_ID}/runs/r1?after=0`) return json({ ...ended, events: [...started.events, ...ended.events] });
      if (key === `GET /api/flows/${FLOW_ID}/runs`) return json([ended.run]);
      if (key === `GET /api/flows/${FLOW_ID}/runs/r1/boxes/ag/answer`) return json({ text: 'Guest checkout is needed.' });
      return routes!(path, init);
    }));
    const { container } = render(<FlowPage flowId={FLOW_ID} />);

    const run = await screen.findByRole('button', { name: 'Run now' });
    await waitFor(() => expect(run).toBeEnabled());
    // What is saved is what runs (ADR 0066): no Publish, no versions.
    expect(screen.queryByRole('button', { name: /Publish|Versions/ })).not.toBeInTheDocument();
    await userEvent.click(run);

    expect(await screen.findByRole('heading', { name: 'What is happening' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Running…' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Stop' })).toBeEnabled();
    expect(screen.getByText('Running · 1 tool so far')).toBeInTheDocument();
    expect(screen.getByText('Read the newest item: 1200 characters.')).toBeInTheDocument();
    expect(screen.getByText('Left out storage_write_file: in a flow, agents use only ConXist’s own tools that read.')).toBeInTheDocument();
    expect(container.querySelector('.line.run-live')).not.toBeNull();
    expect(await accessibilityViolations(container)).toEqual([]);

    // Read again until it ends: the new lines are added, and the line it carried is solid.
    expect(await screen.findByText('Run done.', undefined, { timeout: 3000 })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'What happened' })).toBeInTheDocument();
    expect(screen.getAllByText('Done · 36 s')).toHaveLength(2);
    expect(container.querySelector('.line.run-done')).not.toBeNull();
    expect(screen.getByRole('button', { name: 'Run now' })).toBeEnabled();

    // A box picked on the canvas shows only its lines, and what it gave on request.
    await userEvent.click(screen.getByRole('button', { name: 'Agent: Requirements analyst' }));
    expect(screen.getByText('Only Requirements analyst')).toBeInTheDocument();
    expect(screen.queryByText('Run done.')).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Show what it gave' }));
    expect(await screen.findByText('Guest checkout is needed.')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Show all' }));
    expect(screen.getByText('Run done.')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Hide log' }));
    expect(screen.queryByRole('heading', { name: 'What happened' })).not.toBeInTheDocument();

    // Back to the drawing, then the run again from Runs.
    await userEvent.click(screen.getByRole('button', { name: 'Back to the drawing' }));
    expect(screen.getByRole('button', { name: 'Show order' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('tab', { name: 'Runs' }));
    const row = (await screen.findByText('Sprint 14 planning')).closest('tr') as HTMLElement;
    expect(within(row).getByText('Done')).toBeInTheDocument();
    expect(within(row).getByText('2 of 2 done')).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.click(within(row).getByRole('button', { name: /^Open/ }));
    expect(await screen.findByRole('heading', { name: 'What happened' })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: 'Build' })).toHaveAttribute('aria-selected', 'true');
  });

  it('continues a run a restart cut short from the box that was running, keeping what had finished', async () => {
    const graph = { runs: NEW_FLOW_RUNS, boxes: [
      { id: 'src', kind: 'SOURCE' as const, x: 40, y: 120, source: { sourceId: PLAUD.id, folder: null }, agent: null, save: null },
      { id: 'ag', kind: 'AGENT' as const, x: 300, y: 120, source: null, agent: { agentId: ANALYST.id }, save: null },
    ], lines: [{ from: 'src', to: 'ag' }] };
    const box = (boxId: string, state: string) => ({ boxId, state, startedAt: '2026-12-08T10:42:00Z',
      endedAt: state === 'DONE' ? '2026-12-08T10:42:36Z' : null, failure: null, message: null, toolCalls: 0, answered: state === 'DONE' });
    const summary = { id: 'r1', status: 'STOPPED', startedBy: 'BY_HAND', startedAt: '2026-12-08T10:42:00Z',
      endedAt: '2026-12-08T10:43:00Z', ranOn: 'Sprint 14 planning', done: 1, failed: 0, boxes: 2, waitedMillis: 0, gates: null };
    const events = [
      { seq: 1, at: '2026-12-08T10:42:00Z', boxId: null, kind: 'RUN_STARTED', detail: { by: 'BY_HAND' } },
      { seq: 2, at: '2026-12-08T10:42:01Z', boxId: 'src', kind: 'SOURCE_READ', detail: { characters: 1200 } },
      { seq: 3, at: '2026-12-08T10:43:00Z', boxId: null, kind: 'RUN_CUT_SHORT', detail: { running: ['ag'] } },
    ];
    const cut = { run: summary, graph, labels: { ag: 'Requirements analyst' }, gates: [],
      boxes: [box('src', 'DONE'), box('ag', 'NOT_RUN')], events };
    const continued = { ...cut, run: { ...summary, status: 'RUNNING', endedAt: null },
      boxes: [box('src', 'DONE'), box('ag', 'RUNNING')], events: [...events,
        { seq: 4, at: '2026-12-08T11:00:00Z', boxId: null, kind: 'RUN_CONTINUED', detail: { by: 'BY_HAND', from: ['ag'] } }] };
    const ended = { ...cut, run: { ...summary, status: 'DONE', endedAt: '2026-12-08T11:00:30Z', done: 2 },
      boxes: [box('src', 'DONE'), box('ag', 'DONE')], events: [
        { seq: 5, at: '2026-12-08T11:00:30Z', boxId: null, kind: 'RUN_ENDED', detail: { status: 'DONE' } }] };
    stubFlow({ ...EMPTY, problems: [], graph });
    const routes = vi.mocked(fetch).getMockImplementation();
    const continues = vi.fn();
    vi.stubGlobal('fetch', vi.fn(async (path: string, init?: RequestInit) => {
      const key = `${init?.method ?? 'GET'} ${path}`;
      const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
      if (key === `GET /api/flows/${FLOW_ID}/runs`) return json([cut.run]);
      if (key === `GET /api/flows/${FLOW_ID}/runs/r1?after=0`) return json(cut);
      if (key === `POST /api/flows/${FLOW_ID}/runs/r1/continue`) { continues(); return json(continued); }
      if (key === `GET /api/flows/${FLOW_ID}/runs/r1?after=4`) return json(ended);
      return routes!(path, init);
    }));
    const { container } = render(<FlowPage flowId={FLOW_ID} />);

    await userEvent.click(await screen.findByRole('tab', { name: 'Runs' }));
    const row = (await screen.findByText('Sprint 14 planning')).closest('tr') as HTMLElement;
    await userEvent.click(within(row).getByRole('button', { name: /^Open/ }));

    expect(await screen.findByText(/This run stopped when ConXist restarted\. .+ had finished; what they gave is kept\./))
      .toBeInTheDocument();
    expect(screen.getByText('Stopped · was running')).toBeInTheDocument();
    expect(screen.getByText('ConXist restarted and this run stopped.')).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(screen.getByRole('button', { name: 'Continue from Requirements analyst' }));
    expect(continues).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('Run continued by hand, from Requirements analyst.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Continue/ })).not.toBeInTheDocument();
    expect(await screen.findByText('Run done.', undefined, { timeout: 3000 })).toBeInTheDocument();
  });

  it('says why a flow can’t run yet instead of running it', async () => {
    const withGate: FlowView = { ...EMPTY, problems: [], graph: { runs: NEW_FLOW_RUNS, boxes: [
      { id: 'src', kind: 'SOURCE', x: 40, y: 120, source: { sourceId: PLAUD.id, folder: null }, agent: null, save: null },
      { id: 'ag', kind: 'AGENT', x: 300, y: 120, source: null, agent: { agentId: ANALYST.id }, save: null },
      { id: 'g', kind: 'GATE', x: 560, y: 120, source: null, agent: null, save: null,
        gate: { name: 'Check it', lookFor: '', waitHours: 48 } },
    ], lines: [{ from: 'src', to: 'ag' }, { from: 'ag', to: 'g' }] } };
    stubFlow(withGate);
    render(<FlowPage flowId={FLOW_ID} />);

    const run = await screen.findByRole('button', { name: 'Run now' });
    await waitFor(() => expect(run).toHaveAccessibleDescription(/Fix what this flow lists/));
    expect(run).toBeDisabled();
  });

  it('sets when the flow runs next to its name, and moves a box with the arrow keys', async () => {
    const withSource: FlowView = { ...EMPTY, graph: { runs: NEW_FLOW_RUNS, boxes: [
      { id: 'b1', kind: 'SOURCE', x: 40, y: 120, source: { sourceId: null, folder: 'requirements/' }, agent: null, save: null },
    ], lines: [] } };
    const calls = stubFlow(withSource);
    const { container } = render(<FlowPage flowId={FLOW_ID} />);
    await userEvent.click(await screen.findByRole('button', { name: /Runs: Each new meeting or file/ }));
    const card = screen.getByRole('dialog', { name: 'When it runs' });
    expect(within(card).getByLabelText('On each new meeting or file from its sources')).toHaveFocus();
    await userEvent.click(within(card).getByLabelText('On a schedule'));
    await choose(within(card).getByLabelText('Repeats'), 'Every day');
    await userEvent.type(within(card).getByLabelText('Runs until'), '2027-03-31');
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.click(within(card).getByRole('button', { name: 'Done' }));
    const button = screen.getByRole('button', { name: 'Runs: Every day at 09:00, until 2027-03-31' });
    expect(button).toHaveFocus();

    const head = screen.getByRole('button', { name: 'Source: requirements/' });
    head.focus();
    await userEvent.keyboard('{ArrowRight}{ArrowDown}');
    await waitFor(() => expect(screen.getByText('Saved')).toBeInTheDocument());
    const sent = JSON.parse(String(calls.filter((call) => call.key.startsWith('PUT')).at(-1)?.init?.body));
    expect(sent.graph.runs).toEqual({ on: 'SCHEDULE', schedule: { repeats: 'DAILY', at: '09:00' }, until: '2027-03-31' });
    expect(sent.graph.boxes[0]).toMatchObject({ x: 60, y: 140 });

    // Delete, or the box's remove button, asks first; Keep it changes nothing.
    await userEvent.keyboard('{Delete}');
    const ask = screen.getByRole('alertdialog', { name: 'Remove “requirements/” from this flow?' });
    expect(ask).toHaveTextContent('The source itself stays in Sources.');
    expect(within(ask).getByRole('button', { name: 'Keep it' })).toHaveFocus();
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.keyboard('{Escape}');
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    expect(head).toHaveFocus();
    await userEvent.click(screen.getByRole('button', { name: 'Remove requirements/ from the flow' }));
    await userEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: 'Remove' }));

    // Removing the only box leaves the blank canvas, with focus on its Add.
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /^Add/ })).toHaveFocus();
  });

  it('adds a repository of a code host, picks what it reads and saves it, never twice (ADR 0068)', async () => {
    const GITHUB = 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa';
    const calls = stubFlow(EMPTY, undefined, {
      'GET /api/mcps': () => ({ body: [
        { id: '88888888-8888-8888-8888-888888888888', name: 'Plaud recorder', roles: ['SOURCE', 'TOOL'] },
        { id: GITHUB, name: 'GitHub', roles: ['REPOSITORY', 'TOOL'] },
      ] }),
      [`GET /api/mcps/${GITHUB}/repo`]: () => ({ body: { chooseAddress: '', repositories: [
        { fullName: 'acme/web-app', privateRepository: true, defaultBranch: 'main', description: '' },
        { fullName: 'acme/api', privateRepository: true, defaultBranch: 'main', description: '' }] } }),
      [`GET /api/mcps/${GITHUB}/repo/branches?repo=acme%2Fweb-app`]: () => ({ body: ['main', 'release/4.2'] }),
    });
    const { container } = render(<FlowPage flowId={FLOW_ID} />);
    await screen.findByRole('heading', { name: 'Client requirements', level: 1 });

    await userEvent.click(screen.getByRole('button', { name: /^Add/ }));
    const sources = within(screen.getByRole('dialog', { name: 'Add' })).getByRole('group', { name: 'Sources' });
    expect(sources).toHaveTextContent(/Meetings.*Plaud recorder.*Repositories.*GitHub.*Pull requests or commits.*Files.*contracts\//);
    await userEvent.click(within(sources).getByRole('button', { name: /GitHub/ }));

    // The box opens to pick its repository from what GitHub gave ConXist.
    const card = screen.getByRole('dialog', { name: 'Pick a repository' });
    await choose(within(card).getByRole('combobox', { name: 'Repository' }), 'acme/web-app');
    const box = await screen.findByRole('dialog', { name: 'acme/web-app' });
    expect(within(box).queryByRole('combobox', { name: 'Branch' })).not.toBeInTheDocument();
    await choose(within(box).getByRole('combobox', { name: 'Reads' }), 'Commits');
    await waitFor(() => expect(within(box).getByRole('combobox', { name: 'Branch' })).toBeEnabled());
    await choose(within(box).getByRole('combobox', { name: 'Branch' }), 'release/4.2');
    expect(await accessibilityViolations(container)).toEqual([]);
    await waitFor(() => {
      const saved = calls.filter((call) => call.key === `PUT /api/flows/${FLOW_ID}`).at(-1);
      expect(JSON.parse(String(saved?.init?.body)).graph.boxes[0].source).toEqual({ sourceId: null, folder: null,
        connectionId: GITHUB, repository: { name: 'acme/web-app', reads: 'COMMITS', branch: 'release/4.2' } });
    });
    await userEvent.click(within(box).getByRole('button', { name: 'Done' }));
    expect(screen.getByRole('button', { name: 'Source · GitHub: acme/web-app' })).toHaveTextContent('Newest commits on release/4.2');

    // A second box of the same repository reads something else, or says it is on the canvas already.
    await userEvent.click(screen.getByRole('button', { name: /^Add$/ }));
    await userEvent.click(within(screen.getByRole('dialog', { name: 'Add' })).getByRole('button', { name: /GitHub/ }));
    const second = screen.getByRole('dialog', { name: 'Pick a repository' });
    await choose(within(second).getByRole('combobox', { name: 'Repository' }), 'acme/web-app');
    const pulls = await screen.findByRole('dialog', { name: 'acme/web-app' });
    await choose(within(pulls).getByRole('combobox', { name: 'Reads' }), 'Commits');
    await waitFor(() => expect(within(pulls).getByRole('combobox', { name: 'Branch' })).toBeEnabled());
    await choose(within(pulls).getByRole('combobox', { name: 'Branch' }), 'release/4.2');
    expect(within(pulls).getByText('This is on the canvas already.')).toBeInTheDocument();
  });

  it('says when a box reads a repository no longer given to ConXist, or its branches could not be read', async () => {
    const BITBUCKET = 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb';
    const drawn: FlowView = { ...EMPTY, graph: { runs: NEW_FLOW_RUNS, boxes: [
      { id: 'b1', kind: 'SOURCE', x: 40, y: 120, source: { sourceId: null, folder: null, connectionId: BITBUCKET,
        repository: { name: 'acme/old', reads: 'COMMITS', branch: null } }, agent: null, save: null },
    ], lines: [] } };
    stubFlow(drawn, undefined, {
      'GET /api/mcps': () => ({ body: [
        { id: BITBUCKET, name: 'atlassian-mcp-server', roles: ['REPOSITORY', 'TOOL'], through: { name: 'Bitbucket', tools: [] } },
      ] }),
      [`GET /api/mcps/${BITBUCKET}/repo`]: () => ({ body: { chooseAddress: '', repositories: [
        { fullName: 'acme/web-app', privateRepository: true, defaultBranch: 'main', description: '' }] } }),
      [`GET /api/mcps/${BITBUCKET}/repo/branches?repo=acme%2Fold`]: () => ({ status: 404, body: { code: 'repo.not-found', detail: 'gone' } }),
    });
    const { container } = render(<FlowPage flowId={FLOW_ID} />);

    // A code host reached through another connection of its service shows as that host (ADR 0065).
    await userEvent.click(await screen.findByRole('button', { name: 'Source · Bitbucket: acme/old' }));
    const card = screen.getByRole('dialog', { name: 'acme/old' });
    const repository = within(card).getByRole('combobox', { name: 'Repository' });
    expect(await within(card).findByText('Not given to ConXist. Pick another repository.')).toBeInTheDocument();
    expect(repository).toHaveAttribute('aria-invalid', 'true');
    expect(repository).toHaveAccessibleDescription('Not given to ConXist. Pick another repository.');
    await waitFor(() => expect(within(card).getByRole('combobox', { name: 'Branch' })).toHaveAccessibleDescription(/.+/));
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('reads a connection live, names what is left to fix, and asks before an agent leaves the flow', async () => {
    const drawn: FlowView = { ...EMPTY, graph: { runs: NEW_FLOW_RUNS, boxes: [
      { id: 'b1', kind: 'SOURCE', x: 40, y: 120, source: { sourceId: null, folder: null, connectionId: '88888888-8888-8888-8888-888888888888' }, agent: null, save: null },
      { id: 'b2', kind: 'SOURCE', x: 40, y: 300, source: { sourceId: null, folder: 'old/' }, agent: null, save: null },
      { id: 'b3', kind: 'AGENT', x: 300, y: 120, source: null, agent: { agentId: ANALYST.id }, save: null },
    ], lines: [{ from: 'b1', to: 'b3' }, { from: 'b2', to: 'b3' }] } };
    stubFlow(drawn);
    render(<FlowPage flowId={FLOW_ID} />);

    expect(await screen.findByRole('button', { name: 'Source: Plaud recorder' })).toBeInTheDocument();
    // "old/" is not a folder agents can read.
    // The list names the problem; no bare count stands for it (owner, 2026-12-01).
    expect(await screen.findByRole('heading', { name: 'Before this flow can run' })).toBeInTheDocument();
    expect(screen.queryByText(/to fix/)).not.toBeInTheDocument();
    expect(screen.getByText(/old\//, { selector: 'li' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /^Agent.*: Requirements analyst$/ }));
    await userEvent.click(within(screen.getByRole('dialog', { name: 'Requirements analyst' })).getByRole('button', { name: 'Remove' }));
    const ask = screen.getByRole('alertdialog', { name: 'Remove “Requirements analyst” from this flow?' });
    expect(ask).toHaveTextContent('The agent itself stays in Agents. Its 2 lines go with it.');
    await userEvent.click(within(ask).getByRole('button', { name: 'Remove' }));
    expect(await screen.findByText('Requirements analyst removed.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Agent.*: Requirements analyst$/ })).not.toBeInTheDocument();
  });

  it('leaves agent boxes to the API when the agents could not load, and says so', async () => {
    const withAgent: FlowView = { ...EMPTY, graph: { runs: NEW_FLOW_RUNS, boxes: [
      { id: 'b1', kind: 'SOURCE', x: 40, y: 120, source: { sourceId: PLAUD.id, folder: null }, agent: null, save: null },
      { id: 'b2', kind: 'AGENT', x: 300, y: 120, source: null, agent: { agentId: ANALYST.id }, save: null },
    ], lines: [{ from: 'b1', to: 'b2' }] } };
    stubFlow(withAgent);
    vi.stubGlobal('fetch', ((original) => async (path: string, init?: RequestInit) => (path === '/api/agents'
      ? new Response('{}', { status: 500 }) : original(path, init)))(globalThis.fetch as typeof fetch));
    render(<FlowPage flowId={FLOW_ID} />);

    expect(await screen.findByText(/We couldn’t load your agents/)).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: /Before it can run/ })).not.toBeInTheDocument();
  });

  it('does not call a live connection or a folder gone when they could not load', async () => {
    const drawn: FlowView = { ...EMPTY, graph: { runs: NEW_FLOW_RUNS, boxes: [
      { id: 'b1', kind: 'SOURCE', x: 40, y: 120, source: { sourceId: null, folder: null, connectionId: '88888888-8888-8888-8888-888888888888' }, agent: null, save: null },
      { id: 'b2', kind: 'SOURCE', x: 40, y: 300, source: { sourceId: null, folder: 'old/' }, agent: null, save: null },
    ], lines: [] } };
    stubFlow(drawn);
    vi.stubGlobal('fetch', ((original) => async (path: string, init?: RequestInit) => (path === '/api/mcps' || path === '/api/storage/reading'
      ? new Response('{}', { status: 500 }) : original(path, init)))(globalThis.fetch as typeof fetch));
    render(<FlowPage flowId={FLOW_ID} />);

    await userEvent.click(await screen.findByRole('button', { name: 'Source: A connection read live' }));
    expect(screen.getByRole('dialog')).not.toHaveTextContent('no longer');
    await userEvent.click(screen.getByRole('button', { name: 'Source: old/' }));
    expect(screen.getByRole('dialog')).not.toHaveTextContent('can’t read');
    expect(screen.queryByText(/old\//, { selector: 'li' })).not.toBeInTheDocument();

    // A click elsewhere keeps the box.
    await userEvent.click(screen.getByRole('button', { name: 'Remove old/ from the flow' }));
    expect(screen.getByRole('alertdialog')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('heading', { level: 1 }));
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Source: old/' })).toBeInTheDocument();
  });

  it('says when the flow changed in another tab, and reloads it', async () => {
    stubFlow(EMPTY, () => ({ status: 409, body: { code: 'flow.changed', detail: 'changed' } }));
    render(<FlowPage flowId={FLOW_ID} />);
    await userEvent.click(await screen.findByRole('button', { name: /^Add/ }));
    await userEvent.click(within(screen.getByRole('dialog', { name: 'Add' })).getByRole('button', { name: /Requirements analyst/ }));
    expect(await screen.findByRole('button', { name: 'Reload' })).toBeInTheDocument();

    stubFlow();
    await userEvent.click(screen.getByRole('button', { name: 'Reload' }));
    expect(await screen.findByRole('button', { name: /^Add/ })).toBeEnabled();
  });
});
