import { useState } from 'react';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';

interface DeleteFlowDialogProps {
  name: string;
  /** Deletes it for good; refuses with `flow.changed` when it changed meanwhile. */
  remove: () => Promise<void>;
  onDeleted: () => void;
  onClose: () => void;
}

/** Deleting a flow asks once: its boxes and lines go for good. The agents it uses stay as they are. */
export function DeleteFlowDialog({ name, remove, onDeleted, onClose }: DeleteFlowDialogProps) {
  const t = useT();
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);

  async function confirm() {
    setBusy(true);
    setProblem(null);
    try {
      await remove();
      onDeleted();
    } catch (error) {
      setProblem(problemMessage(error, t));
      setBusy(false);
    }
  }

  return (
    <Dialog title={t('flow.delete.title', { name })} subtitle={t('delete.subtitle')} icon={<Icon name="trash" />}
      closeLabel={t('delete.close')} onClose={onClose} step="confirm" closable={!busy} footer={(
        <>
          <span className="grow" />
          <button type="button" className="btn ghost" onClick={onClose} disabled={busy}>{t('delete.cancel')}</button>
          <button type="button" className="btn danger" onClick={() => void confirm()} disabled={busy}>
            {busy ? <><span className="spin" aria-hidden="true" /> {t('delete.deleting')}</> : <><Icon name="trash" size={16} /> {t('delete.button')}</>}
          </button>
        </>
      )}>
      <div className="m-body delete-body">
        {problem && <p className="alert error" role="alert"><Icon name="alert" /> {problem}</p>}
        <h3>{t('flow.delete.what')}</h3>
        <p>{t('flow.delete.body')}</p>
      </div>
    </Dialog>
  );
}
