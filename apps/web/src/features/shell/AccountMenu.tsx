import { useId } from 'react';
import { Icon } from '../../components/Icon';
import { Select } from '../../components/Select';
import { usePopover } from '../../components/usePopover';
import { useT } from '../../i18n/i18n';
import type { Language } from '../../i18n/messages';

export type Theme = 'system' | 'light' | 'dark';
export const THEMES: readonly Theme[] = ['system', 'light', 'dark'];

interface AccountMenuProps {
  theme: Theme;
  onTheme: (theme: Theme) => void;
  language: Language;
  onLanguage: (language: Language) => void;
}

/** The person's corner, top right. No sign-in yet, so it holds the theme and language and says sign-in is coming. */
export function AccountMenu({ theme, onTheme, language, onLanguage }: AccountMenuProps) {
  const t = useT();
  const popover = usePopover();
  const themeId = useId();
  const languageId = useId();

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
        <span className="avatar"><Icon name="user" size={18} /></span>
        <span className="user-name">{t('account.you')}</span>
        <span className="sr-only">, {t('account.button')}</span>
        <Icon name={popover.open ? 'up' : 'down'} size={16} />
      </button>
      {popover.open && (
        <div className="menu account-panel" role="group" aria-label={t('account.button')} data-popover>
          <p className="account-note"><Icon name="lock" size={16} /> {t('account.local')}</p>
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
        </div>
      )}
    </div>
  );
}
