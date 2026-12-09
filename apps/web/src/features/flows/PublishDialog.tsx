import { useId, useState } from 'react';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { type FlowGraph, type FlowView } from '../../domain/flows';
import { MAX_VERSION_NOTE, type VersionChange, nextVersion, versionChanges } from '../../domain/flowVersions';
import { type Translate, useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { Counter } from '../agents/FormParts';
import { type FlowContext, boxName } from './flowText';

interface PublishDialogProps {
  name: string;
  liveVersion: number;
  live: FlowGraph | null;
  draft: FlowGraph;
  context: FlowContext;
  /** Publishes the saved draft with this note; answers the flow as it is then. */
  publish: (note: string) => Promise<FlowView>;
  onPublished: (view: FlowView) => void;
  onClose: () => void;
}

/**
 * Publish (ADR 0058): names what the draft changes since the live version and takes an optional note, kept with the
 * version. From then on runs and starts on their own use the new version; runs already going finish on theirs.
 */
export function PublishDialog({ name, liveVersion, live, draft, context, publish, onPublished, onClose }: PublishDialogProps) {
  const t = useT();
  const ids = { note: useId(), count: useId() };
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const version = nextVersion(liveVersion);
  const changes = versionChanges(live, draft);
  const tooLong = [...note.trim()].length > MAX_VERSION_NOTE;

  async function confirm() {
    setBusy(true);
    setProblem(null);
    try {
      onPublished(await publish(note.trim()));
    } catch (error) {
      setProblem(problemMessage(error, t));
      setBusy(false);
    }
  }

  return (
    <Dialog title={t('flows.publish.title', { version, name })} subtitle={t('flows.publish.subtitle', { version })}
      icon={<Icon name="flow" />} closeLabel={t('flows.versions.close')} onClose={onClose} step="publish" closable={!busy}
      footer={(
        <>
          <span className="grow" />
          <button type="button" className="btn ghost" onClick={onClose} disabled={busy}>{t('delete.cancel')}</button>
          <button type="button" className="btn primary" onClick={() => void confirm()} disabled={busy || tooLong}>
            {busy ? <><span className="spin" aria-hidden="true" /> {t('flows.publish.publishing')}</>
              : t('flows.publish.confirm', { version })}
          </button>
        </>
      )}>
      <div className="m-body">
        {problem && <p className="alert error" role="alert"><Icon name="alert" /> {problem}</p>}
        <h3>{liveVersion > 0 ? t('flows.publish.changes', { version: liveVersion }) : t('flows.publish.first')}</h3>
        {liveVersion > 0 && (
          <ul className="flow-changes">
            {changes.length === 0
              ? <li>{t('flows.publish.moved')}</li>
              : changes.map((change, index) => <li key={index}>{changeText(change, context, t)}</li>)}
          </ul>
        )}
        <div className="field">
          <label htmlFor={ids.note}>{t('flows.publish.note')}</label>
          <textarea id={ids.note} rows={2} value={note} readOnly={busy} aria-invalid={tooLong || undefined}
            aria-describedby={ids.count} onChange={(event) => setNote(event.target.value)} />
          <Counter id={ids.count} count={[...note.trim()].length} max={MAX_VERSION_NOTE} />
        </div>
      </div>
    </Dialog>
  );
}

function changeText(change: VersionChange, context: FlowContext, t: Translate): string {
  switch (change.kind) {
    case 'added': return t('flows.publish.added', { name: boxName(change.box, context, t) });
    case 'removed': return t('flows.publish.removed', { name: boxName(change.box, context, t) });
    case 'changed': return t('flows.publish.changedBox', { name: boxName(change.box, context, t) });
    case 'lines': return t('flows.publish.lines', { added: change.added, removed: change.removed });
    case 'runs': return t('flows.publish.runs');
  }
}
