import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { AgentStorageSettings } from '../../domain/storage';
import { stubApi } from '../../testing';
import { StorageAgentsPage } from './StorageAgentsPage';

const SOURCE = '33333333-3333-3333-3333-333333333333';
const STORAGE = {
  id: 'c1', kind: 'R2', name: 'Cloudflare R2', accountId: 'a'.repeat(32), bucket: 'acme-files', folder: 'conxist/',
  place: 'acme-files/conxist/', accessKeyEnding: 'k', keyEnding: '9f2c', addedAt: '2026-11-29T10:00:00Z', checkedAt: '2026-11-29T10:00:00Z',
};
const SETTINGS: AgentStorageSettings = {
  tools: [
    { tool: 'list_files', allowed: true, changesThings: false, usedBy: [] },
    { tool: 'read_file', allowed: true, changesThings: false, usedBy: ['Weekly digest'] },
    { tool: 'write_file', allowed: false, changesThings: true, usedBy: [] },
    { tool: 'delete_file', allowed: false, changesThings: true, usedBy: [] },
  ],
  folders: [{ path: `${SOURCE}/`, writable: false, source: 'Q3 planning', usedBy: ['Weekly digest'] }],
};

describe('What agents may do in the workspace’s storage', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('ticks a tool that changes files only after a warning, and keeps what agents use', async () => {
    const calls = stubApi({
      'GET /api/storage': () => ({ body: STORAGE }),
      'GET /api/storage/agents': () => ({ body: SETTINGS }),
      'GET /api/sources': () => ({ body: [] }),
      'PUT /api/storage/agents/tools': (init) => {
        const { tools } = JSON.parse(String(init?.body)) as { tools: string[] };
        return { body: { ...SETTINGS, tools: SETTINGS.tools.map((tool) => ({ ...tool, allowed: tools.includes(tool.tool) })) } };
      },
    });
    const { container } = render(<StorageAgentsPage />);

    expect(await screen.findByRole('heading', { name: 'Cloudflare R2' })).toBeInTheDocument();
    expect(screen.getByRole('checkbox', { name: 'Allow read_file' })).toBeDisabled();
    expect(screen.getByText('Used by Weekly digest. Turn it off in those agents first.')).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(screen.getByRole('checkbox', { name: 'Allow write_file' }));
    expect(screen.getByText(/ConXist can’t undo a change to acme-files\/conxist\//)).toBeInTheDocument();
    expect(calls.some((call) => call.key === 'PUT /api/storage/agents/tools')).toBe(false);
    await userEvent.click(screen.getByRole('button', { name: 'Allow this tool' }));
    expect(await screen.findByRole('checkbox', { name: 'Allow write_file' })).toBeChecked();
    expect(JSON.parse(String(calls.find((call) => call.key === 'PUT /api/storage/agents/tools')?.init?.body)))
      .toEqual({ tools: ['list_files', 'read_file', 'write_file'] });
  });

  it('lists the folders agents may reach, a source’s as read only, and adds one agents may write to', async () => {
    let added: AgentStorageSettings = SETTINGS;
    const calls = stubApi({
      'GET /api/storage': () => ({ body: STORAGE }),
      'GET /api/storage/agents': () => ({ body: SETTINGS }),
      'GET /api/sources': () => ({ body: [] }),
      'PUT /api/storage/agents/folders': (init) => {
        const { path, writable } = JSON.parse(String(init?.body)) as { path: string; writable: boolean };
        added = { ...SETTINGS, folders: [...SETTINGS.folders, { path, writable, source: null, usedBy: [] }] };
        return { body: added };
      },
      [`DELETE /api/storage/agents/folders?path=${encodeURIComponent(`${SOURCE}/`)}`]: () => ({
        status: 409, body: { code: 'storage.folder-in-use', detail: 'In use.' } }),
    });
    render(<StorageAgentsPage />);

    const folders = await screen.findByRole('region', { name: 'Folders agents may reach' });
    const row = within(folders).getByText('Uploads · Q3 planning').closest('li') as HTMLElement;
    expect(within(row).getByText('Read only')).toBeInTheDocument();
    expect(within(row).queryByRole('checkbox')).not.toBeInTheDocument();
    expect(within(row).getByText('Used by Weekly digest')).toBeInTheDocument();

    await userEvent.click(within(row).getByRole('button', { name: 'Remove Uploads · Q3 planning' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('An agent uses this folder. Take it off that agent first.');

    await userEvent.type(within(folders).getByRole('textbox', { name: 'Add a folder' }), ' /agents//digests ');
    await userEvent.click(within(folders).getByRole('button', { name: 'Add' }));
    expect(await within(folders).findByText('agents/digests/')).toBeInTheDocument();
    expect(JSON.parse(String(calls.find((call) => call.key === 'PUT /api/storage/agents/folders')?.init?.body)))
      .toEqual({ path: 'agents/digests/', writable: true });
    expect(within(folders).getByRole('checkbox', { name: 'Agents may write in agents/digests/' })).toBeChecked();
  });
});
