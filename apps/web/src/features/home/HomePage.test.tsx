import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import { PROVIDERS, stubApi } from '../../testing';
import { HomePage } from './HomePage';

const UPLOAD = { id: 's1', category: 'CAPTURE', provider: 'UPLOAD', name: 'Product specs', accountLabel: '', addedAt: '2026-11-17T10:00:00Z' };
const PLAUD = { id: 'p1', category: 'CAPTURE', provider: 'PLAUD', name: 'Team meetings', accountLabel: 'Acme Engineering', addedAt: '2026-11-18T10:00:00Z' };
const CONNECTION = {
  sourceId: 'p1', kind: 'TEAM', label: 'Acme Engineering', startFrom: 'LAST_30_DAYS', includeSummaries: true,
  status: 'ACTIVE', lastCheckedAt: new Date(Date.now() - 2 * 60_000).toISOString(),
};

function workspace(routes: Parameters<typeof stubApi>[0] = {}, connection: object = CONNECTION) {
  return stubApi({
    'GET /api/providers': () => ({ body: PROVIDERS }),
    'GET /api/sources': () => ({ body: [PLAUD, UPLOAD] }),
    'GET /api/recorders/plaud/connections': () => ({ body: [connection] }),
    'GET /api/sources/s1/documents': () => ({ body: [{}, {}, {}] }),
    'GET /api/sources/p1/documents': () => ({ body: [{}, {}] }),
    'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
    'GET /api/agents': () => ({ body: [] }),
    ...routes,
  });
}

const card = (name: string) => screen.getByRole('heading', { name }).closest('article')!;

describe('HomePage', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('shows each source as a card, oldest first, with its count and last check', async () => {
    workspace();
    render(<HomePage explore={null} />);

    await screen.findByRole('heading', { name: 'Team meetings' });
    const lane = screen.getByRole('heading', { level: 2, name: 'Sources' }).closest('section')!;
    const titles = within(lane).getAllByRole('heading', { level: 3 }).map((heading) => heading.textContent);
    expect(titles).toEqual(['Product specs', 'Team meetings']);
    expect(card('Product specs')).toHaveTextContent('3 documents');
    const plaud = card('Team meetings');
    expect(plaud).toHaveTextContent('Acme Engineering');
    expect(plaud).toHaveTextContent('2 meetings');
    expect(plaud).toHaveTextContent('Checked 2 min ago');
    expect(within(plaud).getByText('Live')).toHaveClass('pill', 'live');
    expect(within(plaud).getByRole('link', { name: 'Open Team meetings' })).toHaveAttribute('href', '#/sources/p1');
  });

  it('shows a paused Plaud Team and lets the person retry', async () => {
    workspace({ 'POST /api/sources/p1/sync': () => ({ body: { imported: 1, alreadyImported: 0, waitingForTranscript: 0 } }) },
      { ...CONNECTION, status: 'PAUSED' });
    render(<HomePage explore={null} />);
    await screen.findByRole('heading', { name: 'Team meetings' });
    const plaud = card('Team meetings');

    expect(plaud).toHaveClass('err');
    expect(within(plaud).getByText('Paused')).toBeInTheDocument();
    expect(plaud).toHaveTextContent('Plaud stopped accepting the key.');
    await userEvent.click(within(plaud).getByRole('button', { name: 'Retry' }));
    expect(await within(card('Team meetings')).findByText('1 new')).toBeInTheDocument();
  });

  it('shows a recorder whose Plaud connection never finished as not connected, without Sync', async () => {
    workspace({ 'GET /api/recorders/plaud/connections': () => ({ body: [] }) });
    render(<HomePage explore={null} />);
    await screen.findByRole('heading', { name: 'Team meetings' });
    const plaud = card('Team meetings');

    expect(within(plaud).getByText('Not connected')).toHaveClass('pill', 'soon');
    expect(plaud).toHaveTextContent('Add the meeting recorder again');
    expect(within(plaud).queryByRole('button', { name: 'Sync' })).not.toBeInTheDocument();
  });

  it('tells the person when a sync fails', async () => {
    workspace({ 'POST /api/sources/p1/sync': () => ({ status: 503, body: { code: 'plaud.unavailable' } }) });
    render(<HomePage explore={null} />);
    await screen.findByRole('heading', { name: 'Team meetings' });

    await userEvent.click(within(card('Team meetings')).getByRole('button', { name: 'Sync' }));

    expect(await within(card('Team meetings')).findByText('Plaud is not answering right now. Try again in a minute.')).toBeInTheDocument();
    expect(within(card('Team meetings')).getByText('Sync failed')).toHaveClass('pill', 'error');
  });

  it('invites the first connection when nothing is connected', async () => {
    workspace({ 'GET /api/sources': () => ({ body: [] }), 'GET /api/recorders/plaud/connections': () => ({ body: [] }) });
    const { container } = render(<HomePage explore={null} />);

    expect(await screen.findByText('Connect your first source')).toBeInTheDocument();
    expect(screen.getByRole('heading', { level: 1, name: 'Home' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { level: 2, name: 'Sources' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Add source' })).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('opens the Add source menu from the first-source card', async () => {
    workspace({ 'GET /api/sources': () => ({ body: [] }), 'GET /api/recorders/plaud/connections': () => ({ body: [] }) });
    render(<HomePage explore={null} />);

    await userEvent.click(await screen.findByRole('button', { name: /Connect your first source/ }));

    expect(screen.getByRole('button', { name: 'Add source' })).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByRole('button', { name: /Upload files/ })).toBeInTheDocument();
  });

  it('has no accessibility violations with sources', async () => {
    workspace();
    const { container } = render(<HomePage explore={null} />);
    await screen.findByRole('heading', { name: 'Team meetings' });

    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('shows the agents and where files are kept beside the sources', async () => {
    workspace({ 'GET /api/agents': () => ({ body: [
      { id: 'a1', name: 'Requirements drafter', purpose: 'Turns meetings into requirements.', status: 'ACTIVE',
        publishedVersion: 0, draftPublished: false, model: null, skills: [], updatedAt: '2026-11-29T10:00:00Z' },
      { id: 'a2', name: 'Old helper', purpose: '', status: 'ARCHIVED', publishedVersion: 1, draftPublished: true,
        model: null, skills: [], updatedAt: '2026-11-20T10:00:00Z' },
    ] }) });
    const { container } = render(<HomePage explore={null} />);

    const agents = (await screen.findByRole('heading', { level: 2, name: 'Agents' })).closest('section')!;
    expect(await within(agents).findByRole('link', { name: /Requirements drafter/ })).toHaveAttribute('href', '#/agents/a1');
    expect(within(agents).queryByText('Old helper')).not.toBeInTheDocument();
    const storage = screen.getByRole('heading', { level: 2, name: 'Storage' }).closest('section')!;
    expect(storage).toHaveTextContent('Uploaded files and the text read from them, encrypted on the server ConXist runs on.');
    await screen.findByRole('heading', { name: 'Team meetings' });
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('shows the workspace’s own bucket as its storage once it connects Cloudflare R2', async () => {
    workspace({ 'GET /api/storage': () => ({ body: { name: 'Cloudflare R2', place: 'acme-conxist/uploads/' } }) });
    render(<HomePage explore={null} />);

    const storage = (await screen.findByRole('heading', { level: 2, name: 'Storage' })).closest('section')!;
    expect(await within(storage).findByRole('heading', { name: 'Cloudflare R2' })).toBeInTheDocument();
    expect(storage).toHaveTextContent('Uploaded files go to acme-conxist/uploads/.');
  });

  it('explains when the API cannot be reached and offers a retry', async () => {
    stubApi({});
    render(<HomePage explore={null} />);

    expect(await screen.findByRole('alert')).toHaveTextContent('We could not reach ConXist.');
    workspace({ 'GET /api/sources': () => ({ body: [] }), 'GET /api/recorders/plaud/connections': () => ({ body: [] }),
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }), 'GET /api/agents': () => ({ body: [] }) });
    await userEvent.click(screen.getByRole('button', { name: 'Retry' }));
    expect(await screen.findByText('Connect your first source')).toBeInTheDocument();
  });

  it('asks the person to sign in again when Plaud signed ConXist out of their account', async () => {
    workspace({
      'POST /api/recorders/plaud/sign-ins': () => ({ status: 201, body: { signInId: 'si-2', authorizationUrl: 'https://plaud.test/authorize' } }),
      'GET /api/recorders/plaud/sign-ins/si-2': () => ({ body: { id: 'si-2', status: 'SIGNED_IN', accountLabel: 'alex@acme.test' } }),
      'POST /api/sources/p1/plaud-account/sign-in': () => ({ body: { ...CONNECTION, kind: 'ACCOUNT', status: 'ACTIVE' } }),
      'POST /api/sources/p1/sync': () => ({ body: { imported: 0, alreadyImported: 0, waitingForTranscript: 0 } }),
    }, { ...CONNECTION, kind: 'ACCOUNT', label: 'alex@acme.test', status: 'PAUSED' });
    const popup = { opener: {}, location: { href: '' }, close: vi.fn() };
    vi.stubGlobal('open', vi.fn(() => popup));
    render(<HomePage explore={null} />);

    await screen.findByRole('heading', { name: 'Team meetings' });
    expect(card('Team meetings')).toHaveTextContent('Plaud signed ConXist out of this account.');
    expect(within(card('Team meetings')).queryByRole('button', { name: /Retry/ })).not.toBeInTheDocument();
    await userEvent.click(within(card('Team meetings')).getByRole('button', { name: /Sign in again/ }));
    expect(screen.getByRole('dialog')).toHaveTextContent('Plaud signed ConXist out of alex@acme.test.');
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Sign in' }));

    expect(await screen.findByText(/Signed in again/, {}, { timeout: 4000 })).toBeInTheDocument();
    expect(popup.location.href).toBe('https://plaud.test/authorize');
  });
});
