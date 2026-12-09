import { useEffect, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import type { RunEvent, RunView } from '../../domain/flowRuns';
import { useLanguage, useT } from '../../i18n/i18n';
import { eventText } from './runText';

interface RunLogProps {
  flowId: string;
  view: RunView;
  /** What each box is called in this run. */
  name: (boxId: string) => string;
  /** The box whose lines alone show, after it was picked on the canvas; null for every line. */
  only: string | null;
  /** The box lit on the canvas, after its log line was picked. */
  lit: string | null;
  onLight: (boxId: string | null) => void;
  onShowAll: () => void;
}

/**
 * What a run did, line by line, beside the canvas (ADR 0054, mock "Running flows v2"): read from the run itself, with
 * no model call, so it costs no tokens. A line names its box and lights it on the canvas; a box picked on the canvas
 * shows only its lines, and what it gave on request.
 */
export function RunLog({ flowId, view, name, only, lit, onLight, onShowAll }: RunLogProps) {
  const t = useT();
  const language = useLanguage();
  const live = view.run.status === 'RUNNING';
  const waits = view.run.status === 'WAITING';
  const shown = only ? view.events.filter((event) => event.boxId === only) : view.events;
  const time = new Intl.DateTimeFormat(language, { hour: '2-digit', minute: '2-digit', second: '2-digit' });
  const answered = only !== null && view.boxes.some((box) => box.boxId === only && box.answered);

  return (
    <aside className="run-log" aria-labelledby="run-log-title">
      <div className="run-log-head">
        <h2 id="run-log-title">{t(live || waits ? 'flows.log.live' : 'flows.log.past')}</h2>
        {live && <span className="run-log-live"><span aria-hidden="true">●</span> {t('flows.log.liveBadge')}</span>}
      </div>
      {only && (
        <div className="run-log-filter">
          <span>{t('flows.log.only', { box: name(only) })}</span>
          <button type="button" className="link" onClick={onShowAll}>{t('flows.log.all')}</button>
        </div>
      )}
      <ol aria-live={live ? 'polite' : undefined}>
        {shown.map((event) => (
          <li key={event.seq} className={tone(event)}>
            <button type="button" className={event.boxId && event.boxId === lit ? 'on' : undefined}
              aria-pressed={event.boxId ? event.boxId === lit : undefined}
              onClick={() => onLight(event.boxId && event.boxId !== lit ? event.boxId : null)}>
              <time dateTime={event.at}>{time.format(new Date(event.at))}</time>
              <span>
                <span className="who">{event.boxId ? name(event.boxId) : t('flows.log.flow')}</span>
                <span className="what">{eventText(event, name, t, language)}</span>
              </span>
            </button>
          </li>
        ))}
      </ol>
      {answered && <Answer key={`${view.run.id}:${only}`} flowId={flowId} runId={view.run.id} boxId={only} />}
    </aside>
  );
}

/** What a box gave the next one, read only when asked: it is customer data. */
function Answer({ flowId, runId, boxId }: { flowId: string; runId: string; boxId: string }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const [text, setText] = useState<{ status: 'loading' } | { status: 'ready'; text: string } | { status: 'error' }>(
    { status: 'loading' });

  useEffect(() => {
    if (!open) return undefined;
    let live = true;
    setText({ status: 'loading' });
    api.flowRunAnswer(flowId, runId, boxId)
      .then((answer) => { if (live) setText({ status: 'ready', text: answer.text }); })
      .catch(() => { if (live) setText({ status: 'error' }); });
    return () => { live = false; };
  }, [open, flowId, runId, boxId]);

  return (
    <div className="run-log-answer">
      <button type="button" className="btn" aria-expanded={open} onClick={() => setOpen((was) => !was)}>
        <Icon name={open ? 'close' : 'file'} size={16} /> {t(open ? 'flows.log.answer.hide' : 'flows.log.answer.show')}
      </button>
      {open && text.status === 'loading' && <p role="status">{t('flows.log.answer.loading')}</p>}
      {open && text.status === 'error' && <p className="alert error" role="alert">{t('flows.log.answer.failed')}</p>}
      {open && text.status === 'ready' && <pre className="run-log-text">{text.text}</pre>}
    </div>
  );
}

function tone(event: RunEvent): string | undefined {
  if (event.kind === 'BOX_FAILED' || (event.kind === 'TOOL_CALLED' && (event.detail.ok === false || event.detail.refused))) {
    return 'refused';
  }
  if (event.kind === 'BOX_DONE' || event.kind === 'GATE_APPROVED'
    || (event.kind === 'RUN_ENDED' && event.detail.status === 'DONE')) return 'ok';
  if (event.kind === 'GATE_ASKED' || event.kind === 'RUN_WAITING') return 'asks';
  return undefined;
}
