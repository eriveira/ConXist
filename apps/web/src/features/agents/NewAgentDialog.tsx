import { useId, useState } from 'react';
import { api } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { MAX_INSTRUCTIONS_LENGTH, MAX_NAME_LENGTH, MAX_PURPOSE_LENGTH } from '../../domain/agents';
import { type AgentDraft, draftedAgent } from '../../domain/drafting';
import { characterCount } from '../../domain/workspaces';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { BriefField, DraftedBy, DraftingNote, useDrafting, useDraftRequest } from '../tuga/DraftParts';
import { Counter, FieldError } from './FormParts';

/** Room to paste a longer name and shorten it; the 60-character rule is what counts. */
const NAME_INPUT_LIMIT = MAX_NAME_LENGTH * 2;

interface NewAgentDialogProps {
  onClose: () => void;
  onCreated: (agentId: string) => void;
}

type Step =
  | { kind: 'brief' }
  | { kind: 'drafting' }
  /** Tuga's draft as the person has changed it so far; the name is the dialog's own. */
  | { kind: 'preview'; draft: AgentDraft }
  /** The agent exists, but its drafted purpose and instructions weren't saved; the person opens it from here. */
  | { kind: 'partly'; agentId: string; problem: string };

/**
 * Name the agent and, when the workspace lets Tuga draft (ADR 0029), say what it should do: Tuga drafts its purpose and
 * instructions, which the person can change here before anything exists. "Start empty" opens an empty draft as before.
 */
export function NewAgentDialog({ onClose, onCreated }: NewAgentDialogProps) {
  const t = useT();
  const drafting = useDrafting();
  const request = useDraftRequest();
  const [name, setName] = useState('');
  const [brief, setBrief] = useState('');
  const [step, setStep] = useState<Step>({ kind: 'brief' });
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const nameId = useId();
  const hintId = useId();
  const errorId = useId();
  const trimmed = name.trim();
  const tooLong = characterCount(trimmed) > MAX_NAME_LENGTH;
  const canDraft = drafting?.agentsReady === true;
  const nameReady = trimmed !== '' && !tooLong;

  async function startEmpty() {
    setBusy(true);
    setProblem(null);
    try {
      onCreated((await api.createAgent({ name: trimmed })).id);
    } catch (error) {
      setProblem(problemMessage(error, t));
      setBusy(false);
    }
  }

  async function draft() {
    const signal = request.start();
    setProblem(null);
    setStep({ kind: 'drafting' });
    try {
      const answer = await api.draftAgent(trimmed, brief.trim(), signal);
      setStep({ kind: 'preview', draft: { purpose: answer.purpose, instructions: answer.instructions } });
    } catch (error) {
      if (signal.aborted) return;
      setProblem(problemMessage(error, t));
      setStep({ kind: 'brief' });
    }
  }

  /** Stops Tuga and goes back to the name and brief, as they were. */
  function cancelDraft() {
    request.stop();
    setStep({ kind: 'brief' });
  }

  /** Enter in the form drafts when a brief is written, and never creates an empty agent unasked. */
  function submit() {
    if (!canDraft) void startEmpty();
    else if (nameReady && brief.trim() !== '') void draft();
  }

  async function createDraft(draft: AgentDraft) {
    setBusy(true);
    setProblem(null);
    let agentId: string | null = null;
    try {
      const agent = await api.createAgent({ name: trimmed });
      agentId = agent.id;
      await api.saveAgentDraft(agent.id, agent.revision, draftedAgent(agent.draft, draft));
      onCreated(agent.id);
    } catch (error) {
      if (agentId === null) {
        setProblem(problemMessage(error, t));
      } else {
        setStep({ kind: 'partly', agentId, problem: t('drafting.agent.notSaved', { problem: problemMessage(error, t) }) });
      }
      setBusy(false);
    }
  }

  const alert = problem && <p className="alert error" role="alert"><Icon name="alert" /> {problem}</p>;
  const common = {
    title: t('agents.new.title'), icon: <Icon name="agents" />, closeLabel: t('dialog.close'), closable: !busy,
  };

  if (step.kind === 'drafting') {
    return (
      <Dialog {...common} subtitle={t('drafting.agent.subtitle')} onClose={cancelDraft} step="drafting"
        footer={(
          <>
            <span className="grow" />
            <button type="button" className="btn ghost" onClick={cancelDraft}>{t('agents.cancel')}</button>
          </>
        )}>
        <div className="m-body">
          <DraftingNote name={trimmed} what={t('drafting.agent.what')} />
        </div>
      </Dialog>
    );
  }

  if (step.kind === 'preview') {
    const edited = step.draft;
    const change = (part: Partial<AgentDraft>) => setStep({ kind: 'preview', draft: { ...edited, ...part } });
    const fits = nameReady && characterCount(edited.purpose.trim()) <= MAX_PURPOSE_LENGTH
      && characterCount(edited.instructions.trimEnd()) <= MAX_INSTRUCTIONS_LENGTH;
    return (
      <Dialog {...common} subtitle={t('drafting.agent.previewSubtitle')} onClose={onClose} step="preview" wide
        focusFirst="textarea"
        footer={(
          <>
            <button type="button" className="btn ghost" onClick={() => setStep({ kind: 'brief' })} disabled={busy}>
              {t('drafting.back')}
            </button>
            <span className="grow" />
            <button type="button" className="btn" onClick={() => void draft()} disabled={busy}>{t('drafting.again')}</button>
            <button type="submit" form="new-agent-draft" className="btn primary" disabled={busy || !fits}>
              {busy ? <><span className="spin" aria-hidden="true" /> {t('agents.creating')}</> : t('drafting.create')}
            </button>
          </>
        )}>
        <form id="new-agent-draft" className="m-body draft-preview"
          onSubmit={(event) => { event.preventDefault(); if (fits) void createDraft(edited); }}>
          {alert}
          <DraftedBy label={t('drafting.agent.by')} />
          <DraftFields name={name} purpose={edited.purpose} instructions={edited.instructions} busy={busy}
            onName={setName} onChange={change} />
          <p className="hint">{t('drafting.agent.after')}</p>
        </form>
      </Dialog>
    );
  }

  if (step.kind === 'partly') {
    return (
      <Dialog {...common} subtitle={t('drafting.agent.partlySubtitle')} onClose={() => onCreated(step.agentId)}
        step="partly" focusFirst=".m-foot .btn.primary"
        footer={(
          <>
            <span className="grow" />
            <button type="button" className="btn primary" onClick={() => onCreated(step.agentId)}>
              {t('drafting.agent.open')}
            </button>
          </>
        )}>
        <div className="m-body">
          <p className="alert error" role="alert"><Icon name="alert" /> {t('drafting.agent.partly')}</p>
          <ul className="warn-list"><li>{step.problem}</li></ul>
        </div>
      </Dialog>
    );
  }

  return (
    <Dialog {...common} subtitle={canDraft ? t('drafting.agent.lead') : t('agents.new.subtitle')} onClose={onClose}
      step="name" focusFirst="input"
      footer={(
        <>
          <button type="button" className="btn ghost" onClick={onClose} disabled={busy}>{t('agents.cancel')}</button>
          <span className="grow" />
          {canDraft ? (
            <>
              <button type="button" className="btn" onClick={() => void startEmpty()} disabled={busy || !nameReady}>
                {busy ? <><span className="spin" aria-hidden="true" /> {t('agents.creating')}</> : t('drafting.empty')}
              </button>
              <button type="submit" form="new-agent" className="btn primary"
                disabled={busy || !nameReady || brief.trim() === ''}>
                <Icon name="spark" size={16} /> {t('drafting.draft')}
              </button>
            </>
          ) : (
            <button type="submit" form="new-agent" className="btn primary" disabled={busy || !nameReady}>
              {busy ? <><span className="spin" aria-hidden="true" /> {t('agents.creating')}</> : t('agents.create')}
            </button>
          )}
        </>
      )}>
      <form id="new-agent" className="m-body" onSubmit={(event) => { event.preventDefault(); submit(); }}>
        {alert}
        <div className="field">
          <label htmlFor={nameId}>{t('agent.name')}</label>
          {/* Typing may run past the limit so a pasted name can be trimmed; the counted limit is checked below. */}
          <input id={nameId} type="text" value={name} maxLength={NAME_INPUT_LIMIT}
            aria-invalid={tooLong || undefined} aria-describedby={tooLong ? errorId : hintId}
            onChange={(event) => setName(event.target.value)} />
          {tooLong
            ? <span id={errorId} className="hint error-text">{t('api.agent.name-too-long')}</span>
            : <span id={hintId} className="hint">{t('agents.new.hint')}</span>}
        </div>
        {canDraft && drafting && (
          <BriefField label={t('drafting.agent.brief')} example={t('drafting.agent.example')} value={brief}
            max={drafting.maxBrief} onChange={setBrief} />
        )}
      </form>
    </Dialog>
  );
}

/** Tuga's draft as fields the person can change before creating it, with the agent page's limits (ADR 0010). */
function DraftFields({ name, purpose, instructions, busy, onName, onChange }: {
  name: string; purpose: string; instructions: string; busy: boolean;
  onName: (next: string) => void; onChange: (part: Partial<AgentDraft>) => void;
}) {
  const t = useT();
  const ids = {
    name: useId(), nameError: useId(), nameCount: useId(), purpose: useId(), purposeError: useId(),
    purposeCount: useId(), instructions: useId(), instructionsError: useId(), instructionsCount: useId(), hint: useId(),
  };
  const nameLength = characterCount(name.trim());
  const nameError = name.trim() === '' ? t('agent.problem.name-required')
    : nameLength > MAX_NAME_LENGTH ? t('api.agent.name-too-long') : null;
  const purposeLength = characterCount(purpose.trim());
  const purposeOver = purposeLength > MAX_PURPOSE_LENGTH;
  const instructionsLength = characterCount(instructions.trimEnd());
  const instructionsOver = instructionsLength > MAX_INSTRUCTIONS_LENGTH;
  return (
    <>
      <div className="field">
        <label htmlFor={ids.name}>{t('agent.name')}</label>
        <input id={ids.name} type="text" value={name} maxLength={NAME_INPUT_LIMIT} readOnly={busy}
          aria-invalid={nameError !== null || undefined}
          aria-describedby={`${nameError ? ids.nameError : ''} ${ids.nameCount}`.trim()}
          onChange={(event) => onName(event.target.value)} />
        {nameError && <FieldError id={ids.nameError}>{nameError}</FieldError>}
        <Counter id={ids.nameCount} count={nameLength} max={MAX_NAME_LENGTH} />
      </div>
      <div className="field">
        <label htmlFor={ids.purpose}>{t('agent.purpose')}</label>
        <textarea id={ids.purpose} rows={3} value={purpose} readOnly={busy}
          aria-invalid={purposeOver || undefined}
          aria-describedby={`${purposeOver ? ids.purposeError : ''} ${ids.purposeCount}`.trim()}
          onChange={(event) => onChange({ purpose: event.target.value })} />
        {purposeOver && <FieldError id={ids.purposeError}>{t('api.agent.purpose-too-long')}</FieldError>}
        <Counter id={ids.purposeCount} count={purposeLength} max={MAX_PURPOSE_LENGTH} />
      </div>
      <div className="field">
        <label htmlFor={ids.instructions}>{t('drafting.instructions')}</label>
        <textarea id={ids.instructions} className="instructions" rows={12} value={instructions} readOnly={busy}
          aria-invalid={instructionsOver || undefined}
          aria-describedby={`${instructionsOver ? ids.instructionsError : ''} ${ids.hint} ${ids.instructionsCount}`.trim()}
          onChange={(event) => onChange({ instructions: event.target.value })} />
        {instructionsOver && <FieldError id={ids.instructionsError}>{t('api.agent.instructions-too-long')}</FieldError>}
        <span id={ids.hint} className="hint"><Icon name="lock" size={14} /> {t('agent.instructions.safety')}</span>
        <Counter id={ids.instructionsCount} count={instructionsLength} max={MAX_INSTRUCTIONS_LENGTH} />
      </div>
    </>
  );
}
