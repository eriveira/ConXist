import { useEffect, useId, useRef, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import type { DraftingSettings } from '../../domain/drafting';
import { characterCount, limitCharacters } from '../../domain/workspaces';
import { useT } from '../../i18n/i18n';
import { settingsHref } from '../../navigation';
import { Counter } from '../../components/FormParts';

/**
 * The workspace's drafting settings for New agent and New skill (ADR 0029): null while they load, and also when they
 * can't be read, so the dialog still creates an empty one.
 */
export function useDrafting(): DraftingSettings | null {
  const [settings, setSettings] = useState<DraftingSettings | null>(null);
  useEffect(() => {
    let live = true;
    api.drafting().then((loaded) => { if (live) setSettings(loaded); }).catch(() => undefined);
    return () => { live = false; };
  }, []);
  return settings;
}

/** "What should it do?": the person's brief, which Tuga drafts from. */
export function BriefField({ label, example, value, max, onChange }: {
  label: string; example?: string; value: string; max: number; onChange: (next: string) => void;
}) {
  const t = useT();
  const ids = { field: useId(), hint: useId(), count: useId() };
  return (
    <div className="field">
      <label htmlFor={ids.field}>{label}</label>
      <textarea id={ids.field} rows={4} value={value} aria-describedby={`${ids.hint} ${ids.count}`}
        onChange={(event) => onChange(limitCharacters(event.target.value, max))} />
      <div className="field-foot">
        <span id={ids.hint} className="hint draft-hint">
          {example && <>{example} </>}<a href={settingsHref('tuga')}>{t('drafting.how')}</a>
        </span>
        <Counter id={ids.count} count={characterCount(value)} max={max} />
      </div>
    </div>
  );
}

/** While Tuga drafts: what it is doing, announced once. */
export function DraftingNote({ name, what }: { name: string; what: string }) {
  const t = useT();
  return (
    <div className="draft-wait" role="status" aria-live="polite">
      <span className="spin" aria-hidden="true" />
      <span><strong>{t('drafting.busy', { name })}</strong><br />{what}</span>
    </div>
  );
}

/** "Drafted by Tuga" above a preview, so it is clear none of it exists yet. */
export function DraftedBy({ label }: { label: string }) {
  return <p className="draft-by"><Icon name="spark" size={16} /> {label}</p>;
}

/**
 * Runs one draft request at a time: a new one, Cancel or closing the dialog stops the one before, so a late answer
 * never shows.
 */
export function useDraftRequest() {
  const running = useRef<AbortController | null>(null);
  useEffect(() => () => running.current?.abort(), []);
  return {
    start(): AbortSignal {
      running.current?.abort();
      running.current = new AbortController();
      return running.current.signal;
    },
    stop() {
      running.current?.abort();
      running.current = null;
    },
  };
}
