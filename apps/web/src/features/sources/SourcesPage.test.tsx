import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import { PROVIDERS, stubApi } from '../../testing';
import { SourcesPage } from './SourcesPage';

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

describe('SourcesPage', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('shows each kept source as a card, with its count and last check, and no upload sources', async () => {
    workspace();
    render(<SourcesPage explore={null} />);

    await screen.findByRole('heading', { name: 'Team meetings' });
    const lane = screen.getByRole('heading', { level: 2, name: 'Kept in ConXist' }).closest('section')!;
    const titles = within(lane).getAllByRole('heading', { level: 3 }).map((heading) => heading.textContent);
    expect(titles).toEqual(['Team meetings']);
    const plaud = card('Team meetings');
    expect(plaud).toHaveTextContent('Acme Engineering');
    expect(plaud).toHaveTextContent('2 meetings');
    expect(plaud).toHaveTextContent('Checked 2 min ago');
    expect(within(plaud).getByText('Live')).toHaveClass('pill', 'live');
    expect(within(plaud).getByRole('link', { name: 'Open Team meetings' })).toHaveAttribute('href', '#/sources/p1');
  });

  it('shows the workspace’s storage in its own group once connected, and opens its view beside the lanes', async () => {
    const r2 = { id: 'c1', kind: 'R2', name: 'Cloudflare R2', accountId: 'a'.repeat(32), bucket: 'acme-files', folder: 'conxist/',
      place: 'acme-files/conxist/', accessKeyEnding: 'k', keyEnding: '9f2c', addedAt: '2026-11-29T10:00:00Z', checkedAt: '2026-11-29T10:00:00Z' };
    workspace({
      'GET /api/storage': () => ({ body: r2 }),
      'GET /api/storage/files?path=': () => ({ body: { path: '', place: r2.place, source: null, writable: true, next: null, folders: [], files: [] } }),
    });
    const { container } = render(<SourcesPage explore={null} storage />);

    const lane = (await screen.findByRole('heading', { level: 2, name: 'In your storage' })).closest('section')!;
    expect(within(lane).getByText('acme-files/conxist/')).toBeInTheDocument();
    expect(within(lane).getByRole('link', { name: 'Open Cloudflare R2' })).toHaveAttribute('href', '#/sources/storage');
    expect(await screen.findByText('This folder is empty.')).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('drops the uploaded files cards and the Upload choice once storage is connected', async () => {
    const r2 = { id: 'c1', kind: 'R2', name: 'Cloudflare R2', accountId: 'a'.repeat(32), bucket: 'acme-files', folder: 'conxist/',
      place: 'acme-files/conxist/', accessKeyEnding: 'k', keyEnding: '9f2c', addedAt: '2026-11-29T10:00:00Z', checkedAt: '2026-11-29T10:00:00Z' };
    workspace({ 'GET /api/storage': () => ({ body: r2 }) });
    render(<SourcesPage explore={null} />);

    await screen.findByRole('heading', { name: 'Team meetings' });
    expect(screen.queryByRole('heading', { name: 'Product specs' })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Add source' }));
    expect(screen.queryByRole('button', { name: /Upload files/ })).not.toBeInTheDocument();
  });

  it('shows ConXist’s own storage when no bucket is connected, and opens its view to upload there', async () => {
    workspace({
      'GET /api/storage/files?path=': () => ({ body: { path: '', place: 'ConXist', source: null, writable: true, reading: false, next: null, folders: [], files: [] } }),
    });
    const { container } = render(<SourcesPage explore={null} storage />);

    const lane = (await screen.findByRole('heading', { level: 2, name: 'In your storage' })).closest('section')!;
    expect(within(lane).getByRole('heading', { name: 'ConXist storage' })).toBeInTheDocument();
    expect(within(lane).getByText('Encrypted, on ConXist')).toBeInTheDocument();
    expect(within(lane).getByRole('link', { name: 'Open ConXist storage' })).toHaveAttribute('href', '#/sources/storage');
    expect(screen.queryByRole('heading', { name: 'Product specs' })).not.toBeInTheDocument();
    expect(await screen.findByRole('link', { name: 'Connect a bucket' })).toHaveAttribute('href', '#/settings/mcps');
    expect(await screen.findByText('This folder is empty.')).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('shows a paused Plaud Team and lets the person retry', async () => {
    workspace({ 'POST /api/sources/p1/sync': () => ({ body: { imported: 1, alreadyImported: 0, waitingForTranscript: 0 } }) },
      { ...CONNECTION, status: 'PAUSED' });
    render(<SourcesPage explore={null} />);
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
    render(<SourcesPage explore={null} />);
    await screen.findByRole('heading', { name: 'Team meetings' });
    const plaud = card('Team meetings');

    expect(within(plaud).getByText('Not connected')).toHaveClass('pill', 'soon');
    expect(plaud).toHaveTextContent('Add the meeting recorder again');
    expect(within(plaud).queryByRole('button', { name: 'Sync' })).not.toBeInTheDocument();
  });

  it('tells the person when a sync fails', async () => {
    workspace({ 'POST /api/sources/p1/sync': () => ({ status: 503, body: { code: 'plaud.unavailable' } }) });
    render(<SourcesPage explore={null} />);
    await screen.findByRole('heading', { name: 'Team meetings' });

    await userEvent.click(within(card('Team meetings')).getByRole('button', { name: 'Sync' }));

    expect(await within(card('Team meetings')).findByText('Plaud is not answering right now. Try again in a minute.')).toBeInTheDocument();
    expect(within(card('Team meetings')).getByText('Sync failed')).toHaveClass('pill', 'error');
  });

  it('with nothing connected yet, offers the storage to upload and Plaud in Add, with no Upload there', async () => {
    workspace({ 'GET /api/sources': () => ({ body: [] }), 'GET /api/recorders/plaud/connections': () => ({ body: [] }) });
    const { container } = render(<SourcesPage explore={null} />);

    expect(await screen.findByRole('heading', { name: 'ConXist storage' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { level: 2, name: 'Kept in ConXist' })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Add source' }));
    expect(screen.queryByRole('button', { name: /Upload files/ })).not.toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('has no accessibility violations with sources', async () => {
    workspace();
    const { container } = render(<SourcesPage explore={null} />);
    await screen.findByRole('heading', { name: 'Team meetings' });

    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('reads live the connections that play Source, apart from what is kept, and links to Connections when there are none', async () => {
    workspace();
    render(<SourcesPage explore={null} />);

    const live = (await screen.findByRole('heading', { level: 2, name: 'Read live' })).closest('section')!;
    expect(await within(live).findByText('Connect Plaud to read your meetings here, live.')).toBeInTheDocument();
    expect(within(live).getByRole('link', { name: 'Add a connection' })).toHaveAttribute('href', '#/settings/mcps');
    expect(within(live).queryByText('Team meetings')).not.toBeInTheDocument();
  });

  it('lists the connections that play Repository in their own group, apart from what is read live', async () => {
    const server = { id: 'm1', name: 'atlassian-mcp-server', address: 'https://mcp.atlassian.com/v2/mcp', auth: 'OAUTH',
      icon: null, logo: null, status: 'WORKS', tools: [], addedAt: '', checkedAt: '', view: 'bitbucket',
      roles: ['REPOSITORY', 'TOOL'], playable: ['REPOSITORY', 'TOOL'] };
    workspace({ 'GET /api/mcps': () => ({ body: [server] }) });
    const { container } = render(<SourcesPage explore={null} />);

    const repositories = (await screen.findByRole('heading', { level: 2, name: 'Repositories' })).closest('section')!;
    expect(await within(repositories).findByRole('article', { name: 'atlassian-mcp-server' })).toBeInTheDocument();
    const live = screen.getByRole('heading', { level: 2, name: 'Read live' }).closest('section')!;
    expect(within(live).queryByRole('article', { name: 'atlassian-mcp-server' })).not.toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('explains when the API cannot be reached and offers a retry', async () => {
    stubApi({});
    render(<SourcesPage explore={null} />);

    expect(await screen.findByRole('alert')).toHaveTextContent('We could not reach ConXist.');
    workspace({ 'GET /api/sources': () => ({ body: [] }), 'GET /api/recorders/plaud/connections': () => ({ body: [] }),
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }), 'GET /api/agents': () => ({ body: [] }) });
    await userEvent.click(screen.getByRole('button', { name: 'Retry' }));
    expect(await screen.findByRole('heading', { name: 'ConXist storage' })).toBeInTheDocument();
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
    render(<SourcesPage explore={null} />);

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
