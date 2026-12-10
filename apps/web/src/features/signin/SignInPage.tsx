import { useCallback, useEffect, useRef, useState, type MouseEvent } from 'react';
import logoReversed from '@brand/assets/logo/conxist-logo-horizontal-reversed.png';
import googleLogo from '../../assets/google.svg';
import microsoftLogo from '../../assets/microsoft.svg';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { knownProviders, type SignInProvider, type SignInReason } from '../../domain/session';
import { useT } from '../../i18n/i18n';
import type { Language } from '../../i18n/messages';
import type { Theme } from '../shell/AccountMenu';
import { SignInScene } from './SignInScene';

const LOGOS: Record<SignInProvider, string> = { google: googleLogo, microsoft: microsoftLogo };
const LANGUAGE_NAMES: Record<Language, string> = { en: 'English', es: 'Español' };

type Providers = { status: 'loading' } | { status: 'error' } | { status: 'ready'; ids: SignInProvider[] };

interface SignInPageProps {
  reason: SignInReason | null;
  onDismiss: () => void;
  theme: Theme;
  onTheme: (theme: Theme) => void;
  language: Language;
  onLanguage: (language: Language) => void;
}

/** A click the browser opens elsewhere (a new tab or window) leaves this page where it is. */
function opensElsewhere(event: MouseEvent) {
  return event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey;
}

/** ConXist's front door (ADR 0063): what ConXist is on the left, Google or Microsoft on the right. */
export function SignInPage({ reason, onDismiss, theme, onTheme, language, onLanguage }: SignInPageProps) {
  const t = useT();
  const [providers, setProviders] = useState<Providers>({ status: 'loading' });
  const [opening, setOpening] = useState<SignInProvider | null>(null);
  const firstProvider = useRef<HTMLAnchorElement>(null);
  const [focusFirst, setFocusFirst] = useState(false);

  const load = useCallback(() => {
    let live = true;
    setProviders({ status: 'loading' });
    api.signInProviders()
      .then((ids) => { if (live) setProviders({ status: 'ready', ids: knownProviders(ids) }); })
      .catch(() => { if (live) setProviders({ status: 'error' }); });
    return () => { live = false; };
  }, []);

  useEffect(load, [load]);

  // Coming back with the browser's Back button after leaving for the provider shows the buttons ready again.
  useEffect(() => {
    const ready = () => setOpening(null);
    window.addEventListener('pageshow', ready);
    return () => window.removeEventListener('pageshow', ready);
  }, []);

  useEffect(() => {
    if (focusFirst && reason === null) {
      firstProvider.current?.focus();
      setFocusFirst(false);
    }
  }, [focusFirst, reason]);

  const refused = reason !== null && reason !== 'signed-out' && reason !== 'ended';

  return (
    <div className={`signin${reason ? ' has-reason' : ''}`}>
      <section className="signin-hero" aria-label="ConXist">
        <img className="signin-logo" src={logoReversed} alt="ConXist.ai" />
        <h1 className="signin-claim">{t('signin.claim')}<span>{t('signin.claim.accent')}</span></h1>
        <p className="signin-lede">{t('signin.lede')}</p>
        <SignInScene />
        <ul className="signin-pillars">
          {(['models', 'hub', 'steps', 'people'] as const).map((id) => (
            <li key={id}><h3>{t(`signin.pillar.${id}`)}</h3><p>{t(`signin.pillar.${id}.text`)}</p></li>
          ))}
        </ul>
        <p className="signin-legal">{t('signin.legal')}</p>
      </section>

      <main className="signin-side">
        <div className="signin-switches">
          <div className="signin-toggle" role="group" aria-label={t('app.theme')}>
            {(['light', 'dark', 'system'] as const).map((id) => (
              <button key={id} type="button" aria-pressed={theme === id} onClick={() => onTheme(id)}>
                {t(`app.theme.${id}`)}
              </button>
            ))}
          </div>
          <div className="signin-toggle" role="group" aria-label={t('app.language')}>
            {(['en', 'es'] as const).map((id) => (
              <button key={id} type="button" lang={id} aria-pressed={language === id} onClick={() => onLanguage(id)}>
                {LANGUAGE_NAMES[id]}
              </button>
            ))}
          </div>
        </div>
        <div className="signin-box">
          <h2>{t('signin.title')}</h2>
          {reason && (
            <div className={`signin-notice ${refused ? 'err' : 'info'}`} role={refused ? 'alert' : 'status'}>
              <Icon name={refused ? 'alert' : 'signOut'} size={18} />
              <div>
                {t(`signin.reason.${reason}`)}
                {refused && reason !== 'failed' && (
                  <> <button type="button" className="signin-link"
                    onClick={() => { onDismiss(); setFocusFirst(true); }}>{t('signin.another')}</button></>
                )}
              </div>
            </div>
          )}
          {providers.status === 'loading' && (
            <p className="signin-wait" role="status"><Icon name="sync" size={16} /> {t('signin.loading')}</p>
          )}
          {providers.status === 'error' && (
            <div className="signin-notice err" role="alert">
              <Icon name="alert" size={18} />
              <div>
                {t('signin.providers.failed')}{' '}
                <button type="button" className="signin-link" onClick={load}>{t('signin.retry')}</button>
              </div>
            </div>
          )}
          {providers.status === 'ready' && providers.ids.length === 0 && (
            <p className="signin-notice info" role="status">{t('signin.none')}</p>
          )}
          {providers.status === 'ready' && providers.ids.length > 0 && (
            <div className="signin-providers">
              {providers.ids.map((id, index) => {
                const busy = opening === id;
                return (
                  <a key={id} ref={index === 0 ? firstProvider : undefined}
                    className={`signin-provider${busy ? ' busy' : ''}`} href={`/api/auth/sign-in/${id}`}
                    aria-disabled={opening !== null || undefined}
                    tabIndex={opening !== null && !busy ? -1 : undefined}
                    onClick={(event) => {
                      if (opening) event.preventDefault();
                      else if (!opensElsewhere(event)) setOpening(id);
                    }}>
                    {busy ? <span className="signin-spin" aria-hidden="true" /> : <img src={LOGOS[id]} alt="" />}
                    <span>{t(busy ? `signin.opening.${id}` : `signin.provider.${id}`)}</span>
                  </a>
                );
              })}
            </div>
          )}
        </div>
      </main>
    </div>
  );
}
