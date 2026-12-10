import { useId, useState } from 'react';
import { Icon } from '../../components/Icon';
import { Select } from '../../components/Select';
import { usePopover } from '../../components/usePopover';
import { initial, type Me } from '../../domain/session';
import { useT } from '../../i18n/i18n';
import type { Language } from '../../i18n/messages';

export type Theme = 'system' | 'light' | 'dark';
export const THEMES: readonly Theme[] = ['system', 'light', 'dark'];

interface AccountMenuProps {
  /** Null while sign-in is turned off (ADR 0064): no person and no Sign out. */
  me: Me | null;
  /** False when the session couldn't be ended. */
  onSignOut: () => Promise<boolean>;
  theme: Theme;
  onTheme: (theme: Theme) => void;
  language: Language;
  onLanguage: (language: Language) => void;
}

/** The person's corner, top right: who is signed in, the theme and language, and Sign out (ADR 0063). */
export function AccountMenu({ me, onSignOut, theme, onTheme, language, onLanguage }: AccountMenuProps) {
  const t = useT();
  const popover = usePopover();
  const themeId = useId();
  const languageId = useId();
  const [signingOut, setSigningOut] = useState(false);
  const [signOutFailed, setSignOutFailed] = useState(false);

  async function signOut() {
    setSigningOut(true);
    setSignOutFailed(false);
    const done = await onSignOut();
    if (!done) {
      setSigningOut(false);
      setSignOutFailed(true);
    }
  }

  return (
    <div className="account-menu" ref={popover.root} onKeyDown={popover.onKeyDown} onBlur={popover.onBlur}>
      <button
        ref={popover.button}
        type="button"
        className="user-button"
        aria-expanded={popover.open}
        aria-haspopup="dialog"
        onClick={popover.toggle}
      >
        {me
          ? <span className="avatar initial" aria-hidden="true">{initial(me)}</span>
          : <span className="avatar"><Icon name="user" size={18} /></span>}
        <span className="user-name">{me ? me.name : t('account.you')}</span>
        <span className="sr-only">, {t('account.button')}</span>
        <Icon name={popover.open ? 'up' : 'down'} size={16} />
      </button>
      {popover.open && (
        <div className="menu account-panel" role="group" aria-label={t('account.button')} data-popover>
          {me && <p className="account-who"><b>{me.name}</b><small>{me.email}</small></p>}
          <div className="setting">
            <label htmlFor={themeId}>{t('app.theme')}</label>
            <Select id={themeId} className="sm" value={theme} onChange={onTheme}
              options={THEMES.map((id) => ({ value: id, label: t(`app.theme.${id}`) }))} />
          </div>
          <div className="setting">
            <label htmlFor={languageId}>{t('app.language')}</label>
            <Select id={languageId} className="sm" value={language} onChange={onLanguage}
              options={[{ value: 'en' as Language, label: 'English' }, { value: 'es' as Language, label: 'Español' }]} />
          </div>
          {me && <button type="button" className="btn ghost account-sign-out" onClick={() => void signOut()} disabled={signingOut}>
            <Icon name="signOut" size={18} /> {t(signingOut ? 'account.signingOut' : 'account.signOut')}
          </button>}
          {signOutFailed && <p className="account-error" role="alert">{t('account.signOutFailed')}</p>}
        </div>
      )}
    </div>
  );
}
