import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { DraftingChange, DraftingSettings } from '../../domain/drafting';
import type { TugaChange, TugaSettings } from '../../domain/tuga';
import { LLM_PROVIDERS, stubApi } from '../../testing';
import { SettingsPage } from './SettingsPage';

const WORKSPACE = { id: 'w1', name: 'Acme Product', description: '', sourceCount: 0, createdAt: '2026-11-18T12:00:00Z' };
const CONXIST = 'Help the person with their work in this workspace.';
const TUGA: TugaSettings = {
  revision: 0, ready: true, model: { provider: 'anthropic', model: 'claude-sonnet-5-5', effort: 'MEDIUM' },
  modelPicked: false, prompt: CONXIST, conxistPrompt: CONXIST, promptEdited: false, promptChangedAt: null,
  maxPrompt: 4000, maxMessages: 40, maxMessage: 4000,
};

let revision = 0;
let draftingRevision = 0;
const GUIDE = 'Agents\n- Purpose: one sentence.';
const SUGGESTED = 'Give each agent one job.';
const DRAFTING: DraftingSettings = {
  revision: 0, enabled: true, agentsReady: true, skillsReady: true,
  model: { provider: 'anthropic', model: 'claude-sonnet-5-5', effort: 'MEDIUM' }, modelPicked: false,
  draftAgents: true, draftSkills: true, writingRules: SUGGESTED, writingRulesEdited: false, suggestedWritingRules: SUGGESTED,
  moreWritingRules: ['Keep instructions short.'], guide: GUIDE, conxistGuide: GUIDE, guideEdited: false,
  guideChangedAt: null, maxWritingRules: 2000, maxGuide: 6000, maxBrief: 1000,
};

/** What the API answers to a drafting save: an empty or missing guide is ConXist's, no provider is Tuga's model. */
function savedDrafting(change: DraftingChange): DraftingSettings {
  draftingRevision += 1;
  const edited = change.guide !== null && change.guide.trim() !== '' && change.guide !== GUIDE;
  const picked = change.provider !== null;
  const rules = change.writingRules === null ? SUGGESTED : change.writingRules.trim();
  return {
    ...DRAFTING, revision: draftingRevision, enabled: change.enabled, draftAgents: change.draftAgents,
    draftSkills: change.draftSkills, writingRules: rules, writingRulesEdited: rules !== SUGGESTED, modelPicked: picked,
    model: picked ? { provider: change.provider!, model: change.model!, effort: change.effort as 'LOW' } : DRAFTING.model,
    guideEdited: edited, guide: edited ? change.guide! : GUIDE, guideChangedAt: edited ? '2026-11-29T09:00:00Z' : null,
  };
}

/** What the API answers to a save, as the server does: an empty or missing prompt is ConXist's. */
function saved(change: TugaChange): TugaSettings {
  revision += 1;
  const edited = change.prompt !== null && change.prompt.trim() !== '' && change.prompt !== CONXIST;
  const picked = change.provider !== null;
  return {
    ...TUGA, revision, modelPicked: picked,
    model: picked ? { provider: change.provider!, model: change.model!, effort: change.effort as 'LOW' } : TUGA.model,
    promptEdited: edited, prompt: edited ? change.prompt! : CONXIST,
    promptChangedAt: edited ? '2026-11-28T17:00:00Z' : null,
  };
}

function open() {
  revision = 0;
  draftingRevision = 0;
  const calls = stubApi({
    'GET /api/tuga/drafting': () => ({ body: DRAFTING }),
    'PUT /api/tuga/drafting': (init) => {
      const change = JSON.parse(String(init?.body)) as DraftingChange;
      return change.revision === draftingRevision ? { body: savedDrafting(change) }
        : { status: 409, body: { code: 'drafting.changed', detail: 'changed' } };
    },
    'GET /api/tuga': () => ({ body: TUGA }),
    'GET /api/llm-providers': () => ({ body: LLM_PROVIDERS }),
    'PUT /api/tuga': (init) => {
      const change = JSON.parse(String(init?.body)) as TugaChange;
      return change.revision === revision ? { body: saved(change) }
        : { status: 409, body: { code: 'tuga.changed', detail: 'changed' } };
    },
  });
  window.location.hash = '#/settings/tuga';
  const view = render(<SettingsPage workspace={WORKSPACE} onSaved={vi.fn()} canDelete onDeleted={vi.fn()} />);
  const puts = () => calls.filter((call) => call.key === 'PUT /api/tuga')
    .map((call) => JSON.parse(String(call.init?.body)) as TugaChange);
  const draftingPuts = () => calls.filter((call) => call.key === 'PUT /api/tuga/drafting')
    .map((call) => JSON.parse(String(call.init?.body)) as DraftingChange);
  return { ...view, puts, draftingPuts };
}

const card = (name: RegExp) => screen.getByRole('heading', { name }).closest('section')!;

describe('Settings › Tuga', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    window.location.hash = '';
  });

  it('saves Tuga’s model, keeping ConXist’s prompt', async () => {
    const { container, puts } = open();
    expect(await screen.findByRole('heading', { name: /^Model/ })).toBeVisible();
    expect(screen.getByRole('link', { name: 'Tuga' })).toHaveAttribute('aria-current', 'page');
    const model = within(card(/^Model/));
    expect(model.getByText(/Tuga uses where new agents start/)).toBeVisible();
    await userEvent.selectOptions(model.getByLabelText('Model'), 'claude-opus-5-5');
    await userEvent.click(model.getByRole('button', { name: 'Save' }));
    expect(await model.findByText('Saved')).toBeVisible();
    expect(puts()).toEqual([{ revision: 0, provider: 'anthropic', model: 'claude-opus-5-5', effort: 'MEDIUM', prompt: null }]);
    expect(model.queryByText(/Tuga uses where new agents start/)).not.toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('warns before the prompt is edited, saves the workspace’s version, and restores ConXist’s', async () => {
    const { puts } = open();
    const prompt = within(await screen.findByRole('heading', { name: /^Prompt/ }).then((h) => h.closest('section')!));
    expect(prompt.getByText(CONXIST)).toBeVisible();
    expect(prompt.getByRole('link', { name: 'Guardrails' })).toHaveAttribute('href', '#/settings/guardrails');

    await userEvent.click(prompt.getByRole('button', { name: 'Edit' }));
    const warning = screen.getByRole('dialog', { name: /Edit Tuga’s prompt/ });
    expect(warning).toHaveTextContent('Answers may stop saying where they came from');
    await userEvent.click(within(warning).getByRole('button', { name: 'Edit anyway' }));

    const field = prompt.getByLabelText('Tuga’s prompt');
    await userEvent.clear(field);
    await userEvent.type(field, 'Answer in Spanish.');
    await userEvent.click(prompt.getByRole('button', { name: 'Save' }));
    expect(await prompt.findByText('Answer in Spanish.')).toBeVisible();
    expect(prompt.getByText('Edited')).toBeVisible();
    expect(puts().at(-1)).toEqual({ revision: 0, provider: null, model: null, effort: null, prompt: 'Answer in Spanish.' });

    await userEvent.click(prompt.getByRole('button', { name: 'Restore' }));
    await userEvent.click(within(screen.getByRole('dialog', { name: /Restore ConXist’s prompt/ }))
      .getByRole('button', { name: 'Restore' }));
    expect(await prompt.findByText(CONXIST)).toBeVisible();
    expect(puts().at(-1)).toEqual({ revision: 1, provider: null, model: null, effort: null, prompt: null });
  });

  it('saves how Tuga drafts: its own model and only agents', async () => {
    const { container, draftingPuts } = open();
    const drafting = within(await screen.findByRole('heading', { name: 'Assisted creation' })
      .then((h) => h.closest('section')!));
    expect(drafting.getByRole('checkbox', { name: /Tuga drafts agents and skills/ })).toBeChecked();
    expect(drafting.getByRole('button', { name: 'Save' })).toBeDisabled();

    await userEvent.click(drafting.getByRole('radio', { name: 'A model of its own' }));
    await userEvent.selectOptions(drafting.getByLabelText('Model'), 'claude-opus-5-5');
    await userEvent.click(drafting.getByRole('checkbox', { name: 'Skills' }));
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.click(drafting.getByRole('button', { name: 'Save' }));

    expect(await drafting.findByText('Saved')).toBeVisible();
    expect(draftingPuts()).toEqual([{
      revision: 0, enabled: true, provider: 'anthropic', model: 'claude-opus-5-5', effort: 'MEDIUM', draftAgents: true,
      draftSkills: false, writingRules: null, guide: null,
    }]);
  });

  it('starts the writing rules on ConXist’s suggestions, adds one, and resets them', async () => {
    const { container, draftingPuts } = open();
    const rules = within(await screen.findByRole('heading', { name: /Your writing rules/ })
      .then((h) => h.closest('section')!));
    expect(screen.getByRole('heading', { name: /Your writing rules/ })).toHaveTextContent('ConXist’s suggestions');
    const field = rules.getByRole('textbox', { name: 'Rules, one per line' });
    expect(field).toHaveValue(SUGGESTED);

    await userEvent.click(rules.getByRole('button', { name: 'Add: Keep instructions short.' }));
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.click(rules.getByRole('button', { name: 'Save' }));
    expect(await rules.findByText('Saved')).toBeVisible();
    expect(draftingPuts()[0]).toMatchObject({ revision: 0, writingRules: `${SUGGESTED}\nKeep instructions short.` });
    expect(screen.getByRole('heading', { name: /Your writing rules/ })).toHaveTextContent('Edited');

    await userEvent.click(rules.getByRole('button', { name: 'Reset to suggestions' }));
    await userEvent.click(within(screen.getByRole('dialog', { name: 'Reset to ConXist’s suggestions?' }))
      .getByRole('button', { name: 'Reset' }));
    expect(await screen.findByRole('heading', { name: /Your writing rules/ })).toHaveTextContent('ConXist’s suggestions');
    expect(field).toHaveValue(SUGGESTED);
    expect(draftingPuts()[1]).toMatchObject({ revision: 1, writingRules: null });
  });

  it('turns drafting off, and offers Reload when another tab saved first', async () => {
    const { draftingPuts } = open();
    const drafting = within(await screen.findByRole('heading', { name: 'Assisted creation' })
      .then((h) => h.closest('section')!));
    await userEvent.click(drafting.getByRole('checkbox', { name: /Tuga drafts agents and skills/ }));
    expect(drafting.getByText(/New agent and New skill start empty/)).toBeVisible();
    expect(drafting.queryByRole('checkbox', { name: 'Agents' })).not.toBeInTheDocument();
    draftingRevision = 5;
    await userEvent.click(drafting.getByRole('button', { name: 'Save' }));

    expect(await drafting.findByRole('alert')).toHaveTextContent('Assisted creation changed in another tab');
    expect(drafting.getByRole('button', { name: 'Reload' })).toBeVisible();
    expect(draftingPuts()[0]).toMatchObject({ enabled: false, draftAgents: true, draftSkills: true });
  });

  it('warns before the writing guide is edited, saves the workspace’s version, and restores ConXist’s', async () => {
    const { draftingPuts } = open();
    const guide = within(await screen.findByRole('heading', { name: /^Writing guide/ }).then((h) => h.closest('section')!));
    expect(guide.getByText(/Purpose: one sentence/)).toBeVisible();

    await userEvent.click(guide.getByRole('button', { name: 'Edit' }));
    const warning = screen.getByRole('dialog', { name: /Edit ConXist’s writing guide/ });
    expect(warning).toHaveTextContent('Drafts may get longer');
    await userEvent.click(within(warning).getByRole('button', { name: 'Edit anyway' }));
    const field = guide.getByLabelText('The writing guide');
    await userEvent.clear(field);
    await userEvent.type(field, 'Keep drafts under ten lines.');
    await userEvent.click(guide.getByRole('button', { name: 'Save' }));

    expect(await guide.findByText('Keep drafts under ten lines.')).toBeVisible();
    expect(guide.getByText('Edited')).toBeVisible();
    expect(draftingPuts().at(-1)).toMatchObject({ revision: 0, guide: 'Keep drafts under ten lines.' });
    await userEvent.click(guide.getByRole('button', { name: 'Restore' }));
    await userEvent.click(within(screen.getByRole('dialog', { name: /Restore ConXist’s writing guide/ }))
      .getByRole('button', { name: 'Restore' }));
    expect(await guide.findByText(/Purpose: one sentence/)).toBeVisible();
    expect(draftingPuts().at(-1)).toMatchObject({ revision: 1, guide: null });
  });
});
