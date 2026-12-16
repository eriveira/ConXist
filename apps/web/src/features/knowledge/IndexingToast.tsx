import { useState } from 'react';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { indexing, type KnowledgeStatus } from '../../domain/knowledge';
import { useT } from '../../i18n/i18n';
import { problemText } from '../../i18n/problems';

/**
 * The index speaks up only when it has something to say (owner, 2026-12-16): a small note in the corner while meetings
 * are being indexed or when a pass stopped, with Details for where each source stands.
 */
export function IndexingToast({ status }: { status: KnowledgeStatus }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const busy = indexing(status);
  if (!busy && !open) return null;
  return (
    <>
      {busy && (
        <div className="kn-toast" role="status">
          {status.stopped ? <Icon name="alert" size={16} /> : <span className="spin" aria-hidden="true" />}
          <span>{status.stopped ? t('knowledge.indexing.stopped')
            : t('knowledge.indexing', { done: status.indexed, total: status.meetings })}</span>
          <button type="button" className="link" onClick={() => setOpen(true)}>{t('knowledge.indexing.details')}</button>
        </div>
      )}
      {open && <IndexingDetails status={status} onClose={() => setOpen(false)} />}
    </>
  );
}

function IndexingDetails({ status, onClose }: { status: KnowledgeStatus; onClose: () => void }) {
  const t = useT();
  const percent = status.meetings === 0 ? 100 : Math.round((status.indexed / status.meetings) * 100);
  return (
    <Dialog title={t('knowledge.indexing.title')} icon={<Icon name="knowledge" />} closeLabel={t('knowledge.indexing.close')}
      onClose={onClose} step="details"
      footer={<><span className="grow" /><button type="button" className="btn primary" onClick={onClose}>{t('knowledge.indexing.close')}</button></>}>
      <div className="m-body">
      <div className="kn-bar" role="progressbar" aria-label={t('knowledge.indexing.progress')} aria-valuemin={0}
        aria-valuemax={status.meetings} aria-valuenow={status.indexed}
        aria-valuetext={t('knowledge.indexing.of', { done: status.indexed, total: status.meetings })}>
        <i style={{ width: `${percent}%` }} />
      </div>
      <dl className="kn-rows">
        {status.sources.filter((source) => source.searched).map((source) => (
          <div key={source.sourceId}>
            <dt>{source.name}</dt>
            <dd>{t('knowledge.indexing.of', { done: source.indexed, total: source.meetings })}</dd>
          </div>
        ))}
        <div><dt>{t('knowledge.indexing.model')}</dt><dd>{status.model}</dd></div>
      </dl>
      {status.stopped && <p className="alert error" role="alert"><Icon name="alert" /> {problemText(status.stopped, t)}</p>}
      {status.failed.length > 0 && (
        <div className="kn-failed">
          <h3>{t('knowledge.indexing.failed')}</h3>
          <ul>{status.failed.map((failed) => <li key={failed.meetingId}><b>{failed.title}</b> {problemText(failed.problem, t)}</li>)}</ul>
        </div>
      )}
      {status.waiting > 0 && <p className="alert info"><Icon name="info" /> {t('knowledge.indexing.current')}</p>}
      </div>
    </Dialog>
  );
}
