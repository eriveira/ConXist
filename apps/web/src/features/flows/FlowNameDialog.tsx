import { useId, useState } from 'react';
import { api } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { MAX_FLOW_DESCRIPTION, MAX_FLOW_NAME, draftOf } from '../../domain/flows';
import { characterCount } from '../../domain/workspaces';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { Counter } from '../agents/FormParts';

/** New flow: a name and, if the person wants, what the flow does. It opens on an empty canvas. */
export function NewFlowDialog({ onClose, onCreated }: { onClose: () => void; onCreated: (flowId: string) => void }) {
  const t = useT();
  return (
    <FlowNameDialog title={t('flows.new.title')} subtitle={t('flows.new.subtitle')} formId="new-flow" initial={{ name: '', description: '' }}
      submitLabel={t('flows.new.create')} busyLabel={t('flows.new.creating')} onClose={onClose}
      submit={async (name, description) => onCreated((await api.createFlow(name, description)).id)} />
  );
}

/** Rename, from the list: the flow's name and what it does, saved on the flow's latest revision. */
export function RenameFlowDialog({ flow, onClose, onRenamed }: {
  flow: { id: string; name: string; description: string }; onClose: () => void; onRenamed: (name: string) => void;
}) {
  const t = useT();
  return (
    <FlowNameDialog title={t('flows.rename.title', { name: flow.name })} subtitle={t('flows.rename.subtitle')} formId="rename-flow"
      initial={flow} submitLabel={t('flows.rename.save')} busyLabel={t('flows.rename.saving')} onClose={onClose}
      submit={async (name, description) => {
        const view = await api.flow(flow.id);
        await api.saveFlow(flow.id, view.revision, { ...draftOf(view), name, description });
        onRenamed(name);
      }} />
  );
}

interface FlowNameDialogProps {
  title: string;
  subtitle: string;
  formId: string;
  initial: { name: string; description: string };
  submitLabel: string;
  busyLabel: string;
  onClose: () => void;
  /** Gets the trimmed name and description; a refusal shows in the dialog. */
  submit: (name: string, description: string) => Promise<void>;
}

function FlowNameDialog({ title, subtitle, formId, initial, submitLabel, busyLabel, onClose, submit }: FlowNameDialogProps) {
  const t = useT();
  const [name, setName] = useState(initial.name);
  const [description, setDescription] = useState(initial.description);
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
      await submit(name.trim(), description.trim());
    } catch (error) {
      setProblem(problemMessage(error, t));
      setBusy(false);
    }
  }

  return (
    <Dialog title={title} subtitle={subtitle} icon={<Icon name="flow" />}
      closeLabel={t('dialog.close')} onClose={onClose} step="name" closable={!busy} focusFirst="input"
      footer={(
        <>
          <span className="grow" />
          <button type="button" className="btn ghost" onClick={onClose} disabled={busy}>{t('agents.cancel')}</button>
          <button type="submit" form={formId} className="btn primary" disabled={!ready || busy}>
            {busy ? <><span className="spin" aria-hidden="true" /> {busyLabel}</> : submitLabel}
          </button>
        </>
      )}>
      <form id={formId} className="m-body" onSubmit={(event) => { event.preventDefault(); void create(); }}>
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
