import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import { App } from '../../App';
import { PROVIDERS, stubApi } from '../../testing';

const ME = { id: 'p1', name: 'Alex Rivera', email: 'alex@acme.test' };
const ACME = { id: 'w1', name: 'Acme Product', description: '', sourceCount: 0, createdAt: '2026-11-18T12:00:00Z' };
const SIGNED_OUT = { status: 401, body: { code: 'sign-in.required' } };

function signedOut(providers: string[] = ['google', 'microsoft']) {
  return stubApi({
    'GET /api/auth/me': () => SIGNED_OUT,
    'GET /api/auth/providers': () => ({ body: providers }),
  });
}

function signedIn(routes: Parameters<typeof stubApi>[0] = {}) {
  return stubApi({
    'GET /api/auth/me': () => ({ body: ME }),
    'GET /api/auth/providers': () => ({ body: ['google'] }),
    'GET /api/workspaces': () => ({ body: [ACME] }),
    'GET /api/providers': () => ({ body: PROVIDERS }),
    'GET /api/sources': () => ({ body: [] }),
    'GET /api/agents': () => ({ body: [] }),
    'GET /api/mcps': () => ({ body: [] }),
    'POST /api/auth/sign-out': () => ({ status: 204, body: null }),
    ...routes,
  });
}

describe('Sign-in', () => {
  beforeEach(() => {
    window.localStorage.clear();
    window.history.replaceState(null, '', '/');
  });
  afterEach(() => vi.unstubAllGlobals());

  it('shows the sign-in page, with a link per provider the API offers, when no one is signed in', async () => {
    const calls = signedOut();
    const { container } = render(<App />);

    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument();
    expect(await screen.findByRole('link', { name: 'Continue with Google' })).toHaveAttribute('href', '/api/auth/sign-in/google');
    expect(screen.getByRole('link', { name: 'Continue with Microsoft' })).toHaveAttribute('href', '/api/auth/sign-in/microsoft');
    expect(screen.getByRole('heading', { name: /One hub for every agent/ })).toBeInTheDocument();
    expect(calls.some((call) => call.key === 'GET /api/workspaces')).toBe(false);
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('offers only the providers this ConXist has set up, and says so when it has none', async () => {
    signedOut(['microsoft', 'github']);
    const { unmount } = render(<App />);
    expect(await screen.findByRole('link', { name: 'Continue with Microsoft' })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: 'Continue with Google' })).not.toBeInTheDocument();
    unmount();

    signedOut([]);
    render(<App />);
    expect(await screen.findByText('No sign-in is set up for this ConXist yet.')).toBeInTheDocument();
  });

  it('says why a sign-in was refused, clears it from the address, and Use another account puts it away', async () => {
    window.history.replaceState(null, '', '/#/sign-in/not-invited');
    signedOut();
    render(<App />);

    expect(await screen.findByRole('alert')).toHaveTextContent('This account isn’t invited to ConXist.');
    expect(window.location.hash).toBe('');
    await screen.findByRole('link', { name: 'Continue with Google' });
    await userEvent.click(screen.getByRole('button', { name: 'Use another account' }));
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Continue with Google' })).toHaveFocus();
  });

  it('says when the email already signs in with the other provider', async () => {
    window.history.replaceState(null, '', '/#/sign-in/other-provider');
    signedOut();
    const { container } = render(<App />);

    expect(await screen.findByRole('alert')).toHaveTextContent('already signs in to ConXist with another provider');
    await screen.findByRole('link', { name: 'Continue with Google' });
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('offers Retry when the sign-in options do not load', async () => {
    let fail = true;
    stubApi({
      'GET /api/auth/me': () => SIGNED_OUT,
      'GET /api/auth/providers': () => (fail ? { status: 500, body: {} } : { body: ['google'] }),
    });
    render(<App />);

    expect(await screen.findByRole('alert')).toHaveTextContent('The sign-in options didn’t load.');
    fail = false;
    await userEvent.click(screen.getByRole('button', { name: 'Retry' }));
    expect(await screen.findByRole('link', { name: 'Continue with Google' })).toBeInTheDocument();
  });

  it('switches to Spanish before signing in', async () => {
    signedOut();
    render(<App />);
    const languages = await screen.findByRole('group', { name: 'Language' });
    await userEvent.click(within(languages).getByRole('button', { name: 'Español' }));
    expect(await screen.findByRole('heading', { name: 'Iniciar sesión' })).toBeInTheDocument();
    await userEvent.click(within(screen.getByRole('group', { name: 'Idioma' })).getByRole('button', { name: 'English' }));
  });

  it('marks the provider being opened and holds the other one', async () => {
    signedOut();
    render(<App />);
    const google = await screen.findByRole('link', { name: 'Continue with Google' });
    google.addEventListener('click', (event) => event.preventDefault());
    await userEvent.click(google);

    expect(screen.getByRole('link', { name: 'Opening Google…' })).toHaveAttribute('aria-disabled', 'true');
    expect(screen.getByRole('link', { name: 'Continue with Microsoft' })).toHaveAttribute('aria-disabled', 'true');
  });

  it('switches the theme from the sign-in page', async () => {
    signedOut();
    render(<App />);
    const themes = await screen.findByRole('group', { name: 'Theme' });
    await userEvent.click(within(themes).getByRole('button', { name: 'Dark' }));
    expect(document.documentElement.dataset.theme).toBe('dark');
    expect(within(themes).getByRole('button', { name: 'Dark' })).toHaveAttribute('aria-pressed', 'true');
    await userEvent.click(within(themes).getByRole('button', { name: 'System' }));
  });

  it('signs out from the account menu and shows the sign-in page', async () => {
    const calls = signedIn();
    render(<App />);
    await screen.findByRole('heading', { name: 'Agents', level: 1 });

    await userEvent.click(screen.getByRole('button', { name: /Alex Rivera.*Account and settings/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Sign out' }));

    expect(await screen.findByRole('status')).toHaveTextContent('You signed out.');
    expect(calls.some((call) => call.key === 'POST /api/auth/sign-out')).toBe(true);
  });

  it('stays signed in and says so when signing out does not work', async () => {
    signedIn({ 'POST /api/auth/sign-out': () => ({ status: 500, body: {} }) });
    render(<App />);
    await screen.findByRole('heading', { name: 'Agents', level: 1 });

    await userEvent.click(screen.getByRole('button', { name: /Alex Rivera.*Account and settings/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Sign out' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Signing out didn’t work.');
    expect(screen.getByRole('heading', { name: 'Agents', level: 1 })).toBeInTheDocument();
  });

  it('lets a person with no workspace yet see who they are and sign out', async () => {
    signedIn({ 'GET /api/workspaces': () => ({ body: [] }) });
    render(<App />);
    await screen.findByRole('heading', { name: 'Create your workspace' });

    await userEvent.click(screen.getByRole('button', { name: /Alex Rivera.*Account and settings/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Sign out' }));
    expect(await screen.findByRole('status')).toHaveTextContent('You signed out.');
  });

  it('opens the app as before, with no sign-in and no Sign out, while sign-in is turned off', async () => {
    signedIn({ 'GET /api/auth/me': () => ({ status: 404, body: { code: 'sign-in.off' } }) });
    render(<App />);
    await screen.findByRole('heading', { name: 'Agents', level: 1 });

    expect(screen.queryByRole('heading', { name: 'Sign in' })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /You.*Account and settings/ }));
    expect(screen.getByRole('combobox', { name: 'Theme' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Sign out' })).not.toBeInTheDocument();
  });

  it('shows the sign-in page again when the session ends while the app is open', async () => {
    signedIn({ 'GET /api/agents': () => SIGNED_OUT });
    render(<App />);

    expect(await screen.findByText('Your session ended. Sign in again.')).toBeInTheDocument();
  });
});
