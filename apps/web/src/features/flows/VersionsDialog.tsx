import { useEffect, useState } from 'react';
import { api } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { Pill } from '../../components/Pill';
import type { VersionSummary } from '../../domain/flowVersions';
import { useLanguage, useT } from '../../i18n/i18n';

/** Discard changes, offered while the draft differs from the live version (owner, 2026-12-09: no banner for it). */
export interface DiscardDraft {
  /** False while the draft is not saved, or changed in another tab. */
  can: boolean;
  busy: boolean;
  onDiscard: () => void;
}

interface VersionsDialogProps {
  flowId: string;
  liveVersion: number;
  /** Set while the draft has changes the live version lacks. */
  discard: DiscardDraft | null;
  onOpen: (version: number) => void;
  onClose: () => void;
}

/**
 * The flow's published versions, newest first (ADR 0058), each with its note, when it was published and how many runs
 * of it are kept. A dialog, since the flow page keeps no side panel (owner, 2026-12-01); a version opens on the canvas.
 */
export function VersionsDialog({ flowId, liveVersion, discard, onOpen, onClose }: VersionsDialogProps) {
  const t = useT();
  const [asking, setAsking] = useState(false);
  const language = useLanguage();
  const [versions, setVersions] = useState<VersionSummary[] | null | 'error'>(null);
  const when = new Intl.DateTimeFormat(language, { dateStyle: 'medium', timeStyle: 'short' });

  useEffect(() => {
    let live = true;
    api.flowVersions(flowId).then((list) => { if (live) setVersions(list); })
      .catch(() => { if (live) setVersions('error'); });
    return () => { live = false; };
  }, [flowId]);

  return (
    <Dialog title={t('flows.versions.title')} icon={<Icon name="flow" />}
      closeLabel={t('flows.versions.close')} onClose={onClose} step="versions" wide
      footer={<>
        {discard && (asking ? (
          <>
            <span className="flow-discard-ask" role="status">{t('flows.version.discardAsk', { version: liveVersion })}</span>
            <button type="button" className="btn danger" disabled={discard.busy || !discard.can} onClick={discard.onDiscard}>
              {t('flows.version.discardYes')}
            </button>
            <button type="button" className="btn" onClick={() => setAsking(false)}>{t('flows.version.keep')}</button>
          </>
        ) : (
          <button type="button" className="btn ghost danger-text" disabled={!discard.can} onClick={() => setAsking(true)}>
            {t('flows.version.discard')}
          </button>
        ))}
        <span className="grow" />
        {!asking && <button type="button" className="btn" onClick={onClose}>{t('flows.versions.close')}</button>}
      </>}>
      <div className="m-body">
        <h3 className="sr-only">{t('flows.versions.title')}</h3>
        {versions === null && <p className="page-state" role="status"><Icon name="sync" /> {t('flows.versions.loading')}</p>}
        {versions === 'error' && <p className="alert error" role="alert"><Icon name="alert" /> {t('flows.versions.loadFailed')}</p>}
        {Array.isArray(versions) && versions.length === 0 && <p className="runs-empty">{t('flows.versions.empty')}</p>}
        {Array.isArray(versions) && versions.length > 0 && (
          <ol className="flow-versions">
            {versions.map((version) => (
              <li key={version.number}>
                <div className="flow-version-text">
                  <b>v{version.number}</b>
                  {version.number === liveVersion && <Pill tone="live">{t('flows.versions.live')}</Pill>}
                  <span className="muted">{when.format(new Date(version.publishedAt))}
                    {' · '}{t('flows.versions.runs', { count: version.runs })}</span>
                  {version.note && <span className="flow-version-note">{version.note}</span>}
                </div>
                <button type="button" className="btn" onClick={() => onOpen(version.number)}
                  aria-label={t('flows.versions.openOne', { version: version.number })}>
                  {t('flows.versions.open')}
                </button>
              </li>
            ))}
          </ol>
        )}
      </div>
    </Dialog>
  );
}
