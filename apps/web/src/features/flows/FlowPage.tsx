import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { Pill } from '../../components/Pill';
import {
  type FlowDraft, type FlowGraph, type FlowView, boxOf, flowOrder, draftBlockedBy, draftOf, flowProblems, sameDraft,
} from '../../domain/flows';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { FLOWS_HREF } from '../../navigation';
import { SaveStatus } from '../agents/SaveStatus';
import { useDraftEditor } from '../agents/useDraftEditor';
import { type SaveStorage, NO_SAVE_STORAGE } from './BoxCard';
import { FlowBoard, type Selection } from './FlowBoard';
import { RunsControl } from './RunsControl';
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

  return (
    <section className="page flow-page" aria-labelledby="flow-title">
      <a className="back" href={FLOWS_HREF}><Icon name="back" size={16} /> {t('flow.back')}</a>
      <div className="flow-head">
        <h1 id="flow-title">{draft.name.trim() || item.view.name}</h1>
        <RunsControl runs={draft.graph.runs} disabled={locked} onChange={(runs) => change({ ...draft.graph, runs })} />
        {draft.graph.boxes.length > 0 && (
          <button type="button" className="btn" aria-pressed={showOrder} onClick={() => setShowOrder((on) => !on)}>
            <Icon name="flow" size={16} /> {t(showOrder ? 'flows.order.hide' : 'flows.order.show')}
          </button>
        )}
        <div className="flow-head-meta">
          {/* What is left to fix is named in the list below, not counted here (owner, 2026-12-01). */}
          {draft.graph.boxes.length > 0 && problems.length === 0 && <Pill tone="live">{t('flows.ready')}</Pill>}
          <SaveStatus save={save} problem={problem} blocked={blocked !== null} onRetry={editor.retry}
            onReload={() => void editor.reload()} />
        </div>
      </div>
      {item.view.description && <p className="flow-lead">{item.view.description}</p>}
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
    </section>
  );
}
