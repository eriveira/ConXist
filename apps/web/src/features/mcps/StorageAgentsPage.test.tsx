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
    { tool: 'list_files', allowed: true, changesThings: false, usedBy: [], tuga: false },
    { tool: 'read_file', allowed: true, changesThings: false, usedBy: ['Weekly digest'], tuga: false },
    { tool: 'write_file', allowed: false, changesThings: true, usedBy: [], tuga: false },
    { tool: 'delete_file', allowed: false, changesThings: true, usedBy: [], tuga: false },
  ],
  folders: [{ path: `${SOURCE}/`, writable: false, source: 'Q3 planning', usedBy: ['Weekly digest'], tuga: false }],
};

describe('What agents may do in the workspace’s storage', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('keeps the folders and points to Settings › ConXist tools for the tools', async () => {
    stubApi({
      'GET /api/storage': () => ({ body: STORAGE }),
      'GET /api/storage/agents': () => ({ body: SETTINGS }),
      'GET /api/sources': () => ({ body: [] }),
    });
    const { container } = render(<StorageAgentsPage />);

    expect(await screen.findByRole('heading', { name: 'Cloudflare R2' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Settings › ConXist tools' })).toHaveAttribute('href', '#/settings/tools');
    expect(screen.queryByRole('checkbox', { name: /^Allow / })).not.toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('lists the folders agents may reach, a source’s as read only, and adds one agents may write to', async () => {
    let added: AgentStorageSettings = SETTINGS;
    const calls = stubApi({
      'GET /api/storage': () => ({ body: STORAGE }),
      'GET /api/storage/agents': () => ({ body: SETTINGS }),
      'GET /api/sources': () => ({ body: [] }),
      'PUT /api/storage/agents/folders': (init) => {
        const { path, writable } = JSON.parse(String(init?.body)) as { path: string; writable: boolean };
        added = { ...SETTINGS, folders: [...SETTINGS.folders, { path, writable, source: null, usedBy: [], tuga: false }] };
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

  it('lets Tuga write only in a folder agents may write to, never a source’s', async () => {
    const drafts = { path: 'drafts/', writable: true, source: null, usedBy: [], tuga: false };
    const contracts = { path: 'contracts/', writable: false, source: null, usedBy: [], tuga: false };
    const calls = stubApi({
      'GET /api/storage': () => ({ body: STORAGE }),
      'GET /api/storage/agents': () => ({ body: { ...SETTINGS, folders: [...SETTINGS.folders, drafts, contracts] } }),
      'GET /api/sources': () => ({ body: [] }),
      'PUT /api/storage/agents/tuga-folders': (init) => {
        const { on } = JSON.parse(String(init?.body)) as { on: boolean };
        return { body: { ...SETTINGS, folders: [...SETTINGS.folders, { ...drafts, tuga: on }, contracts] } };
      },
    });
    const { container } = render(<StorageAgentsPage />);

    const folders = await screen.findByRole('region', { name: 'Folders agents may reach' });
    const source = within(folders).getByText('Uploads · Q3 planning').closest('li') as HTMLElement;
    expect(within(source).queryByRole('checkbox', { name: /^Tuga/ })).not.toBeInTheDocument();
    expect(within(folders).queryByRole('checkbox', { name: 'Tuga may write in contracts/' })).not.toBeInTheDocument();
    const box = within(folders).getByRole('checkbox', { name: 'Tuga may write in drafts/' });
    expect(box).not.toBeChecked();

    await userEvent.click(box);

    expect(await within(folders).findByRole('checkbox', { name: 'Tuga may write in drafts/' })).toBeChecked();
    expect(JSON.parse(String(calls.find((call) => call.key === 'PUT /api/storage/agents/tuga-folders')?.init?.body)))
      .toEqual({ path: 'drafts/', on: true });
    expect(screen.getByText(/asks you in the chat before each change/)).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });
});
