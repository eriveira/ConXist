import { useCallback, useEffect, useId, useMemo, useRef, useState, type KeyboardEvent } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { Pill } from '../../components/Pill';
import { type RunView, continuesFrom, cutShort, finishedBoxes } from '../../domain/flowRuns';
import { type VersionView, nextVersion } from '../../domain/flowVersions';
import {
  type FlowDraft, type FlowGraph, type FlowView, boxOf, flowOrder, draftBlockedBy, draftOf, flowProblems, sameDraft,
} from '../../domain/flows';
import { useLanguage, useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import type { MessageKey } from '../../i18n/messages';
import { FLOWS_HREF } from '../../navigation';
import { SaveStatus } from '../agents/SaveStatus';
import { useDraftEditor } from '../agents/useDraftEditor';
import { type SaveStorage, NO_SAVE_STORAGE } from './BoxCard';
import { FlowBoard, type Selection } from './FlowBoard';
import { PublishDialog } from './PublishDialog';
import { RunButton } from './RunButton';
import { RunLog } from './RunLog';
import { RunsControl } from './RunsControl';
import { RunsList, STATUS_TONE } from './RunsList';
import { names, runBoxName, stateText } from './runText';
import { useFlowRun } from './useFlowRun';
import { VersionsDialog } from './VersionsDialog';
import { type FlowContext, problemLine } from './flowText';

interface FlowItem {
  id: string;
  revision: number;
  draft: FlowDraft;
  view: FlowView;
}

const itemOf = (view: FlowView): FlowItem => ({ id: view.id, revision: view.revision, draft: draftOf(view), view });
const EDITOR = {
  load: (id: string) => api.flow(id).then(itemOf),
  save: (id: string, revision: number, draft: FlowDraft) => api.saveFlow(id, revision, draft).then(itemOf),
  blockedBy: draftBlockedBy,
  same: sameDraft,
};

type Tab = 'build' | 'runs';
type Doing = 'publish' | 'versions' | 'discard' | null;

const hasGate = (graph: FlowGraph | null) => !!graph && graph.boxes.some((box) => box.kind === 'GATE');

type Workspace = { status: 'loading' }
  | { status: 'ready'; context: FlowContext; storage: SaveStorage; agentsFailed: boolean;
    /** What flows can read, by `sourceKey`, or null when part of it could not load (the API checks them then). */
    readable: string[] | null };

/**
 * One flow's canvas (ADR 0043, simplified in ADR 0044): its name with when it runs beside it, and the canvas with
 * nothing else around it, so the space beside it stays free. The drawing saves on its own as a draft, with the
 * revision it was based on. The flow is renamed and deleted from the list.
 */
export function FlowPage({ flowId }: { flowId: string }) {
  const t = useT();
  const editor = useDraftEditor<FlowItem, FlowDraft>(flowId, EDITOR);
  const { state } = editor;
  const [workspace, setWorkspace] = useState<Workspace>({ status: 'loading' });
  const [selection, setSelection] = useState<Selection>(null);
  /** Show order (ADR 0053): off to start, so the canvas stays quiet while it is drawn. */
  const [showOrder, setShowOrder] = useState(false);
  const [said, setSaid] = useState<{ text: string; refused: boolean } | null>(null);
  const language = useLanguage();
  const tabsId = useId();
  const [tab, setTab] = useState<Tab>('build');
  /** The run shown on the canvas with its log (ADR 0054), or null while the flow is drawn. */
  const [runId, setRunId] = useState<string | null>(null);
  const [started, setStarted] = useState<RunView | null>(null);
  const [starting, setStarting] = useState(false);
  const [continuing, setContinuing] = useState(false);
  const [stopping, setStopping] = useState(false);
  const [runProblem, setRunProblem] = useState<string | null>(null);
  const [logHidden, setLogHidden] = useState(false);
  const [lit, setLit] = useState<string | null>(null);
  const [only, setOnly] = useState<string | null>(null);
  const { run: followed, retry: retryRun } = useFlowRun(flowId, runId, started);
  const [doing, setDoing] = useState<Doing>(null);
  /** A published version shown read-only on the canvas (ADR 0057), or null while the draft is shown. */
  const [viewing, setViewing] = useState<VersionView | null>(null);
  const [restoring, setRestoring] = useState(false);
  const [versionProblem, setVersionProblem] = useState<string | null>(null);
  const sayTimer = useRef<number | undefined>(undefined);

  const loadWorkspace = useCallback(() => {
    let live = true;
    // Each list loads on its own terms: without one, the canvas still draws and names what it can. Without the agents
    // their check is left to the API, and the page says so.
    Promise.all([
      api.agents().catch(() => null),
      api.sources().catch(() => null),
      api.mcps().then((servers) => servers.filter((server) => server.roles.includes('SOURCE'))
        .map(({ id, name, icon }) => ({ id, name, icon }))).catch(() => null),
      api.readingFolders().catch(() => null),
      api.storage().catch(() => null),
      api.storageFolder('', null).then((top) => top.folders).catch(() => null),
    ]).then(([agents, sources, connections, readingFolders, connection, topFolders]) => {
      if (!live) return;
      const kept = sources && sources.filter((source) => source.provider !== 'UPLOAD').map((source) => source.id);
      setWorkspace({ status: 'ready', agentsFailed: agents === null,
        storage: { place: connection ? connection.place : null, folders: topFolders },
        context: { agents: agents ?? [], sources: sources ?? [], connections, readingFolders },
        readable: kept && connections && readingFolders
          ? [...kept, ...connections.map((each) => each.id), ...readingFolders.map((each) => each.folder)] : null });
    });
    return () => { live = false; };
  }, []);

  useEffect(() => loadWorkspace(), [loadWorkspace]);

  useEffect(() => () => window.clearTimeout(sayTimer.current), []);

  const say = useCallback((text: string, refused = false) => {
    setSaid({ text, refused });
    window.clearTimeout(sayTimer.current);
    sayTimer.current = window.setTimeout(() => setSaid(null), refused ? 8000 : 4000);
  }, []);

  /** Picks a box and brings it into view, with focus on it, wherever the canvas is scrolled. */
  const show = useCallback((boxId: string) => {
    setSelection({ box: boxId });
    const head = document.querySelector<HTMLElement>(`[data-box="${CSS.escape(boxId)}"] .fbox-head`);
    head?.scrollIntoView?.({ block: 'center', inline: 'center' });
    head?.focus({ preventScroll: true });
  }, []);

  const context = workspace.status === 'ready' ? workspace.context : { agents: [], sources: [], connections: [], readingFolders: [] };
  const graph = state.status === 'ready' ? state.draft.graph : null;
  const problems = useMemo(() => (graph
    ? flowProblems(graph, workspace.status === 'ready' && !workspace.agentsFailed ? context.agents : null,
      workspace.status === 'ready' ? workspace.readable : null) : []),
    // context is rebuilt each render; its agents only change with the workspace.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [graph, workspace]);
  const order = useMemo(() => (showOrder && graph ? flowOrder(graph) : null), [showOrder, graph]);
  const flagged = useMemo(() => new Set(problems.flatMap((problem) => (problem.boxId ? [problem.boxId] : []))), [problems]);

  const openRun = (id: string | null, view: RunView | null = null) => {
    setStarted(view);
    setRunId(id);
    setLit(null);
    setOnly(null);
    setStopping(false);
    setLogHidden(false);
    setViewing(null);
    setTab('build');
  };

  const runNow = (draft: boolean) => {
    setStarting(true);
    setRunProblem(null);
    api.runFlow(flowId, draft).then((view) => openRun(view.run.id, view))
      .catch((error: unknown) => setRunProblem(problemMessage(error, t)))
      .finally(() => setStarting(false));
  };

  const carryOn = () => {
    if (!runId) return;
    setContinuing(true);
    setRunProblem(null);
    api.continueFlowRun(flowId, runId).then((view) => openRun(view.run.id, view))
      .catch((error: unknown) => setRunProblem(problemMessage(error, t)))
      .finally(() => setContinuing(false));
  };

  const stopRun = () => {
    if (!runId) return;
    setStopping(true);
    api.stopFlowRun(flowId, runId).catch(() => setStopping(false));
  };

  const onTabKey = (event: KeyboardEvent<HTMLButtonElement>) => {
    if (!['ArrowRight', 'ArrowLeft', 'Home', 'End'].includes(event.key)) return;
    event.preventDefault();
    const next: Tab = event.key === 'Home' ? 'build' : event.key === 'End' ? 'runs' : tab === 'build' ? 'runs' : 'build';
    setTab(next);
    document.getElementById(`${tabsId}-${next}`)?.focus();
  };

  if (state.status === 'loading') {
    return <div className="page-state" role="status"><Icon name="sync" /> {t('flow.loading')}</div>;
  }
  if (state.status === 'error') {
    return (
      <section className="page">
        <a className="back" href={FLOWS_HREF}><Icon name="back" size={16} /> {t('flow.back')}</a>
        <div className="page-state" role="alert">
          <div className="panel">
            <h1>{t(state.missing ? 'flow.missing.title' : 'sources.error.title')}</h1>
            <p>{t(state.missing ? 'flow.missing.body' : 'sources.error.body')}</p>
            {!state.missing && <button type="button" className="btn primary" onClick={() => void editor.reload()}>{t('sources.retry')}</button>}
          </div>
        </div>
      </section>
    );
  }

  const { item, draft, save, problem } = state;
  const blocked = draftBlockedBy(draft);
  const locked = save === 'conflict';
  const change = (next: FlowGraph, notice?: string) => {
    editor.edit({ graph: next });
    if (notice) say(notice);
  };
  // A box picked then removed (here or in another tab) is no longer picked.
  const picked = selection && 'box' in selection && !boxOf(draft.graph, selection.box) ? null : selection;

  const view = runId && followed.status === 'ready' ? followed.view : null;
  const running = view?.run.status === 'RUNNING';
  const { liveVersion, live, changed } = item.view;
  const draftBlocked: MessageKey | null = problems.length > 0 ? 'flows.run.blocked.problems'
    : hasGate(draft.graph) ? 'flows.run.blocked.gate' : save !== 'saved' ? 'flows.run.blocked.saving' : null;
  const liveBlocked: MessageKey | null = hasGate(live) ? 'flows.run.blocked.gate' : null;
  const runWhy = liveVersion > 0
    ? (liveBlocked ? t(liveBlocked) : t('flows.run.liveNote', { version: liveVersion }))
    : t(draftBlocked ?? 'flows.run.draftNote');
  const publishBlocked = problems.length > 0 ? t('flows.publish.blocked.problems')
    : save !== 'saved' ? t('flows.publish.blocked.saving')
      : liveVersion > 0 && !changed ? t('flows.publish.blocked.same', { version: liveVersion }) : null;
  const restore = (version: number, notice: string) => {
    setRestoring(true);
    setVersionProblem(null);
    api.restoreFlowVersion(flowId, version, item.revision)
      .then((restored) => { editor.replace(itemOf(restored)); setViewing(null); setDoing(null); say(notice); })
      .catch((error: unknown) => setVersionProblem(problemMessage(error, t)))
      .finally(() => setRestoring(false));
  };
  const openVersion = (version: number) => {
    setDoing(null);
    setVersionProblem(null);
    api.flowVersion(flowId, version).then(setViewing)
      .catch((error: unknown) => setVersionProblem(problemMessage(error, t)));
  };
  const runName = (boxId: string) => (view ? runBoxName(view, boxId, context, t) : boxId);
  const when = new Intl.DateTimeFormat(language, { dateStyle: 'medium', timeStyle: 'short' });
  const drawing = runId === null;
  const editing = drawing && tab === 'build' && viewing === null;

  return (
    <section className="page flow-page" aria-labelledby="flow-title">
      <a className="back" href={FLOWS_HREF}><Icon name="back" size={16} /> {t('flow.back')}</a>
      <div className="flow-head">
        <h1 id="flow-title">{draft.name.trim() || item.view.name}</h1>
        <RunsControl runs={draft.graph.runs} disabled={locked || !drawing} onChange={(runs) => change({ ...draft.graph, runs })} />
        {editing && draft.graph.boxes.length > 0 && (
          <button type="button" className="btn" aria-pressed={showOrder} onClick={() => setShowOrder((on) => !on)}>
            <Icon name="flow" size={16} /> {t(showOrder ? 'flows.order.hide' : 'flows.order.show')}
          </button>
        )}
        {!drawing && view && (
          <button type="button" className="btn" aria-pressed={!logHidden} onClick={() => setLogHidden((hidden) => !hidden)}>
            {t(logHidden ? 'flows.log.show' : 'flows.log.hide')}
          </button>
        )}
        {draft.graph.boxes.length > 0 && (running ? (
          <>
            <button type="button" className="btn primary" disabled><Icon name="sync" size={16} /> {t('flows.run.running')}</button>
            <button type="button" className="btn" disabled={stopping} onClick={stopRun}>
              <Icon name="close" size={16} /> {t('flows.run.stop')}
            </button>
          </>
        ) : (
          <RunButton liveVersion={liveVersion} starting={starting} liveBlocked={liveBlocked !== null}
            draftBlocked={draftBlocked !== null} describedBy={`${tabsId}-run-why`} onRun={runNow} />
        ))}
        {editing && draft.graph.boxes.length > 0 && (
          <>
            <button type="button" className="btn" disabled={publishBlocked !== null || locked}
              aria-describedby={publishBlocked ? `${tabsId}-publish-why` : undefined} onClick={() => setDoing('publish')}>
              {t('flows.publish.button', { version: nextVersion(liveVersion) })}
            </button>
            {publishBlocked && <span id={`${tabsId}-publish-why`} className="sr-only">{publishBlocked}</span>}
          </>
        )}
        {drawing && (
          <button type="button" className="btn" onClick={() => setDoing('versions')}>{t('flows.versions.button')}</button>
        )}
        {!drawing && (
          <button type="button" className="btn" onClick={() => openRun(null)}>
            <Icon name="back" size={16} /> {t('flows.run.back')}
          </button>
        )}
        <div className="flow-head-meta">
          {/* What is left to fix is named in the list below, not counted here (owner, 2026-12-01). */}
          {liveVersion > 0 && <Pill tone="live">{t('flows.version.live', { version: liveVersion })}</Pill>}
          {editing && liveVersion > 0 && changed && <Pill tone="busy">{t('flows.version.changed')}</Pill>}
          {editing && draft.graph.boxes.length > 0 && problems.length === 0 && <Pill tone="info">{t('flows.ready')}</Pill>}
          <SaveStatus save={save} problem={problem} blocked={blocked !== null} onRetry={editor.retry}
            onReload={() => void editor.reload()} />
        </div>
      </div>
      {item.view.description && <p className="flow-lead">{item.view.description}</p>}
      {draft.graph.boxes.length > 0 && !running && (
        <p id={`${tabsId}-run-why`} className="flow-run-why">
          {runWhy}
        </p>
      )}
      {runProblem && <p className="alert error" role="alert"><Icon name="alert" /> {runProblem}</p>}
      {versionProblem && <p className="alert error" role="alert"><Icon name="alert" /> {versionProblem}</p>}
      <div className="tabs flow-tabs" role="tablist" aria-label={draft.name.trim() || item.view.name}>
        {(['build', 'runs'] as const).map((id) => (
          <button key={id} id={`${tabsId}-${id}`} type="button" role="tab" className="tab" aria-selected={tab === id}
            aria-controls={`${tabsId}-panel`} tabIndex={tab === id ? 0 : -1} onClick={() => setTab(id)} onKeyDown={onTabKey}>
            {t(id === 'build' ? 'flows.tab.build' : 'flows.tab.runs')}
          </button>
        ))}
      </div>
      <div id={`${tabsId}-panel`} role="tabpanel" aria-labelledby={`${tabsId}-${tab}`} className="flow-panel">
        {tab === 'runs' && <RunsList key={runId ?? 'none'} flowId={flowId} onOpen={(id) => openRun(id)} />}
        {tab === 'build' && !drawing && followed.status === 'loading' && (
          <p className="page-state" role="status"><Icon name="sync" /> {t('flow.loading')}</p>
        )}
        {tab === 'build' && !drawing && followed.status === 'error' && (
          <p className="alert error" role="alert"><Icon name="alert" /> {t('flows.run.loadFailed')}
            <button type="button" className="link" onClick={retryRun}>{t('sources.retry')}</button>
          </p>
        )}
        {tab === 'build' && view && (
          <>
            <div className="flow-run-bar">
              <h2>{t('flows.run.title', { when: when.format(new Date(view.run.startedAt)) })}
                {view.run.ranOn && <span className="muted"> {t('flows.run.ranOn', { title: view.run.ranOn })}</span>}
              </h2>
              <Pill tone={STATUS_TONE[view.run.status]}>{t(`flows.run.status.${view.run.status}`)}</Pill>
            </div>
            {cutShort(view) && (
              <div className="alert info flow-cut-short">
                <Icon name="info" />
                <div>
                  <p>{finishedBoxes(view).length > 0
                    ? t('flows.run.cutShort.kept', { boxes: names(finishedBoxes(view), runName, t) })
                    : t('flows.run.cutShort')}</p>
                  <p>{t('flows.run.cutShort.rerun')}</p>
                </div>
                <button type="button" className="btn primary" disabled={continuing || starting} onClick={carryOn}>
                  <Icon name="spark" size={16} /> {continuing ? t('flows.run.continuing')
                    : continuesFrom(view).length > 0
                      ? t('flows.run.continue', { boxes: names(continuesFrom(view), runName, t) })
                      : t('flows.run.continueAll')}
                </button>
              </div>
            )}
            <div className={logHidden ? 'flow-run-wrap no-log' : 'flow-run-wrap'}>
              <FlowBoard graph={view.graph} context={context} storage={NO_SAVE_STORAGE} flagged={NO_FLAGS} selection={null}
                disabled onSelect={() => undefined} onChange={() => undefined} onRefused={() => undefined}
                run={{ view, lit, only, note: (boxId) => stateText(view, boxId, runName, t),
                  onPick: (boxId) => { setOnly((was) => (was === boxId ? null : boxId)); setLit(boxId); } }} />
              {!logHidden && (
                <RunLog flowId={flowId} view={view} name={runName} only={only} lit={lit} onLight={setLit}
                  onShowAll={() => setOnly(null)} />
              )}
            </div>
          </>
        )}
        {tab === 'build' && drawing && viewing && (
          <>
            <div className="alert info flow-version-bar">
              <Icon name="info" />
              <div>
                <h2>{t('flows.versions.viewing', { version: viewing.number, when: when.format(new Date(viewing.publishedAt)) })}</h2>
                {viewing.note && <p>{viewing.note}</p>}
                <p>{t('flows.versions.readOnly')}</p>
              </div>
              <button type="button" className="btn primary" disabled={restoring || save !== 'saved' || locked}
                onClick={() => restore(viewing.number, t('flows.versions.restored', { version: viewing.number }))}>
                {t(restoring ? 'flows.versions.restoring' : 'flows.versions.restore')}
              </button>
              <button type="button" className="btn" onClick={() => setViewing(null)}>
                <Icon name="back" size={16} /> {t('flows.versions.back')}
              </button>
            </div>
            <FlowBoard graph={viewing.graph} context={context} storage={NO_SAVE_STORAGE} flagged={NO_FLAGS} selection={null}
              disabled onSelect={() => undefined} onChange={() => undefined} onRefused={() => undefined} />
          </>
        )}
        {tab === 'build' && drawing && !viewing && (
          <>
            {liveVersion > 0 && changed && (
              <div className="alert info flow-version-bar">
                <Icon name="info" />
                <p>{doing === 'discard' ? t('flows.version.discardAsk', { version: liveVersion })
                  : t('flows.version.banner', { version: liveVersion })}</p>
                {doing === 'discard' ? (
                  <>
                    <button type="button" className="btn danger" disabled={restoring || save !== 'saved' || locked}
                      onClick={() => restore(liveVersion, t('flows.version.discarded', { version: liveVersion }))}>
                      {t('flows.version.discardYes')}
                    </button>
                    <button type="button" className="btn" onClick={() => setDoing(null)}>{t('flows.version.keep')}</button>
                  </>
                ) : (
                  <button type="button" className="btn" disabled={locked} onClick={() => setDoing('discard')}>
                    {t('flows.version.discard')}
                  </button>
                )}
              </div>
            )}
            {blocked && save === 'waiting' && <p className="alert info"><Icon name="info" /> {t(blocked as MessageKey)}</p>}
            {workspace.status === 'ready' && workspace.agentsFailed && (
              <p className="alert info" role="status"><Icon name="info" /> {t('flow.agentsFailed')}
                <button type="button" className="link" onClick={() => { setWorkspace({ status: 'loading' }); loadWorkspace(); }}>
                  {t('sources.retry')}
                </button>
              </p>
            )}
            {problems.length > 0 && draft.graph.boxes.length > 0 && (
              <section className="alert info flow-checks" aria-labelledby="flow-checks-title">
                <h2 id="flow-checks-title"><Icon name="info" /> {t('flow.checks.title')}</h2>
                <ul>
                  {problems.map((each, index) => (
                    <li key={`${each.code}-${each.boxId ?? index}`}>
                      {problemLine(each, each.boxId ? boxOf(draft.graph, each.boxId) : undefined, context, t)}
                      {each.boxId && (
                        <button type="button" className="link" onClick={() => show(each.boxId as string)}>
                          {t('flow.checks.show')}
                        </button>
                      )}
                    </li>
                  ))}
                </ul>
              </section>
            )}
            {order && <p className="flow-order-note"><Icon name="info" size={16} /> {t('flows.order.note')}</p>}
            <p className={said?.refused ? 'flow-said refused' : 'flow-said'} role="status" aria-live="polite">
              {said && <><Icon name={said.refused ? 'alert' : 'check'} size={16} /> {said.text}</>}
            </p>
            <FlowBoard graph={draft.graph} context={context} storage={workspace.status === 'ready' ? workspace.storage : NO_SAVE_STORAGE}
              flagged={flagged} selection={picked} disabled={locked} onSelect={setSelection}
              onChange={locked ? () => undefined : change} onRefused={(message) => say(message, true)} onAgentClosed={loadWorkspace}
              order={order} />
          </>
        )}
      </div>
      {doing === 'publish' && (
        <PublishDialog name={draft.name.trim() || item.view.name} liveVersion={liveVersion} live={live} draft={draft.graph}
          context={context} publish={(note) => api.publishFlow(flowId, item.revision, note)}
          onPublished={(published) => {
            editor.replace(itemOf(published));
            setDoing(null);
            say(t('flows.publish.done', { version: published.liveVersion }));
          }}
          onClose={() => setDoing(null)} />
      )}
      {doing === 'versions' && (
        <VersionsDialog flowId={flowId} liveVersion={liveVersion} onOpen={openVersion} onClose={() => setDoing(null)} />
      )}
    </section>
  );
}

const NO_FLAGS: ReadonlySet<string> = new Set();
