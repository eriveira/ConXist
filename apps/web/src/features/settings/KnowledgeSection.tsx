import { useCallback, useEffect, useId, useRef, useState } from 'react';
import { knowledgeApi } from '../../api/knowledge';
import { Dialog } from '../../components/Dialog';
import { Icon } from '../../components/Icon';
import { Select } from '../../components/Select';
import { ErrorState, LoadingState, SavedStatus, SettingsCard } from '../../components/SettingsParts';
import { Switch } from '../../components/Switch';
import {
  changed, changeOf, type KnowledgeChange, type KnowledgeSettings, type KnowledgeSourceStatus, reindexes, settingsValid,
} from '../../domain/knowledge';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import { SaveProblem, useCardSave } from './useCardSave';

type State = { status: 'loading' } | { status: 'error' }
  | { status: 'ready'; saved: KnowledgeSettings; sources: KnowledgeSourceStatus[] };

type Asking = { kind: 'save' } | { kind: 'reindex' } | { kind: 'off'; source: KnowledgeSourceStatus } | null;

/**
 * Settings › Knowledge (ADR 0070): only the parameters (owner, 2026-12-16): the embedding model, how meetings are cut
 * into passages, how many a search returns and how close they must be, and which kept sources are searched. A change
 * that re-indexes every meeting asks first; the indexing itself shows on the Knowledge page.
 */
export function KnowledgeSection() {
  const t = useT();
  const [state, setState] = useState<State>({ status: 'loading' });
  const [draft, setDraft] = useState<KnowledgeChange | null>(null);
  const [asking, setAsking] = useState<Asking>(null);
  const [problem, setProblem] = useState<string | null>(null);
  const [working, setWorking] = useState(false);
  const loads = useRef(0);

  const load = useCallback(() => {
    const count = ++loads.current;
    setState({ status: 'loading' });
    Promise.all([knowledgeApi.settings(), knowledgeApi.status()])
      .then(([saved, status]) => {
        if (count !== loads.current) return;
        setState({ status: 'ready', saved, sources: status.sources });
        setDraft(changeOf(saved));
      })
      .catch(() => { if (count === loads.current) setState({ status: 'error' }); });
  }, []);
  useEffect(load, [load]);

  const save = useCardSave(knowledgeApi.saveSettings, (next: KnowledgeSettings) => {
    setState((current) => current.status === 'ready' ? { ...current, saved: next } : current);
    setDraft(changeOf(next));
  });

  if (state.status === 'loading') return <LoadingState />;
  if (state.status === 'error' || !draft) return <ErrorState onRetry={load} />;
  const current = draft;
  const saved = changeOf(state.saved);
  const limits = state.saved.limits;
  const dirty = changed(saved, draft);
  const valid = settingsValid(draft, limits);
  const edit = (change: Partial<KnowledgeChange>) => { save.reset(); setDraft({ ...draft, ...change }); };

  async function act(work: () => Promise<void>) {
    setWorking(true);
    setProblem(null);
    try {
      await work();
      setAsking(null);
    } catch (error) {
      setProblem(problemMessage(error, t));
    } finally {
      setWorking(false);
    }
  }

  function setSearched(source: KnowledgeSourceStatus, searched: boolean) {
    void act(async () => {
      await knowledgeApi.searchSource(source.sourceId, searched);
      setState((current) => current.status !== 'ready' ? current : {
        ...current,
        sources: current.sources.map((each) => each.sourceId === source.sourceId ? { ...each, searched } : each),
      });
    });
  }

  function submit() {
    if (!dirty || !valid || save.busy) return;
    if (reindexes(saved, current)) setAsking({ kind: 'save' });
    else void save.run(current);
  }

  const overlapOptions = Array.from({ length: limits.maxOverlapTurns + 1 }, (_, turns) => ({
    value: turns,
    label: turns === 0 ? t('settings.knowledge.overlap.0') : turns === 1 ? t('settings.knowledge.overlap.1')
      : t('settings.knowledge.overlap.n', { count: turns }),
  }));

  return (
    <div className="knowledge-settings">
      <form noValidate onSubmit={(event) => { event.preventDefault(); submit(); }}>
        <SettingsCard id="knowledge-model" title={t('settings.knowledge.model')}>
          <div className="field">
            <label htmlFor="knowledge-model-pick">{t('settings.knowledge.model.label')}</label>
            <Select id="knowledge-model-pick" value={draft.model} disabled={save.busy}
              options={state.saved.models.map((model) => ({ value: model, label: model, group: 'OpenAI' }))}
              onChange={(model) => edit({ model })} />
          </div>
        </SettingsCard>
        <SettingsCard id="knowledge-passages" title={t('settings.knowledge.passages')}>
          <div className="knowledge-fields">
            <NumberField label={t('settings.knowledge.passageTokens')} value={draft.passageTokens} busy={save.busy}
              min={limits.minPassageTokens} max={limits.maxPassageTokens} onChange={(passageTokens) => edit({ passageTokens })} />
            <div className="field">
              <label htmlFor="knowledge-overlap">{t('settings.knowledge.overlap')}</label>
              <Select id="knowledge-overlap" value={draft.overlapTurns} options={overlapOptions} disabled={save.busy}
                onChange={(overlapTurns) => edit({ overlapTurns })} />
            </div>
            <NumberField label={t('settings.knowledge.results')} value={draft.results} busy={save.busy}
              min={limits.minResults} max={limits.maxResults} onChange={(results) => edit({ results })} />
            <NumberField label={t('settings.knowledge.lowestMatch')} value={draft.lowestMatch} busy={save.busy} min={0} max={1}
              step={0.05} onChange={(lowestMatch) => edit({ lowestMatch })} />
          </div>
          <div className="knowledge-switch">
            <span aria-hidden="true">{t('settings.knowledge.titleInFront')}</span>
            <Switch on={draft.titleInFront} label={t('settings.knowledge.titleInFront')} disabled={save.busy}
              onLabel={t('settings.tools.on')} offLabel={t('settings.tools.off')}
              onChange={(titleInFront) => edit({ titleInFront })} />
          </div>
          <SaveProblem save={save} onReload={load} />
          <div className="settings-actions">
            <SavedStatus saved={save.saved && !dirty} />
            <button type="submit" className="btn primary" disabled={!save.busy && (!dirty || !valid)}
              aria-disabled={save.busy || undefined}>
              {save.busy ? t('settings.saving') : t('settings.knowledge.save')}
            </button>
          </div>
        </SettingsCard>
      </form>
      <SettingsCard id="knowledge-sources" title={t('settings.knowledge.sources')}
        action={state.sources.length > 0 && (
          <button type="button" className="btn sm" onClick={() => setAsking({ kind: 'reindex' })}>
            <Icon name="sync" size={16} /> {t('settings.knowledge.reindex')}
          </button>
        )}>
        {state.sources.length === 0 && <p className="muted">{t('settings.knowledge.sources.empty')}</p>}
        <ul className="knowledge-sources">
          {state.sources.map((source) => (
            <li key={source.sourceId}>
              <span className="grow">
                <b>{source.name}</b>
                <small>{t('settings.knowledge.sources.meetings', { count: source.meetings })}</small>
              </span>
              <Switch on={source.searched} label={t('settings.knowledge.searchedLabel', { name: source.name })}
                onLabel={t('settings.knowledge.searched')} offLabel={t('settings.knowledge.notSearched')} disabled={working}
                onChange={(on) => on ? setSearched(source, true) : setAsking({ kind: 'off', source })} />
            </li>
          ))}
        </ul>
        {problem && !asking && <p className="alert error" role="alert"><Icon name="alert" /> {problem}</p>}
      </SettingsCard>
      {asking && (
        <Confirm asking={asking} working={working || save.busy} problem={asking.kind === 'save' ? save.problem : problem}
          onCancel={() => { setAsking(null); setProblem(null); }}
          onGo={() => {
            if (asking.kind === 'save') void save.run(draft).then((done) => { if (done) setAsking(null); });
            else if (asking.kind === 'reindex') void act(() => knowledgeApi.reindex());
            else setSearched(asking.source, false);
          }} />
      )}
    </div>
  );
}

function Confirm({ asking, working, problem, onCancel, onGo }: {
  asking: NonNullable<Asking>; working: boolean; problem: string | null; onCancel: () => void; onGo: () => void;
}) {
  const t = useT();
  const words = asking.kind === 'save'
    ? { title: t('settings.knowledge.change.title'), subtitle: t('settings.knowledge.change.subtitle'), go: t('settings.knowledge.change.go') }
    : asking.kind === 'reindex'
      ? { title: t('settings.knowledge.reindex.title'), subtitle: t('settings.knowledge.reindex.subtitle'), go: t('settings.knowledge.reindex.go') }
      : { title: t('settings.knowledge.off.title', { name: asking.source.name }), subtitle: t('settings.knowledge.off.subtitle'),
        go: t('settings.knowledge.off.go') };
  return (
    <Dialog title={words.title} subtitle={words.subtitle} icon={<Icon name={asking.kind === 'off' ? 'alert' : 'sync'} />}
      closeLabel={t('dialog.close')} onClose={onCancel} step={`knowledge-${asking.kind}`} closable={!working}
      focusFirst=".m-foot .btn:not(.primary)"
      footer={(
        <>
          <span className="grow" />
          <button type="button" className="btn" onClick={onCancel} disabled={working}>{t('dialog.cancel')}</button>
          <button type="button" className={asking.kind === 'off' ? 'btn danger' : 'btn primary'} onClick={onGo}
            disabled={working}>{working ? t('settings.saving') : words.go}</button>
        </>
      )}>
      {problem && <div className="m-body"><p className="alert error" role="alert"><Icon name="alert" /> {problem}</p></div>}
    </Dialog>
  );
}

function NumberField({ label, value, min, max, step = 1, busy, onChange }: {
  label: string; value: number; min: number; max: number; step?: number; busy: boolean; onChange: (value: number) => void;
}) {
  const t = useT();
  const id = useId();
  const hintId = useId();
  const valid = Number.isFinite(value) && value >= min && value <= max && (step !== 1 || Number.isInteger(value));
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      <input id={id} type="number" inputMode={step === 1 ? 'numeric' : 'decimal'} min={min} max={max} step={step}
        readOnly={busy} value={Number.isNaN(value) ? '' : value} placeholder={`${min}–${max}`}
        aria-invalid={!valid || undefined} aria-describedby={valid ? undefined : hintId}
        onChange={(event) => onChange(event.target.value === '' ? Number.NaN : Number(event.target.value))} />
      {!valid && <span id={hintId} className="hint error-text">{t('settings.knowledge.range', { min, max })}</span>}
    </div>
  );
}
