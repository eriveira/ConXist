import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { AgentToolUse, ConxistToolSwitch } from '../../domain/agents';
import type { AgentStorageSettings } from '../../domain/storage';
import { stubApi } from '../../testing';
import { SettingsPage } from './SettingsPage';

const WORKSPACE = { id: 'w1', name: 'Acme Product', description: '', sourceCount: 1, createdAt: '2026-11-18T12:00:00Z' };
const TOOLS: ConxistToolSwitch[] = [
  { tool: 'LIST_SOURCES', toolName: 'conxist.list_sources', readOnly: true, agents: true, tuga: true },
  { tool: 'LIST_MEETINGS', toolName: 'conxist.list_meetings', readOnly: true, agents: true, tuga: true },
  { tool: 'GET_TRANSCRIPT', toolName: 'conxist.get_transcript', readOnly: true, agents: true, tuga: true },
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
    { tool: 'list_files', allowed: true, changesThings: false, usedBy: ['Release planner'], tuga: false },
    { tool: 'read_file', allowed: true, changesThings: false, usedBy: [], tuga: false },
    { tool: 'write_file', allowed: true, changesThings: true, usedBy: [], tuga: false },
    { tool: 'delete_file', allowed: false, changesThings: true, usedBy: [], tuga: false },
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
      'GET /api/agents/tools/switches': () => ({ body: TOOLS }),
      'GET /api/agents/tools/uses': () => ({ body: USES }),
      'GET /api/storage': () => ({ body: STORAGE }),
      'GET /api/storage/agents': () => ({ body: STORAGE_TOOLS }),
    });
    const { container } = open();

    const meetings = await screen.findByRole('region', { name: 'Meetings and documents' });
    expect(screen.getByRole('link', { name: 'ConXist tools' })).toHaveAttribute('aria-current', 'page');
    const transcript = within(meetings).getAllByRole('listitem')[2];
    expect(transcript).toHaveTextContent('Read a transcript');
    expect(within(transcript).getByRole('switch', { name: 'Agents may use Read a transcript' })).toBeChecked();
    expect(within(transcript).getByRole('switch', { name: 'Tuga may use Read a transcript' })).toBeChecked();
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
    expect(within(rows[0]).getByRole('switch', { name: 'Agents may use List files' })).toBeChecked();
    expect(within(rows[0]).getByRole('switch', { name: 'Tuga may use List files' })).not.toBeChecked();
    expect(rows[0]).toHaveTextContent('Release planner');
    expect(within(rows[3]).getByRole('switch', { name: 'Agents may use Delete a file' })).not.toBeChecked();
    expect(within(rows[3]).getByRole('switch', { name: 'Tuga may use Delete a file' })).not.toBeChecked();
    expect(rows[3]).toHaveTextContent('Tuga asks you in the chat before each change');
    expect(rows[3]).toHaveTextContent('Changes files');
    expect(within(storage).getByRole('link', { name: 'the storage card’s Agents page' }))
      .toHaveAttribute('href', '#/settings/mcps/storage');
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('keeps a tool an agent uses on for agents, naming the agents, and switches the others', async () => {
    const calls = stubApi({
      'GET /api/agents/tools/switches': () => ({ body: TOOLS }),
      'GET /api/agents/tools/uses': () => ({ body: USES }),
      'GET /api/storage': () => ({ status: 204, body: null }),
      'PUT /api/agents/tools/switches/LIST_SOURCES': (init) => {
        const { agents, tuga } = JSON.parse(String(init?.body)) as { agents: boolean; tuga: boolean };
        return { body: TOOLS.map((tool) => (tool.tool === 'LIST_SOURCES' ? { ...tool, agents, tuga } : tool)) };
      },
    });
    open();

    const meetings = await screen.findByRole('region', { name: 'Meetings and documents' });
    const [sources, , transcript] = within(meetings).getAllByRole('listitem');
    await userEvent.click(within(transcript).getByRole('switch', { name: 'Agents may use Read a transcript' }));
    expect(within(transcript).getByRole('status'))
      .toHaveTextContent('Meeting notes and Weekly digest use this tool, so it stays on for agents.');
    expect(within(within(transcript).getByRole('status')).getByRole('link', { name: 'Weekly digest' }))
      .toHaveAttribute('href', '#/agents/a2');
    expect(calls.some((call) => call.key.startsWith('PUT'))).toBe(false);

    await userEvent.click(within(sources).getByRole('switch', { name: 'Tuga may use List sources' }));
    expect(await within(sources).findByRole('switch', { name: 'Tuga may use List sources' })).not.toBeChecked();
    expect(JSON.parse(String(calls.find((call) => call.key === 'PUT /api/agents/tools/switches/LIST_SOURCES')?.init?.body)))
      .toEqual({ agents: true, tuga: false });
    expect(within(sources).queryByRole('link', { name: 'Tuga' })).not.toBeInTheDocument();
  });

  it('asks before agents may use a storage tool that changes files, and lets Tuga read storage', async () => {
    const calls = stubApi({
      'GET /api/agents/tools/switches': () => ({ body: TOOLS }),
      'GET /api/agents/tools/uses': () => ({ body: [] }),
      'GET /api/storage': () => ({ body: STORAGE }),
      'GET /api/storage/agents': () => ({ body: STORAGE_TOOLS }),
      'PUT /api/storage/agents/tools': (init) => {
        const { tools } = JSON.parse(String(init?.body)) as { tools: string[] };
        return { body: { ...STORAGE_TOOLS, tools: STORAGE_TOOLS.tools.map((tool) => ({ ...tool, allowed: tools.includes(tool.tool) })) } };
      },
      'PUT /api/storage/agents/tuga-tools': (init) => {
        const { tools } = JSON.parse(String(init?.body)) as { tools: string[] };
        return { body: { ...STORAGE_TOOLS, tools: STORAGE_TOOLS.tools.map((tool) => ({ ...tool, tuga: tools.includes(tool.tool) })) } };
      },
    });
    open();

    const storage = await screen.findByRole('region', { name: 'Your storage · Cloudflare R2, acme-files/conxist/' });
    const rows = within(storage).getAllByRole('listitem');
    await userEvent.click(within(rows[3]).getByRole('switch', { name: 'Agents may use Delete a file' }));
    expect(within(rows[3]).getByRole('group', { name: 'Let agents use Delete a file?' })).toHaveFocus();
    expect(calls.some((call) => call.key === 'PUT /api/storage/agents/tools')).toBe(false);
    await userEvent.click(within(rows[3]).getByRole('button', { name: 'Allow this tool' }));
    expect(await within(rows[3]).findByRole('switch', { name: 'Agents may use Delete a file' })).toBeChecked();
    await waitFor(() => expect(within(rows[3]).getByRole('switch', { name: 'Agents may use Delete a file' })).toHaveFocus());
    expect(JSON.parse(String(calls.find((call) => call.key === 'PUT /api/storage/agents/tools')?.init?.body)))
      .toEqual({ tools: ['list_files', 'read_file', 'write_file', 'delete_file'] });

    await userEvent.click(within(rows[1]).getByRole('switch', { name: 'Tuga may use Read a file' }));
    expect(await within(rows[1]).findByRole('switch', { name: 'Tuga may use Read a file' })).toBeChecked();
    expect(JSON.parse(String(calls.find((call) => call.key === 'PUT /api/storage/agents/tuga-tools')?.init?.body)))
      .toEqual({ tools: ['read_file'] });
  });

  it('asks before Tuga may change files, and Keep it off leaves the switch off', async () => {
    const calls = stubApi({
      'GET /api/agents/tools/switches': () => ({ body: TOOLS }),
      'GET /api/agents/tools/uses': () => ({ body: [] }),
      'GET /api/storage': () => ({ body: STORAGE }),
      'GET /api/storage/agents': () => ({ body: STORAGE_TOOLS }),
      'PUT /api/storage/agents/tuga-tools': (init) => {
        const { tools } = JSON.parse(String(init?.body)) as { tools: string[] };
        return { body: { ...STORAGE_TOOLS, tools: STORAGE_TOOLS.tools.map((tool) => ({ ...tool, tuga: tools.includes(tool.tool) })) } };
      },
    });
    const { container } = open();

    const storage = await screen.findByRole('region', { name: 'Your storage · Cloudflare R2, acme-files/conxist/' });
    const rows = within(storage).getAllByRole('listitem');
    expect(within(rows[2]).getByRole('link', { name: 'the folders you tick for it' }))
      .toHaveAttribute('href', '#/settings/mcps/storage');
    const tuga = within(rows[2]).getByRole('switch', { name: 'Tuga may use Write a file' });
    await userEvent.click(tuga);
    expect(within(rows[2]).getByRole('group', { name: 'Let Tuga change files?' })).toHaveFocus();
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.click(within(rows[2]).getByRole('button', { name: 'Keep it off' }));
    expect(calls.some((call) => call.key === 'PUT /api/storage/agents/tuga-tools')).toBe(false);
    await waitFor(() => expect(within(rows[2]).getByRole('switch', { name: 'Tuga may use Write a file' })).toHaveFocus());

    await userEvent.click(within(rows[2]).getByRole('switch', { name: 'Tuga may use Write a file' }));
    await userEvent.click(within(rows[2]).getByRole('button', { name: 'Allow for Tuga' }));
    expect(await within(rows[2]).findByRole('switch', { name: 'Tuga may use Write a file' })).toBeChecked();
    expect(JSON.parse(String(calls.find((call) => call.key === 'PUT /api/storage/agents/tuga-tools')?.init?.body)))
      .toEqual({ tools: ['write_file'] });
  });

  it('offers to connect storage when the workspace has none', async () => {
    stubApi({
      'GET /api/agents/tools/switches': () => ({ body: TOOLS }),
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
      'GET /api/agents/tools/switches': () => ({ body: TOOLS }),
      'GET /api/agents/tools/uses': () => ({ body: [] }),
      'GET /api/storage': () => ({ status: 500, body: {} }),
    });
    open();

    const storage = await screen.findByRole('region', { name: 'Your storage' });
    expect(within(storage).getByRole('alert')).toHaveTextContent('We couldn’t read your storage’s tools.');
    expect(screen.getByRole('region', { name: 'Meetings and documents' })).toHaveTextContent('Read a transcript');
  });

  it('says when the tools can’t be read, and tries again', async () => {
    stubApi({ 'GET /api/agents/tools/switches': () => ({ status: 500, body: {} }) });
    open();

    expect(await screen.findByRole('alert')).toHaveTextContent('Retry');
  });
});
