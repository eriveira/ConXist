import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from './a11y';
import { App } from './App';
import { PROVIDERS, stubApi, choose } from './testing';

const ME = { id: 'p1', name: 'Alex Rivera', email: 'alex@acme.test' };
const ACME = { id: 'w1', name: 'Acme Product', description: '', sourceCount: 2, createdAt: '2026-11-18T12:00:00Z' };
const PAYMENTS = { id: 'w2', name: 'Payments Platform', description: '', sourceCount: 0, createdAt: '2026-11-19T12:00:00Z' };

function api(workspaces: object[], routes: Parameters<typeof stubApi>[0] = {}) {
  return stubApi({
    'GET /api/auth/me': () => ({ body: ME }),
    'GET /api/workspaces': () => ({ body: workspaces }),
    'GET /api/providers': () => ({ body: PROVIDERS }),
    'GET /api/sources': () => ({ body: [] }),
    'GET /api/agents': () => ({ body: [] }),
    'GET /api/recorders/plaud/connections': () => ({ body: [] }),
    'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
    ...routes,
  });
}

const workspaceOf = (calls: ReturnType<typeof stubApi>, key: string) =>
  new Headers(calls.filter((call) => call.key === key).at(-1)?.init?.headers).get('X-Workspace-Id');

describe('App', () => {
  beforeEach(() => {
    window.localStorage.clear();
    window.location.hash = '';
  });
  afterEach(() => vi.unstubAllGlobals());

  it('asks a first-time person to create a workspace, then opens Agents in it', async () => {
    const calls = api([], { 'POST /api/workspaces': () => ({ status: 201, body: { ...PAYMENTS, sourceCount: 0 } }) });
    render(<App />);

    await userEvent.type(await screen.findByLabelText('Workspace name'), 'Payments Platform');
    await userEvent.click(screen.getByRole('button', { name: 'Create' }));

    expect(await screen.findByRole('heading', { name: 'Agents', level: 1 })).toBeInTheDocument();
    expect(document.querySelector('.notice')).toHaveTextContent('Payments Platform is ready.');
    expect(screen.getByRole('button', { name: /Workspace: Payments Platform/ })).toBeInTheDocument();
    expect(workspaceOf(calls, 'GET /api/agents')).toBe('w2');
    expect(window.localStorage.getItem('conxist.workspace')).toBe('w2');
  });

  it('shows the menu in order, with the current page marked', async () => {
    api([ACME]);
    const { container } = render(<App />);
    await screen.findByRole('heading', { name: 'Agents', level: 1 });

    const menu = screen.getByRole('navigation', { name: 'Main' });
    expect(within(menu).getAllByRole('link').map((link) => link.textContent)).toEqual(['Home', 'Flows', 'Sources', 'Agents', 'Knowledge']);
    expect(within(menu).getByRole('link', { name: 'Agents' })).toHaveAttribute('aria-current', 'page');

    await userEvent.click(within(menu).getByRole('link', { name: 'Home' }));
    expect(await screen.findByRole('heading', { name: 'Home', level: 1 })).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('opens Agents for an old address of a page that is gone', async () => {
    window.location.hash = '#/flow';
    api([ACME]);
    render(<App />);

    expect(await screen.findByRole('heading', { name: 'Agents', level: 1 })).toBeInTheDocument();
    expect(within(screen.getByRole('navigation', { name: 'Main' })).getByRole('link', { name: 'Agents' })).toHaveAttribute('aria-current', 'page');
  });

  it('opens an empty Home and Sources from the menu, and a source’s view under Home’s old address in Sources', async () => {
    api([ACME]);
    render(<App />);
    await screen.findByRole('heading', { name: 'Agents', level: 1 });

    const menu = screen.getByRole('navigation', { name: 'Main' });
    await userEvent.click(within(menu).getByRole('link', { name: 'Home' }));
    expect(await screen.findByRole('heading', { name: 'Home', level: 1 })).toBeInTheDocument();
    expect(within(menu).getByRole('link', { name: 'Home' })).toHaveAttribute('aria-current', 'page');
    expect(screen.queryByRole('heading', { level: 2 })).not.toBeInTheDocument();

    await userEvent.click(within(menu).getByRole('link', { name: 'Sources' }));
    expect(await screen.findByRole('heading', { name: 'Sources', level: 1 })).toBeInTheDocument();
    expect(within(menu).getByRole('link', { name: 'Sources' })).toHaveAttribute('aria-current', 'page');

    window.location.hash = '#/home/sources/11111111-1111-1111-1111-111111111111';
    window.dispatchEvent(new HashChangeEvent('hashchange'));
    await waitFor(() => expect(window.location.hash).toBe('#/sources/mcp/11111111-1111-1111-1111-111111111111'));
    expect(await screen.findByRole('heading', { name: 'Sources', level: 1 })).toBeInTheDocument();
    expect(within(menu).getByRole('link', { name: 'Sources' })).toHaveAttribute('aria-current', 'page');
  });

  it('opens Skills as a tab under Agents, and keeps Agents marked in the menu', async () => {
    api([ACME], { 'GET /api/skills': () => ({ body: [] }) });
    render(<App />);
    await screen.findByRole('heading', { name: 'Agents', level: 1 });
    const menu = screen.getByRole('navigation', { name: 'Main' });
    const tabs = screen.getByRole('navigation', { name: 'Agents and skills' });
    expect(within(tabs).getByRole('link', { name: 'Agents' })).toHaveAttribute('aria-current', 'page');

    await userEvent.click(within(tabs).getByRole('link', { name: 'Skills' }));
    expect(await screen.findByRole('button', { name: /Import/ })).toBeInTheDocument();
    expect(within(screen.getByRole('navigation', { name: 'Agents and skills' })).getByRole('link', { name: 'Skills' }))
      .toHaveAttribute('aria-current', 'page');
    expect(within(menu).getByRole('link', { name: 'Agents' })).toHaveAttribute('aria-current', 'page');
  });

  it('switches workspaces from the header, and every request then names the new one', async () => {
    const calls = api([ACME, PAYMENTS]);
    render(<App />);
    await screen.findByRole('heading', { name: 'Agents', level: 1 });
    expect(workspaceOf(calls, 'GET /api/agents')).toBe('w1');

    await userEvent.click(screen.getByRole('button', { name: /Workspace: Acme Product/ }));
    const list = screen.getByRole('group', { name: 'Your workspaces' });
    expect(within(list).getByRole('button', { name: /Acme Product/ })).toHaveAttribute('aria-current', 'true');
    expect(within(list).getAllByRole('button').map((item) => item.textContent)).toEqual(['AAcme Product', 'PPayments Platform', 'New workspace']);
    expect(list).not.toHaveTextContent(/source/i);

    await userEvent.click(within(list).getByRole('button', { name: /Payments Platform/ }));
    expect(screen.getByRole('button', { name: /Workspace: Payments Platform/ })).toHaveFocus();
    await screen.findByRole('heading', { name: 'Agents', level: 1 });
    expect(workspaceOf(calls, 'GET /api/agents')).toBe('w2');
  });

  it('opens the New workspace pop-up from the switcher, and Cancel closes it', async () => {
    api([ACME]);
    render(<App />);
    await screen.findByRole('heading', { name: 'Agents', level: 1 });

    await userEvent.click(screen.getByRole('button', { name: /Workspace: Acme Product/ }));
    await userEvent.click(screen.getByRole('button', { name: 'New workspace' }));

    const dialog = screen.getByRole('dialog', { name: 'New workspace' });
    expect(within(dialog).getByLabelText('Workspace name')).toHaveFocus();
    expect(dialog).toHaveTextContent('0 / 500');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('opens Settings from the workspace menu, and a renamed workspace shows its new name in the header', async () => {
    const calls = api([ACME], {
      'PUT /api/workspaces/w1': (init) => ({ body: { ...ACME, ...JSON.parse(String(init?.body)) } }),
    });
    render(<App />);
    await screen.findByRole('heading', { name: 'Agents', level: 1 });

    await userEvent.click(screen.getByRole('button', { name: /Workspace: Acme Product/ }));
    const menu = screen.getByRole('group', { name: 'Your workspaces' });
    await userEvent.click(within(menu).getByRole('link', { name: 'Settings' }));

    expect(await screen.findByRole('heading', { name: 'Settings', level: 1 })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'General' })).toHaveAttribute('aria-current', 'page');
    const save = screen.getByRole('button', { name: 'Save' });
    expect(save).toBeDisabled();
    const name = screen.getByLabelText('Workspace name');
    await userEvent.clear(name);
    await userEvent.type(name, 'Acme Checkout ');
    await userEvent.click(save);

    expect(await screen.findByRole('button', { name: /Workspace: Acme Checkout/ })).toBeInTheDocument();
    expect(screen.getByText('Saved')).toBeInTheDocument();
    expect(JSON.parse(String(calls.find((call) => call.key === 'PUT /api/workspaces/w1')?.init?.body)))
      .toEqual({ name: 'Acme Checkout', description: '' });
  });

  it('shows who is signed in, with theme and language, in the account menu', async () => {
    api([ACME]);
    render(<App />);
    await screen.findByRole('heading', { name: 'Agents', level: 1 });

    await userEvent.click(screen.getByRole('button', { name: /Alex Rivera.*Account and settings/ }));
    const panel = screen.getByRole('group', { name: 'Account and settings' });
    expect(within(panel).getByText('alex@acme.test')).toBeInTheDocument();
    expect(within(panel).getByRole('button', { name: 'Sign out' })).toBeInTheDocument();
    await choose(screen.getByRole('combobox', { name: 'Language' }), 'Español');
    const menu = screen.getByRole('navigation', { name: 'Principal' });
    expect(await within(menu).findByRole('link', { name: 'Agentes' })).toHaveAttribute('aria-current', 'page');
  });

  it('shows nothing that is not available yet: no Ask ConXist button', async () => {
    api([ACME]);
    render(<App />);
    await screen.findByRole('heading', { name: 'Agents', level: 1 });

    expect(screen.queryByRole('button', { name: 'Ask ConXist' })).not.toBeInTheDocument();
    expect(screen.queryByText(/coming soon/i)).not.toBeInTheDocument();
  });

  it('offers Retry when ConXist cannot be reached', async () => {
    stubApi({ 'GET /api/auth/me': () => ({ body: ME }), 'GET /api/workspaces': () => ({ status: 500, body: {} }) });
    render(<App />);
    expect(await screen.findByRole('heading', { name: 'We could not reach ConXist.' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Retry' })).toBeInTheDocument();
  });
});
