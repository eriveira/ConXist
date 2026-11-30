import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { StorageConnection, StorageFolder } from '../../domain/storage';
import { stubApi } from '../../testing';
import { StorageView } from './StorageView';

const SOURCE = '11111111-1111-1111-1111-111111111111';
const DOC = '22222222-2222-2222-2222-222222222222';
const STORAGE: StorageConnection = {
  id: 'c1', kind: 'R2', name: 'Cloudflare R2', accountId: 'a'.repeat(32), bucket: 'acme-files', folder: 'conxist/',
  place: 'acme-files/conxist/', accessKeyEnding: 'k', keyEnding: '9f2c', addedAt: '2026-11-29T10:00:00Z', checkedAt: '2026-11-29T10:00:00Z',
};
const TOP: StorageFolder = {
  path: '', place: 'acme-files/conxist/', source: null, writable: true, reading: false, next: null,
  folders: [
    { name: SOURCE, path: `${SOURCE}/`, kind: 'SOURCE', sourceId: SOURCE, label: 'Q3 planning', reading: true },
    { name: '.conxist', path: '.conxist/', kind: 'CONXIST', sourceId: null, label: null, reading: false },
    { name: 'contracts', path: 'contracts/', kind: 'OWN', sourceId: null, label: null, reading: false },
  ],
  files: [{ name: 'retro-ideas.md', path: 'retro-ideas.md', size: 6_144, changedAt: '2026-11-25T18:02:00Z', document: null }],
};
const IN_SOURCE: StorageFolder = {
  path: `${SOURCE}/`, place: 'acme-files/conxist/', writable: true, reading: true, next: 'n1', folders: [],
  source: TOP.folders[0],
  files: [{ name: 'f7a', path: `${SOURCE}/f7a`, size: 1_887_437, changedAt: '2026-11-28T16:40:00Z',
    document: { sourceId: SOURCE, sourceName: 'Q3 planning', documentId: DOC, title: 'Q3 roadmap review.pdf' } }],
};
const q = (path: string, cursor?: string) =>
  `GET /api/storage/files?${new URLSearchParams(cursor ? { path, cursor } : { path }).toString()}`;

describe('The workspace’s storage beside Sources', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('lists the workspace’s folder with source folders named after their source, and opens a file’s own text', async () => {
    stubApi({
      [q('')]: () => ({ body: TOP }),
      'GET /api/storage/files/text?path=retro-ideas.md': () => ({ body: { name: 'retro-ideas.md', text: '# Retro\n<b>Demo Friday</b>', cut: false } }),
    });
    const { container } = render(<StorageView storage={STORAGE} onChanged={() => {}} />);

    expect(await screen.findByRole('button', { name: 'Q3 planning' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Knowledge and memories' })).toBeInTheDocument();
    expect(screen.getByRole('switch', { name: 'Agents can read Q3 planning' })).toBeChecked();
    expect(screen.getByRole('switch', { name: 'Agents can read contracts' })).not.toBeChecked();
    expect(screen.queryByRole('switch', { name: /Knowledge and memories/ })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'contracts' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Close' })).toHaveAttribute('href', '#/sources');
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(screen.getByRole('button', { name: 'retro-ideas.md' }));
    const file = await screen.findByRole('region', { name: 'retro-ideas.md' });
    expect(within(file).getAllByText('Only in the bucket').length).toBeGreaterThan(0);
    expect(within(file).getByText('Not in any source. Agents don’t read it.')).toBeInTheDocument();
    // Plain text: markup in a file is shown as written, never rendered.
    expect(await within(file).findByText(/<b>Demo Friday<\/b>/)).toBeInTheDocument();
    expect(file.querySelector('b')).toBeNull();
  });

  it('opens a source’s folder, shows the text ConXist read for a file, links its document, and loads more', async () => {
    const calls = stubApi({
      [q('')]: () => ({ body: TOP }),
      [q(`${SOURCE}/`)]: () => ({ body: IN_SOURCE }),
      [q(`${SOURCE}/`, 'n1')]: () => ({ body: { ...IN_SOURCE, next: null, files: [
        { name: 'b2', path: `${SOURCE}/b2`, size: 900, changedAt: null, document: null }] } }),
      [`GET /api/sources/${SOURCE}/documents/${DOC}`]: () => ({ body: { id: DOC, sourceId: SOURCE, title: 'Q3 roadmap review.pdf',
        mediaType: 'application/pdf', origin: 'UPLOAD', capturedAt: '2026-11-28T16:40:00Z', editedAt: null,
        text: 'Attendees: Alex, Priya', meeting: null } }),
    });
    render(<StorageView storage={STORAGE} onChanged={() => {}} />);

    await userEvent.click(await screen.findByRole('button', { name: 'Q3 planning' }));
    expect(await screen.findByText(/Agents can read this folder: ConXist reads the text of its files/)).toBeInTheDocument();
    expect(screen.getByRole('switch', { name: 'Agents can read Q3 roadmap review.pdf' })).toBeChecked();
    expect(within(screen.getByRole('navigation', { name: 'Folder' })).getByText('Q3 planning')).toHaveAttribute('aria-current', 'page');

    await userEvent.click(screen.getByRole('button', { name: 'Q3 roadmap review.pdf' }));
    const file = await screen.findByRole('region', { name: 'Q3 roadmap review.pdf' });
    expect(await within(file).findByText('Attendees: Alex, Priya')).toBeInTheDocument();
    expect(within(file).getByRole('link', { name: 'Q3 planning › Q3 roadmap review.pdf' })).toHaveAttribute('href', `#/sources/${SOURCE}`);

    await userEvent.click(screen.getByRole('button', { name: 'Show more' }));
    expect(await screen.findByRole('button', { name: 'b2' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Show more' })).not.toBeInTheDocument();
    expect(calls.map((call) => call.key)).toContain(q(`${SOURCE}/`, 'n1'));
  });

  it('never offers Upload in ConXist’s own folder', async () => {
    stubApi({
      [q('')]: () => ({ body: TOP }),
      [q('.conxist/')]: () => ({ body: { ...TOP, path: '.conxist/', writable: false, folders: [], files: [] } }),
    });
    render(<StorageView storage={STORAGE} onChanged={() => {}} />);
    expect(await screen.findByRole('button', { name: 'Upload' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Knowledge and memories' }));
    expect(await screen.findByText(/ConXist keeps its memories and knowledge here/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Upload' })).not.toBeInTheDocument();
  });

  it('says what to do when R2 won’t list the folder', async () => {
    stubApi({
      [q('')]: () => ({ status: 422, body: { code: 'storage.r2-list-denied', detail: 'R2 said no.' } }),
    });
    render(<StorageView storage={STORAGE} onChanged={() => {}} />);
    expect(await screen.findByRole('alert')).toHaveTextContent('Give the API token Object Read & Write');
    expect(screen.getByRole('link', { name: 'Open Settings › Connections' })).toHaveAttribute('href', '#/settings/mcps');
  });

  it('uploads into the folder open as the files are, and ConXist reads them there when agents can read it', async () => {
    const onChanged = vi.fn();
    let reads = 0;
    const calls = stubApi({
      [q('')]: () => ({ body: TOP }),
      [q(`${SOURCE}/`)]: () => ({ body: IN_SOURCE }),
      'POST /api/storage/files': () => ({ status: 201, body: { name: 'board.md', path: `${SOURCE}/board.md`, size: 3, changedAt: null, document: null } }),
      'PUT /api/storage/reading/file': () => (reads++ === 0
        ? { body: { path: `${SOURCE}/board.md`, reading: true, documentId: 'd9' } }
        : { status: 422, body: { code: 'document.unreadable', detail: 'Can’t read it.' } }),
    });
    render(<StorageView storage={STORAGE} onChanged={onChanged} />);
    await userEvent.click(await screen.findByRole('button', { name: 'Q3 planning' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Upload' }));

    const dialog = await screen.findByRole('dialog', { name: 'Upload to Q3 planning' });
    expect(within(dialog).queryByRole('radio')).not.toBeInTheDocument();
    expect(within(dialog).getByText(/Agents can read this folder, so ConXist reads their text too/)).toBeInTheDocument();
    await userEvent.upload(within(dialog).getByTestId('storage-file-input'), [
      new File(['# Board'], 'board.md', { type: 'text/markdown' }),
      new File(['png'], 'whiteboard.png', { type: 'image/png' }),
    ]);
    await userEvent.click(within(dialog).getByRole('button', { name: 'Upload (2)' }));
    expect(await screen.findByText(`Uploaded 2 files to acme-files/conxist/${SOURCE}/. ConXist read 1 of them.`)).toBeInTheDocument();
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    const sent = calls.filter((call) => call.key === 'POST /api/storage/files');
    expect(sent.map((call) => (call.init?.body as FormData).get('folder'))).toEqual([`${SOURCE}/`, `${SOURCE}/`]);
    expect(calls.filter((call) => call.key === 'PUT /api/storage/reading/file')).toHaveLength(2);
    expect(calls.some((call) => call.key.startsWith('POST /api/sources'))).toBe(false);
    expect(onChanged).toHaveBeenCalled();
  });

  it('asks before agents can read a folder, says what ConXist read, and asks again before it stops', async () => {
    let on = false;
    const calls = stubApi({
      [q('')]: () => ({ body: { ...TOP, folders: TOP.folders.map((entry) => entry.name === 'contracts' ? { ...entry, kind: on ? 'SOURCE' : 'OWN', reading: on } : entry) } }),
      'PUT /api/storage/reading': (init) => {
        on = JSON.parse(String(init?.body)).on;
        return { body: { folder: 'contracts/', reading: on, read: 2, unreadable: 1 } };
      },
    });
    render(<StorageView storage={STORAGE} onChanged={() => {}} />);
    await userEvent.click(await screen.findByRole('switch', { name: 'Agents can read contracts' }));
    const ask = await screen.findByRole('dialog', { name: 'Let agents read contracts?' });
    expect(within(ask).getByText(/never an order/)).toBeInTheDocument();
    await userEvent.click(within(ask).getByRole('button', { name: 'Let agents read' }));
    expect(await screen.findByText('Agents can read contracts. ConXist read 2 files. 1 it can’t read stays in the bucket as it is.')).toBeInTheDocument();
    expect(await screen.findByRole('switch', { name: 'Agents can read contracts' })).toBeChecked();

    await userEvent.click(screen.getByRole('switch', { name: 'Agents can read contracts' }));
    const stop = await screen.findByRole('dialog', { name: 'Stop agents reading contracts?' });
    expect(within(stop).getByText(/including any corrections/)).toBeInTheDocument();
    await userEvent.click(within(stop).getByRole('button', { name: 'Stop reading' }));
    expect(await screen.findByText('Agents no longer read contracts. Its files stay in the bucket.')).toBeInTheDocument();
    const sent = calls.filter((call) => call.key === 'PUT /api/storage/reading').map((call) => JSON.parse(String(call.init?.body)));
    expect(sent).toEqual([{ folder: 'contracts/', on: true }, { folder: 'contracts/', on: false }]);
  });

  it('turns one file off in a folder agents can read', async () => {
    const calls = stubApi({
      [q('')]: () => ({ body: TOP }),
      [q(`${SOURCE}/`)]: () => ({ body: IN_SOURCE }),
      'PUT /api/storage/reading/file': () => ({ body: { path: `${SOURCE}/f7a`, reading: false, documentId: null } }),
    });
    render(<StorageView storage={STORAGE} onChanged={() => {}} />);
    await userEvent.click(await screen.findByRole('button', { name: 'Q3 planning' }));
    await userEvent.click(await screen.findByRole('switch', { name: 'Agents can read Q3 roadmap review.pdf' }));
    const sent = calls.filter((call) => call.key === 'PUT /api/storage/reading/file').map((call) => JSON.parse(String(call.init?.body)));
    expect(sent).toEqual([{ path: `${SOURCE}/f7a`, on: false }]);
  });

  it('at the top, asks Replace or Keep both for a name there already', async () => {
    let tries = 0;
    const calls = stubApi({
      [q('')]: () => ({ body: TOP }),
      'POST /api/storage/files': () => (tries++ === 0
        ? { status: 409, body: { code: 'storage.file-exists', detail: 'There already.' } }
        : { status: 201, body: { name: 'retro-ideas (2).md', path: 'retro-ideas (2).md', size: 3, changedAt: null, document: null } }),
    });
    render(<StorageView storage={STORAGE} onChanged={() => {}} />);
    await userEvent.click(await screen.findByRole('button', { name: 'Upload' }));
    const dialog = await screen.findByRole('dialog', { name: 'Upload to acme-files/conxist/' });
    await userEvent.upload(within(dialog).getByTestId('storage-file-input'), new File(['abc'], 'retro-ideas.md'));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Upload (1)' }));
    expect(await within(dialog).findByText(/A file with this name is there already/)).toBeInTheDocument();

    expect(within(dialog).getByRole('radio', { name: 'Keep both' })).toBeChecked();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Upload (1)' }));
    expect(await screen.findByText('Uploaded 1 file to acme-files/conxist/.')).toBeInTheDocument();
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    const sent = calls.filter((call) => call.key === 'POST /api/storage/files').map((call) => (call.init?.body as FormData).get('ifExists'));
    expect(sent).toEqual(['ask', 'keep-both']);
  });
});
