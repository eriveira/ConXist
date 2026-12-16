import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { KnowledgeChange, KnowledgeSettings, KnowledgeStatus } from '../../domain/knowledge';
import { choose, stubApi } from '../../testing';
import { SettingsPage } from './SettingsPage';

const WORKSPACE = { id: 'w1', name: 'Acme Product', description: '', sourceCount: 0, createdAt: '2026-11-18T12:00:00Z' };
const SOURCE = '11111111-1111-1111-1111-111111111111';
const SETTINGS: KnowledgeSettings = {
  model: 'text-embedding-3-small', passageTokens: 400, overlapTurns: 1, results: 10, lowestMatch: 0.3, titleInFront: true,
  revision: 0, models: ['text-embedding-3-small', 'text-embedding-3-large'],
  limits: { minPassageTokens: 200, maxPassageTokens: 1000, maxOverlapTurns: 3, minResults: 1, maxResults: 20, maxQuestion: 1000 },
};
const STATUS: KnowledgeStatus = {
  ready: true, model: 'text-embedding-3-small', meetings: 62, indexed: 62, waiting: 0, failed: [], stopped: null,
  sources: [{ sourceId: SOURCE, name: 'Plaud · alex@acme.test', searched: true, meetings: 62, indexed: 62, passages: 400 }],
};

function open() {
  let revision = 0;
  const calls = stubApi({
    'GET /api/knowledge/settings': () => ({ body: SETTINGS }),
    'GET /api/knowledge/status': () => ({ body: STATUS }),
    'PUT /api/knowledge/settings': (init) => {
      const change = JSON.parse(String(init?.body)) as KnowledgeChange;
      if (change.revision !== revision) return { status: 409, body: { code: 'knowledge.changed', detail: 'changed' } };
      revision += 1;
      return { body: { ...SETTINGS, ...change, revision } };
    },
    [`PUT /api/knowledge/sources/${SOURCE}`]: () => ({ status: 204, body: null }),
    'POST /api/knowledge/reindex': () => ({ status: 202, body: null }),
  });
  window.location.hash = '#/settings/knowledge';
  const view = render(<SettingsPage workspace={WORKSPACE} onSaved={vi.fn()} canDelete onDeleted={vi.fn()} />);
  const sent = (key: string) => calls.filter((call) => call.key === key).map((call) => JSON.parse(String(call.init?.body ?? 'null')));
  return { ...view, sent };
}

const card = (name: string) => within(screen.getByRole('heading', { name }).closest('section')!);

describe('Settings › Knowledge', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    window.location.hash = '';
  });

  it('saves how searches answer at once, with no re-index', async () => {
    const { sent, container } = open();
    await screen.findByRole('heading', { name: 'Embedding model' });
    const passages = card('Passages');
    expect(screen.getByRole('link', { name: 'Knowledge' })).toHaveAttribute('aria-current', 'page');
    const results = card('Passages').getByLabelText('Results per search');
    await userEvent.clear(results);
    await userEvent.type(results, '8');
    await userEvent.click(passages.getByRole('button', { name: 'Save' }));
    expect(await passages.findByText('Saved')).toBeVisible();
    expect(sent('PUT /api/knowledge/settings')).toEqual([{ model: 'text-embedding-3-small', passageTokens: 400, overlapTurns: 1,
      results: 8, lowestMatch: 0.3, titleInFront: true, revision: 0 }]);
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('asks before a change that indexes every meeting again', async () => {
    const { sent } = open();
    await choose(await screen.findByLabelText('Model'), 'text-embedding-3-large');
    await choose(card('Passages').getByLabelText('Overlap'), 'None');
    await userEvent.click(card('Passages').getByRole('button', { name: 'Save' }));
    const dialog = screen.getByRole('dialog', { name: 'Save and re-index?' });
    expect(sent('PUT /api/knowledge/settings')).toEqual([]);
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save and re-index' }));
    expect(await card('Passages').findByText('Saved')).toBeVisible();
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(sent('PUT /api/knowledge/settings')).toMatchObject([{ model: 'text-embedding-3-large', overlapTurns: 0 }]);
  });

  it('keeps a value outside its range from being saved', async () => {
    open();
    const size = await screen.findByLabelText('Passage size (tokens)');
    await userEvent.clear(size);
    await userEvent.type(size, '50');
    expect(size).toHaveAttribute('aria-invalid', 'true');
    expect(card('Passages').getByRole('button', { name: 'Save' })).toBeDisabled();
  });

  it('asks before a source stops being searched, and re-indexes on request', async () => {
    const { sent } = open();
    await screen.findByRole('heading', { name: 'Sources searched' });
    const sources = card('Sources searched');
    await userEvent.click(await sources.findByRole('switch', { name: 'Search Plaud · alex@acme.test' }));
    const dialog = screen.getByRole('dialog', { name: 'Stop searching Plaud · alex@acme.test?' });
    await userEvent.click(within(dialog).getByRole('button', { name: 'Stop searching' }));
    expect(await sources.findByRole('switch', { name: 'Search Plaud · alex@acme.test' })).toHaveAttribute('aria-checked', 'false');
    expect(sent(`PUT /api/knowledge/sources/${SOURCE}`)).toEqual([{ searched: false }]);

    await userEvent.click(sources.getByRole('button', { name: 'Re-index' }));
    await userEvent.click(within(screen.getByRole('dialog', { name: 'Re-index every meeting?' }))
      .getByRole('button', { name: 'Re-index' }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(sent('POST /api/knowledge/reindex')).toHaveLength(1);
  });
});
