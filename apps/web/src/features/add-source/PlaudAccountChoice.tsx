import { type ReactNode, useCallback, useEffect, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import type { ConnectedPlaudAccount } from '../../domain/model';
import { useT } from '../../i18n/i18n';

/**
 * The first step of Keep Plaud meetings when the workspace already connected Plaud in Settings › Connections
 * (ADR 0034): each connected account, used with no second sign-in; an account a source already keeps opens that
 * source instead; another account signs in on Plaud's page as before ({@code signInOnPlaud}). With no connection, or
 * when the list can't be read, only {@code signInOnPlaud} shows. Going back from Plaud's page (Stop, or a cancel there)
 * shows the list again.
 */
export function PlaudAccountChoice({ busy, signingInOnPlaud, onUse, onAnother, onLeave, signInOnPlaud }: {
  busy: boolean;
  /** Plaud's page is open or opening: the list steps aside until the person comes back. */
  signingInOnPlaud: boolean;
  onUse: (connectionId: string) => void;
  /** Opens Plaud's page; called inside the click so the browser allows its window. */
  onAnother: () => void;
  onLeave: () => void;
  signInOnPlaud: ReactNode;
}) {
  const t = useT();
  const [accounts, setAccounts] = useState<readonly ConnectedPlaudAccount[] | null>(null);
  const [another, setAnother] = useState(false);
  const [using, setUsing] = useState<string | null>(null);

  const load = useCallback(() => {
    let current = true;
    setAccounts(null);
    api.plaudConnectedAccounts()
      .then((found) => { if (current) setAccounts(found); })
      .catch(() => { if (current) setAccounts([]); });
    return () => { current = false; };
  }, []);
  useEffect(load, [load]);
  // Back from Plaud's page with no sign-in: the person may pick a connected account after all.
  useEffect(() => {
    if (another && !signingInOnPlaud && !busy) setAnother(false);
  }, [another, signingInOnPlaud, busy]);
  useEffect(() => {
    if (!busy) setUsing(null);
  }, [busy]);

  if (accounts === null) return <p className="muted" role="status">{t('plaud.connected.looking')}</p>;
  if (accounts.length === 0) return <><h3>{t('plaud.signIn.heading')}</h3>{signInOnPlaud}</>;
  if (another && (signingInOnPlaud || busy)) return <><h3>{t('plaud.signIn.heading')}</h3>{signInOnPlaud}</>;

  const use = (connectionId: string) => {
    if (busy) return;
    setUsing(connectionId);
    onUse(connectionId);
  };

  return (
    <>
      <h3>{t('plaud.connected.heading')}</h3>
      <p className="lead">{t('plaud.connected.lead')}</p>
      <ul className="account-choices" role="list">
        {accounts.map((account) => (
          <li key={account.connectionId}>
            <AccountRow account={account} busy={busy} using={using === account.connectionId} onUse={use}
              onLeave={onLeave} onRetry={load} />
          </li>
        ))}
        <li>
          <button type="button" className="account pick" aria-disabled={busy}
            onClick={() => { if (busy) return; setAnother(true); onAnother(); }}>
            <span className="av plain"><Icon name="plus" size={16} /></span>
            <span className="grow"><b>{t('plaud.connected.another')}</b><br />
              <span className="muted">{t('plaud.connected.another.desc')}</span></span>
          </button>
        </li>
      </ul>
      <p className="sr-only" role="status">{using ? t('plaud.connected.using') : ''}</p>
    </>
  );
}

function AccountRow({ account, busy, using, onUse, onLeave, onRetry }: {
  account: ConnectedPlaudAccount; busy: boolean; using: boolean; onUse: (connectionId: string) => void;
  onLeave: () => void; onRetry: () => void;
}) {
  const t = useT();
  const label = account.accountLabel ?? account.name;
  if (account.state === 'READY' && account.keptBySourceId) {
    return (
      <a className="account pick" href={`#/sources/${encodeURIComponent(account.keptBySourceId)}`} onClick={onLeave}>
        <span className="av"><Icon name="check" size={16} /></span>
        <span className="grow"><b>{label}</b><br /><span className="muted">{t('plaud.connected.kept')}</span></span>
        <Icon name="chevron" size={16} />
      </a>
    );
  }
  if (account.state === 'READY') {
    return (
      <button type="button" className="account pick" aria-disabled={busy} onClick={() => onUse(account.connectionId)}>
        <span className="av"><Icon name="check" size={16} /></span>
        <span className="grow"><b>{label}</b><br />
          <span className="muted">{using ? t('plaud.connected.using') : t('plaud.connected.ready')}</span></span>
        <Icon name="chevron" size={16} />
      </button>
    );
  }
  const signedOut = account.state === 'SIGNED_OUT';
  return (
    <div className="account off">
      <span className="av plain"><Icon name="alert" size={16} /></span>
      <span className="grow"><b>{label}</b><br /><span className="muted">
        {signedOut ? t('plaud.connected.signedOut') : t('plaud.connected.unreachable')}
      </span></span>
      {signedOut
        ? <a className="btn sm" href="#/settings/mcps" onClick={onLeave}>{t('plaud.connected.settings')}</a>
        : <button type="button" className="btn sm" onClick={onRetry}>{t('plaud.connected.retry')}</button>}
    </div>
  );
}
