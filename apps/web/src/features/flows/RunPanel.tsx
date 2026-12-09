import { useState } from 'react';
import { Pill } from '../../components/Pill';
import type { RunView } from '../../domain/flowRuns';
import { useLanguage, useT } from '../../i18n/i18n';
import { NO_SAVE_STORAGE } from './BoxCard';
import { CutShortBar } from './FlowBars';
import { FlowBoard } from './FlowBoard';
import { GateCheckDialog } from './GateCheckDialog';
import { RunLog } from './RunLog';
import { STATUS_TONE } from './RunsList';
import type { FlowContext } from './flowText';
import { stateText } from './runText';

interface RunPanelProps {
  flowId: string;
  flowName: string;
  view: RunView;
  context: FlowContext;
  /** What each box is called in this run. */
  name: (boxId: string) => string;
  logHidden: boolean;
  /** A run starting or continuing: Continue waits for it. */
  busy: boolean;
  continuing: boolean;
  onContinue: () => void;
  /** A person answered a gate: read the run again. */
  onAnswered: (notice: string) => void;
}

const NO_FLAGS: ReadonlySet<string> = new Set();

/**
 * One run on the canvas with its log beside it (ADR 0054): when it started and what it ran on, how it stands, Continue
 * when a restart cut it short (ADR 0056), and Check it on a gate asking a person (ADR 0059). Keyed by run, so a box
 * picked in one run is not picked in the next.
 */
export function RunPanel({ flowId, flowName, view, context, name, logHidden, busy, continuing, onContinue, onAnswered }: RunPanelProps) {
  const t = useT();
  const language = useLanguage();
  const [lit, setLit] = useState<string | null>(null);
  const [only, setOnly] = useState<string | null>(null);
  const [checking, setChecking] = useState<string | null>(null);
  const when = new Intl.DateTimeFormat(language, { dateStyle: 'medium', timeStyle: 'short' });

  return (
    <>
      <div className="flow-run-bar">
        <h2>{t('flows.run.title', { when: when.format(new Date(view.run.startedAt)) })}
          {view.run.ranOn && <span className="muted"> {t('flows.run.ranOn', { title: view.run.ranOn })}</span>}
        </h2>
        <Pill tone={STATUS_TONE[view.run.status]}>{t(`flows.run.status.${view.run.status}`)}</Pill>
      </div>
      <CutShortBar view={view} name={name} busy={busy} continuing={continuing} onContinue={onContinue} />
      <div className={logHidden ? 'flow-run-wrap no-log' : 'flow-run-wrap'}>
        <FlowBoard graph={view.graph} context={context} storage={NO_SAVE_STORAGE} flagged={NO_FLAGS} selection={null}
          disabled onSelect={() => undefined} onChange={() => undefined} onRefused={() => undefined}
          run={{ view, lit, only, note: (boxId) => stateText(view, boxId, name, t), onCheck: setChecking,
            onPick: (boxId) => { setOnly((was) => (was === boxId ? null : boxId)); setLit(boxId); } }} />
        {!logHidden && (
          <RunLog flowId={flowId} view={view} name={name} only={only} lit={lit} onLight={setLit}
            onShowAll={() => setOnly(null)} />
        )}
      </div>
      {checking && view.boxes.some((box) => box.boxId === checking && box.state === 'ASKING') && (
        <GateCheckDialog flowId={flowId} flowName={flowName} view={view} gateId={checking} name={name}
          onClose={() => setChecking(null)}
          onAnswered={(notice) => { setChecking(null); onAnswered(notice); }} />
      )}
    </>
  );
}
