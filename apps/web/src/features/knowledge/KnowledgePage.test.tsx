import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import { setRequestWorkspace } from '../../api/client';
import type { KnowledgeAnswer, KnowledgeStatus } from '../../domain/knowledge';
import { stubApi } from '../../testing';
import { KnowledgePage } from './KnowledgePage';

const SOURCE = '11111111-1111-1111-1111-111111111111';
const STATUS: KnowledgeStatus = {
  ready: true, model: 'text-embedding-3-small', meetings: 2, indexed: 2, waiting: 0, failed: [], stopped: null,
  sources: [{ sourceId: SOURCE, name: 'Plaud · alex@acme.test', searched: true, meetings: 2, indexed: 2, passages: 9 }],
};
const MEETINGS = [
  { id: 'm1', sourceId: SOURCE, title: 'Billing sync', mediaType: 'text/markdown', sizeBytes: 10, origin: 'RECORDING', textLength: 10,
    capturedAt: '2026-12-10T10:00:00Z', recordedAt: '2026-12-09T10:00:00Z', lengthSeconds: 1900, speakerCount: 2 },
  { id: 'm2', sourceId: SOURCE, title: 'Customer call with Northwind', mediaType: 'text/markdown', sizeBytes: 10, origin: 'RECORDING',
    textLength: 10, capturedAt: '2026-12-12T10:00:00Z', recordedAt: '2026-12-12T09:00:00Z', lengthSeconds: 2460, speakerCount: 3 },
];
const ANSWER: KnowledgeAnswer = {
  outcome: 'ANSWERED', answer: 'Ana owns monthly billing [1]. Northwind pays by card [2] [9].',
  passages: [
    { sourceId: SOURCE, meetingId: 'm1', title: 'Billing sync', recordedAt: '2026-12-09T10:00:00Z', from: '00:04:10',
      to: '00:06:00', text: 'Ana: I own monthly billing.', score: 0.8 },
    { sourceId: SOURCE, meetingId: 'm2', title: 'Customer call with Northwind', recordedAt: '2026-12-12T09:00:00Z', from: '',
      to: '', text: 'They pay by card.', score: 0.6 },
  ],
  requestsFound: [], model: 'claude-sonnet-5-5', millis: 900,
};

function open(status: KnowledgeStatus = STATUS, answer: KnowledgeAnswer = ANSWER) {
  setRequestWorkspace('w1');
  window.localStorage.clear();
  const calls = stubApi({
    'GET /api/knowledge/status': () => ({ body: status }),
    [`GET /api/sources/${SOURCE}/documents`]: () => ({ body: MEETINGS }),
    'POST /api/knowledge/ask': () => ({ body: answer }),
  });
  const asked = () => calls.filter((call) => call.key === 'POST /api/knowledge/ask')
    .map((call) => JSON.parse(String(call.init?.body)) as { question: string; earlier: unknown[] });
  return { ...render(<KnowledgePage />), asked };
}

describe('Knowledge', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    setRequestWorkspace(null);
  });

  it('invites a question and shows what can be asked about', async () => {
    const { container } = open();
    expect(screen.getByRole('heading', { level: 1, name: 'Knowledge' })).toBeVisible();
    expect(screen.getByLabelText('Question about your meetings')).toBeVisible();
    const sources = await screen.findByRole('region', { name: 'Sources' });
    expect(within(sources).getByRole('link', { name: /Plaud · alex@acme.test.*2 meetings/ }))
      .toHaveAttribute('href', `#/sources/${SOURCE}`);
    const latest = await screen.findByRole('region', { name: 'Latest meetings' });
    expect(within(latest).getAllByRole('link').map((link) => link.querySelector('b')?.textContent))
      .toEqual(['Customer call with Northwind', 'Billing sync']);
    expect(screen.queryByRole('status', { name: /Indexing/ })).not.toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('answers with numbered citations that point to their passages, and carries on with a follow-up', async () => {
    const { asked, container } = open();
    await userEvent.type(screen.getByLabelText('Question about your meetings'), 'Who owns billing?');
    await userEvent.click(screen.getByRole('button', { name: 'Ask' }));

    const answer = await screen.findByRole('article', { name: 'Who owns billing?' });
    expect(within(answer).getByRole('link', { name: 'Passage 1' })).toHaveAttribute('href', '#kn-0-p1');
    expect(within(answer).getByRole('link', { name: 'Passage 2' })).toBeVisible();
    expect(within(answer).getByText(/\[9\]/)).toBeVisible();
    const from = within(answer).getByRole('region', { name: 'From' });
    expect(within(from).getAllByRole('listitem')).toHaveLength(2);
    expect(within(from).getByText(/00:04:10–00:06:00/)).toBeVisible();
    await userEvent.click(within(answer).getByRole('link', { name: 'Passage 1' }));
    expect(document.getElementById('kn-0-p1')).toHaveFocus();

    await userEvent.type(screen.getByLabelText('Follow-up question'), 'And Northwind?');
    await userEvent.click(screen.getByRole('button', { name: 'Ask' }));
    expect(await screen.findByRole('article', { name: 'And Northwind?' })).toBeVisible();
    expect(asked()).toEqual([
      { question: 'Who owns billing?', earlier: [] },
      { question: 'And Northwind?', earlier: [{ fromPerson: true, text: 'Who owns billing?' }, { fromPerson: false, text: ANSWER.answer }] },
    ]);
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(screen.getByRole('button', { name: 'New question' }));
    expect(screen.queryByRole('article')).not.toBeInTheDocument();
    expect(screen.getByRole('group', { name: 'Recent questions' })).toHaveTextContent('And Northwind?Who owns billing?');
  });

  it('says so when nothing matches', async () => {
    open(STATUS, { ...ANSWER, answer: null, passages: [] });
    await userEvent.type(screen.getByLabelText('Question about your meetings'), 'Mars?');
    await userEvent.click(screen.getByRole('button', { name: 'Ask' }));
    expect(await screen.findByText('Nothing in your meetings matches this question.')).toBeVisible();
  });

  it('asks for OpenAI when the workspace has no key', async () => {
    open({ ...STATUS, ready: false });
    expect(await screen.findByRole('heading', { name: 'Connect OpenAI to search meetings' })).toBeVisible();
    expect(screen.getByRole('link', { name: 'Open LLM providers' })).toHaveAttribute('href', '#/settings/llm');
    expect(screen.queryByLabelText('Question about your meetings')).not.toBeInTheDocument();
  });

  it('shows indexing only as a pop-up, with details per source', async () => {
    const { container } = open({ ...STATUS, meetings: 86, indexed: 41, waiting: 45,
      sources: [{ ...STATUS.sources[0], meetings: 86, indexed: 41 }] });
    expect(await screen.findByText('Indexing meetings · 41 of 86')).toBeVisible();
    await userEvent.click(screen.getByRole('button', { name: 'Details' }));
    const dialog = screen.getByRole('dialog', { name: 'Indexing meetings' });
    expect(within(dialog).getByRole('progressbar', { name: 'Meetings indexed' })).toHaveAttribute('aria-valuenow', '41');
    expect(within(dialog).getByText('Plaud · alex@acme.test').nextSibling).toHaveTextContent('41 of 86');
    expect(within(dialog).getByText('text-embedding-3-small')).toBeVisible();
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.click(within(dialog).getAllByRole('button', { name: 'Close' }).at(-1)!);
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });
});
