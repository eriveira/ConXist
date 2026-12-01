import { useCallback, useEffect, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { Pill } from '../../components/Pill';
import type { FlowSummary } from '../../domain/flows';
import { useT } from '../../i18n/i18n';
import { flowHref, useArrivalNotice } from '../../navigation';
import { NewFlowDialog } from './NewFlowDialog';

type ListState = { status: 'loading' } | { status: 'error' } | { status: 'ready'; flows: FlowSummary[] };

/** The workspace's flows (ADR 0043), each opening its canvas, and New flow to name one. */
export function FlowsPage() {
  const t = useT();
  const notice = useArrivalNotice();
  const [state, setState] = useState<ListState>({ status: 'loading' });
  const [creating, setCreating] = useState(false);

  const load = useCallback(async () => {
    setState({ status: 'loading' });
    try {
      setState({ status: 'ready', flows: await api.flows() });
    } catch {
      setState({ status: 'error' });
    }
  }, []);

  useEffect(() => { void load(); }, [load]);

  return (
    <section className="page flows-page" aria-labelledby="flows-title">
      <div className="page-h">
        <h1 id="flows-title">{t('flows.title')}</h1>
        <button type="button" className="btn primary" onClick={() => setCreating(true)}>
          <Icon name="plus" /> {t('flows.new')}
        </button>
        <p>{t('flows.lead')}</p>
      </div>
      <p className="notice" role="status">{notice && <><Icon name="check" size={16} /> {notice}</>}</p>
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
        <button type="button" className="empty empty-action" onClick={() => setCreating(true)}>
          <span className="nico"><Icon name="flow" /></span>
          <span className="empty-title">{t('flows.empty.title')}</span>
          <span className="empty-body">{t('flows.empty.body')}</span>
        </button>
      )}
      {state.status === 'ready' && state.flows.length > 0 && (
        <ul className="agent-list">
          {state.flows.map((flow) => (
            <li key={flow.id}>
              <a className="agent-card" href={flowHref(flow.id)}>
                <span className="nico"><Icon name="flow" /></span>
                <span className="agent-card-text">
                  <span className="agent-card-top">
                    <b>{flow.name}</b>
                    {flow.problems > 0
                      ? <Pill tone="soon">{t('flows.toFix', { count: flow.problems })}</Pill>
                      : <Pill tone="live">{t('flows.ready')}</Pill>}
                  </span>
                  {flow.description && <span className="agent-card-purpose">{flow.description}</span>}
                  <span className="agent-card-meta">
                    {flow.start ? t(`flows.starts.${flow.start}`) : t('flows.noStart')}
                    {' · '}{t('flows.agents', { count: flow.agents })}
                  </span>
                </span>
                <Icon name="chevron" />
              </a>
            </li>
          ))}
        </ul>
      )}
      {creating && (
        <NewFlowDialog onClose={() => setCreating(false)}
          onCreated={(flowId) => { setCreating(false); window.location.hash = flowHref(flowId); }} />
      )}
    </section>
  );
}
