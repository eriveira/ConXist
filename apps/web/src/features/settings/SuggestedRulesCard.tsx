import { type FormEvent, useId, useRef, useState } from 'react';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { hasRule, withRule } from '../../domain/suggestedRules';
import { characterCount, limitCharacters } from '../../domain/workspaces';
import { useT } from '../../i18n/i18n';
import { Counter } from '../agents/FormParts';
import { SavedStatus, SettingsCard } from './SettingsParts';
import { SaveProblem } from './useCardSave';

/** One of a workspace's rule boxes as saved: its text, whether it is the workspace's own, and ConXist's suggestions. */
export interface SavedRules {
  text: string;
  edited: boolean;
  suggested: string;
  more: string[];
  max: number;
}

/** What the card shows of a save in progress, as `useCardSave` gives it. */
interface SaveState {
  busy: boolean;
  saved: boolean;
  problem: string | null;
  stale: boolean;
  reset: () => void;
}

/**
 * A workspace's own rules (ADR 0031), the same in Settings › Guardrails and Settings › Tuga: they start with ConXist's
 * suggestions, more suggestions add a line with one press, and Reset puts the suggestions back after one question.
 * The rules are the workspace's own, so editing them needs no warning.
 */
export function SuggestedRulesCard({ id, title, lead, label, hint, rules, save, onSave, onReload }: {
  id: string; title: string; lead: string; label: string; hint: string;
  rules: SavedRules;
  save: SaveState;
  /** Saves the rules, or ConXist's suggestions for null; true when it went through. */
  onSave: (rules: string | null) => Promise<boolean>;
  onReload: () => void;
}) {
  const t = useT();
  const [text, setText] = useState(rules.text);
  const [resetting, setResetting] = useState(false);
  const resetButton = useRef<HTMLButtonElement>(null);
  const field = useRef<HTMLTextAreaElement>(null);
  const ids = { field: useId(), hint: useId(), count: useId(), more: useId() };
  const dirty = text.trim() !== rules.text;
  const suggestedCount = rules.suggested.split('\n').filter((line) => line.trim() !== '').length;

  function change(next: string) {
    save.reset();
    setText(limitCharacters(next, rules.max));
  }

  function add(rule: string) {
    change(withRule(text, rule));
    field.current?.focus();
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    if (dirty) void onSave(text);
  }

  function closeReset() {
    setResetting(false);
    requestAnimationFrame(() => resetButton.current?.focus());
  }

  async function reset() {
    if (await onSave(null)) {
      setText(rules.suggested);
      setResetting(false);
      requestAnimationFrame(() => field.current?.focus());
    }
  }

  const badge = rules.edited
    ? <span className="edited-pill">{t('settings.rules.edited')}</span>
    : <span className="always-on"><Icon name="check" size={14} /> {t('settings.rules.suggested')}</span>;

  return (
    <SettingsCard id={id} title={title} lead={lead} badge={badge}>
      <form className="guardrails-form" noValidate onSubmit={submit}>
        {!resetting && <SaveProblem save={save} onReload={onReload} />}
        <div className="field">
          <label htmlFor={ids.field}>{label}</label>
          <textarea ref={field} id={ids.field} rows={7} value={text} readOnly={save.busy}
            onChange={(event) => change(event.target.value)} aria-describedby={`${ids.hint} ${ids.count}`} />
          <div className="field-foot">
            <span id={ids.hint} className="hint">{hint}</span>
            <Counter id={ids.count} count={characterCount(text)} max={rules.max} />
          </div>
        </div>
        {rules.more.length > 0 && (
          <div className="rule-suggestions" role="group" aria-labelledby={ids.more}>
            <h3 id={ids.more}>{t('settings.rules.more')}</h3>
            <p className="hint">{t('settings.rules.more.lead')}</p>
            <div className="rule-chips">
              {rules.more.map((rule) => {
                const added = hasRule(text, rule);
                return (
                  <button key={rule} type="button" className={added ? 'rule-chip added' : 'rule-chip'}
                    disabled={added || save.busy}
                    aria-label={t(added ? 'settings.rules.more.added' : 'settings.rules.more.add', { rule })}
                    onClick={() => add(rule)}>
                    <Icon name={added ? 'check' : 'plus'} size={14} /> {rule}
                  </button>
                );
              })}
            </div>
          </div>
        )}
        <div className="settings-actions">
          <SavedStatus saved={save.saved && !dirty} />
          {rules.edited && (
            <button ref={resetButton} type="button" className="btn" disabled={save.busy}
              onClick={() => { save.reset(); setResetting(true); }}>
              {t('settings.rules.reset')}
            </button>
          )}
          {/* Kept focusable while it saves, so a keyboard user stays on it. */}
          <button type="submit" className="btn primary" disabled={!save.busy && !dirty} aria-disabled={save.busy || undefined}>
            {save.busy && !resetting ? t('settings.saving') : t('settings.save')}
          </button>
        </div>
      </form>
      {resetting && (
        <Dialog title={t('settings.rules.reset.title')} subtitle={t('settings.rules.reset.subtitle')}
          icon={<Icon name="sync" />} closeLabel={t('dialog.close')} onClose={closeReset} step={`reset-${id}`}
          focusFirst=".m-foot .btn:not(.primary)" closable={!save.busy}
          footer={(
            <>
              <span className="grow" />
              <button type="button" className="btn" onClick={closeReset} disabled={save.busy}>{t('dialog.cancel')}</button>
              <button type="button" className="btn primary" onClick={() => void reset()} disabled={save.busy}>
                {save.busy ? t('settings.rules.reset.busy') : t('settings.rules.reset.go')}
              </button>
            </>
          )}>
          <div className="m-body">
            <SaveProblem save={save} onReload={onReload} />
            <p>{t('settings.rules.reset.body', { count: suggestedCount })}</p>
          </div>
        </Dialog>
      )}
    </SettingsCard>
  );
}
