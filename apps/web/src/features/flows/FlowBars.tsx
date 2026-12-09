import { Icon } from '../../components/Icon';
import { type RunView, continuesFrom, cutShort, finishedBoxes } from '../../domain/flowRuns';
import { type FlowGraph, type FlowProblem, boxOf } from '../../domain/flows';
import { useT } from '../../i18n/i18n';
import { type FlowContext, problemLine } from './flowText';
import { names } from './runText';

interface CutShortBarProps {
  view: RunView;
  name: (boxId: string) => string;
  busy: boolean;
  continuing: boolean;
  onContinue: () => void;
}

/** A run a restart cut short (ADR 0056): what had finished is kept, and Continue from the boxes that were not. */
export function CutShortBar({ view, name, busy, continuing, onContinue }: CutShortBarProps) {
  const t = useT();
  if (!cutShort(view)) return null;
  const finished = finishedBoxes(view);
  const from = continuesFrom(view);
  return (
    <div className="alert info flow-cut-short">
      <Icon name="info" />
      <div>
        <p>{finished.length > 0 ? t('flows.run.cutShort.kept', { boxes: names(finished, name, t) }) : t('flows.run.cutShort')}</p>
        <p>{t('flows.run.cutShort.rerun')}</p>
      </div>
      <button type="button" className="btn primary" disabled={continuing || busy} onClick={onContinue}>
        <Icon name="spark" size={16} /> {continuing ? t('flows.run.continuing')
          : from.length > 0 ? t('flows.run.continue', { boxes: names(from, name, t) }) : t('flows.run.continueAll')}
      </button>
    </div>
  );
}

interface FlowChecksProps {
  problems: FlowProblem[];
  graph: FlowGraph;
  context: FlowContext;
  onShow: (boxId: string) => void;
}

/** What the flow needs before it can run, by name, each with Show for its box (owner, 2026-12-01: no counts). */
export function FlowChecks({ problems, graph, context, onShow }: FlowChecksProps) {
  const t = useT();
  if (problems.length === 0 || graph.boxes.length === 0) return null;
  return (
    <section className="alert info flow-checks" aria-labelledby="flow-checks-title">
      <h2 id="flow-checks-title"><Icon name="info" /> {t('flow.checks.title')}</h2>
      <ul>
        {problems.map((each, index) => (
          <li key={`${each.code}-${each.boxId ?? index}`}>
            {problemLine(each, each.boxId ? boxOf(graph, each.boxId) : undefined, context, t)}
            {each.boxId && (
              <button type="button" className="link" onClick={() => onShow(each.boxId as string)}>
                {t('flow.checks.show')}
              </button>
            )}
          </li>
        ))}
      </ul>
    </section>
  );
}
