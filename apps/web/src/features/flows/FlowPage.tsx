import { useCallback, useEffect, useId, useMemo, useRef, useState, type KeyboardEvent } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { type RunView, goesOn } from '../../domain/flowRuns';
import {
  type FlowDraft, type FlowGraph, type FlowView, boxOf, flowOrder, draftBlockedBy, draftOf, flowProblems, repositoryKey, sameDraft,
} from '../../domain/flows';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';
import type { MessageKey } from '../../i18n/messages';
import { FLOWS_HREF, runIdOf } from '../../navigation';
import { SaveStatus } from '../agents/SaveStatus';
import { useDraftEditor } from '../agents/useDraftEditor';
import { type SaveStorage, NO_SAVE_STORAGE } from './BoxCard';
import { homeOf } from '../../domain/computer';
import { FlowBoard, type Selection } from './FlowBoard';
import { FlowChecks } from './FlowBars';
import { RunPanel } from './RunPanel';
import { RunsControl } from './RunsControl';
import { RunsList } from './RunsList';
import { runBoxName } from './runText';
import { useFlowRun } from './useFlowRun';
import { waitingChanged } from './useWaiting';
import type { FlowContext } from './flowText';

interface FlowItem {
  id: string;
  revision: number;
  definition: FlowDraft;
  view: FlowView;
}

const itemOf = (view: FlowView): FlowItem => ({ id: view.id, revision: view.revision, definition: draftOf(view), view });
const EDITOR = {
  load: (id: string) => api.flow(id).then(itemOf),
  save: (id: string, revision: number, draft: FlowDraft) => api.saveFlow(id, revision, draft).then(itemOf),
  blockedBy: draftBlockedBy,
  same: sameDraft,
};

type Tab = 'build' | 'runs';

type Workspace = { status: 'loading' }
  | { status: 'ready'; context: FlowContext; storage: SaveStorage; agentsFailed: boolean;
    /** What flows can read, by `sourceKey`, or null when part of it could not load (the API checks them then). */
    readable: string[] | null };

/**
 * One flow's canvas (ADR 0043, simplified in ADR 0044): its name with when it runs beside it, and the canvas with
 * nothing else around it, so the space beside it stays free. The drawing saves on its own, with the revision it
 * was based on, and runs use what is saved (ADR 0066). The flow is renamed and deleted from the list.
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
  const tabsId = useId();
  const [tab, setTab] = useState<Tab>('build');
  /**
   * The run shown on the canvas with its log (ADR 0054), or null while the flow is drawn. The address can name one,
   * from Waiting for approval (ADR 0059).
   */
  const [runId, setRunId] = useState<string | null>(() => runIdOf(window.location.hash));
  const [started, setStarted] = useState<RunView | null>(null);
  const [starting, setStarting] = useState(false);
  const [continuing, setContinuing] = useState(false);
  const [stopping, setStopping] = useState(false);
  const [runProblem, setRunProblem] = useState<string | null>(null);
  const [logHidden, setLogHidden] = useState(false);
  const { run: followed, retry: retryRun } = useFlowRun(flowId, runId, started);
  const sayTimer = useRef<number | undefined>(undefined);

  const loadWorkspace = useCallback(() => {
    let live = true;
    // Each list loads on its own terms: without one, the canvas still draws and names what it can. Without the agents
    // their check is left to the API, and the page says so.
    Promise.all([
      api.agents().catch(() => null),
      api.sources().catch(() => null),
      api.mcps().catch(() => null),
      api.readingFolders().catch(() => null),
      api.storage().catch(() => null),
      api.storageFolder('', null).then((top) => top.folders).catch(() => null),
      api.computerFolder(null).then(homeOf).catch(() => null),
    ]).then(([agents, sources, servers, readingFolders, connection, topFolders, computer]) => {
      if (!live) return;
      const kept = sources && sources.filter((source) => source.provider !== 'UPLOAD').map((source) => source.id);
      const playing = (role: 'SOURCE' | 'REPOSITORY') => servers && servers.filter((server) => server.roles.includes(role))
        .map(({ id, name, icon }) => ({ id, name, icon }));
      const connections = playing('SOURCE');
      // A code host reached through another address of its service shows as that host (ADR 0065).
      const repositories = servers && servers.filter((server) => server.roles.includes('REPOSITORY'))
        .map(({ id, name, icon, through }) => (through
          ? { id, name: through.name, icon, through: name } : { id, name, icon, through: null }));
      setWorkspace({ status: 'ready', agentsFailed: agents === null,
        storage: { place: connection ? connection.place : null, folders: topFolders, computer },
        context: { agents: agents ?? [], sources: sources ?? [], connections, repositories, readingFolders },
        readable: kept && connections && repositories && readingFolders
          ? [...kept, ...connections.map((each) => each.id), ...repositories.map((each) => repositoryKey(each.id)),
            ...readingFolders.map((each) => each.folder)] : null });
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
    setStopping(false);
    setLogHidden(false);
    setTab('build');
  };

  const runNow = () => {
    setStarting(true);
    setRunProblem(null);
    api.runFlow(flowId).then((view) => openRun(view.run.id, view))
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
    // A waiting run stops at once; read it again rather than wait for the next read (ADR 0059).
    api.stopFlowRun(flowId, runId).then(() => { waitingChanged(); retryRun(); }).catch(() => setStopping(false));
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
  // A run waiting at a gate goes on too: one run at a time, and Stop stops it (ADR 0059).
  const goingOn = view ? goesOn(view.run.status) : false;
  const runBlocked: MessageKey | null = problems.length > 0 ? 'flows.run.blocked.problems'
    : save !== 'saved' ? 'flows.run.blocked.saving' : null;
  const runName = (boxId: string) => (view ? runBoxName(view, boxId, context, t) : boxId);
  const drawing = runId === null;
  const editing = drawing && tab === 'build';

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
        {draft.graph.boxes.length > 0 && (goingOn ? (
          <>
            {running && (
              <button type="button" className="btn primary" disabled><Icon name="sync" size={16} /> {t('flows.run.running')}</button>
            )}
            <button type="button" className="btn" disabled={stopping} onClick={stopRun}>
              <Icon name="close" size={16} /> {t('flows.run.stop')}
            </button>
          </>
        ) : (
          <button type="button" className="btn primary" disabled={starting || runBlocked !== null}
            aria-describedby={`${tabsId}-run-why`} onClick={runNow}>
            <Icon name="spark" size={16} /> {t(starting ? 'flows.run.starting' : 'flows.run.now')}
          </button>
        ))}
        {!drawing && (
          <button type="button" className="btn" onClick={() => openRun(null)}>
            <Icon name="back" size={16} /> {t('flows.run.back')}
          </button>
        )}
        <div className="flow-head-meta">
          <SaveStatus save={save} problem={problem} blocked={blocked !== null} onRetry={editor.retry}
            onReload={() => void editor.reload()} />
        </div>
      </div>
      {item.view.description && <p className="flow-lead">{item.view.description}</p>}
      {draft.graph.boxes.length > 0 && !goingOn && (
        <p id={`${tabsId}-run-why`} className="sr-only">
          {t(runBlocked ?? 'flows.run.hint')}
        </p>
      )}
      {runProblem && <p className="alert error" role="alert"><Icon name="alert" /> {runProblem}</p>}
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
            <p className={said?.refused ? 'flow-said refused' : 'flow-said'} role="status" aria-live="polite">
              {said && <><Icon name={said.refused ? 'alert' : 'check'} size={16} /> {said.text}</>}
            </p>
            <RunPanel key={view.run.id} flowId={flowId} flowName={draft.name.trim() || item.view.name} view={view}
              context={context} name={runName} logHidden={logHidden} busy={starting} continuing={continuing}
              onContinue={carryOn} onAnswered={(notice) => { say(notice); waitingChanged(); retryRun(); }} />
          </>
        )}
        {tab === 'build' && drawing && (
          <>
            {blocked && save === 'waiting' && <p className="alert info"><Icon name="info" /> {t(blocked as MessageKey)}</p>}
            {workspace.status === 'ready' && workspace.agentsFailed && (
              <p className="alert info" role="status"><Icon name="info" /> {t('flow.agentsFailed')}
                <button type="button" className="link" onClick={() => { setWorkspace({ status: 'loading' }); loadWorkspace(); }}>
                  {t('sources.retry')}
                </button>
              </p>
            )}
            <FlowChecks problems={problems} graph={draft.graph} context={context} onShow={show} />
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
    </section>
  );
}

