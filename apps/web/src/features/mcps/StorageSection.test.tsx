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

  it('connects Cloudflare R2 from the list after a test, and the field R2 refused says why', async () => {
    const R2 = { id: 'st-1', kind: 'R2', name: 'Cloudflare R2', accountId: 'a'.repeat(32), bucket: 'acme-conxist',
      folder: 'uploads/', place: 'acme-conxist/uploads/', accessKeyEnding: '0001', keyEnding: 'c204',
      addedAt: '2026-11-29T10:00:00Z', checkedAt: '2026-11-29T10:00:00Z' };
    let denied = true;
    const calls = stubApi({
      'GET /api/storage': () => ({ status: 204, body: null }), 'GET /api/mcps': () => ({ body: [] }),
      'GET /api/mcps/supported': () => ({ body: { servers: [], ownServers: false } }),
      'POST /api/storage/check': () => (denied ? { status: 422, body: { code: 'storage.r2-denied' } } : { status: 204, body: null }),
      'PUT /api/storage': () => ({ body: R2 }),
    });
    const { container } = open('#/settings/mcps');

    await userEvent.click(await screen.findByRole('button', { name: 'Add' }));
    const keep = await screen.findByRole('region', { name: 'Keep files' });
    await userEvent.click(within(keep).getByRole('button', { name: /Cloudflare R2/ }));
    const dialog = screen.getByRole('dialog', { name: 'Connect Cloudflare R2' });
    await userEvent.type(within(dialog).getByLabelText('Account ID'), 'a'.repeat(32));
    await userEvent.type(within(dialog).getByLabelText('Bucket'), 'acme-conxist');
    await userEvent.type(within(dialog).getByLabelText('Folder (optional)'), 'uploads');
    await userEvent.type(within(dialog).getByLabelText('Access key ID'), 'fakeR2AccessKeyId0001');
    await userEvent.type(within(dialog).getByLabelText('Secret access key'), 'wrong-secret-0123456789');
    expect(within(dialog).getByLabelText('Access key ID')).toHaveAttribute('type', 'password');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Test connection' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('R2 refused the key.');
    expect(within(dialog).getByLabelText('Secret access key')).toHaveAttribute('aria-invalid', 'true');
    expect(await accessibilityViolations(container.ownerDocument.body)).toEqual([]);

    denied = false;
    await userEvent.clear(within(dialog).getByLabelText('Secret access key'));
    await userEvent.type(within(dialog).getByLabelText('Secret access key'), 'fake-r2-secret-0123456789abcdefc204');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Test connection' }));
    expect(await within(dialog).findByText('ConXist wrote, read and removed a test file in acme-conxist/uploads/.')).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Connect' }));

    expect(await screen.findByText('Cloudflare R2 connected. New uploads go to acme-conxist/uploads/.')).toBeInTheDocument();
    expect(bodyOf(calls, 'PUT /api/storage')).toMatchObject({ bucket: 'acme-conxist', folder: 'uploads', replace: false });
    const storage = screen.getByRole('heading', { level: 3, name: 'Storage' }).closest('section')!;
    expect(within(storage).getByText('acme-conxist/uploads/ · key …c204')).toBeInTheDocument();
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
    expect(within(dialog).getByLabelText('Bucket')).toHaveValue('acme-conxist');
    expect(within(dialog).getByRole('button', { name: 'Switch storage' })).toBeInTheDocument();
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
