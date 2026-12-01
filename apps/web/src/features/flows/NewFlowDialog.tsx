import { useId, useState } from 'react';
import { api } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { MAX_FLOW_DESCRIPTION, MAX_FLOW_NAME } from '../../domain/flows';
import { characterCount } from '../../domain/workspaces';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { Counter } from '../agents/FormParts';

interface NewFlowDialogProps {
  onClose: () => void;
  onCreated: (flowId: string) => void;
}

/** A name and, if the person wants, what the flow does. It opens on an empty canvas. */
export function NewFlowDialog({ onClose, onCreated }: NewFlowDialogProps) {
  const t = useT();
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const ids = { name: useId(), nameCount: useId(), hint: useId(), description: useId(), descriptionCount: useId() };
  const nameLength = characterCount(name.trim());
  const descriptionLength = characterCount(description.trim());
  const ready = nameLength > 0 && nameLength <= MAX_FLOW_NAME && descriptionLength <= MAX_FLOW_DESCRIPTION;

  async function create() {
    if (!ready || busy) return;
    setBusy(true);
    setProblem(null);
    try {
      onCreated((await api.createFlow(name.trim(), description.trim())).id);
    } catch (error) {
      setProblem(problemMessage(error, t));
      setBusy(false);
    }
  }

  return (
    <Dialog title={t('flows.new.title')} subtitle={t('flows.new.subtitle')} icon={<Icon name="flow" />}
      closeLabel={t('dialog.close')} onClose={onClose} step="name" closable={!busy} focusFirst="input"
      footer={(
        <>
          <span className="grow" />
          <button type="button" className="btn ghost" onClick={onClose} disabled={busy}>{t('agents.cancel')}</button>
          <button type="submit" form="new-flow" className="btn primary" disabled={!ready || busy}>
            {busy ? <><span className="spin" aria-hidden="true" /> {t('flows.new.creating')}</> : t('flows.new.create')}
          </button>
        </>
      )}>
      <form id="new-flow" className="m-body" onSubmit={(event) => { event.preventDefault(); void create(); }}>
        {problem && <p className="alert error" role="alert"><Icon name="alert" /> {problem}</p>}
        <div className="field">
          <label htmlFor={ids.name}>{t('flows.name')}</label>
          <input id={ids.name} type="text" value={name} maxLength={MAX_FLOW_NAME * 2} readOnly={busy}
            aria-invalid={nameLength > MAX_FLOW_NAME || undefined} aria-describedby={`${ids.hint} ${ids.nameCount}`}
            onChange={(event) => setName(event.target.value)} />
          <span id={ids.hint} className="hint">{t('flows.new.hint')}</span>
          <Counter id={ids.nameCount} count={nameLength} max={MAX_FLOW_NAME} />
        </div>
        <div className="field">
          <label htmlFor={ids.description}>{t('flows.description')}</label>
          <textarea id={ids.description} rows={3} value={description} readOnly={busy}
            aria-invalid={descriptionLength > MAX_FLOW_DESCRIPTION || undefined} aria-describedby={ids.descriptionCount}
            onChange={(event) => setDescription(event.target.value)} />
          <Counter id={ids.descriptionCount} count={descriptionLength} max={MAX_FLOW_DESCRIPTION} />
        </div>
      </form>
    </Dialog>
  );
}
