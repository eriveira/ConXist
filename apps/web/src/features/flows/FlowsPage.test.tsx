import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { FlowSummary, FlowView } from '../../domain/flows';
import { I18nProvider } from '../../i18n/i18n';
import { stubApi } from '../../testing';
import { FlowsPage } from './FlowsPage';

const FLOW: FlowSummary = {
  id: '33333333-3333-3333-3333-333333333333', name: 'Client requirements', description: 'From each client meeting.',
  runs: 'NEW_ITEMS', sources: 1, agents: 2, problems: 1, liveVersion: 2, changed: true, revision: 4, updatedAt: '2026-12-01T10:00:00Z',
};
const COPY_ID = '55555555-5555-5555-5555-555555555555';
const VIEW: FlowView = {
  id: FLOW.id, name: FLOW.name, description: FLOW.description, revision: 4, problems: [], liveVersion: 0, live: null,
  changed: false, createdAt: '', updatedAt: '',
  draft: {
    runs: { on: 'SCHEDULE', schedule: { repeats: 'DAILY', at: '08:00:00' }, until: null },
    boxes: [{ id: 'b1', kind: 'SOURCE', x: 40, y: 120, source: { sourceId: null, folder: 'inbox/' }, agent: null, save: null }],
    lines: [],
  },
};

describe('FlowsPage', () => {
  beforeEach(() => { window.location.hash = '#/flows'; });
  afterEach(() => vi.unstubAllGlobals());

  it('lists the flows with when each runs, what it holds and which needs attention', async () => {
    stubApi({ 'GET /api/flows': () => ({ body: [FLOW, { ...FLOW, id: '44444444-4444-4444-4444-444444444444', name: 'Weekly digest', runs: 'SCHEDULE', sources: 0, agents: 1, problems: 0 }] }) });
    const { container } = render(<FlowsPage />);

    const card = await screen.findByRole('link', { name: /Client requirements/ });
    expect(card).toHaveAttribute('href', `#/flows/${FLOW.id}`);
    expect(card).toHaveTextContent('Needs attention');
    expect(card).not.toHaveTextContent(/to fix/);
    expect(card).toHaveTextContent('Each new meeting or file · 1 source · 2 agents');
    expect(screen.getByRole('link', { name: /Weekly digest/ })).not.toHaveTextContent(/attention|to fix/);
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('names a new flow and opens its canvas', async () => {
    const calls = stubApi({
      'GET /api/flows': () => ({ body: [] }),
      'POST /api/flows': () => ({ status: 201, body: { id: FLOW.id } }),
    });
    render(<I18nProvider language="es"><FlowsPage /></I18nProvider>);

    await userEvent.click(await screen.findByRole('button', { name: /Aún no hay flujos/ }));
    const dialog = screen.getByRole('dialog', { name: 'Nuevo flujo' });
    await userEvent.type(within(dialog).getByLabelText('Nombre'), ' Requisitos ');
    expect(await accessibilityViolations(dialog)).toEqual([]);
    await userEvent.click(within(dialog).getByRole('button', { name: 'Crear flujo' }));

    const sent = calls.find((call) => call.key === 'POST /api/flows');
    expect(JSON.parse(String(sent?.init?.body))).toEqual({ name: 'Requisitos', description: '' });
    expect(window.location.hash).toBe(`#/flows/${FLOW.id}`);
  });

  it('renames a flow from its menu, keeping its canvas', async () => {
    const calls = stubApi({
      'GET /api/flows': () => ({ body: [FLOW] }),
      [`GET /api/flows/${FLOW.id}`]: () => ({ body: VIEW }),
      [`PUT /api/flows/${FLOW.id}`]: () => ({ body: VIEW }),
    });
    const { container } = render(<FlowsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'More for Client requirements' }));
    const menu = screen.getByRole('menu', { name: 'More for Client requirements' });
    expect(within(menu).getAllByRole('menuitem').map((item) => item.textContent)).toEqual(['Open', 'Rename…', 'Duplicate', 'Delete flow…']);
    expect(within(menu).getByRole('menuitem', { name: 'Open' })).toHaveFocus();
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.keyboard('{ArrowDown}{Enter}');

    const dialog = screen.getByRole('dialog', { name: 'Rename Client requirements' });
    const name = within(dialog).getByLabelText('Name');
    await userEvent.clear(name);
    await userEvent.type(name, 'Requirements');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }));

    expect(await screen.findByText('Saved as Requirements.')).toBeInTheDocument();
    const sent = JSON.parse(String(calls.find((call) => call.key.startsWith('PUT'))?.init?.body));
    expect(sent).toMatchObject({ revision: 4, name: 'Requirements', description: FLOW.description, draft: { runs: { on: 'SCHEDULE', schedule: { at: '08:00' } } } });
    expect(sent.draft.boxes).toEqual(VIEW.draft.boxes);
  });

  it('duplicates a flow under a free name, and deletes one after asking', async () => {
    let posts = 0;
    const calls = stubApi({
      'GET /api/flows': () => ({ body: [FLOW] }),
      [`GET /api/flows/${FLOW.id}`]: () => ({ body: VIEW }),
      'POST /api/flows': () => (++posts === 1 ? { status: 409, body: { code: 'flow.name-taken', detail: 'taken' } }
        : { status: 201, body: { ...VIEW, id: COPY_ID, name: 'Copy of Client requirements (2)', revision: 1 } }),
      [`PUT /api/flows/${COPY_ID}`]: () => ({ body: VIEW }),
      [`DELETE /api/flows/${FLOW.id}?revision=4`]: () => ({ status: 204, body: null }),
    });
    render(<FlowsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'More for Client requirements' }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Duplicate' }));
    expect(await screen.findByText('Copy of Client requirements (2) created.')).toBeInTheDocument();
    const named = calls.filter((call) => call.key === 'POST /api/flows').map((call) => JSON.parse(String(call.init?.body)).name);
    expect(named).toEqual(['Copy of Client requirements', 'Copy of Client requirements (2)']);
    const copied = JSON.parse(String(calls.find((call) => call.key === `PUT /api/flows/${COPY_ID}`)?.init?.body));
    expect(copied).toMatchObject({ revision: 1, name: 'Copy of Client requirements (2)', draft: { boxes: VIEW.draft.boxes } });

    await userEvent.click(screen.getByRole('button', { name: 'More for Client requirements' }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Delete flow…' }));
    const dialog = screen.getByRole('dialog', { name: 'Delete Client requirements?' });
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete' }));
    await waitFor(() => expect(calls.some((call) => call.key.startsWith('DELETE'))).toBe(true));
    expect(await screen.findByText('Client requirements deleted.')).toBeInTheDocument();
  });

  it('removes an empty copy when its drawing could not be saved', async () => {
    const calls = stubApi({
      'GET /api/flows': () => ({ body: [FLOW] }),
      [`GET /api/flows/${FLOW.id}`]: () => ({ body: VIEW }),
      'POST /api/flows': () => ({ status: 201, body: { ...VIEW, id: COPY_ID, name: 'Copy of Client requirements', revision: 1 } }),
      [`PUT /api/flows/${COPY_ID}`]: () => ({ status: 422, body: { code: 'flow.too-many-boxes', detail: 'too many' } }),
      [`DELETE /api/flows/${COPY_ID}?revision=1`]: () => ({ status: 204, body: null }),
    });
    render(<FlowsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'More for Client requirements' }));
    await userEvent.click(screen.getByRole('menuitem', { name: 'Duplicate' }));
    expect(await screen.findByText('A flow holds up to 60 boxes.')).toBeInTheDocument();
    expect(calls.some((call) => call.key === `DELETE /api/flows/${COPY_ID}?revision=1`)).toBe(true);
  });
});
