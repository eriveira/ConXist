import { Icon } from '../../components/Icon';
import type { VersionView } from '../../domain/flowVersions';
import { useLanguage, useT } from '../../i18n/i18n';

interface OpenVersionBarProps {
  version: VersionView;
  /** False while the draft is not saved, or changed in another tab: Restore would be refused. */
  canRestore: boolean;
  restoring: boolean;
  onRestore: () => void;
  onBack: () => void;
}

/** Above a version opened on the canvas (ADR 0058): which one, its note, that it never changes, Restore and Back. */
export function OpenVersionBar({ version, canRestore, restoring, onRestore, onBack }: OpenVersionBarProps) {
  const t = useT();
  const language = useLanguage();
  const when = new Intl.DateTimeFormat(language, { dateStyle: 'medium', timeStyle: 'short' });
  return (
    <div className="alert info flow-version-bar">
      <Icon name="info" />
      <div>
        <h2>{t('flows.versions.viewing', { version: version.number, when: when.format(new Date(version.publishedAt)) })}</h2>
        {version.note && <p>{version.note}</p>}
        <p>{t('flows.versions.readOnly')}</p>
      </div>
      <button type="button" className="btn primary" disabled={restoring || !canRestore} onClick={onRestore}>
        {t(restoring ? 'flows.versions.restoring' : 'flows.versions.restore')}
      </button>
      <button type="button" className="btn" onClick={onBack}>
        <Icon name="back" size={16} /> {t('flows.versions.back')}
      </button>
    </div>
  );
}

interface DraftChangedBarProps {
  liveVersion: number;
  asking: boolean;
  /** False while the draft is not saved, or changed in another tab. */
  canDiscard: boolean;
  restoring: boolean;
  onAsk: (asking: boolean) => void;
  onDiscard: () => void;
}

/** While the draft differs from the live version: what runs until Publish, and Discard changes after a question. */
export function DraftChangedBar({ liveVersion, asking, canDiscard, restoring, onAsk, onDiscard }: DraftChangedBarProps) {
  const t = useT();
  return (
    <div className="alert info flow-version-bar">
      <Icon name="info" />
      <p>{asking ? t('flows.version.discardAsk', { version: liveVersion }) : t('flows.version.banner', { version: liveVersion })}</p>
      {asking ? (
        <>
          <button type="button" className="btn danger" disabled={restoring || !canDiscard} onClick={onDiscard}>
            {t('flows.version.discardYes')}
          </button>
          <button type="button" className="btn" onClick={() => onAsk(false)}>{t('flows.version.keep')}</button>
        </>
      ) : (
        <button type="button" className="btn" disabled={!canDiscard} onClick={() => onAsk(true)}>
          {t('flows.version.discard')}
        </button>
      )}
    </div>
  );
}
