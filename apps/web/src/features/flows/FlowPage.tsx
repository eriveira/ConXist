import { useCallback, useEffect, useId, useMemo, useRef, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { Pill } from '../../components/Pill';
import {
  type FlowDraft, type FlowGraph, type FlowView, MAX_FLOW_DESCRIPTION, MAX_FLOW_NAME, boxOf, draftBlockedBy, draftOf,
  flowProblems, sameDraft,
} from '../../domain/flows';
import type { AgentStorageFolder } from '../../domain/storage';
import { characterCount } from '../../domain/workspaces';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { FLOWS_HREF, goWithNotice } from '../../navigation';
import { Counter } from '../agents/FormParts';
import { SaveStatus } from '../agents/SaveStatus';
import { useDraftEditor } from '../agents/useDraftEditor';
import { BoxPanel } from './BoxPanel';
import { FlowBoard, type Selection } from './FlowBoard';
import { DeleteFlowDialog } from './DeleteFlowDialog';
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
  | { status: 'ready'; context: FlowContext; folders: AgentStorageFolder[] | null; agentsFailed: boolean };

/**
 * One flow's canvas (ADR 0043): the blocks to drag in, the boxes and lines, and the settings of what is picked. The
 * drawing, the name and what it does save on their own as a draft, with the revision it was based on.
 */
export function FlowPage({ flowId }: { flowId: string }) {
  const t = useT();
  const editor = useDraftEditor<FlowItem, FlowDraft>(flowId, EDITOR);
  const { state } = editor;
  const [workspace, setWorkspace] = useState<Workspace>({ status: 'loading' });
  const [selection, setSelection] = useState<Selection>(null);
  const [said, setSaid] = useState<{ text: string; refused: boolean } | null>(null);
  const [deleting, setDeleting] = useState(false);
  const ids = { name: useId(), nameCount: useId(), description: useId(), descriptionCount: useId() };
  const sayTimer = useRef<number | undefined>(undefined);

  const loadWorkspace = useCallback(() => {
    let live = true;
    // Each list loads on its own terms: without one, the canvas still draws and names what it can. Without the agents
    // their check is left to the API, and the page says so.
    Promise.all([
      api.agents().catch(() => null),
      api.sources().catch(() => []),
      api.storage().then((connection) => (connection ? api.agentStorage().then((settings) => settings.folders) : null))
        .catch(() => null),
    ]).then(([agents, sources, folders]) => {
      if (live) setWorkspace({ status: 'ready', context: { agents: agents ?? [], sources }, folders, agentsFailed: agents === null });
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

  const context = workspace.status === 'ready' ? workspace.context : { agents: [], sources: [] };
  const graph = state.status === 'ready' ? state.draft.graph : null;
  const problems = useMemo(() => (graph
    ? flowProblems(graph, workspace.status === 'ready' && !workspace.agentsFailed ? context.agents : null) : []),
    // context is rebuilt each render; its agents only change with the workspace.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [graph, workspace]);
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
  const nameLength = characterCount(draft.name.trim());
  const descriptionLength = characterCount(draft.description.trim());
  const canDelete = save !== 'saving' && save !== 'conflict' && (save !== 'waiting' || blocked !== null);
  // A box picked then removed (here or in another tab) is no longer picked.
  const picked = selection && 'box' in selection && !boxOf(draft.graph, selection.box) ? null : selection;

  return (
    <section className="page flow-page" aria-labelledby="flow-title">
      <a className="back" href={FLOWS_HREF}><Icon name="back" size={16} /> {t('flow.back')}</a>
      <div className="agent-head">
        <div className="agent-head-text">
          <h1 id="flow-title">{draft.name.trim() || item.view.name}</h1>
          <div className="agent-head-meta">
            {problems.length ? <Pill tone="soon">{t('flows.toFix', { count: problems.length })}</Pill>
              : <Pill tone="live">{t('flows.ready')}</Pill>}
            <SaveStatus save={save} problem={problem} blocked={blocked !== null} onRetry={editor.retry}
              onReload={() => void editor.reload()} />
          </div>
        </div>
      </div>
      {blocked && save === 'waiting' && <p className="alert info"><Icon name="info" /> {t(blocked as MessageKey)}</p>}
      {workspace.status === 'ready' && workspace.agentsFailed && (
        <p className="alert info" role="status"><Icon name="info" /> {t('flow.agentsFailed')}
          <button type="button" className="link" onClick={() => { setWorkspace({ status: 'loading' }); loadWorkspace(); }}>
            {t('sources.retry')}
          </button>
        </p>
      )}
      {problems.length > 0 && (
        <details className="alert info flow-checks">
          <summary><Icon name="info" /> {t('flow.checks.title', { count: problems.length })}</summary>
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
        </details>
      )}
      <p className={said?.refused ? 'flow-said refused' : 'flow-said'} role="status" aria-live="polite">
        {said && <><Icon name={said.refused ? 'alert' : 'check'} size={16} /> {said.text}</>}
      </p>
      <div className="flow-editor">
        <FlowBoard graph={draft.graph} context={context} flagged={flagged} selection={picked} onSelect={setSelection}
          onChange={locked ? () => undefined : change} onRefused={(message) => say(message, true)} />
        <aside className="flow-panel" aria-label={t('flow.panel')}>
          {picked ? (
            <BoxPanel graph={draft.graph} selection={picked} context={context}
              folders={workspace.status === 'ready' ? workspace.folders : null} disabled={locked}
              onSelect={setSelection} onChange={change} onRefused={(message) => say(message, true)} />
          ) : (
            <div className="flow-panel-body">
              <p className="k">{t('flow.details')}</p>
              <div className="field">
                <label htmlFor={ids.name}>{t('flows.name')}</label>
                <input id={ids.name} type="text" value={draft.name} disabled={locked} autoComplete="off"
                  aria-invalid={nameLength === 0 || nameLength > MAX_FLOW_NAME} aria-describedby={ids.nameCount}
                  onChange={(event) => editor.edit({ name: event.target.value })} />
                <Counter id={ids.nameCount} count={nameLength} max={MAX_FLOW_NAME} />
              </div>
              <div className="field">
                <label htmlFor={ids.description}>{t('flows.description')}</label>
                <textarea id={ids.description} rows={4} value={draft.description} disabled={locked}
                  aria-invalid={descriptionLength > MAX_FLOW_DESCRIPTION} aria-describedby={ids.descriptionCount}
                  onChange={(event) => editor.edit({ description: event.target.value })} />
                <Counter id={ids.descriptionCount} count={descriptionLength} max={MAX_FLOW_DESCRIPTION} />
              </div>
              <p className="muted">{t('flow.howTo')}</p>
              <button type="button" className="btn ghost danger-text" disabled={!canDelete} onClick={() => setDeleting(true)}>
                <Icon name="trash" size={16} /> {t('flow.delete')}
              </button>
            </div>
          )}
        </aside>
      </div>
      {deleting && (
        <DeleteFlowDialog name={item.view.name} remove={() => api.deleteFlow(item.id, item.revision)}
          onDeleted={() => goWithNotice(FLOWS_HREF, t('flow.deleted', { name: item.view.name }))}
          onClose={() => setDeleting(false)} />
      )}
    </section>
  );
}
