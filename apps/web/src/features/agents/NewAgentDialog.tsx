import { useId, useState } from 'react';
import { api } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { MAX_NAME_LENGTH } from '../../domain/agents';
import { type AgentDraft, draftedAgent, draftedSkill } from '../../domain/drafting';
import { characterCount } from '../../domain/workspaces';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { BriefField, DraftedBy, DraftingNote, useDrafting, useDraftRequest } from '../tuga/DraftParts';

/** Room to paste a longer name and shorten it; the 60-character rule is what counts. */
const NAME_INPUT_LIMIT = MAX_NAME_LENGTH * 2;

interface NewAgentDialogProps {
  onClose: () => void;
  onCreated: (agentId: string) => void;
}

type Step =
  | { kind: 'brief' }
  | { kind: 'drafting' }
  | { kind: 'preview'; draft: AgentDraft; skills: Set<string>; missing: Set<string> }
  /** The agent exists, but part of the draft or a missing skill didn't make it; the person opens it from here. */
  | { kind: 'partly'; agentId: string; problems: string[] };

/**
 * Name the agent and, when the workspace lets Tuga draft (ADR 0029), say what it should do: Tuga drafts its purpose,
 * instructions and skills, shown here before anything exists. "Start empty" opens an empty draft as before.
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
      setStep({ kind: 'preview', draft: answer, skills: new Set(answer.skills.map((skill) => skill.id)), missing: new Set() });
    } catch (error) {
      if (signal.aborted) return;
      setProblem(problemMessage(error, t));
      setStep({ kind: 'brief' });
    }
  }

  function cancelDraft() {
    request.stop();
    onClose();
  }

  async function createDraft(preview: Extract<Step, { kind: 'preview' }>) {
    setBusy(true);
    setProblem(null);
    let agentId: string | null = null;
    try {
      const agent = await api.createAgent({ name: trimmed });
      agentId = agent.id;
      await api.saveAgentDraft(agent.id, agent.revision, draftedAgent(agent.draft, preview.draft, preview.skills));
    } catch (error) {
      if (agentId === null) {
        setProblem(problemMessage(error, t));
        setBusy(false);
        return;
      }
      setStep({ kind: 'partly', agentId, problems: [t('drafting.agent.notSaved', { problem: problemMessage(error, t) })] });
      setBusy(false);
      return;
    }
    const problems: string[] = [];
    for (const missing of preview.draft.missingSkills.filter((skill) => preview.missing.has(skill.name))) {
      try {
        const skillDraft = await api.draftSkill(missing.name, missing.brief);
        const skill = await api.createSkill(missing.name);
        await api.saveSkillDraft(skill.id, skill.revision, draftedSkill(skill.draft, skillDraft));
      } catch (error) {
        problems.push(t('drafting.agent.skillFailed', { name: missing.name, problem: problemMessage(error, t) }));
      }
    }
    if (problems.length === 0) {
      onCreated(agentId);
      return;
    }
    setStep({ kind: 'partly', agentId, problems });
    setBusy(false);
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
    const toggle = (set: Set<string>, key: string) => {
      const next = new Set(set);
      if (!next.delete(key)) next.add(key);
      return next;
    };
    return (
      <Dialog {...common} subtitle={t('drafting.agent.previewSubtitle')} onClose={onClose} step="preview" wide
        footer={(
          <>
            <button type="button" className="btn ghost" onClick={() => setStep({ kind: 'brief' })} disabled={busy}>
              {t('drafting.back')}
            </button>
            <span className="grow" />
            <button type="button" className="btn" onClick={() => void draft()} disabled={busy}>{t('drafting.again')}</button>
            <button type="button" className="btn primary" onClick={() => void createDraft(step)} disabled={busy}>
              {busy ? <><span className="spin" aria-hidden="true" /> {t('agents.creating')}</> : t('drafting.create')}
            </button>
          </>
        )}>
        <div className="m-body draft-preview">
          {alert}
          <DraftedBy label={t('drafting.agent.by')} />
          <h3>{trimmed}</h3>
          <p className="draft-label">{t('agent.purpose')}</p>
          <p className="draft-text">{step.draft.purpose}</p>
          <p className="draft-label">{t('drafting.instructions')}</p>
          <div className="draft-box" tabIndex={0} role="region" aria-label={t('drafting.instructions')}>
            {step.draft.instructions}
          </div>
          {step.draft.skills.length > 0 && (
            <fieldset className="draft-picks">
              <legend className="draft-label">{t('drafting.agent.skills')}</legend>
              {step.draft.skills.map((skill) => (
                <label key={skill.id} className="draft-pick">
                  <input type="checkbox" checked={step.skills.has(skill.id)} disabled={busy}
                    onChange={() => setStep({ ...step, skills: toggle(step.skills, skill.id) })} />
                  <span>
                    <strong>{skill.name}</strong> <span className="pill">v{skill.version}</span>
                    {skill.why && <><br /><span className="hint">{skill.why}</span></>}
                  </span>
                </label>
              ))}
            </fieldset>
          )}
          {step.draft.missingSkills.length > 0 && (
            <fieldset className="draft-picks">
              <legend className="draft-label">{t('drafting.agent.missing')}</legend>
              {step.draft.missingSkills.map((skill) => (
                <label key={skill.name} className="draft-pick">
                  <input type="checkbox" checked={step.missing.has(skill.name)} disabled={busy}
                    onChange={() => setStep({ ...step, missing: toggle(step.missing, skill.name) })} />
                  <span>
                    <strong>{skill.name}</strong> <span className="pill">{t('drafting.agent.new')}</span>
                    <br /><span className="hint">{skill.brief} {t('drafting.agent.missingHint')}</span>
                  </span>
                </label>
              ))}
            </fieldset>
          )}
          <p className="hint">{t('drafting.agent.after')}</p>
        </div>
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
          <ul className="warn-list">{step.problems.map((text) => <li key={text}>{text}</li>)}</ul>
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
              <button type="submit" form="new-agent" className="btn" disabled={busy || !nameReady}>
                {busy ? <><span className="spin" aria-hidden="true" /> {t('agents.creating')}</> : t('drafting.empty')}
              </button>
              <button type="button" className="btn primary" onClick={() => void draft()}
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
      <form id="new-agent" className="m-body" onSubmit={(event) => { event.preventDefault(); void startEmpty(); }}>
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
