import { type FormEvent, useId, useRef, useState } from 'react';
import { api } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import type { AgentModel } from '../../domain/agents';
import { type DraftingSettings, unchangedDrafting } from '../../domain/drafting';
import type { LlmProviders } from '../../domain/settings';
import { characterCount, limitCharacters } from '../../domain/workspaces';
import { useLanguage, useT } from '../../i18n/i18n';
import { settingsHref } from '../../navigation';
import { AgentModelPicker } from '../agents/AgentModelPicker';
import { Counter } from '../agents/FormParts';
import { SavedStatus, SettingsCard } from './SettingsParts';
import { SuggestedRulesCard } from './SuggestedRulesCard';
import { SaveProblem, useCardSave } from './useCardSave';

interface CardProps {
  saved: DraftingSettings;
  onSaved: (next: DraftingSettings) => void;
  onReload: () => void;
}

/**
 * Settings › Tuga › Assisted creation (ADR 0029): whether Tuga drafts agents and skills, and on which model. Tuga only
 * drafts; a person creates, edits and publishes.
 */
export function DraftingCard({ saved, providers, onSaved, onReload }: CardProps & { providers: LlmProviders }) {
  const t = useT();
  const [enabled, setEnabled] = useState(saved.enabled);
  const [ownModel, setOwnModel] = useState(saved.modelPicked);
  const [model, setModel] = useState<AgentModel>(saved.model);
  const [agents, setAgents] = useState(saved.draftAgents);
  const [skills, setSkills] = useState(saved.draftSkills);
  const save = useCardSave(api.saveDrafting, onSaved);
  const modelChanged = ownModel !== saved.modelPicked || (ownModel && (model.provider !== saved.model.provider
    || model.model !== saved.model.model || model.effort !== saved.model.effort));
  const dirty = enabled !== saved.enabled || modelChanged || agents !== saved.draftAgents
    || skills !== saved.draftSkills;

  function change<T>(set: (value: T) => void) {
    return (value: T) => { save.reset(); set(value); };
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    if (!dirty || nothing) return;
    void save.run({
      ...unchangedDrafting(saved), enabled, draftAgents: agents, draftSkills: skills,
      provider: ownModel ? model.provider : null, model: ownModel ? model.model : null,
      effort: ownModel ? model.effort : null,
    });
  }

  const nothing = enabled && !agents && !skills;
  const status = !saved.enabled ? null : (!saved.agentsReady && saved.draftAgents) || (!saved.skillsReady && saved.draftSkills)
    ? <p className="alert error" role="note"><Icon name="alert" /> {t('settings.drafting.notReady')}</p> : null;

  return (
    <SettingsCard id="tuga-drafting" title={t('settings.drafting')} lead={t('settings.drafting.lead')}>
      <form noValidate onSubmit={submit} className="drafting-form">
        <SaveProblem save={save} onReload={onReload} />
        {status}
        <label className="drafting-switch">
          <input type="checkbox" checked={enabled} onChange={(event) => change(setEnabled)(event.target.checked)} />
          <span>
            <strong>{t('settings.drafting.on')}</strong><br />
            <span className="hint">{enabled ? t('settings.drafting.on.yes') : t('settings.drafting.on.no')}</span>
          </span>
        </label>
        {enabled && (
          <>
            <fieldset className="drafting-part">
              <legend>{t('settings.drafting.model')}</legend>
              <p className="hint">
                {t('settings.drafting.model.lead')} <a href={settingsHref('llm')}>{t('settings.drafting.model.link')}</a>.
              </p>
              <div className="drafting-choices">
                <label><input type="radio" name="drafting-model" checked={!ownModel}
                  onChange={() => change(setOwnModel)(false)} /> {t('settings.drafting.model.tuga')}</label>
                <label><input type="radio" name="drafting-model" checked={ownModel}
                  onChange={() => change(setOwnModel)(true)} /> {t('settings.drafting.model.own')}</label>
              </div>
              {ownModel && <AgentModelPicker value={model} providers={providers} onChange={change(setModel)} />}
            </fieldset>
            <fieldset className="drafting-part">
              <legend>{t('settings.drafting.may')}</legend>
              {nothing && <p className="hint error-text">{t('settings.drafting.may.none')}</p>}
              <div className="drafting-choices">
                <label><input type="checkbox" checked={agents}
                  onChange={(event) => change(setAgents)(event.target.checked)} /> {t('settings.drafting.may.agents')}</label>
                <label><input type="checkbox" checked={skills}
                  onChange={(event) => change(setSkills)(event.target.checked)} /> {t('settings.drafting.may.skills')}</label>
              </div>
            </fieldset>
            <p className="tuga-before">
              {t('settings.drafting.before')} <a href={settingsHref('guardrails')}>{t('settings.tuga.prompt.beforeLink')}</a>.
            </p>
          </>
        )}
        <div className="settings-actions">
          <SavedStatus saved={save.saved && !dirty} />
          <button type="submit" className="btn primary" disabled={!save.busy && (!dirty || nothing)}
            aria-disabled={save.busy || undefined}>
            {save.busy ? t('settings.saving') : t('settings.save')}
          </button>
        </div>
      </form>
    </SettingsCard>
  );
}

/** The workspace's writing rules (ADR 0031): ConXist's suggestions to start, more to add, Reset to put them back. */
export function WritingRulesCard({ saved, onSaved, onReload }: CardProps) {
  const t = useT();
  const save = useCardSave(api.saveDrafting, onSaved);
  return (
    <SuggestedRulesCard id="tuga-writing-rules" title={t('settings.drafting.rules')}
      lead={t('settings.drafting.rules.lead')} label={t('settings.drafting.rules.label')}
      hint={t('settings.drafting.rules.hint')} save={save} onReload={onReload}
      rules={{ text: saved.writingRules, edited: saved.writingRulesEdited, suggested: saved.suggestedWritingRules,
        more: saved.moreWritingRules, max: saved.maxWritingRules }}
      onSave={(writingRules) => save.run({ ...unchangedDrafting(saved), writingRules })} />
  );
}

type Mode = 'view' | 'warn' | 'edit' | 'restore';

/** ConXist's writing guide: what every draft follows, editable after a warning, with Restore once edited. */
export function WritingGuideCard({ saved, onSaved, onReload }: CardProps) {
  const t = useT();
  const language = useLanguage();
  const [mode, setMode] = useState<Mode>('view');
  const [text, setText] = useState(saved.guide);
  const save = useCardSave(api.saveDrafting, onSaved);
  const editButton = useRef<HTMLButtonElement>(null);
  const ids = { field: useId(), hint: useId(), count: useId() };
  const edited = saved.guideEdited;
  const blank = text.trim() === '';

  function startEditing() {
    save.reset();
    setText(saved.guide);
    setMode('edit');
  }

  function stopEditing() {
    setMode('view');
    requestAnimationFrame(() => editButton.current?.focus());
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (blank) return;
    if (text.trim() === saved.guide) { stopEditing(); return; }
    if (await save.run({ ...unchangedDrafting(saved), guide: text })) stopEditing();
  }

  async function restore() {
    if (await save.run({ ...unchangedDrafting(saved), guide: null })) stopEditing();
  }

  const changedOn = saved.guideChangedAt
    ? new Intl.DateTimeFormat(language, { dateStyle: 'medium' }).format(new Date(saved.guideChangedAt)) : '';
  const badge = edited
    ? <span className="edited-pill">{t('settings.tuga.prompt.edited')}</span>
    : <span className="always-on"><Icon name="check" size={14} /> {t('settings.tuga.prompt.default')}</span>;
  const actions = mode === 'edit' ? null : (
    <div className="card-actions">
      {edited && (
        <button type="button" className="btn sm" onClick={() => { save.reset(); setMode('restore'); }}>
          {t('settings.tuga.prompt.restore')}
        </button>
      )}
      <button ref={editButton} type="button" className="btn sm" onClick={() => (edited ? startEditing() : setMode('warn'))}>
        <Icon name="edit" size={14} /> {t('settings.tuga.prompt.edit')}
      </button>
    </div>
  );

  return (
    <SettingsCard id="tuga-guide" title={t('settings.guide')} lead={t('settings.guide.lead')} badge={badge}
      action={actions}>
      {edited && <div className="edited-note" role="note">{t('settings.guide.editedBody', { date: changedOn })}</div>}
      {mode !== 'restore' && <SaveProblem save={save} onReload={onReload} />}
      {mode === 'edit' ? (
        <form className="guardrails-form" noValidate onSubmit={(event) => void submit(event)}>
          <div className="field">
            <label htmlFor={ids.field}>{t('settings.guide.label')}</label>
            <textarea id={ids.field} rows={12} value={text} readOnly={save.busy} autoFocus
              onChange={(event) => { save.reset(); setText(limitCharacters(event.target.value, saved.maxGuide)); }}
              aria-invalid={blank || undefined} aria-describedby={`${ids.hint} ${ids.count}`} />
            <div className="field-foot">
              <span id={ids.hint} className={blank ? 'hint error-text' : 'hint'}>
                {blank ? t('settings.guide.empty') : t('settings.guide.hint')}
              </span>
              <Counter id={ids.count} count={characterCount(text)} max={saved.maxGuide} />
            </div>
          </div>
          <div className="settings-actions">
            <button type="button" className="btn" onClick={stopEditing} disabled={save.busy}>{t('dialog.cancel')}</button>
            <button type="submit" className="btn primary" disabled={!save.busy && blank} aria-disabled={save.busy || undefined}>
              {save.busy ? t('settings.saving') : t('settings.save')}
            </button>
          </div>
        </form>
      ) : (
        <>
          <p className="tuga-prompt-label">{t('settings.guide.label')}</p>
          <pre className="tuga-prompt">{saved.guide}</pre>
          <SavedStatus saved={save.saved} />
        </>
      )}
      {mode === 'warn' && (
        <Dialog title={t('settings.guide.warn.title')} subtitle={t('settings.guide.warn.subtitle')}
          icon={<Icon name="alert" />} closeLabel={t('dialog.close')} onClose={stopEditing} step="warn-guide"
          focusFirst=".m-foot .btn:not(.danger)"
          footer={(
            <>
              <span className="grow" />
              <button type="button" className="btn" onClick={stopEditing}>{t('dialog.cancel')}</button>
              <button type="button" className="btn danger" onClick={startEditing}>{t('settings.tuga.warn.go')}</button>
            </>
          )}>
          <div className="m-body">
            <p>{t('settings.guide.warn.lead')}</p>
            <ul className="warn-list">
              {(['1', '2'] as const).map((n) => <li key={n}>{t(`settings.guide.warn.${n}`)}</li>)}
            </ul>
            <p className="muted">{t('settings.guide.warn.safe')}</p>
          </div>
        </Dialog>
      )}
      {mode === 'restore' && (
        <Dialog title={t('settings.guide.restore.title')} subtitle={t('settings.tuga.restore.subtitle')}
          icon={<Icon name="sync" />} closeLabel={t('dialog.close')} onClose={stopEditing} step="restore-guide"
          focusFirst=".m-foot .btn:not(.primary)" closable={!save.busy}
          footer={(
            <>
              <span className="grow" />
              <button type="button" className="btn" onClick={stopEditing} disabled={save.busy}>{t('dialog.cancel')}</button>
              <button type="button" className="btn primary" onClick={() => void restore()} disabled={save.busy}>
                {save.busy ? t('settings.tuga.restore.busy') : t('settings.tuga.restore.go')}
              </button>
            </>
          )}>
          <div className="m-body">
            <SaveProblem save={save} onReload={onReload} />
            <p>{t('settings.guide.restore.body')}</p>
          </div>
        </Dialog>
      )}
    </SettingsCard>
  );
}
