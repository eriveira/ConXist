import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { AgentSummary } from '../../domain/agents';
import type { Skill, SkillDefinition } from '../../domain/skills';
import { stubApi } from '../../testing';
import { SkillPage } from './SkillPage';

const ID = '11111111-1111-1111-1111-111111111111';
const DRAFT: SkillDefinition = {
  name: 'Acme style', description: 'When writing for customers.', instructions: 'Say customer, never user.',
};
const SKILL: Skill = {
  id: ID, source: 'YOURS', status: 'ACTIVE', revision: 4, definition: DRAFT, problems: [],
  createdAt: '2026-11-20T10:00:00Z', updatedAt: '2026-11-20T10:00:00Z',
};
const AGENT = { id: '22222222-2222-2222-2222-222222222222', name: 'Analyst', skills: [ID] } as unknown as AgentSummary;

function api(skill: Skill, routes: Parameters<typeof stubApi>[0] = {}) {
  return stubApi({
    [`GET /api/skills/${ID}`]: () => ({ body: skill }),
    'GET /api/agents': () => ({ body: [AGENT] }),
    [`PUT /api/skills/${ID}`]: (init) => {
      const { definition } = JSON.parse(String(init?.body)) as { definition: SkillDefinition };
      return { body: { ...skill, revision: skill.revision + 1, definition } };
    },
    ...routes,
  });
}

const bodyOf = (calls: ReturnType<typeof stubApi>, key: string) =>
  JSON.parse(String(calls.filter((call) => call.key === key).at(-1)?.init?.body));

describe('SkillPage', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('shows the skill, who follows it and its SKILL.md, accessibly', async () => {
    api(SKILL);
    const { container } = render(<SkillPage skillId={ID} />);

    const heading = await screen.findByRole('heading', { name: 'Acme style', level: 1 });
    // The page moves focus once it has loaded; under a busy test run that can land a moment after the heading shows.
    await waitFor(() => expect(heading).toHaveFocus());
    expect(screen.queryByRole('button', { name: /Publish|History/ })).not.toBeInTheDocument();
    expect(await screen.findByRole('link', { name: 'Analyst' })).toBeInTheDocument();
    expect(screen.queryByText(/coming soon/i)).not.toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(screen.getByRole('tab', { name: 'SKILL.md' }));
    expect(screen.getByRole('tabpanel')).toHaveTextContent('name: acme-style');
    expect(screen.getByRole('button', { name: 'Export' })).toBeInTheDocument();
  });

  it('saves as it is typed, and a skill offers no tools to pick', async () => {
    const calls = api(SKILL);
    render(<SkillPage skillId={ID} />);
    const instructions = await screen.findByRole('textbox', { name: 'Instructions' });

    await userEvent.type(instructions, ' Read it with get_transcript.');

    expect(screen.queryByText(/Your instructions name/)).not.toBeInTheDocument();
    expect(screen.queryByRole('combobox', { name: 'Add a tool' })).not.toBeInTheDocument();
    await waitFor(() => expect(screen.getByText('Saved')).toBeInTheDocument(), { timeout: 3000 });
    const sent = bodyOf(calls, `PUT /api/skills/${ID}`);
    expect(sent.revision).toBeGreaterThanOrEqual(4);
    expect(sent.definition).not.toHaveProperty('needs');
    expect(sent.definition.instructions).toContain('get_transcript');
  });

  it('says it needs attention until it says when to use it', async () => {
    api({ ...SKILL, definition: { ...DRAFT, description: '' }, problems: ['description-required'] });
    render(<SkillPage skillId={ID} />);

    expect(await screen.findByText('Needs attention')).toBeInTheDocument();
    expect(screen.getByText('Before it can run').parentElement).toHaveTextContent('Say when to use it');
  });

  it('does not delete a skill an agent follows: it names the agent and links there, accessibly', async () => {
    const calls = api(SKILL, {
      [`GET /api/skills/${ID}/uses`]: () => ({ body: [
        { kind: 'AGENT', id: AGENT.id, name: 'Analyst', archived: false },
        { kind: 'AGENT', id: '66666666-6666-6666-6666-666666666666', name: 'Old digest', archived: true },
      ] }),
    });
    render(<SkillPage skillId={ID} />);
    await userEvent.click(await screen.findByRole('button', { name: 'Delete' }));

    const dialog = await screen.findByRole('dialog', { name: 'Can’t delete Acme style yet' });
    expect(within(dialog).getByRole('heading', { name: '2 agents follow this skill.' })).toBeInTheDocument();
    expect(within(dialog).getByRole('link', { name: 'Analyst' })).toHaveAttribute('href', `#/agents/${AGENT.id}`);
    expect(within(dialog).getByText('archived')).toBeInTheDocument();
    expect(within(dialog).queryByRole('button', { name: 'Delete' })).not.toBeInTheDocument();
    expect(await accessibilityViolations(dialog)).toEqual([]);
    expect(calls.some((call) => call.key.startsWith('DELETE'))).toBe(false);

    await userEvent.click(within(dialog).getByRole('button', { name: 'OK' }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('deletes a skill nothing uses after asking, at the revision it read, and says so on the list', async () => {
    window.location.hash = `#/skills/${ID}`;
    const calls = api(SKILL, {
      [`GET /api/skills/${ID}/uses`]: () => ({ body: [] }),
      [`DELETE /api/skills/${ID}?revision=4`]: () => ({ status: 204, body: null }),
    });
    render(<SkillPage skillId={ID} />);
    await userEvent.click(await screen.findByRole('button', { name: 'Delete' }));

    const dialog = await screen.findByRole('dialog', { name: 'Delete Acme style?' });
    expect(within(dialog).getByText('It is deleted for good.')).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete' }));

    await waitFor(() => expect(window.location.hash).toBe('#/skills'));
    expect(calls.filter((call) => call.key.startsWith('DELETE'))).toHaveLength(1);
  });
});
