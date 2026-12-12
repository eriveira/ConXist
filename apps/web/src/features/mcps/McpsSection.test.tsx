import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { McpConnection, McpServer, McpTool } from '../../domain/mcps';
import { stubApi } from '../../testing';
import { SettingsPage } from '../settings/SettingsPage';

const WORKSPACE = { id: 'w1', name: 'Acme Product', description: '', sourceCount: 0, createdAt: '2026-11-18T12:00:00Z' };
const SERVER_ID = '66666666-6666-6666-6666-666666666666';
const ICON = 'data:image/png;base64,iVBORw0KGgo=';
const tool = (name: string, readOnly: boolean, allowed = false, users: string[] = []): McpTool => ({
  name, title: name, description: `About ${name}.`, readOnly, allowed,
  usedBy: users.map((agentName) => ({ agentId: agentName, agentName, archived: false })),
});
const TOOLS = [tool('search_docs', true), tool('get_doc', true), tool('create_doc', false)];
const ready = (overrides: Partial<McpConnection> = {}): McpConnection => ({
  id: 'c1', serverId: null, status: 'READY', signInUrl: null, auth: 'NONE', suggestedName: 'Acme Docs', icon: ICON,
  tools: TOOLS, error: null, takesTokens: true, ...overrides,
});
const SERVER: McpServer = {
  id: SERVER_ID, name: 'Acme Docs', address: 'https://mcp.acme.test/mcp', auth: 'OAUTH', icon: ICON, logo: null, status: 'WORKS',
  tools: [tool('search_docs', true, true, ['Researcher']), tool('get_doc', true, true), tool('create_doc', false)],
  addedAt: '2026-11-27T10:00:00Z', checkedAt: '2026-11-27T10:00:00Z', view: null,
  roles: ['TOOL'], playable: ['TOOL'],
};

function open(hash: string) {
  window.location.hash = hash;
  return render(<SettingsPage workspace={WORKSPACE} onSaved={vi.fn()} canDelete onDeleted={vi.fn()} />);
}

const bodyOf = (calls: ReturnType<typeof stubApi>, key: string) =>
  JSON.parse(String(calls.filter((call) => call.key === key).at(-1)?.init?.body)) as Record<string, unknown>;

describe('Settings › Connections', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    window.location.hash = '';
  });

  it('shows each connection in the groups of its roles, and an API under Integrations', async () => {
    const plaud: McpServer = { ...SERVER, id: '77777777-7777-7777-7777-777777777777', name: 'Plaud', view: 'plaud',
      roles: ['SOURCE', 'TOOL'], playable: ['SOURCE', 'TOOL'] };
    stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [SERVER, plaud] }),
      'GET /api/integrations': () => ({ body: [{ id: 'i1', name: 'Northwind CRM', address: 'https://api.northwind.test/v1',
        auth: { kind: 'NONE' }, icon: null, logo: null, status: 'WORKS', tools: [], addedAt: '', checkedAt: '' }] }),
    });
    const { container } = open('#/settings/mcps');

    const column = async (name: string) => (await screen.findByRole('heading', { level: 3, name })).closest('section')!;
    const sources = await column('Sources');
    expect(within(sources).getByRole('link', { name: 'Manage Plaud' })).toBeInTheDocument();
    expect(within(sources).queryByRole('link', { name: 'Manage Acme Docs' })).not.toBeInTheDocument();
    const tools = await column('Tools');
    expect(within(tools).getByRole('link', { name: 'Manage Plaud' })).toBeInTheDocument();
    expect(within(tools).getByRole('link', { name: 'Manage Acme Docs' })).toBeInTheDocument();
    expect(within(tools).queryByRole('link', { name: 'Manage Northwind CRM' })).not.toBeInTheDocument();
    const integrations = await column('Integrations');
    expect(within(integrations).getByRole('link', { name: 'Manage Northwind CRM' })).toHaveAttribute('href', '#/settings/integrations/i1');
    expect(within(integrations).queryByRole('button', { name: 'Roles of Northwind CRM' })).not.toBeInTheDocument();
    expect(await column('Repositories')).toHaveTextContent('No repositories yet. Add GitHub or Bitbucket.');
    expect(await column('Storage')).toHaveTextContent('No storage connected. Uploaded files are kept in ConXist, encrypted.');
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('gives and takes roles with the Roles button, and keeps at least one', async () => {
    const plaud: McpServer = { ...SERVER, id: '77777777-7777-7777-7777-777777777777', name: 'Plaud', view: 'plaud',
      tools: [tool('list_files', true, true)], roles: ['SOURCE'], playable: ['SOURCE', 'TOOL'] };
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [plaud] }),
      [`PUT /api/mcps/${plaud.id}/roles`]: (init) => ({ body: { ...plaud, ...(JSON.parse(String(init?.body)) as object) } }),
    });
    const { container } = open('#/settings/mcps');

    await userEvent.click(await screen.findByRole('button', { name: 'Roles of Plaud' }));
    const menu = screen.getByRole('group', { name: 'Roles of Plaud' });
    expect(within(menu).getByRole('checkbox', { name: /Source/ })).toBeChecked();
    expect(within(menu).getByRole('checkbox', { name: /Storage/ })).toBeDisabled();
    expect(menu).toHaveTextContent('Can’t store files');
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(within(menu).getByRole('checkbox', { name: /Tool/ }));
    expect(await screen.findByText('Plaud plays Source, Tool now.')).toBeInTheDocument();
    expect(bodyOf(calls, `PUT /api/mcps/${plaud.id}/roles`)).toEqual({ roles: ['SOURCE', 'TOOL'] });
    const tools = screen.getByRole('heading', { level: 3, name: 'Tools' }).closest('section')!;
    expect(within(tools).getByRole('link', { name: 'Manage Plaud' })).toBeInTheDocument();
  });

  it('asks first before a source becomes a tool while tools that change things are ticked', async () => {
    const plaud: McpServer = { ...SERVER, id: '77777777-7777-7777-7777-777777777777', name: 'Plaud', view: 'plaud',
      tools: [tool('list_files', true, true), tool('delete_file', false, true)], roles: ['SOURCE'], playable: ['SOURCE', 'TOOL'] };
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [plaud] }),
      [`PUT /api/mcps/${plaud.id}/roles`]: (init) => ({ body: { ...plaud, ...(JSON.parse(String(init?.body)) as object) } }),
    });
    const { container } = open('#/settings/mcps');

    await userEvent.click(await screen.findByRole('button', { name: 'Roles of Plaud' }));
    await userEvent.click(within(screen.getByRole('group', { name: 'Roles of Plaud' })).getByRole('checkbox', { name: /Tool/ }));
    const ask = screen.getByRole('alertdialog', { name: 'Let agents use Plaud’s tools that change things?' });
    expect(ask).toHaveTextContent('delete_file');
    expect(calls.some((call) => call.key === `PUT /api/mcps/${plaud.id}/roles`)).toBe(false);
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(within(ask).getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Roles of Plaud' }));
    await userEvent.click(within(screen.getByRole('group', { name: 'Roles of Plaud' })).getByRole('checkbox', { name: /Tool/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Make it a tool' }));
    expect(await screen.findByText('Plaud plays Source, Tool now.')).toBeInTheDocument();
    expect(bodyOf(calls, `PUT /api/mcps/${plaud.id}/roles`)).toEqual({ roles: ['SOURCE', 'TOOL'] });
  });

  it('refuses to take a role off the last one, and says so when agents use its tools', async () => {
    const plaud: McpServer = { ...SERVER, id: '77777777-7777-7777-7777-777777777777', name: 'Plaud', view: 'plaud',
      roles: ['SOURCE', 'TOOL'], playable: ['SOURCE', 'TOOL'] };
    stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [{ ...SERVER, name: 'Acme Docs' }, plaud] }),
      [`PUT /api/mcps/${plaud.id}/roles`]: () => ({ status: 409, body: { code: 'mcp.tool-role-in-use' } }),
    });
    open('#/settings/mcps');

    await userEvent.click(await screen.findByRole('button', { name: 'Roles of Acme Docs' }));
    await userEvent.click(within(screen.getByRole('group', { name: 'Roles of Acme Docs' })).getByRole('checkbox', { name: /Tool/ }));
    expect(screen.getByText('A connection keeps at least one role. Remove it instead.')).toBeInTheDocument();

    const tools = screen.getByRole('heading', { level: 3, name: 'Tools' }).closest('section')!;
    await userEvent.click(within(tools).getByRole('button', { name: 'Roles of Plaud' }));
    await userEvent.click(within(screen.getByRole('group', { name: 'Roles of Plaud' })).getByRole('checkbox', { name: /Tool/ }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Agents use this connection’s tools.');
  });

  it('moves a row into another role by dragging it up or down, and a role it can’t play takes no drop', async () => {
    const plaud: McpServer = { ...SERVER, id: '77777777-7777-7777-7777-777777777777', name: 'Plaud', view: 'plaud',
      roles: ['SOURCE'], playable: ['SOURCE', 'TOOL'] };
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [plaud] }),
      [`PUT /api/mcps/${plaud.id}/roles`]: (init) => ({ body: { ...plaud, ...(JSON.parse(String(init?.body)) as object) } }),
    });
    open('#/settings/mcps');
    const card = (await screen.findByRole('link', { name: 'Manage Plaud' })).closest('li')!;
    const column = (name: string) => screen.getByRole('heading', { level: 3, name }).closest('section')!;
    // jsdom has no PointerEvent and lays nothing out: pointer events are mouse events, and the pointer is "over"
    // whichever group the test points at.
    if (!('PointerEvent' in window)) vi.stubGlobal('PointerEvent', class extends MouseEvent {});
    let under: Element = column('Sources');
    document.elementFromPoint = () => under;
    const drag = (to: string) => {
      fireEvent.pointerDown(card, { button: 0, clientX: 10, clientY: 10 });
      under = column(to);
      fireEvent.pointerMove(window, { clientX: 10, clientY: 200 });
    };

    drag('Storage');
    expect(column('Storage')).toHaveClass('no');
    expect(column('Storage')).toHaveTextContent('Can’t store files');
    expect(column('Storage')).not.toHaveClass('over');
    fireEvent.pointerUp(window, { clientX: 10, clientY: 200 });
    expect(calls.some((call) => call.key.startsWith('PUT'))).toBe(false);

    drag('Tools');
    expect(column('Tools')).toHaveClass('over');
    fireEvent.pointerUp(window, { clientX: 10, clientY: 200 });
    expect(await screen.findByText('Plaud plays Tool now.')).toBeInTheDocument();
    expect(bodyOf(calls, `PUT /api/mcps/${plaud.id}/roles`)).toEqual({ roles: ['TOOL'] });
  });

  it('moves a row to another role from the keyboard, as a drag does', async () => {
    const plaud: McpServer = { ...SERVER, id: '77777777-7777-7777-7777-777777777777', name: 'Plaud', view: 'plaud',
      roles: ['SOURCE'], playable: ['SOURCE', 'TOOL'] };
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [plaud] }),
      [`PUT /api/mcps/${plaud.id}/roles`]: (init) => ({ body: { ...plaud, ...(JSON.parse(String(init?.body)) as object) } }),
    });
    open('#/settings/mcps');
    await userEvent.click(await screen.findByRole('button', { name: 'Roles of Plaud' }));
    expect(screen.queryByRole('button', { name: 'Move to Storage' })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Move to Tool' }));

    expect(await screen.findByText('Plaud plays Tool now.')).toBeInTheDocument();
    expect(bodyOf(calls, `PUT /api/mcps/${plaud.id}/roles`)).toEqual({ roles: ['TOOL'] });
  });

  it('adds a public server with its read tools ticked, and asks first before a tool that changes things', async () => {
    const calls = stubApi({
      'GET /api/mcps/supported': () => ({ body: { servers: [], ownServers: true } }),
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
      'POST /api/mcps/connections': () => ({ body: ready() }),
      'POST /api/mcps': (init) => ({ status: 201, body: {
        ...SERVER, auth: 'NONE', tools: TOOLS.map((each) => ({ ...each, allowed: (JSON.parse(String(init?.body)) as { allowedTools: string[] }).allowedTools.includes(each.name) })),
      } }),
    });
    const { container } = open('#/settings/mcps');

    expect(await screen.findByRole('heading', { name: 'No connections yet' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Add' }));
    const dialog = screen.getByRole('dialog', { name: 'Add an MCP' });
    await userEvent.click(await within(dialog).findByRole('button', { name: /Your own server/ }));
    await userEvent.type(within(dialog).getByLabelText('Server address'), 'https://mcp.acme.test/mcp');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Next' }));

    expect(await within(dialog).findByRole('heading', { name: 'Acme Docs offers 3 tools' })).toBeInTheDocument();
    expect(bodyOf(calls, 'POST /api/mcps/connections')).toEqual({ address: 'https://mcp.acme.test/mcp' });
    expect(within(dialog).getByRole('checkbox', { name: 'Allow search_docs' })).toBeChecked();
    expect(within(dialog).getByRole('checkbox', { name: 'Allow get_doc' })).toBeChecked();
    expect(within(dialog).getByRole('checkbox', { name: 'Allow create_doc' })).not.toBeChecked();
    expect(within(dialog).getByText('2 of 3 tools ticked')).toBeInTheDocument();
    expect(within(dialog).getByLabelText('Name in ConXist')).toHaveValue('Acme Docs');
    expect(await accessibilityViolations(container.ownerDocument.body)).toEqual([]);

    await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Allow create_doc' }));
    const ask = within(dialog).getByRole('group', { name: 'Let agents use create_doc?' });
    expect(ask).toHaveFocus();
    expect(ask).toHaveTextContent('ConXist can’t undo what this tool does.');
    expect(await accessibilityViolations(container.ownerDocument.body)).toEqual([]);
    await userEvent.keyboard('{Escape}');
    expect(screen.getByRole('dialog', { name: 'Add an MCP' })).toBeInTheDocument();
    expect(within(dialog).queryByRole('group', { name: 'Let agents use create_doc?' })).not.toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Allow create_doc' }));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Keep it off' }));
    expect(within(dialog).getByRole('checkbox', { name: 'Allow create_doc' })).not.toBeChecked();
    await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Allow create_doc' }));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Allow this tool' }));
    expect(within(dialog).getByRole('checkbox', { name: 'Allow create_doc' })).toBeChecked();
    expect(within(dialog).queryByRole('group', { name: 'Let agents use create_doc?' })).not.toBeInTheDocument();

    await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Allow get_doc' }));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add' }));

    expect(bodyOf(calls, 'POST /api/mcps')).toEqual({ connectionId: 'c1', name: 'Acme Docs', allowedTools: ['search_docs', 'create_doc'] });
    expect(await screen.findByText(/Added Acme Docs\./)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Use it in an agent' })).toHaveAttribute('href', '#/agents');
    expect(screen.getByText(/2 of 3 tools allowed/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Manage Acme Docs' })).toHaveAttribute('href', `#/settings/mcps/${SERVER_ID}`);
  });

  it('says what is wrong with an address, before and after asking the server', async () => {
    stubApi({
      'GET /api/mcps/supported': () => ({ body: { servers: [], ownServers: true } }),
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
      'POST /api/mcps/connections': () => ({ status: 422, body: { code: 'mcp.address-private', detail: 'private' } }),
    });
    open('#/settings/mcps');
    await userEvent.click(await screen.findByRole('button', { name: 'Add' }));
    const dialog = screen.getByRole('dialog', { name: 'Add an MCP' });
    await userEvent.click(await within(dialog).findByRole('button', { name: /Your own server/ }));

    await userEvent.click(within(dialog).getByRole('button', { name: 'Next' }));
    expect(within(dialog).getByRole('alert')).toHaveTextContent('Type the server’s address.');
    await userEvent.type(within(dialog).getByLabelText('Server address'), 'mcp.acme.test');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Next' }));
    expect(within(dialog).getByRole('alert')).toHaveTextContent('It starts with https://');
    await userEvent.clear(within(dialog).getByLabelText('Server address'));
    await userEvent.type(within(dialog).getByLabelText('Server address'), 'https://10.0.0.8/mcp');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Next' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('private network');
  });

  it('signs in on the server’s own page, or with a token when it asks for one', async () => {
    let polls = 0;
    const calls = stubApi({
      'GET /api/mcps/supported': () => ({ body: { servers: [], ownServers: true } }),
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
      'POST /api/mcps/connections': (init) => {
        const body = JSON.parse(String(init?.body)) as { token?: string };
        return { body: body.token ? ready({ id: 'c2', auth: 'TOKEN' })
          : ready({ status: 'SIGNING_IN', signInUrl: 'https://auth.acme.test/authorize?x=1', tools: [], suggestedName: null, icon: null }) };
      },
      'GET /api/mcps/connections/c1': () => ({ body: polls++ === 0 ? ready({ status: 'SIGNING_IN', tools: [] }) : ready({ auth: 'OAUTH' }) }),
    });
    const popup = vi.fn(() => ({ opener: window }) as unknown as Window);
    vi.stubGlobal('open', popup);
    open('#/settings/mcps');
    await userEvent.click(await screen.findByRole('button', { name: 'Add' }));
    const dialog = screen.getByRole('dialog', { name: 'Add an MCP' });
    await userEvent.click(await within(dialog).findByRole('button', { name: /Your own server/ }));
    await userEvent.type(within(dialog).getByLabelText('Server address'), 'https://mcp.acme.test/mcp');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Next' }));

    expect(await within(dialog).findByRole('heading', { name: 'Sign in to mcp.acme.test' })).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Use a token instead' }));
    expect(within(dialog).getByRole('heading', { name: 'mcp.acme.test needs a token' })).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Sign in instead' }));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Sign in' }));
    expect(popup).toHaveBeenCalledWith('https://auth.acme.test/authorize?x=1', 'mcp-sign-in', expect.stringContaining('popup'));
    expect(within(dialog).getByText(/Waiting for you to sign in/)).toBeInTheDocument();
    expect(await within(dialog).findByRole('heading', { name: 'Acme Docs offers 3 tools' }, { timeout: 5000 })).toBeInTheDocument();

    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }));
    await userEvent.click(screen.getByRole('button', { name: 'Add' }));
    const again = screen.getByRole('dialog', { name: 'Add an MCP' });
    await userEvent.click(await within(again).findByRole('button', { name: /Your own server/ }));
    await userEvent.type(within(again).getByLabelText('Server address'), 'https://mcp.acme.test/mcp');
    await userEvent.click(within(again).getByRole('button', { name: 'Next' }));
    await userEvent.click(await within(again).findByRole('button', { name: 'Use a token instead' }));
    await userEvent.type(within(again).getByLabelText('Token'), 'tok-123');
    await userEvent.click(within(again).getByRole('button', { name: 'Connect' }));
    expect(await within(again).findByRole('heading', { name: 'Acme Docs offers 3 tools' })).toBeInTheDocument();
    expect(bodyOf(calls, 'POST /api/mcps/connections')).toEqual({ address: 'https://mcp.acme.test/mcp', token: 'tok-123' });
  }, 15_000);

  it('never offers a token for a server that only signs in on its own page', async () => {
    stubApi({
      'GET /api/mcps/supported': () => ({ body: { servers: [], ownServers: true } }),
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
      'POST /api/mcps/connections': () => ({ body: ready({ status: 'SIGNING_IN', signInUrl: 'https://auth.acme.test/authorize',
        tools: [], suggestedName: null, icon: null, takesTokens: false }) }),
    });
    open('#/settings/mcps');
    await userEvent.click(await screen.findByRole('button', { name: 'Add' }));
    const dialog = screen.getByRole('dialog', { name: 'Add an MCP' });
    await userEvent.click(await within(dialog).findByRole('button', { name: /Your own server/ }));
    await userEvent.type(within(dialog).getByLabelText('Server address'), 'https://mcp.acme.test/mcp');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Next' }));

    expect(await within(dialog).findByRole('heading', { name: 'Sign in to mcp.acme.test' })).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: 'Sign in' })).toBeInTheDocument();
    expect(within(dialog).queryByRole('button', { name: 'Use a token instead' })).not.toBeInTheDocument();
  });

  it('goes back to the address, and offers to try again when a server has no tools', async () => {
    stubApi({
      'GET /api/mcps/supported': () => ({ body: { servers: [], ownServers: true } }),
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
      'POST /api/mcps/connections': () => ({ body: ready({ tools: [] }) }),
    });
    open('#/settings/mcps');
    await userEvent.click(await screen.findByRole('button', { name: 'Add' }));
    const dialog = screen.getByRole('dialog', { name: 'Add an MCP' });
    await userEvent.click(await within(dialog).findByRole('button', { name: /Your own server/ }));
    await userEvent.type(within(dialog).getByLabelText('Server address'), 'https://mcp.acme.test/mcp');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Next' }));

    expect(await within(dialog).findByText(/offers no tools agents can use yet/)).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: 'Retry' })).toBeEnabled();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Back' }));
    await userEvent.click(within(dialog).getByRole('button', { name: /Your own server/ }));
    expect(within(dialog).getByLabelText('Server address')).toHaveValue('https://mcp.acme.test/mcp');
  });

  it('a server’s page saves each tick, keeps a tool agents use, checks for new tools and refuses removal in use', async () => {
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [SERVER] }),
      [`GET /api/mcps/${SERVER_ID}`]: () => ({ body: SERVER }),
      [`PUT /api/mcps/${SERVER_ID}`]: () => ({ body: { ...SERVER, tools: [SERVER.tools[0], { ...SERVER.tools[1], allowed: false }, SERVER.tools[2]] } }),
      [`POST /api/mcps/${SERVER_ID}/check`]: () => ({ body: { works: true, error: null, newTools: ['list_spaces'], server: SERVER } }),
    });
    const { container } = open(`#/settings/mcps/${SERVER_ID}`);

    expect(await screen.findByRole('heading', { name: /Acme Docs/, level: 2 })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'All connections' })).toHaveAttribute('href', '#/settings/mcps');
    expect(screen.getByRole('checkbox', { name: 'Allow search_docs' })).toBeDisabled();
    expect(screen.getByText('Used by Researcher. Turn it off in those agents first.')).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(screen.getByRole('checkbox', { name: 'Allow get_doc' }));
    expect(bodyOf(calls, `PUT /api/mcps/${SERVER_ID}`)).toEqual({ name: 'Acme Docs', allowedTools: ['search_docs'] });
    await waitFor(() => expect(screen.getByRole('checkbox', { name: 'Allow get_doc' })).not.toBeChecked());

    await userEvent.click(screen.getByRole('button', { name: 'Check now' }));
    expect(await screen.findByText(/lists a new tool: list_spaces/)).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Remove' }));
    const dialog = screen.getByRole('dialog', { name: 'Remove Acme Docs?' });
    expect(within(dialog).getByText(/Researcher uses its tools/)).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: 'Remove' })).toBeDisabled();
  });

  it('a server’s page allows all its tools that read at once, never one that changes things, and keeps one in use', async () => {
    const server = { ...SERVER, tools: [SERVER.tools[0], tool('get_doc', true), tool('create_doc', false)] };
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [server] }),
      [`GET /api/mcps/${SERVER_ID}`]: () => ({ body: server }),
      [`PUT /api/mcps/${SERVER_ID}`]: (init) => {
        const names = (JSON.parse(String(init?.body)) as { allowedTools: string[] }).allowedTools;
        return { body: { ...server, tools: server.tools.map((each) => ({ ...each, allowed: names.includes(each.name) })) } };
      },
    });
    const { container } = open(`#/settings/mcps/${SERVER_ID}`);

    const all = await screen.findByRole('checkbox', { name: 'Allow all tools that read' });
    expect(all).toBePartiallyChecked();
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(all);
    expect(bodyOf(calls, `PUT /api/mcps/${SERVER_ID}`)).toEqual({ name: 'Acme Docs', allowedTools: ['search_docs', 'get_doc'] });
    await waitFor(() => expect(screen.getByRole('checkbox', { name: 'Allow get_doc' })).toBeChecked());
    expect(screen.getByRole('checkbox', { name: 'Allow create_doc' })).not.toBeChecked();
    expect(all).toBeChecked();

    await userEvent.click(all);
    expect(bodyOf(calls, `PUT /api/mcps/${SERVER_ID}`)).toEqual({ name: 'Acme Docs', allowedTools: ['search_docs'] });
    expect(calls.filter((call) => call.key === `PUT /api/mcps/${SERVER_ID}`)).toHaveLength(2);
  });

  it('a connection’s page shows its own tools, then those of the code host it reads through', async () => {
    const reading: McpServer = { ...SERVER, name: 'atlassian-mcp-server', view: 'bitbucket',
      tools: [tool('discover', true, true), tool('listBitbucketRepositories', true, true)],
      roles: ['REPOSITORY', 'TOOL'], playable: ['REPOSITORY', 'TOOL'],
      through: { name: 'Bitbucket', tools: ['listBitbucketRepositories'] } };
    stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [reading] }),
      [`GET /api/mcps/${SERVER_ID}`]: () => ({ body: reading }),
    });
    const { container } = open(`#/settings/mcps/${SERVER_ID}`);

    const own = await screen.findByRole('region', { name: 'atlassian-mcp-server' });
    expect(within(own).getByRole('checkbox', { name: 'Allow discover' })).toBeChecked();
    expect(within(own).queryByRole('checkbox', { name: 'Allow listBitbucketRepositories' })).not.toBeInTheDocument();
    const host = screen.getByRole('region', { name: 'Bitbucket' });
    expect(within(host).getByRole('checkbox', { name: 'Allow listBitbucketRepositories' })).toBeChecked();
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('a server’s page shows a logo fetched from an address, says when it is not an image, and goes back', async () => {
    const BRAND = 'data:image/svg+xml;base64,PHN2Zy8+';
    const chosen = { ...SERVER, icon: BRAND, logo: { address: 'https://acme.test/logo.svg', fetchedAt: '2026-11-27T16:00:00Z' } };
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [SERVER] }),
      [`GET /api/mcps/${SERVER_ID}`]: () => ({ body: SERVER }),
      [`PUT /api/mcps/${SERVER_ID}/logo`]: (init) => (String(init?.body).includes('page')
        ? { status: 422, body: { code: 'mcp.logo-not-image', message: 'Not an image.' } }
        : { body: chosen }),
      [`DELETE /api/mcps/${SERVER_ID}/logo`]: () => ({ body: SERVER }),
    });
    const { container } = open(`#/settings/mcps/${SERVER_ID}`);

    const field = await screen.findByLabelText('Logo address');
    expect(screen.getByText(/ConXist found this logo/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Use' })).toBeDisabled();
    await userEvent.type(field, 'https://acme.test/page');
    await userEvent.click(screen.getByRole('button', { name: 'Use' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('That address isn’t an image.');
    expect(field).toHaveAttribute('aria-invalid', 'true');

    await userEvent.clear(field);
    await userEvent.type(field, 'https://acme.test/logo.svg');
    await userEvent.click(screen.getByRole('button', { name: 'Use' }));
    expect(await screen.findByText(/Saved\. Fetched once on/)).toBeInTheDocument();
    expect(bodyOf(calls, `PUT /api/mcps/${SERVER_ID}/logo`)).toEqual({ address: 'https://acme.test/logo.svg' });
    expect(screen.getByText(/Your logo\. ConXist keeps its own copy/)).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(screen.getByRole('button', { name: 'Use the logo ConXist found' }));
    expect(await screen.findByText(/ConXist found this logo/)).toBeInTheDocument();
    expect(screen.getByLabelText('Logo address')).toHaveValue('');
  });

  it('a server’s page keeps an uploaded logo, and refuses a file that is too big or not an image', async () => {
    const PNG = 'data:image/png;base64,iVBORw0KGgo=';
    const uploaded = { ...SERVER, icon: PNG, logo: { address: null, fetchedAt: '2026-11-28T16:00:00Z' } };
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [SERVER] }),
      [`GET /api/mcps/${SERVER_ID}`]: () => ({ body: SERVER }),
      [`PUT /api/mcps/${SERVER_ID}/logo`]: () => ({ body: uploaded }),
    });
    const { container } = open(`#/settings/mcps/${SERVER_ID}`);

    await screen.findByLabelText('Logo address');
    const input = container.querySelector<HTMLInputElement>('.mcp-logo-box input[type=file]');
    if (!input) throw new Error('no file input');
    await userEvent.upload(input, new File(['x'.repeat(100 * 1024 + 1)], 'big.png', { type: 'image/png' }));
    expect(screen.getByRole('alert')).toHaveTextContent('That file is over 100 KB.');
    await userEvent.upload(input, new File(['<html>'], 'page.html', { type: 'text/html' }), { applyAccept: false });
    expect(screen.getByRole('alert')).toHaveTextContent('Use a PNG, JPG, SVG, WebP or ICO file.');
    expect(calls.map((call) => call.key)).not.toContain(`PUT /api/mcps/${SERVER_ID}/logo`);

    await userEvent.upload(input, new File([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], 'logo.png', { type: 'image/png' }));
    expect(await screen.findByText('Your uploaded logo. ConXist keeps its own copy.')).toBeInTheDocument();
    expect(String(bodyOf(calls, `PUT /api/mcps/${SERVER_ID}/logo`).image)).toMatch(/^data:image\/png;base64,/);
  });

  it('adds a server from the list ConXist supports, and links one already added', async () => {
    const PLAUD_ADDRESS = 'https://mcp.plaud.ai/mcp';
    const supported = { id: 'plaud', name: 'Plaud', group: 'SOURCES', address: PLAUD_ADDRESS };
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
      'GET /api/mcps/supported': () => ({ body: { servers: [{ ...supported, serverId: null }], ownServers: false } }),
      'POST /api/mcps/connections': () => ({ body: ready({ suggestedName: 'Plaud', tools: [tool('list_files', true)] }) }),
      'POST /api/mcps': () => ({ status: 201, body: { ...SERVER, name: 'Plaud', address: PLAUD_ADDRESS, view: 'plaud', roles: ['SOURCE'], playable: ['SOURCE', 'TOOL'] } }),
    });
    const { container } = open('#/settings/mcps');

    await userEvent.click(await screen.findByRole('button', { name: 'Add' }));
    const dialog = screen.getByRole('dialog', { name: 'Add an MCP' });
    const sources = await within(dialog).findByRole('region', { name: 'Read from it' });
    expect(within(dialog).queryByLabelText('Server address')).not.toBeInTheDocument();
    expect(within(dialog).queryByRole('button', { name: /Your own server/ })).not.toBeInTheDocument();
    expect(await accessibilityViolations(container.ownerDocument.body)).toEqual([]);

    await userEvent.click(within(sources).getByRole('button', { name: /Plaud/ }));
    expect(await within(dialog).findByRole('heading', { name: 'Plaud offers 1 tool' })).toBeInTheDocument();
    expect(bodyOf(calls, 'POST /api/mcps/connections')).toEqual({ address: PLAUD_ADDRESS });
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add' }));
    expect(await screen.findByText('Added Plaud.')).toBeInTheDocument();
  });

  it('connects GitHub with a token the person makes, with the steps to make a read-only one', async () => {
    const GITHUB_ADDRESS = 'https://api.githubcopilot.com/mcp/';
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
      'GET /api/mcps/supported': () => ({ body: { servers: [{ id: 'github', name: 'GitHub', group: 'REPOSITORIES',
        address: GITHUB_ADDRESS, serverId: null }], ownServers: false } }),
      'POST /api/mcps/connections': (init) => {
        const body = JSON.parse(String(init?.body)) as { token?: string };
        return { body: body.token ? ready({ auth: 'TOKEN', suggestedName: 'GitHub', tools: [tool('get_file_contents', true)] })
          : ready({ status: 'TOKEN_NEEDED', tools: [], suggestedName: null, icon: null }) };
      },
    });
    const { container } = open('#/settings/mcps');

    await userEvent.click(await screen.findByRole('button', { name: 'Add' }));
    const dialog = screen.getByRole('dialog', { name: 'Add an MCP' });
    const repositories = await within(dialog).findByRole('region', { name: 'Repositories' });
    await userEvent.click(within(repositories).getByRole('button', { name: /GitHub/ }));

    expect(await within(dialog).findByRole('heading', { name: 'GitHub needs a token' })).toBeInTheDocument();
    expect(within(dialog).getByText(/Only select repositories/)).toBeInTheDocument();
    expect(within(dialog).getByText(/Contents and Pull requests to Read-only/)).toBeInTheDocument();
    const page = within(dialog).getByRole('link', { name: /Open GitHub’s token page/ });
    expect(page).toHaveAttribute('href', 'https://github.com/settings/personal-access-tokens/new');
    expect(page).toHaveAttribute('rel', 'noopener noreferrer');
    expect(within(dialog).queryByText(/Ask whoever runs it/)).not.toBeInTheDocument();
    expect(await accessibilityViolations(container.ownerDocument.body)).toEqual([]);

    await userEvent.type(within(dialog).getByLabelText('Token'), 'github_pat_123');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Connect' }));
    expect(await within(dialog).findByRole('heading', { name: 'GitHub offers 1 tool' })).toBeInTheDocument();
    expect(bodyOf(calls, 'POST /api/mcps/connections')).toEqual({ address: GITHUB_ADDRESS, token: 'github_pat_123' });
  });

  it('shows GitHub’s token steps again when its token is replaced, and says when a token is not fine-grained', async () => {
    const GITHUB_SERVER: McpServer = { ...SERVER, name: 'GitHub', address: 'https://api.githubcopilot.com/mcp/', auth: 'TOKEN',
      status: 'SIGN_IN_NEEDED', view: 'github', roles: ['SOURCE', 'TOOL'], playable: ['SOURCE', 'TOOL'] };
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [GITHUB_SERVER] }),
      [`GET /api/mcps/${SERVER_ID}`]: () => ({ body: GITHUB_SERVER }),
      'POST /api/mcps/connections': (init) => {
        const body = JSON.parse(String(init?.body)) as { token?: string };
        return body.token ? { status: 422, body: { code: 'mcp.token-kind', message: 'no' } }
          : { body: ready({ serverId: SERVER_ID, status: 'TOKEN_NEEDED', tools: [], suggestedName: null, icon: null }) };
      },
    });
    open(`#/settings/mcps/${SERVER_ID}`);
    await userEvent.click(await screen.findByRole('button', { name: 'Replace token' }));
    const dialog = await screen.findByRole('dialog');
    expect(await within(dialog).findByRole('heading', { name: 'GitHub needs a token' })).toBeInTheDocument();
    expect(within(dialog).getByRole('link', { name: /Open GitHub’s token page/ })).toBeInTheDocument();

    await userEvent.type(within(dialog).getByLabelText('Token'), 'ghp_classic');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Connect' }));
    expect(await within(dialog).findByText(/This is not a fine-grained token/)).toBeInTheDocument();
    expect(bodyOf(calls, 'POST /api/mcps/connections')).toEqual({ serverId: SERVER_ID, token: 'ghp_classic' });
  });

  it('makes the Atlassian connection the workspace has a Repository too, keeping its name and tools', async () => {
    const BITBUCKET_ADDRESS = 'https://mcp.atlassian.com/v2/mcp?tools=all';
    const ATLASSIAN: McpServer = { ...SERVER, name: 'atlassian-mcp-server', address: 'https://mcp.atlassian.com/v2/mcp',
      roles: ['TOOL'], playable: ['TOOL'] };
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [ATLASSIAN] }),
      'GET /api/mcps/supported': () => ({ body: { servers: [{ id: 'bitbucket', name: 'Bitbucket', group: 'REPOSITORIES',
        address: BITBUCKET_ADDRESS, serverId: null, sameService: { id: SERVER_ID, name: 'atlassian-mcp-server' } }],
      ownServers: false } }),
      'POST /api/mcps/connections': () => ({ body: ready({ serverId: SERVER_ID, auth: null, suggestedName: 'atlassian-mcp-server',
        tools: [tool('listBitbucketRepositories', true)], takesTokens: false }) }),
      [`POST /api/mcps/${SERVER_ID}/repository`]: () => ({ body: { ...ATLASSIAN, view: 'bitbucket',
        roles: ['REPOSITORY', 'TOOL'], playable: ['REPOSITORY', 'TOOL'] } }),
    });
    const { container } = open('#/settings/mcps');

    await userEvent.click(await screen.findByRole('button', { name: 'Add' }));
    const dialog = screen.getByRole('dialog', { name: 'Add an MCP' });
    const repositories = await within(dialog).findByRole('region', { name: 'Repositories' });
    const bitbucket = within(repositories).getByRole('button', { name: /Bitbucket/ });
    expect(bitbucket).toHaveTextContent('Through atlassian-mcp-server, already connected');
    await userEvent.click(bitbucket);

    expect(await within(dialog).findByText(/atlassian-mcp-server becomes a Repository too/)).toBeInTheDocument();
    expect(screen.getByRole('dialog', { name: 'Bitbucket through atlassian-mcp-server' })).toBeInTheDocument();
    expect(within(dialog).queryByLabelText('Name in ConXist')).not.toBeInTheDocument();
    expect(bodyOf(calls, 'POST /api/mcps/connections')).toEqual({ serverId: SERVER_ID, address: BITBUCKET_ADDRESS });
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add Repository' }));
    await waitFor(() => expect(bodyOf(calls, `POST /api/mcps/${SERVER_ID}/repository`)).toEqual({
      connectionId: 'c1', allowedTools: ['listBitbucketRepositories'] }));
    expect(calls.some((call) => call.key === 'POST /api/mcps')).toBe(false);
    expect(await screen.findByText('atlassian-mcp-server plays Repository, Tool now.')).toBeInTheDocument();
    const column = async (name: string) => (await screen.findByRole('heading', { level: 3, name })).closest('section')!;
    expect(within(await column('Repositories')).getByRole('link', { name: 'Manage atlassian-mcp-server' })).toBeInTheDocument();
    expect(within(await column('Tools')).getByRole('link', { name: 'Manage atlassian-mcp-server' })).toBeInTheDocument();
  });

  it('names a new connection to a supported server after the service, not the server’s own name', async () => {
    stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
      'GET /api/mcps/supported': () => ({ body: { servers: [{ id: 'bitbucket', name: 'Bitbucket', group: 'REPOSITORIES',
        address: 'https://mcp.atlassian.com/v2/mcp?tools=all', serverId: null, sameService: null }], ownServers: false } }),
      'POST /api/mcps/connections': () => ({ body: ready({ suggestedName: 'atlassian-mcp-server',
        tools: [tool('listBitbucketRepositories', true)], takesTokens: false }) }),
    });
    open('#/settings/mcps');

    await userEvent.click(await screen.findByRole('button', { name: 'Add' }));
    const dialog = screen.getByRole('dialog', { name: 'Add an MCP' });
    await userEvent.click(await within(dialog).findByRole('button', { name: /Bitbucket/ }));
    expect(await within(dialog).findByLabelText('Name in ConXist')).toHaveValue('Bitbucket');
  });

  it('links a supported server this workspace added already', async () => {
    stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [SERVER] }),
      'GET /api/mcps/supported': () => ({ body: { servers: [{ id: 'plaud', name: 'Plaud', group: 'SOURCES',
        address: 'https://mcp.plaud.ai/mcp', serverId: SERVER_ID }], ownServers: false } }),
    });
    open('#/settings/mcps');

    await userEvent.click(await screen.findByRole('button', { name: 'Add' }));
    const dialog = screen.getByRole('dialog', { name: 'Add an MCP' });
    expect(await within(dialog).findByRole('link', { name: 'Plaud, Added: already in this workspace' }))
      .toHaveAttribute('href', `#/settings/mcps/${SERVER_ID}`);
  });
});
