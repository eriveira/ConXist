import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { McpServer } from '../../domain/mcps';
import { byDay, minutes, timestamp } from '../../domain/plaud';
import { stubApi } from '../../testing';
import { SourcesPage } from './SourcesPage';
import { SourceExplorer } from './SourceExplorer';

const ID = '77777777-7777-7777-7777-777777777777';
const OTHER = '88888888-8888-8888-8888-888888888888';
const PLAUD: McpServer = {
  id: ID, name: 'Plaud', address: 'https://mcp.plaud.ai/mcp', auth: 'OAUTH', icon: null, logo: null, status: 'WORKS',
  tools: [{ name: 'list_files', title: '', description: '', readOnly: true, allowed: true, usedBy: [] }],
  addedAt: '2026-11-28T10:00:00Z', checkedAt: '2026-11-28T10:00:00Z', view: 'plaud',
  roles: ['SOURCE'], playable: ['SOURCE', 'TOOL'],
};
const today = new Date();
today.setHours(10, 30, 0, 0);
const MEETINGS = [
  { id: 'f1', title: 'Northwind discovery call', recordedAt: today.toISOString(), durationMillis: 31 * 60_000 },
  { id: 'f2', title: 'Billing sync', recordedAt: '2026-01-05T16:00:00Z', durationMillis: null },
];
const path = `/api/mcps/${ID}/plaud/meetings`;

describe('A source’s view beside Sources', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('lists Plaud meetings by day, and opens one with its summary and transcript as plain text', async () => {
    stubApi({
      [`GET /api/mcps/${ID}`]: () => ({ body: PLAUD }),
      [`GET ${path}?page=1`]: () => ({ body: { meetings: MEETINGS, more: true } }),
      [`GET ${path}?page=2`]: () => ({ body: { meetings: [{ id: 'f3', title: 'Weekly ops', recordedAt: null, durationMillis: 60_000 }], more: false } }),
      [`GET ${path}/f1/notes`]: () => ({ body: [{ title: 'Summary', text: '<b>Key points</b>\n- Keep speaker names.' }] }),
      [`GET ${path}/f1/transcript`]: () => ({ body: { ready: true, next: 'c2', lines: [
        { speaker: 'Dana', startMillis: 2_000, text: 'We want imports to keep speaker names.' },
        { speaker: 'Luis', startMillis: 19_000, text: 'Send the price list to dana@northwind.example.' },
      ] } }),
      [`GET ${path}/f1/transcript?cursor=c2`]: () => ({ body: { ready: true, next: null, lines: [
        { speaker: '', startMillis: 3_725_000, text: 'Thanks, everyone.' },
      ] } }),
      [`GET ${path}/f2/notes`]: () => ({ body: [] }),
      [`GET ${path}/f2/transcript`]: () => ({ body: { ready: false, next: null, lines: [] } }),
    });
    const { container } = render(<SourceExplorer serverId={ID} />);

    expect(await screen.findByRole('heading', { name: 'Plaud', level: 2 })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Close' })).toHaveAttribute('href', '#/sources');
    expect(await screen.findByRole('heading', { name: 'Today', level: 3 })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Northwind discovery call/ })).toHaveTextContent('31 min');
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(screen.getByRole('button', { name: 'Show older meetings' }));
    expect(await screen.findByRole('heading', { name: 'No date', level: 3 })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Show older meetings' })).not.toBeInTheDocument();

    await userEvent.type(screen.getByLabelText('Filter meetings'), 'billing');
    expect(screen.queryByRole('button', { name: /Northwind/ })).not.toBeInTheDocument();
    await userEvent.clear(screen.getByLabelText('Filter meetings'));

    // The newest meeting is open beside the list.
    const panel = screen.getByRole('article', { name: 'Northwind discovery call' });
    expect(screen.getByRole('button', { name: /Northwind discovery call/ })).toHaveAttribute('aria-current', 'true');
    expect(await within(panel).findByText(/Keep speaker names/)).toBeInTheDocument();
    // Plaud's text is shown as written, never as markup.
    expect(within(panel).getByText(/<b>Key points<\/b>/)).toBeInTheDocument();
    expect(panel.querySelector('b')).toBeNull();
    expect(await within(panel).findByText(/Dana, Luis/)).toBeInTheDocument();

    await userEvent.click(within(panel).getByRole('tab', { name: 'Transcript' }));
    expect(await within(panel).findByText('Send the price list to dana@northwind.example.')).toBeInTheDocument();
    expect(within(panel).queryByRole('link', { name: /dana@/ })).not.toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(within(panel).getByRole('button', { name: 'Show more of the transcript' }));
    expect(await within(panel).findByText('Thanks, everyone.')).toBeInTheDocument();
    expect(within(panel).getByText('1:02:05')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /Billing sync/ }));
    expect(await screen.findByRole('article', { name: 'Billing sync' })).toBeInTheDocument();
  });

  it('says what is missing when a tool is not allowed, still transcribing, or Plaud does not answer', async () => {
    let failing = true;
    stubApi({
      [`GET /api/mcps/${ID}`]: () => ({ body: PLAUD }),
      [`GET ${path}?page=1`]: () => (failing
        ? { status: 409, body: { code: 'plaud.unreachable' } }
        : { body: { meetings: MEETINGS.slice(0, 1), more: false } }),
      [`GET ${path}/f1/notes`]: () => ({ body: [] }),
      [`GET ${path}/f1/transcript`]: () => ({ status: 409, body: { code: 'plaud.tool-not-allowed' } }),
    });
    render(<SourceExplorer serverId={ID} />);

    expect(await screen.findByRole('alert')).toHaveTextContent('Plaud didn’t answer.');
    expect(screen.getAllByRole('link', { name: /Open in Settings/ }).length).toBeGreaterThan(0);
    failing = false;
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }));
    const panel = await screen.findByRole('article', { name: /Northwind/ });
    expect(await within(panel).findByText('Plaud has no summary for this meeting yet.')).toBeInTheDocument();
    await userEvent.click(within(panel).getByRole('tab', { name: 'Transcript' }));
    expect(await within(panel).findByRole('alert')).toHaveTextContent('Allow it in Settings › Connections.');
  });

  it('reads live only the connections that play Source, and a source without a view has no way in', async () => {
    stubApi({
      'GET /api/providers': () => ({ body: [] }),
      'GET /api/sources': () => ({ body: [] }),
      'GET /api/recorders/plaud/connections': () => ({ body: [] }),
      'GET /api/agents': () => ({ body: [] }),
      'GET /api/mcps': () => ({ body: [PLAUD,
        { ...PLAUD, id: OTHER, name: 'Internal docs', view: null },
        { ...PLAUD, id: '99999999-9999-9999-9999-999999999999', name: 'Only a tool', view: null, roles: ['TOOL'], playable: ['TOOL'] }] }),
    });
    render(<SourcesPage explore={null} />);

    const plaud = (await screen.findByRole('heading', { name: 'Plaud', level: 3 })).closest('article')!;
    expect(within(plaud).getByRole('link', { name: 'Open Plaud' })).toHaveAttribute('href', `#/sources/mcp/${ID}`);
    const other = screen.getByRole('heading', { name: 'Internal docs', level: 3 }).closest('article')!;
    expect(other).toHaveTextContent('Agents can use it. ConXist has no view for it.');
    expect(within(other).queryByRole('link')).not.toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Only a tool' })).not.toBeInTheDocument();
  });

  it('says so when the connection is not a source', async () => {
    stubApi({ [`GET /api/mcps/${ID}`]: () => ({ body: { ...PLAUD, roles: ['TOOL'] } }) });
    render(<SourceExplorer serverId={ID} />);

    expect(await screen.findByText(/It isn’t a source/)).toBeInTheDocument();
    expect(screen.queryByLabelText('Filter meetings')).not.toBeInTheDocument();
  });
});

describe('Plaud meetings', () => {
  it('groups by day in order, with undated ones apart', () => {
    const now = new Date(2026, 10, 28, 20, 0);
    const days = byDay([
      { id: 'a', title: '', recordedAt: new Date(2026, 10, 28, 9).toISOString(), durationMillis: null },
      { id: 'b', title: '', recordedAt: new Date(2026, 10, 27, 9).toISOString(), durationMillis: null },
      { id: 'c', title: '', recordedAt: new Date(2026, 10, 20, 9).toISOString(), durationMillis: null },
      { id: 'd', title: '', recordedAt: null, durationMillis: null },
    ], now);
    expect(days.map((day) => day.group)).toEqual(['today', 'yesterday', 'date', 'undated']);
    expect(timestamp(65_000)).toBe('1:05');
    expect(minutes(1)).toBe(1);
    expect(minutes(null)).toBeNull();
  });
});
