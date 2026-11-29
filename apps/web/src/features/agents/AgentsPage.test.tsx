import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { AgentSummary } from '../../domain/agents';
import { I18nProvider } from '../../i18n/i18n';
import { DRAFTING_ON, stubApi } from '../../testing';
import { AgentsPage } from './AgentsPage';

const LIVE: AgentSummary = {
  id: '11111111-1111-1111-1111-111111111111', name: 'Requirements analyst', purpose: 'Finds requirements.',
  status: 'ACTIVE', publishedVersion: 2, draftPublished: false, model: { provider: 'anthropic', model: 'claude-opus-5-5', effort: 'HIGH' }, skills: [], updatedAt: '2026-11-20T10:00:00Z',
};
const OLD: AgentSummary = { ...LIVE, id: '22222222-2222-2222-2222-222222222222', name: 'Old summarizer', status: 'ARCHIVED' };

describe('AgentsPage', () => {
  beforeEach(() => { window.location.hash = '#/agents'; });
  afterEach(() => vi.unstubAllGlobals());

  it('lists active agents with where each stands, and archived ones on request', async () => {
    stubApi({ 'GET /api/agents': () => ({ body: [LIVE, OLD] }) });
    const { container } = render(<AgentsPage />);

    const card = await screen.findByRole('link', { name: /Requirements analyst/ });
    expect(card).toHaveAttribute('href', `#/agents/${LIVE.id}`);
    expect(card).toHaveTextContent('v2 live · edited');
    expect(screen.queryByRole('link', { name: /Old summarizer/ })).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('checkbox', { name: 'Show 1 archived' }));
    expect(screen.getByRole('link', { name: /Old summarizer/ })).toHaveTextContent('Archived');
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('creates an empty agent with the name the person gives and opens it', async () => {
    const calls = stubApi({
      'GET /api/agents': () => ({ body: [] }),
      'POST /api/agents': () => ({ status: 201, body: { id: LIVE.id } }),
    });
    render(<I18nProvider language="es"><AgentsPage /></I18nProvider>);

    await userEvent.click(await screen.findByRole('button', { name: /Crea tu primer agente/ }));
    const dialog = screen.getByRole('dialog', { name: 'Nuevo agente' });
    expect(within(dialog).queryByRole('radio')).not.toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: 'Crear' })).toBeDisabled();
    await userEvent.type(within(dialog).getByLabelText('Nombre'), ' Analista de requisitos ');
    expect(await accessibilityViolations(dialog)).toEqual([]);
    await userEvent.click(within(dialog).getByRole('button', { name: 'Crear' }));

    const sent = calls.find((call) => call.key === 'POST /api/agents');
    expect(JSON.parse(String(sent?.init?.body))).toEqual({ name: 'Analista de requisitos' });
    expect(window.location.hash).toBe(`#/agents/${LIVE.id}`);
  });

  it('shows a refusal and keeps the name the person typed', async () => {
    stubApi({
      'GET /api/agents': () => ({ body: [LIVE] }),
      'POST /api/agents': () => ({ status: 422, body: { code: 'agent.name-taken', detail: 'taken' } }),
    });
    render(<AgentsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'New' }));
    const dialog = screen.getByRole('dialog', { name: 'New agent' });
    const name = within(dialog).getByLabelText('Name');
    await userEvent.type(name, 'Requirements analyst');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create' }));

    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Another agent in this workspace has this name.');
    expect(name).toHaveValue('Requirements analyst');
  });

  it('has Tuga draft the agent, then creates it with the ticked skills and drafts a missing skill too', async () => {
    const created = {
      id: LIVE.id, revision: 1,
      draft: { name: 'Bug drafter', purpose: '', instructions: '', skills: [], tools: ['GET_TRANSCRIPT'], mcpTools: [], model: LIVE.model },
    };
    const calls = stubApi({
      'GET /api/agents': () => ({ body: [] }),
      'GET /api/tuga/drafting': () => ({ body: DRAFTING_ON }),
      'POST /api/tuga/drafting/agent': () => ({
        body: {
          purpose: 'Turns bugs from meetings into bug reports.', instructions: '1. Find each bug.\n2. Write it up.',
          skills: [{ id: 's1', name: 'Bug triage', version: 3, why: 'Spots bug reports.' },
            { id: 's2', name: 'Jira style', version: 1, why: '' }],
          missingSkills: [{ name: 'Find duplicate issues', brief: 'Searches for the same bug first.' }],
        },
      }),
      'POST /api/agents': () => ({ status: 201, body: created }),
      [`PUT /api/agents/${LIVE.id}/draft`]: () => ({ body: created }),
      'POST /api/tuga/drafting/skill': () => ({ body: { description: 'Use before filing a bug.', instructions: '1. Search.' } }),
      'POST /api/skills': () => ({ status: 201, body: { id: 'k1', revision: 1, draft: { name: 'Find duplicate issues', description: '', instructions: '', needs: [] } } }),
      'PUT /api/skills/k1/draft': () => ({ body: {} }),
    });
    render(<AgentsPage />);

    await userEvent.click(await screen.findByRole('button', { name: /Create your first agent/ }));
    const dialog = screen.getByRole('dialog', { name: 'New agent' });
    const draft = await within(dialog).findByRole('button', { name: 'Draft with Tuga' });
    expect(within(dialog).getByRole('button', { name: 'Start empty' })).toBeDisabled();
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Bug drafter');
    expect(draft).toBeDisabled();
    await userEvent.type(within(dialog).getByLabelText('What should it do?'), 'Turn bugs from meetings into reports.');
    expect(await accessibilityViolations(dialog)).toEqual([]);
    await userEvent.click(draft);

    const preview = await screen.findByRole('dialog', { name: 'New agent' });
    expect(await within(preview).findByText('Turns bugs from meetings into bug reports.')).toBeVisible();
    expect(within(preview).getByRole('checkbox', { name: /Bug triage/ })).toBeChecked();
    expect(within(preview).getByRole('checkbox', { name: /Find duplicate issues/ })).not.toBeChecked();
    expect(calls.some((call) => call.key === 'POST /api/agents')).toBe(false);
    expect(await accessibilityViolations(preview)).toEqual([]);
    await userEvent.click(within(preview).getByRole('checkbox', { name: /Jira style/ }));
    await userEvent.click(within(preview).getByRole('checkbox', { name: /Find duplicate issues/ }));
    // Tuga's brief for the missing skill is the person's to check before it becomes the order.
    const missingBrief = within(preview).getByLabelText(/What should “Find duplicate issues” teach/);
    expect(missingBrief).toHaveValue('Searches for the same bug first.');
    await userEvent.clear(missingBrief);
    expect(within(preview).getByRole('button', { name: 'Create draft' })).toBeDisabled();
    await userEvent.type(missingBrief, 'Search open issues first.');
    await userEvent.click(within(preview).getByRole('button', { name: 'Create draft' }));

    await waitFor(() => expect(window.location.hash).toBe(`#/agents/${LIVE.id}`));
    const body = (key: string) => JSON.parse(String(calls.find((call) => call.key === key)?.init?.body));
    expect(body('POST /api/tuga/drafting/agent')).toEqual({ name: 'Bug drafter', brief: 'Turn bugs from meetings into reports.' });
    expect(body(`PUT /api/agents/${LIVE.id}/draft`)).toEqual({
      revision: 1,
      draft: { ...created.draft, purpose: 'Turns bugs from meetings into bug reports.',
        instructions: '1. Find each bug.\n2. Write it up.', skills: [{ skillId: 's1', version: 3 }] },
    });
    expect(body('POST /api/tuga/drafting/skill')).toEqual({ name: 'Find duplicate issues', brief: 'Search open issues first.' });
    const order = calls.map((call) => call.key);
    expect(order.indexOf('POST /api/skills')).toBeLessThan(order.indexOf('POST /api/tuga/drafting/skill'));
    expect(body('PUT /api/skills/k1/draft')).toEqual({
      revision: 1, draft: { name: 'Find duplicate issues', description: 'Use before filing a bug.', instructions: '1. Search.', needs: [] },
    });
  });

  it('says why Tuga could not draft, and keeps what the person wrote', async () => {
    stubApi({
      'GET /api/agents': () => ({ body: [LIVE] }),
      'GET /api/tuga/drafting': () => ({ body: DRAFTING_ON }),
      'POST /api/tuga/drafting/agent': () => ({ status: 422, body: { code: 'drafting.no-draft', detail: 'x' } }),
    });
    render(<AgentsPage />);
    await userEvent.click(await screen.findByRole('button', { name: 'New' }));
    const dialog = screen.getByRole('dialog', { name: 'New agent' });
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Bug drafter');
    await userEvent.type(await within(dialog).findByLabelText('What should it do?'), 'Find bugs.');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Draft with Tuga' }));

    const again = await screen.findByRole('dialog', { name: 'New agent' });
    expect(await within(again).findByRole('alert')).toHaveTextContent('Tuga couldn’t write a usable draft');
    expect(within(again).getByLabelText('What should it do?')).toHaveValue('Find bugs.');
    expect(within(again).getByLabelText('Name')).toHaveValue('Bug drafter');
  });

  it('never creates an empty agent on Enter while Tuga can draft, and Cancel keeps what was written', async () => {
    const calls = stubApi({
      'GET /api/agents': () => ({ body: [LIVE] }),
      'GET /api/tuga/drafting': () => ({ body: { ...DRAFTING_ON, skillsReady: false } }),
      'POST /api/tuga/drafting/agent': () => new Promise(() => undefined),
    });
    render(<AgentsPage />);
    await userEvent.click(await screen.findByRole('button', { name: 'New' }));
    const dialog = screen.getByRole('dialog', { name: 'New agent' });
    await within(dialog).findByLabelText('What should it do?');
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Bug drafter{Enter}');
    expect(calls.some((call) => call.key === 'POST /api/agents')).toBe(false);

    await userEvent.type(within(dialog).getByLabelText('What should it do?'), 'Find bugs.');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Draft with Tuga' }));
    expect(await screen.findByText('Tuga is drafting Bug drafter…')).toBeVisible();
    await userEvent.click(within(screen.getByRole('dialog', { name: 'New agent' })).getByRole('button', { name: 'Cancel' }));
    expect(await screen.findByLabelText('What should it do?')).toHaveValue('Find bugs.');
  });
});
