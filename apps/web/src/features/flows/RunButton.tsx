import { Icon } from '../../components/Icon';
import { useMenu } from '../../components/useMenu';
import { useT } from '../../i18n/i18n';

interface RunButtonProps {
  /** The live version, or 0 while the flow was never published: then Run runs the draft. */
  liveVersion: number;
  starting: boolean;
  /** Whether the live version can't run now; the page says why beside the button. */
  liveBlocked: boolean;
  /** Whether the draft can't run now; the page says why beside the button. */
  draftBlocked: boolean;
  describedBy: string;
  onRun: (draft: boolean) => void;
}

/**
 * Run now (ADR 0057): the button runs the live version; its menu also offers Run the draft, to try changes before
 * they are published. A flow never published has only the draft to run.
 */
export function RunButton({ liveVersion, starting, liveBlocked, draftBlocked, describedBy, onRun }: RunButtonProps) {
  const t = useT();
  const menu = useMenu();
  if (liveVersion === 0) {
    return (
      <button type="button" className="btn primary" disabled={starting || draftBlocked} aria-describedby={describedBy}
        onClick={() => onRun(true)}>
        <Icon name="spark" size={16} /> {t(starting ? 'flows.run.starting' : 'flows.run.draft')}
      </button>
    );
  }
  return (
    <div className="flow-run-split" ref={menu.root} onKeyDown={menu.onKeyDown} onBlur={menu.onBlur}>
      <button type="button" className="btn primary" disabled={starting || liveBlocked} aria-describedby={describedBy}
        onClick={() => onRun(false)}>
        <Icon name="spark" size={16} /> {starting ? t('flows.run.starting') : t('flows.run.live', { version: liveVersion })}
      </button>
      <button ref={menu.button} type="button" className="btn primary flow-run-more" aria-haspopup="menu"
        aria-expanded={menu.open} aria-label={t('flows.run.menu')} disabled={starting} onClick={menu.toggle}>
        <Icon name={menu.open ? 'up' : 'down'} size={16} />
      </button>
      {menu.open && (
        <div className="flow-more-menu flow-run-menu" role="menu" aria-label={t('flows.run.menu')}>
          <button role="menuitem" type="button" tabIndex={-1} aria-disabled={liveBlocked}
            onClick={liveBlocked ? undefined : menu.choose(() => onRun(false))}>
            <b>{t('flows.run.live', { version: liveVersion })}</b>
            <span>{t('flows.run.liveHint')}</span>
          </button>
          <button role="menuitem" type="button" tabIndex={-1} aria-disabled={draftBlocked}
            onClick={draftBlocked ? undefined : menu.choose(() => onRun(true))}>
            <b>{t('flows.run.draft')}</b>
            <span>{t('flows.run.draftHint')}</span>
          </button>
        </div>
      )}
    </div>
  );
}
