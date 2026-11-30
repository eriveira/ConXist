import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import type { Source } from '../../domain/model';
import type { StorageConnection, StorageFolder } from '../../domain/storage';
import { stubApi } from '../../testing';
import { StorageView } from './StorageView';

const SOURCE = '11111111-1111-1111-1111-111111111111';
const DOC = '22222222-2222-2222-2222-222222222222';
const STORAGE: StorageConnection = {
  id: 'c1', kind: 'R2', name: 'Cloudflare R2', accountId: 'a'.repeat(32), bucket: 'acme-files', folder: 'conxist/',
  place: 'acme-files/conxist/', accessKeyEnding: 'k', keyEnding: '9f2c', addedAt: '2026-11-29T10:00:00Z', checkedAt: '2026-11-29T10:00:00Z',
};
const UPLOADS: Source = {
  id: SOURCE, category: 'CAPTURE', provider: 'UPLOAD', name: 'Q3 planning', accountLabel: '', addedAt: '2026-11-20T10:00:00Z',
} as Source;
const TOP: StorageFolder = {
  path: '', place: 'acme-files/conxist/', source: null, writable: true, next: null,
  folders: [
    { name: SOURCE, path: `${SOURCE}/`, kind: 'SOURCE', sourceId: SOURCE, label: 'Q3 planning' },
    { name: '.conxist', path: '.conxist/', kind: 'CONXIST', sourceId: null, label: null },
    { name: 'contracts', path: 'contracts/', kind: 'OWN', sourceId: null, label: null },
  ],
  files: [{ name: 'retro-ideas.md', path: 'retro-ideas.md', size: 6_144, changedAt: '2026-11-25T18:02:00Z', document: null }],
};
const IN_SOURCE: StorageFolder = {
  path: `${SOURCE}/`, place: 'acme-files/conxist/', writable: true, next: 'n1', folders: [],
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
    const { container } = render(<StorageView storage={STORAGE} sources={[UPLOADS]} onChanged={() => {}} />);

    expect(await screen.findByRole('button', { name: 'Q3 planning' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Knowledge and memories' })).toBeInTheDocument();
    expect(screen.getByText('Managed by ConXist')).toBeInTheDocument();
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
    render(<StorageView storage={STORAGE} sources={[UPLOADS]} onChanged={() => {}} />);

    await userEvent.click(await screen.findByRole('button', { name: 'Q3 planning' }));
    expect(await screen.findByText(/These files belong to Q3 planning/)).toBeInTheDocument();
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
    render(<StorageView storage={STORAGE} sources={[]} onChanged={() => {}} />);
    expect(await screen.findByRole('button', { name: 'Upload' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Knowledge and memories' }));
    expect(await screen.findByText(/ConXist keeps its memories and knowledge here/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Upload' })).not.toBeInTheDocument();
  });

  it('says what to do when R2 won’t list the folder', async () => {
    stubApi({
      [q('')]: () => ({ status: 422, body: { code: 'storage.r2-list-denied', detail: 'R2 said no.' } }),
    });
    render(<StorageView storage={STORAGE} sources={[]} onChanged={() => {}} />);
    expect(await screen.findByRole('alert')).toHaveTextContent('Give the API token Object Read & Write');
    expect(screen.getByRole('link', { name: 'Open Settings › Connections' })).toHaveAttribute('href', '#/settings/mcps');
  });

  it('uploads into a source: a file ConXist reads joins it, one it can’t read goes to the bucket only', async () => {
    const onChanged = vi.fn();
    const calls = stubApi({
      [q('')]: () => ({ body: TOP }),
      [q(`${SOURCE}/`)]: () => ({ body: IN_SOURCE }),
      [`POST /api/sources/${SOURCE}/files`]: () => ({ status: 201, body: { id: 'd9' } }),
      'POST /api/storage/files': () => ({ status: 201, body: { name: 'whiteboard.png', path: `${SOURCE}/whiteboard.png`, size: 3, changedAt: null, document: null } }),
    });
    render(<StorageView storage={STORAGE} sources={[UPLOADS]} onChanged={onChanged} />);
    await userEvent.click(await screen.findByRole('button', { name: 'Q3 planning' }));
    await userEvent.click(await screen.findByRole('button', { name: 'Upload' }));

    const dialog = await screen.findByRole('dialog', { name: 'Upload to Q3 planning' });
    await userEvent.upload(within(dialog).getByTestId('storage-file-input'), [
      new File(['# Board'], 'board.md', { type: 'text/markdown' }),
      new File(['png'], 'whiteboard.png', { type: 'image/png' }),
    ]);
    expect(within(dialog).getByText('Joins Q3 planning')).toBeInTheDocument();
    expect(within(dialog).getByRole('radio', { name: 'Only keep it in the bucket' })).toBeChecked();

    await userEvent.click(within(dialog).getByRole('button', { name: 'Upload (2)' }));
    expect(await within(dialog).findByRole('button', { name: 'Done' })).toBeInTheDocument();
    expect(within(dialog).getByText('In Q3 planning')).toBeInTheDocument();
    const bucket = calls.find((call) => call.key === 'POST /api/storage/files');
    expect((bucket?.init?.body as FormData).get('folder')).toBe(`${SOURCE}/`);
    expect(calls.filter((call) => call.key === `POST /api/sources/${SOURCE}/files`)).toHaveLength(1);
    expect(onChanged).toHaveBeenCalled();
  });

  it('at the top, keeps files in the bucket only when asked, and asks Replace or Keep both for a name there already', async () => {
    let tries = 0;
    const calls = stubApi({
      [q('')]: () => ({ body: TOP }),
      'POST /api/storage/files': () => (tries++ === 0
        ? { status: 409, body: { code: 'storage.file-exists', detail: 'There already.' } }
        : { status: 201, body: { name: 'retro-ideas (2).md', path: 'retro-ideas (2).md', size: 3, changedAt: null, document: null } }),
    });
    render(<StorageView storage={STORAGE} sources={[UPLOADS]} onChanged={() => {}} />);
    await userEvent.click(await screen.findByRole('button', { name: 'Upload' }));
    const dialog = await screen.findByRole('dialog', { name: 'Upload to acme-files/conxist/' });
    expect(within(dialog).getByRole('radio', { name: /Add to a source/ })).toBeChecked();

    await userEvent.click(within(dialog).getByRole('radio', { name: /Only keep them in the bucket/ }));
    await userEvent.upload(within(dialog).getByTestId('storage-file-input'), new File(['abc'], 'retro-ideas.md'));
    await userEvent.click(within(dialog).getByRole('button', { name: 'Upload (1)' }));
    expect(await within(dialog).findByText(/A file with this name is there already/)).toBeInTheDocument();

    expect(within(dialog).getByRole('radio', { name: 'Keep both' })).toBeChecked();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Upload (1)' }));
    expect(await within(dialog).findByRole('button', { name: 'Done' })).toBeInTheDocument();
    const sent = calls.filter((call) => call.key === 'POST /api/storage/files').map((call) => (call.init?.body as FormData).get('ifExists'));
    expect(sent).toEqual(['ask', 'keep-both']);
  });
});
