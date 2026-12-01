import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { AgentSummary } from '../../domain/agents';
import type { FlowView } from '../../domain/flows';
import { stubApi } from '../../testing';
import { FlowPage } from './FlowPage';

const FLOW_ID = '33333333-3333-3333-3333-333333333333';
const ANALYST: AgentSummary = {
  id: '11111111-1111-1111-1111-111111111111', name: 'Requirements analyst', purpose: 'Finds requirements.',
  status: 'ACTIVE', publishedVersion: 2, draftPublished: true, model: null, skills: [], updatedAt: '2026-11-20T10:00:00Z',
};
const DRAFTY: AgentSummary = { ...ANALYST, id: '22222222-2222-2222-2222-222222222222', name: 'Not yet', publishedVersion: 0 };
const EMPTY: FlowView = {
  id: FLOW_ID, name: 'Client requirements', description: '', draft: { boxes: [], lines: [] }, revision: 1,
  problems: [{ code: 'start-missing', boxId: null }], createdAt: '2026-12-01T10:00:00Z', updatedAt: '2026-12-01T10:00:00Z',
};

function stubFlow(view: FlowView = EMPTY, save?: (body: Record<string, unknown>) => { status?: number; body: unknown }) {
  return stubApi({
    [`GET /api/flows/${FLOW_ID}`]: () => ({ body: view }),
    [`PUT /api/flows/${FLOW_ID}`]: (init) => {
      const body = JSON.parse(String(init?.body)) as Record<string, unknown>;
      return save ? save(body) : {
        body: { ...view, name: body.name, description: body.description, draft: body.draft, revision: Number(body.revision) + 1, problems: [] },
      };
    },
    [`DELETE /api/flows/${FLOW_ID}?revision=1`]: () => ({ status: 204, body: null }),
    'GET /api/agents': () => ({ body: [ANALYST, DRAFTY] }),
    'GET /api/sources': () => ({ body: [] }),
    'GET /api/storage': () => ({ body: { id: 's1' } }),
    'GET /api/storage/agents': () => ({
      body: { tools: [], folders: [
        { path: 'requirements/', writable: true, source: null, usedBy: [], tuga: false },
        { path: 'meetings/', writable: false, source: 'Plaud', usedBy: [], tuga: false },
      ] },
    }),
  });
}

describe('FlowPage', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('builds a flow from the blocks, connects the boxes and saves the drawing on its own', async () => {
    const calls = stubFlow();
    const { container } = render(<FlowPage flowId={FLOW_ID} />);

    expect(await screen.findByRole('heading', { name: 'Client requirements', level: 1 })).toBeInTheDocument();
    expect(screen.getByText('1 thing to fix')).toBeInTheDocument();
    const blocks = screen.getByRole('complementary', { name: 'Blocks' });
    expect(within(blocks).queryByRole('button', { name: /Not yet/ })).not.toBeInTheDocument();
    expect(within(blocks).getByText('1 agent isn’t published yet.')).toBeInTheDocument();

    await userEvent.click(within(blocks).getByRole('button', { name: /I press Run/ }));
    expect(await screen.findByText('I press Run added.')).toBeInTheDocument();
    await userEvent.click(within(blocks).getByRole('button', { name: /Requirements analyst/ }));
    await userEvent.click(within(blocks).getByRole('button', { name: /Save to a folder/ }));

    // The save box is picked: it takes a folder agents may write to, never a source's.
    const panel = screen.getByRole('complementary', { name: 'Settings' });
    const folder = within(panel).getByLabelText('Folder');
    expect(within(folder).queryByRole('option', { name: 'meetings/' })).not.toBeInTheDocument();
    await userEvent.selectOptions(folder, 'requirements/');

    // Connect from the keyboard: pick the start, then connect it in its settings.
    await userEvent.click(screen.getByRole('button', { name: 'Start: I press Run' }));
    await userEvent.selectOptions(within(panel).getByLabelText('Connect to'), 'Save to requirements/');
    expect(await screen.findByText(/Put an agent between the start and Save to a folder/)).toBeInTheDocument();
    await userEvent.selectOptions(within(panel).getByLabelText('Connect to'), 'Requirements analyst');
    expect(await screen.findByText('I press Run now goes to Requirements analyst.')).toBeInTheDocument();
    await userEvent.click(within(panel).getByRole('button', { name: 'Requirements analyst' }));
    await userEvent.selectOptions(within(panel).getByLabelText('Connect to'), 'Save to requirements/');

    await waitFor(() => expect(screen.getByText('Nothing to fix')).toBeInTheDocument());
    await waitFor(() => expect(calls.some((call) => call.key === `PUT /api/flows/${FLOW_ID}`)).toBe(true));
    await waitFor(() => expect(screen.getByText('Draft saved')).toBeInTheDocument());
    const sent = JSON.parse(String(calls.filter((call) => call.key.startsWith('PUT')).at(-1)?.init?.body));
    expect(sent.revision).toBeGreaterThanOrEqual(1);
    expect(sent.draft.lines).toEqual([{ from: 'b1', to: 'b2' }, { from: 'b2', to: 'b3' }]);
    expect(sent.draft.boxes.map((box: { kind: string }) => box.kind)).toEqual(['START', 'AGENT', 'SAVE']);
    expect(sent.draft.boxes[1].agent).toEqual({ agentId: ANALYST.id, version: 2 });
    expect(sent.draft.boxes[2].save).toEqual({ folder: 'requirements/', fileName: '{date} {meeting}.md', ifTaken: 'KEEP_BOTH' });
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('sets a start on a schedule with an end date, and moves a box with the arrow keys', async () => {
    const calls = stubFlow();
    render(<FlowPage flowId={FLOW_ID} />);
    const blocks = await screen.findByRole('complementary', { name: 'Blocks' });
    await userEvent.click(within(blocks).getByRole('button', { name: /On a schedule/ }));
    const panel = screen.getByRole('complementary', { name: 'Settings' });
    await userEvent.selectOptions(within(panel).getByLabelText('Repeats'), 'DAILY');
    const until = within(panel).getByLabelText('Runs until');
    await userEvent.type(until, '2027-03-31');
    expect(screen.getByRole('button', { name: 'Start: On a schedule' })).toHaveTextContent('Every day at 09:00 · until 2027-03-31');

    const head = screen.getByRole('button', { name: 'Start: On a schedule' });
    head.focus();
    await userEvent.keyboard('{ArrowRight}{ArrowDown}');
    await waitFor(() => expect(calls.some((call) => call.key.startsWith('PUT'))).toBe(true));
    await waitFor(() => expect(screen.getByText('Draft saved')).toBeInTheDocument());
    const sent = JSON.parse(String(calls.filter((call) => call.key.startsWith('PUT')).at(-1)?.init?.body));
    expect(sent.draft.boxes[0]).toMatchObject({
      x: 60, y: 140, start: { on: 'SCHEDULE', schedule: { repeats: 'DAILY', at: '09:00' }, until: '2027-03-31' },
    });
  });

  it('leaves agent boxes to the API when the agents could not load, and says so', async () => {
    const withAgent: FlowView = { ...EMPTY, draft: { boxes: [
      { id: 'b1', kind: 'START', x: 40, y: 120, start: { on: 'BY_HAND', sourceId: null, folder: null, schedule: null, until: null }, agent: null, save: null },
      { id: 'b2', kind: 'AGENT', x: 300, y: 120, start: null, agent: { agentId: ANALYST.id, version: 2 }, save: null },
    ], lines: [{ from: 'b1', to: 'b2' }] } };
    stubFlow(withAgent);
    vi.stubGlobal('fetch', ((original) => async (path: string, init?: RequestInit) => (path === '/api/agents'
      ? new Response('{}', { status: 500 }) : original(path, init)))(globalThis.fetch as typeof fetch));
    render(<FlowPage flowId={FLOW_ID} />);

    expect(await screen.findByText(/We couldn’t load your agents/)).toBeInTheDocument();
    expect(screen.getByText('Nothing to fix')).toBeInTheDocument();
  });

  it('says when the flow changed in another tab, and deletes it after asking', async () => {
    stubFlow(EMPTY, () => ({ status: 409, body: { code: 'flow.changed', detail: 'changed' } }));
    render(<FlowPage flowId={FLOW_ID} />);
    const blocks = await screen.findByRole('complementary', { name: 'Blocks' });
    await userEvent.click(within(blocks).getByRole('button', { name: /I press Run/ }));
    expect(await screen.findByRole('button', { name: 'Reload' })).toBeInTheDocument();

    stubFlow();
    await userEvent.click(screen.getByRole('button', { name: 'Reload' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Delete flow' }));
    const dialog = screen.getByRole('dialog', { name: 'Delete Client requirements?' });
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete' }));
    await waitFor(() => expect(window.location.hash).toBe('#/flows'));
  });
});
