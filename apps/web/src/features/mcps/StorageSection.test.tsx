import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../../a11y';
import { stubApi } from '../../testing';
import { SettingsPage } from '../settings/SettingsPage';

const WORKSPACE = { id: 'w1', name: 'Acme', description: '', createdAt: '2026-11-29T10:00:00Z' };

function open(hash: string) {
  window.location.hash = hash;
  return render(<SettingsPage workspace={WORKSPACE as never} onSaved={vi.fn()} canDelete onDeleted={vi.fn()} />);
}

const bodyOf = (calls: ReturnType<typeof stubApi>, key: string) =>
  JSON.parse(String(calls.filter((call) => call.key === key).at(-1)?.init?.body)) as Record<string, unknown>;

/** The workspace's storage on Settings › Connections (ADR 0033): Cloudflare R2. */
describe('Settings › Connections › Storage', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    window.location.hash = '';
  });

  it('connects Cloudflare R2 in three steps: the pasted key, a bucket it lists, then the folder', async () => {
    const R2 = { id: 'st-1', kind: 'R2', name: 'Cloudflare R2', accountId: 'a'.repeat(32), bucket: 'acme-conxist',
      folder: 'conxist/', place: 'acme-conxist/conxist/', accessKeyEnding: '7c2e', keyEnding: '9f1b',
      addedAt: '2026-11-29T10:00:00Z', checkedAt: '2026-11-29T10:00:00Z' };
    let badKey = true;
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
      'GET /api/mcps/supported': () => ({ body: { servers: [], ownServers: false } }),
      'POST /api/storage/r2/buckets': () => (badKey ? { status: 422, body: { code: 'storage.r2-bad-key' } }
        : { body: { listed: true, buckets: [{ name: 'acme-conxist', createdAt: null }, { name: 'acme-archive', createdAt: null }] } }),
      'POST /api/storage/r2/bucket': () => ({ status: 204, body: null }),
      'POST /api/storage/check': () => ({ status: 204, body: null }),
      'PUT /api/storage': () => ({ body: R2 }),
    });
    const { container } = open('#/settings/mcps');

    await userEvent.click(await screen.findByRole('button', { name: 'Add' }));
    const keep = await screen.findByRole('region', { name: 'Keep files' });
    await userEvent.click(within(keep).getByRole('button', { name: /Cloudflare R2/ }));
    const dialog = screen.getByRole('dialog', { name: 'Connect Cloudflare R2' });
    expect(within(dialog).getByRole('link', { name: /Open R2 API tokens/ })).toHaveAttribute('target', '_blank');

    // An email is not a key: the dialog says what to paste, and nothing is sent.
    await userEvent.type(within(dialog).getByLabelText('Paste what Cloudflare showed'), 'someone@example.test');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Check the key' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('That looks like an email address.');
    expect(calls.some((call) => call.key === 'POST /api/storage/r2/buckets')).toBe(false);

    const pasted = `Access Key ID\n${'0f'.repeat(14)}7c2e\nSecret Access Key\n${'ab'.repeat(30)}9f1b\n`
      + `https://${'a'.repeat(32)}.r2.cloudflarestorage.com`;
    await userEvent.clear(within(dialog).getByLabelText('Paste what Cloudflare showed'));
    await userEvent.click(within(dialog).getByLabelText('Paste what Cloudflare showed'));
    await userEvent.paste(pasted);
    const found = within(dialog).getByLabelText('Found in what you pasted');
    expect(found).toHaveTextContent('…7c2e');
    expect(found).toHaveTextContent('…9f1b');
    expect(found).not.toHaveTextContent('0f0f');
    // Once found, the paste itself is gone from the screen: only the last 4 characters show.
    expect(within(dialog).queryByLabelText('Paste what Cloudflare showed')).not.toBeInTheDocument();
    expect(dialog).not.toHaveTextContent('abababab');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Check the key' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('R2 doesn’t know this key.');

    badKey = false;
    await userEvent.click(within(dialog).getByRole('button', { name: 'Check the key' }));
    expect(bodyOf(calls, 'POST /api/storage/r2/buckets')).toEqual({ accountId: 'a'.repeat(32),
      accessKeyId: `${'0f'.repeat(14)}7c2e`, secret: `${'ab'.repeat(30)}9f1b` });
    expect(await within(dialog).findByRole('radio', { name: 'acme-conxist' })).toBeChecked();
    expect(await accessibilityViolations(container.ownerDocument.body)).toEqual([]);
    await userEvent.click(within(dialog).getByRole('button', { name: 'Next' }));

    expect(await within(dialog).findByLabelText('Folder in the bucket')).toHaveValue('conxist/');
    expect(within(dialog).getByText('acme-conxist/conxist/')).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Test connection' }));
    expect(await within(dialog).findByText('ConXist wrote, read and removed a test file in acme-conxist/conxist/.')).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Connect' }));

    expect(await screen.findByText('Cloudflare R2 connected. New uploads go to acme-conxist/conxist/.')).toBeInTheDocument();
    expect(bodyOf(calls, 'PUT /api/storage')).toMatchObject({ bucket: 'acme-conxist', folder: 'conxist/', replace: false });
  });

  it('with a key for one bucket, asks for its name and checks the key reaches it; keys can be typed, hidden', async () => {
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
      'GET /api/mcps/supported': () => ({ body: { servers: [], ownServers: false } }),
      'POST /api/storage/r2/buckets': () => ({ body: { listed: false, buckets: [] } }),
      'POST /api/storage/r2/bucket': () => ({ status: 422, body: { code: 'storage.r2-no-bucket', detail: 'No such bucket.' } }),
    });
    open('#/settings/mcps');
    await userEvent.click(await screen.findByRole('button', { name: 'Add' }));
    await userEvent.click(within(await screen.findByRole('region', { name: 'Keep files' })).getByRole('button', { name: /Cloudflare R2/ }));
    const dialog = screen.getByRole('dialog', { name: 'Connect Cloudflare R2' });

    await userEvent.click(within(dialog).getByRole('button', { name: 'Type them instead' }));
    await userEvent.type(within(dialog).getByLabelText('Account ID'), 'a'.repeat(32));
    await userEvent.type(within(dialog).getByLabelText('Access key ID'), 'fakeR2OneBucketKey01');
    await userEvent.type(within(dialog).getByLabelText('Secret access key'), 'fake-r2-one-bucket-secret-0123456789ab');
    expect(within(dialog).getByLabelText('Access key ID')).toHaveAttribute('type', 'password');
    expect(within(dialog).getByLabelText('Secret access key')).toHaveAttribute('type', 'password');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Check the key' }));

    expect(await within(dialog).findByText(/This key opens one bucket/)).toBeInTheDocument();
    await userEvent.type(within(dialog).getByLabelText('Bucket name'), 'acme-typo');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Next' }));
    expect(within(dialog).getByLabelText('Bucket name')).toHaveAttribute('aria-invalid', 'true');
    expect(bodyOf(calls, 'POST /api/storage/r2/bucket')).toMatchObject({ bucket: 'acme-typo', accessKeyId: 'fakeR2OneBucketKey01' });
  });

  it('switches storage only after saying earlier files stay, and disconnects after asking', async () => {
    const R2 = { id: 'st-1', kind: 'R2', name: 'Cloudflare R2', accountId: 'a'.repeat(32), bucket: 'acme-conxist',
      folder: 'uploads/', place: 'acme-conxist/uploads/', accessKeyEnding: '0001', keyEnding: 'c204',
      addedAt: '2026-11-29T10:00:00Z', checkedAt: '2026-11-29T10:00:00Z' };
    const calls = stubApi({
      'GET /api/storage': () => ({ body: R2 }), 'GET /api/mcps': () => ({ body: [] }),
      'DELETE /api/storage': () => ({ status: 204, body: null }),
    });
    const { container } = open('#/settings/mcps');

    await userEvent.click(await screen.findByRole('button', { name: 'Switch to another R2 bucket' }));
    const dialog = screen.getByRole('dialog', { name: 'Switch to another R2 bucket' });
    expect(dialog).toHaveTextContent('This workspace keeps files in acme-conxist/uploads/ now.');
    expect(within(dialog).getByRole('button', { name: 'Check the key' })).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }));

    await userEvent.click(screen.getByRole('button', { name: 'Disconnect Cloudflare R2' }));
    const ask = screen.getByRole('alertdialog', { name: 'Disconnect Cloudflare R2?' });
    expect(ask).toHaveTextContent('Files already in acme-conxist/uploads/ stay there');
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.click(within(ask).getByRole('button', { name: 'Disconnect' }));

    expect(await screen.findByText('Cloudflare R2 disconnected. New uploads are kept in ConXist.')).toBeInTheDocument();
    expect(calls.some((call) => call.key === 'DELETE /api/storage')).toBe(true);
  });
});
