import { useCallback, useEffect, useRef, useState, type KeyboardEvent } from 'react';
import { ApiError, api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { type FlowSummary, MAX_FLOW_NAME, draftOf } from '../../domain/flows';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { problemMessage } from '../../i18n/problems';
import { flowHref, useArrivalNotice } from '../../navigation';
import { DeleteFlowDialog } from './DeleteFlowDialog';
import { NewFlowDialog, RenameFlowDialog } from './FlowNameDialog';

/** How many taken names Duplicate tries before it gives up: "Copy of …", then "(2)" to "(20)". */
const MAX_COPY_NAMES = 20;

type ListState = { status: 'loading' } | { status: 'error' } | { status: 'ready'; flows: FlowSummary[] };
type Doing = { kind: 'create' } | { kind: 'rename' | 'delete'; flow: FlowSummary } | null;

/**
 * The workspace's flows (ADR 0043), each opening its canvas, and New flow to name one. Each flow's ⋯ menu opens,
 * renames, duplicates or deletes it (ADR 0044): the flow's own page only draws it.
 */
export function FlowsPage() {
  const t = useT();
  const arrival = useArrivalNotice();
  const [state, setState] = useState<ListState>({ status: 'loading' });
  const [doing, setDoing] = useState<Doing>(null);
  const [notice, setNotice] = useState<{ text: string; failed: boolean } | null>(null);

  const load = useCallback(async (quiet = false) => {
    if (!quiet) setState({ status: 'loading' });
    try {
      setState({ status: 'ready', flows: await api.flows() });
    } catch {
      setState({ status: 'error' });
    }
  }, []);

  useEffect(() => { void load(); }, [load]);

  const done = (text: string) => {
    setDoing(null);
    setNotice({ text, failed: false });
    void load(true);
  };

  async function duplicate(flow: FlowSummary) {
    try {
      const view = await api.flow(flow.id);
      const copy = await createCopy(flow, (count) => t(count === 1 ? 'flows.copyName' : 'flows.copyNameNumbered',
        { name: flow.name, count }));
      try {
        await api.saveFlow(copy.id, copy.revision, { ...draftOf(view), name: copy.name, description: copy.description });
      } catch (error) {
        // An empty copy is no copy: it goes again, and the person sees why.
        await api.deleteFlow(copy.id, copy.revision).catch(() => undefined);
        throw error;
      }
      done(t('flows.duplicated', { name: copy.name }));
    } catch (error) {
      setNotice({ text: problemMessage(error, t), failed: true });
    }
  }

  const shown = notice ?? (arrival ? { text: arrival, failed: false } : null);
  return (
    <section className="page flows-page" aria-labelledby="flows-title">
      <div className="page-h">
        <h1 id="flows-title">{t('flows.title')}</h1>
        <button type="button" className="btn primary" onClick={() => setDoing({ kind: 'create' })}>
          <Icon name="plus" /> {t('flows.new')}
        </button>
        <p>{t('flows.lead')}</p>
      </div>
      <p className={shown?.failed ? 'notice failed' : 'notice'} role="status">
        {shown && <><Icon name={shown.failed ? 'alert' : 'check'} size={16} /> {shown.text}</>}
      </p>
      {state.status === 'loading' && <div className="page-state" role="status"><Icon name="sync" /> {t('flows.loading')}</div>}
      {state.status === 'error' && (
        <div className="page-state" role="alert">
          <div className="panel">
            <h2>{t('sources.error.title')}</h2>
            <p>{t('sources.error.body')}</p>
            <button type="button" className="btn primary" onClick={() => void load()}>{t('sources.retry')}</button>
          </div>
        </div>
      )}
      {state.status === 'ready' && state.flows.length === 0 && (
        <button type="button" className="empty empty-action" onClick={() => setDoing({ kind: 'create' })}>
          <span className="nico"><Icon name="flow" /></span>
          <span className="empty-title">{t('flows.empty.title')}</span>
          <span className="empty-body">{t('flows.empty.body')}</span>
        </button>
      )}
      {state.status === 'ready' && state.flows.length > 0 && (
        <ul className="agent-list">
          {state.flows.map((flow) => (
            <li key={flow.id} className="flow-item">
              <a className="agent-card" href={flowHref(flow.id)}>
                <span className="nico"><Icon name="flow" /></span>
                <span className="agent-card-text">
                  <span className="agent-card-top">
                    <b>{flow.name}</b>
                    {/* A small mark says a flow needs attention; its page names what (owner, 2026-12-07). */}
                    {flow.problems > 0 && (
                      <span className="flow-attention"><Icon name="alert" size={16} /> {t('flows.attention')}</span>
                    )}
                  </span>
                  {flow.description && <span className="agent-card-purpose">{flow.description}</span>}
                  <span className="agent-card-meta">
                    {t(`flows.runs.${flow.runs}` as MessageKey)}
                    {' · '}{t('flows.sources', { count: flow.sources })}
                    {' · '}{t('flows.agents', { count: flow.agents })}
                  </span>
                </span>
              </a>
              <FlowMenu flow={flow} onRename={() => setDoing({ kind: 'rename', flow })}
                onDuplicate={() => void duplicate(flow)} onDelete={() => setDoing({ kind: 'delete', flow })} />
            </li>
          ))}
        </ul>
      )}
      {doing?.kind === 'create' && (
        <NewFlowDialog onClose={() => setDoing(null)}
          onCreated={(flowId) => { setDoing(null); window.location.hash = flowHref(flowId); }} />
      )}
      {doing?.kind === 'rename' && (
        <RenameFlowDialog flow={doing.flow} onClose={() => setDoing(null)}
          onRenamed={(name) => done(t('flows.renamed', { name }))} />
      )}
      {doing?.kind === 'delete' && (
        <DeleteFlowDialog name={doing.flow.name} remove={() => api.deleteFlow(doing.flow.id, doing.flow.revision)}
          onDeleted={() => done(t('flow.deleted', { name: doing.flow.name }))} onClose={() => setDoing(null)} />
      )}
    </section>
  );
}

/** Creates the copy under the first name no other flow has: "Copy of …", then "Copy of … (2)" and so on. */
async function createCopy(flow: FlowSummary, nameFor: (count: number) => string) {
  for (let count = 1; ; count += 1) {
    const name = [...nameFor(count)].slice(0, MAX_FLOW_NAME).join('').trim();
    try {
      return await api.createFlow(name, flow.description);
    } catch (error) {
      if (!(error instanceof ApiError && error.code === 'flow.name-taken') || count >= MAX_COPY_NAMES) throw error;
    }
  }
}

interface FlowMenuProps {
  flow: FlowSummary;
  onRename: () => void;
  onDuplicate: () => void;
  onDelete: () => void;
}

/** A flow's ⋯ menu: Open, Rename, Duplicate and Delete. Arrow keys move through it; Escape closes it. */
function FlowMenu({ flow, onRename, onDuplicate, onDelete }: FlowMenuProps) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!open) return;
    root.current?.querySelector<HTMLElement>('[role="menuitem"]')?.focus();
    const closeOnOutsideClick = (event: MouseEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener('mousedown', closeOnOutsideClick);
    return () => document.removeEventListener('mousedown', closeOnOutsideClick);
  }, [open]);

  const choose = (action: () => void) => () => {
    setOpen(false);
    action();
  };

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (!open) return;
    if (event.key === 'Escape') {
      event.stopPropagation();
      setOpen(false);
      button.current?.focus();
      return;
    }
    const items = [...(root.current?.querySelectorAll<HTMLElement>('[role="menuitem"]') ?? [])];
    const at = items.indexOf(document.activeElement as HTMLElement);
    const moves: Record<string, number> = { ArrowDown: at + 1, ArrowUp: at - 1 + items.length, Home: 0, End: items.length - 1 };
    if (event.key in moves) {
      event.preventDefault();
      items[moves[event.key] % items.length]?.focus();
    }
  }

  return (
    <div className="flow-more" ref={root} onKeyDown={onKeyDown}
      onBlur={(event) => { if (open && !root.current?.contains(event.relatedTarget as Node | null)) setOpen(false); }}>
      <button ref={button} type="button" className="icon-btn" aria-haspopup="menu" aria-expanded={open}
        aria-label={t('flows.more', { name: flow.name })} onClick={() => setOpen((value) => !value)}>
        <Icon name="more" size={22} />
      </button>
      {open && (
        <div className="flow-more-menu" role="menu" aria-label={t('flows.more', { name: flow.name })}>
          <a role="menuitem" href={flowHref(flow.id)} tabIndex={-1}>{t('flows.menu.open')}</a>
          <button role="menuitem" type="button" tabIndex={-1} onClick={choose(onRename)}>{t('flows.menu.rename')}</button>
          <button role="menuitem" type="button" tabIndex={-1} onClick={choose(onDuplicate)}>{t('flows.menu.duplicate')}</button>
          <button role="menuitem" type="button" tabIndex={-1} className="danger-text" onClick={choose(onDelete)}>
            {t('flows.menu.delete')}
          </button>
        </div>
      )}
    </div>
  );
}
