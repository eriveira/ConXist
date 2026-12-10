import { useRef, useState } from 'react';
import { api } from '../../api/client';
import { CutText } from '../../components/CutText';
import { Icon } from '../../components/Icon';
import type { StorageConnection } from '../../domain/storage';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { STORAGE_HREF, STORAGE_SETTINGS_HREF } from '../../navigation';
import { McpLogo } from '../../components/McpParts';

/**
 * The workspace's storage on the Connections board (ADR 0033): its bucket and folder, and the key's last 4
 * characters. Test checks it again; Switch opens the dialog for another bucket; Disconnect asks first, since files
 * already in the bucket stay there. Open goes to its view in Sources (ADR 0036); Agents to what agents may do there
 * (ADR 0037).
 */
export function StorageCard({ storage, onSwitch, onChanged, onDisconnected }: {
  storage: StorageConnection; onSwitch: () => void; onChanged: (storage: StorageConnection) => void;
  onDisconnected: () => void;
}) {
  const t = useT();
  const [busy, setBusy] = useState(false);
  const [asking, setAsking] = useState(false);
  const [said, setSaid] = useState<{ ok: boolean; text: string } | null>(null);
  const disconnectButton = useRef<HTMLButtonElement>(null);

  async function run(step: () => Promise<void>) {
    setBusy(true);
    setSaid(null);
    try {
      await step();
    } catch (error) {
      setSaid({ ok: false, text: problemMessage(error, t) });
    } finally {
      setBusy(false);
    }
  }

  const test = () => run(async () => {
    onChanged(await api.testStorage());
    setSaid({ ok: true, text: t('storage.card.works') });
  });
  const disconnect = () => run(async () => {
    await api.disconnectStorage();
    onDisconnected();
  });

  return (
    <li className={`conn${busy ? ' busy' : ''}`}>
      <div className="conn-top">
        <McpLogo name="R2" icon={null} />
        <span className="grow conn-text">
          <span className="vendor-name">{storage.name}</span>
          <CutText className="csub" text={t('storage.card.sub', { place: storage.place, ending: storage.keyEnding })} />
        </span>
      </div>
      <div className="conn-foot">
        <span className="conn-chips"><span className="role-chip STORAGE">{t('conn.role.STORAGE')}</span></span>
        <span className="conn-actions">
          <a className="btn sm primary" href={STORAGE_HREF} aria-label={t('sources.storage.openLabel', { name: storage.name })}>
            {t('sources.storage.open')}</a>
          <a className="btn sm" href={STORAGE_SETTINGS_HREF} aria-label={t('storage.card.agentsLabel')}>
            {t('storage.card.agents')}</a>
          <button type="button" className="btn sm" onClick={() => void test()} disabled={busy}
            aria-label={t('storage.card.testLabel')}>{t('storage.card.test')}</button>
          <button type="button" className="btn sm" onClick={onSwitch} disabled={busy}
            aria-label={t('storage.card.changeLabel')}>{t('storage.card.change')}</button>
          <button ref={disconnectButton} type="button" className="btn sm ghost" onClick={() => setAsking(true)} disabled={busy}
            aria-label={t('storage.card.disconnectLabel')}>{t('storage.card.disconnect')}</button>
        </span>
      </div>
      {asking && (
        <div className="alert warn conn-confirm" role="alertdialog" aria-labelledby={`${storage.id}-ask`}
          aria-describedby={`${storage.id}-ask-body`}>
          <Icon name="alert" size={18} />
          <div className="grow">
            <p id={`${storage.id}-ask`}><b>{t('storage.disconnect.title')}</b></p>
            <p id={`${storage.id}-ask-body`}>{t('storage.disconnect.body', { place: storage.place })}</p>
            <div className="conn-confirm-actions">
              <button type="button" className="btn sm danger" disabled={busy}
                onClick={() => void disconnect()}>{t('storage.disconnect.yes')}</button>
              <button type="button" className="btn sm ghost" autoFocus disabled={busy}
                onClick={() => { setAsking(false); disconnectButton.current?.focus(); }}>{t('dialog.cancel')}</button>
            </div>
          </div>
        </div>
      )}
      {said && (
        <p className={`alert ${said.ok ? 'ok' : 'error'}`} role={said.ok ? 'status' : 'alert'}>
          <Icon name={said.ok ? 'check' : 'alert'} size={16} /> {said.text}
        </p>
      )}
    </li>
  );
}
