import { useId, useState } from 'react';
import { api } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { type SkillDraft, draftedSkill } from '../../domain/drafting';
import { MAX_SKILL_NAME_LENGTH } from '../../domain/skills';
import { characterCount } from '../../domain/workspaces';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { BriefField, DraftedBy, DraftingNote, useDrafting, useDraftRequest } from '../tuga/DraftParts';

/** Room to paste a longer name and shorten it; the 64-character rule is what counts. */
const NAME_INPUT_LIMIT = MAX_SKILL_NAME_LENGTH * 2;

interface NewSkillDialogProps {
  onClose: () => void;
  onCreated: (skillId: string) => void;
}

type Step = { kind: 'brief' } | { kind: 'drafting' } | { kind: 'preview'; draft: SkillDraft };

/**
 * Name a new skill and, when the workspace lets Tuga draft (ADR 0029), say what job it teaches: Tuga drafts its
 * description and instructions, shown here before anything exists. "Start empty" opens an empty draft as before.
 */
export function NewSkillDialog({ onClose, onCreated }: NewSkillDialogProps) {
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
  const trimmed = name.trim();
  const tooLong = characterCount(trimmed) > MAX_SKILL_NAME_LENGTH;
  const canDraft = drafting?.skillsReady === true;
  const nameReady = trimmed !== '' && !tooLong;

  async function create(draft: SkillDraft | null) {
    setBusy(true);
    setProblem(null);
    let skillId: string | null = null;
    try {
      const skill = await api.createSkill(trimmed);
      skillId = skill.id;
      if (draft) await api.saveSkillDraft(skill.id, skill.revision, draftedSkill(skill.draft, draft));
      onCreated(skill.id);
    } catch (error) {
      // The skill exists even if its drafted text didn't save; it opens, empty, to be written there.
      if (skillId !== null) {
        onCreated(skillId);
        return;
      }
      setProblem(problemMessage(error, t));
      setBusy(false);
    }
  }

  async function draft() {
    const signal = request.start();
    setProblem(null);
    setStep({ kind: 'drafting' });
    try {
      setStep({ kind: 'preview', draft: await api.draftSkill(trimmed, brief.trim(), signal) });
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

  /** Enter in the form drafts when a brief is written, and never creates an empty skill unasked. */
  function submit() {
    if (!canDraft) void create(null);
    else if (nameReady && brief.trim() !== '') void draft();
  }

  const alert = problem && <p className="alert error" role="alert"><Icon name="alert" /> {problem}</p>;
  const common = {
    title: t('skills.new.title'), icon: <Icon name="skill" />, closeLabel: t('dialog.close'), closable: !busy,
  };

  if (step.kind === 'drafting') {
    return (
      <Dialog {...common} subtitle={t('drafting.skill.subtitle')} onClose={cancelDraft} step="drafting"
        footer={(
          <>
            <span className="grow" />
            <button type="button" className="btn ghost" onClick={cancelDraft}>{t('agents.cancel')}</button>
          </>
        )}>
        <div className="m-body">
          <DraftingNote name={trimmed} what={t('drafting.skill.what')} />
        </div>
      </Dialog>
    );
  }

  if (step.kind === 'preview') {
    return (
      <Dialog {...common} subtitle={t('drafting.skill.previewSubtitle')} onClose={onClose} step="preview" wide
        footer={(
          <>
            <button type="button" className="btn ghost" onClick={() => setStep({ kind: 'brief' })} disabled={busy}>
              {t('drafting.back')}
            </button>
            <span className="grow" />
            <button type="button" className="btn" onClick={() => void draft()} disabled={busy}>{t('drafting.again')}</button>
            <button type="button" className="btn primary" onClick={() => void create(step.draft)} disabled={busy}>
              {busy ? <><span className="spin" aria-hidden="true" /> {t('agents.creating')}</> : t('drafting.create')}
            </button>
          </>
        )}>
        <div className="m-body draft-preview">
          {alert}
          <DraftedBy label={t('drafting.skill.by')} />
          <h3>{trimmed}</h3>
          <p className="draft-label">{t('drafting.skill.description')}</p>
          <p className="draft-text">{step.draft.description}</p>
          <p className="draft-label">{t('drafting.instructions')}</p>
          <div className="draft-box mono" tabIndex={0} role="region" aria-label={t('drafting.instructions')}>
            {step.draft.instructions}
          </div>
          <p className="hint">{t('drafting.skill.after')}</p>
        </div>
      </Dialog>
    );
  }

  return (
    <Dialog {...common} subtitle={canDraft ? t('drafting.skill.lead') : t('skills.new.subtitle')} onClose={onClose}
      step="name" focusFirst="input"
      footer={(
        <>
          <button type="button" className="btn ghost" onClick={onClose} disabled={busy}>{t('agents.cancel')}</button>
          <span className="grow" />
          {canDraft ? (
            <>
              <button type="button" className="btn" onClick={() => void create(null)} disabled={busy || !nameReady}>
                {busy ? <><span className="spin" aria-hidden="true" /> {t('agents.creating')}</> : t('drafting.empty')}
              </button>
              <button type="submit" form="new-skill" className="btn primary"
                disabled={busy || !nameReady || brief.trim() === ''}>
                <Icon name="spark" size={16} /> {t('drafting.draft')}
              </button>
            </>
          ) : (
            <button type="submit" form="new-skill" className="btn primary" disabled={busy || !nameReady}>
              {busy ? <><span className="spin" aria-hidden="true" /> {t('agents.creating')}</> : t('agents.create')}
            </button>
          )}
        </>
      )}>
      <form id="new-skill" className="m-body" onSubmit={(event) => { event.preventDefault(); submit(); }}>
        {alert}
        <div className="field">
          <label htmlFor={nameId}>{t('skill.name')}</label>
          <input id={nameId} type="text" value={name} maxLength={NAME_INPUT_LIMIT}
            placeholder={t('skill.name.placeholder')} aria-invalid={tooLong || undefined} aria-describedby={hintId}
            onChange={(event) => setName(event.target.value)} />
          <span id={hintId} className={tooLong ? 'hint error-text' : 'hint'}>
            {tooLong ? t('api.skill.name-too-long') : t('skills.new.hint')}
          </span>
        </div>
        {canDraft && drafting && (
          <BriefField label={t('drafting.skill.brief')} value={brief} max={drafting.maxBrief} onChange={setBrief} />
        )}
      </form>
    </Dialog>
  );
}
