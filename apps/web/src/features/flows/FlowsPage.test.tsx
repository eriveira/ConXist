import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { FlowSummary } from '../../domain/flows';
import { I18nProvider } from '../../i18n/i18n';
import { stubApi } from '../../testing';
import { FlowsPage } from './FlowsPage';

const FLOW: FlowSummary = {
  id: '33333333-3333-3333-3333-333333333333', name: 'Client requirements', description: 'From each client meeting.',
  start: 'MEETING_KEPT', agents: 2, problems: 1, revision: 4, updatedAt: '2026-12-01T10:00:00Z',
};

describe('FlowsPage', () => {
  beforeEach(() => { window.location.hash = '#/flows'; });
  afterEach(() => vi.unstubAllGlobals());

  it('lists the flows with how each starts and what is left to fix', async () => {
    stubApi({ 'GET /api/flows': () => ({ body: [FLOW, { ...FLOW, id: '44444444-4444-4444-4444-444444444444', name: 'Weekly digest', start: null, agents: 1, problems: 0 }] }) });
    const { container } = render(<FlowsPage />);

    const card = await screen.findByRole('link', { name: /Client requirements/ });
    expect(card).toHaveAttribute('href', `#/flows/${FLOW.id}`);
    expect(card).toHaveTextContent('1 to fix');
    expect(card).toHaveTextContent('Starts when a meeting is kept · 2 agents');
    expect(screen.getByRole('link', { name: /Weekly digest/ })).toHaveTextContent('Nothing to fix');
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
});
