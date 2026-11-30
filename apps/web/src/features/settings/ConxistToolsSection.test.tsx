import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { AgentToolInfo, AgentToolUse } from '../../domain/agents';
import type { AgentStorageSettings } from '../../domain/storage';
import { stubApi } from '../../testing';
import { SettingsPage } from './SettingsPage';

const WORKSPACE = { id: 'w1', name: 'Acme Product', description: '', sourceCount: 1, createdAt: '2026-11-18T12:00:00Z' };
const TOOLS: AgentToolInfo[] = [
  { id: 'LIST_SOURCES', toolName: 'conxist.list_sources', readOnly: true },
  { id: 'LIST_MEETINGS', toolName: 'conxist.list_meetings', readOnly: true },
  { id: 'GET_TRANSCRIPT', toolName: 'conxist.get_transcript', readOnly: true },
];
const USES: AgentToolUse[] = [
  { tool: 'GET_TRANSCRIPT', agentId: 'a1', agentName: 'Meeting notes', where: 'BOTH', archived: false },
  { tool: 'GET_TRANSCRIPT', agentId: 'a2', agentName: 'Weekly digest', where: 'DRAFT', archived: true },
];
const STORAGE = {
  id: 'c1', kind: 'R2', name: 'Cloudflare R2', accountId: 'a'.repeat(32), bucket: 'acme-files', folder: 'conxist/',
  place: 'acme-files/conxist/', accessKeyEnding: 'k', keyEnding: '9f2c', addedAt: '2026-11-29T10:00:00Z', checkedAt: '2026-11-29T10:00:00Z',
};
const STORAGE_TOOLS: AgentStorageSettings = {
  tools: [
    { tool: 'list_files', allowed: true, changesThings: false, usedBy: ['Release planner'] },
    { tool: 'read_file', allowed: true, changesThings: false, usedBy: [] },
    { tool: 'write_file', allowed: true, changesThings: true, usedBy: [] },
    { tool: 'delete_file', allowed: false, changesThings: true, usedBy: [] },
  ],
  folders: [],
};

function open() {
  window.location.hash = '#/settings/tools';
  return render(<SettingsPage workspace={WORKSPACE} onSaved={vi.fn()} canDelete onDeleted={vi.fn()} />);
}

describe('ConxistToolsSection', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    window.location.hash = '';
  });

  it('lists ConXist’s own tools with who uses each, and the storage tools as the storage card sets them', async () => {
    stubApi({
      'GET /api/agents/tools': () => ({ body: TOOLS }),
      'GET /api/agents/tools/uses': () => ({ body: USES }),
      'GET /api/storage': () => ({ body: STORAGE }),
      'GET /api/storage/agents': () => ({ body: STORAGE_TOOLS }),
    });
    const { container } = open();

    const meetings = await screen.findByRole('region', { name: 'Meetings and documents' });
    expect(screen.getByRole('link', { name: 'ConXist tools' })).toHaveAttribute('aria-current', 'page');
    const transcript = within(meetings).getAllByRole('listitem')[2];
    expect(transcript).toHaveTextContent('Read a transcript');
    expect(transcript).toHaveTextContent('Always available');
    expect(within(transcript).getByRole('link', { name: 'Meeting notes' })).toHaveAttribute('href', '#/agents/a1');
    expect(within(transcript).getByRole('link', { name: 'Tuga' })).toHaveAttribute('href', '#/settings/tuga');

    const details = within(transcript).getByRole('button', { name: 'Details of Read a transcript' });
    await userEvent.click(details);
    expect(details).toHaveAttribute('aria-expanded', 'true');
    expect(transcript).toHaveTextContent('conxist.get_transcript');
    expect(transcript).toHaveTextContent('Weekly digest draft, archived');
    expect(transcript).toHaveTextContent('Meeting notes live version and draft');

    const storage = screen.getByRole('region', { name: 'Your storage · Cloudflare R2, acme-files/conxist/' });
    const rows = within(storage).getAllByRole('listitem');
    expect(rows[0]).toHaveTextContent('Agents may use');
    expect(rows[0]).toHaveTextContent('Release planner');
    expect(rows[3]).toHaveTextContent('Not allowed');
    expect(rows[3]).toHaveTextContent('Changes files');
    expect(within(storage).getByRole('link', { name: 'the storage card’s Agents page' }))
      .toHaveAttribute('href', '#/settings/mcps/storage');
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('offers to connect storage when the workspace has none', async () => {
    stubApi({
      'GET /api/agents/tools': () => ({ body: TOOLS }),
      'GET /api/agents/tools/uses': () => ({ body: [] }),
      'GET /api/storage': () => ({ status: 204, body: null }),
    });
    open();

    const storage = await screen.findByRole('region', { name: 'Your storage' });
    expect(storage).toHaveTextContent('No storage connected');
    expect(within(storage).getByRole('link', { name: 'Connect storage' })).toHaveAttribute('href', '#/settings/mcps');
  });

  it('keeps the meeting tools when only the storage can’t be read', async () => {
    stubApi({
      'GET /api/agents/tools': () => ({ body: TOOLS }),
      'GET /api/agents/tools/uses': () => ({ body: [] }),
      'GET /api/storage': () => ({ status: 500, body: {} }),
    });
    open();

    const storage = await screen.findByRole('region', { name: 'Your storage' });
    expect(within(storage).getByRole('alert')).toHaveTextContent('We couldn’t read your storage’s tools.');
    expect(screen.getByRole('region', { name: 'Meetings and documents' })).toHaveTextContent('Read a transcript');
  });

  it('says when the tools can’t be read, and tries again', async () => {
    stubApi({ 'GET /api/agents/tools': () => ({ status: 500, body: {} }) });
    open();

    expect(await screen.findByRole('alert')).toHaveTextContent('Retry');
  });
});
