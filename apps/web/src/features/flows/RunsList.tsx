import { useEffect, useState } from 'react';
import { api } from '../../api/client';
import { Icon } from '../../components/Icon';
import { Pill, type PillTone } from '../../components/Pill';
import { type RunStatus, type RunSummary, seconds } from '../../domain/flowRuns';
import { useLanguage, useT } from '../../i18n/i18n';
import { tookText } from './runText';

export const STATUS_TONE: Record<RunStatus, PillTone> = {
  RUNNING: 'busy', WAITING: 'ask', DONE: 'live', FAILED: 'error', STOPPED: 'info',
};

/**
 * The flow's runs, newest first (ADR 0054): when each started, what it ran on, how it ended and how long it took.
 * Opening one shows it on the canvas with its log.
 */
export function RunsList({ flowId, onOpen }: { flowId: string; onOpen: (runId: string) => void }) {
  const t = useT();
  const language = useLanguage();
  const [runs, setRuns] = useState<RunSummary[] | null | 'error'>(null);
  const when = new Intl.DateTimeFormat(language, { dateStyle: 'medium', timeStyle: 'short' });

  useEffect(() => {
    let live = true;
    api.flowRuns(flowId).then((list) => { if (live) setRuns(list); }).catch(() => { if (live) setRuns('error'); });
    return () => { live = false; };
  }, [flowId]);

  if (runs === null) return <p className="page-state" role="status"><Icon name="sync" /> {t('flows.runs.loading')}</p>;
  if (runs === 'error') return <p className="alert error" role="alert"><Icon name="alert" /> {t('flows.run.loadFailed')}</p>;
  if (runs.length === 0) return <p className="runs-empty">{t('flows.runs.empty')}</p>;

  return (
    <div className="runs-list">
      <div className="tablewrap" tabIndex={0} role="region" aria-label={t('flows.tab.runs')}>
        <table className="history">
          <thead>
            <tr>
              <th scope="col">{t('flows.runs.started')}</th>
              <th scope="col">{t('flows.runs.ranOn')}</th>
              <th scope="col">{t('flows.runs.version')}</th>
              <th scope="col">{t('flows.runs.status')}</th>
              <th scope="col">{t('flows.runs.boxes')}</th>
              <th scope="col">{t('flows.runs.took')}</th>
              <th scope="col"><span className="sr-only">{t('flows.runs.open')}</span></th>
            </tr>
          </thead>
          <tbody>
            {runs.map((run) => {
              const took = seconds(run.startedAt, run.endedAt);
              const working = took === null ? null : Math.max(0, took - Math.round(run.waitedMillis / 1000));
              return (
                <tr key={run.id}>
                  <td className="when">{when.format(new Date(run.startedAt))}</td>
                  <td>{run.ranOn ?? <span className="muted">{t('flows.runs.notYet')}</span>}</td>
                  <td>{run.version === null ? t('flows.run.ofDraft') : t('flows.run.versionOf', { version: run.version })}</td>
                  <td>
                    <Pill tone={STATUS_TONE[run.status]}>{t(`flows.run.status.${run.status}`)}</Pill>
                    {/* How a gate ended it (ADR 0059); a run still waiting says so in its status. */}
                    {run.gates && run.gates !== 'ASKING' && <span className="muted"> {t(`flows.runs.gates.${run.gates}`)}</span>}
                  </td>
                  <td>{t('flows.runs.boxesDone', { done: run.done, total: run.boxes })}</td>
                  <td>{took === null ? '' : run.waitedMillis > 0 && working !== null
                    ? t('flows.runs.tookWorking', { took: tookText(took, t), working: tookText(working, t) })
                    : tookText(took, t)}</td>
                  <td>
                    <button type="button" className="btn" onClick={() => onOpen(run.id)}
                      aria-label={`${t('flows.runs.open')}: ${t('flows.run.title', { when: when.format(new Date(run.startedAt)) })}`}>
                      {t('flows.runs.open')}
                    </button>
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      <p className="runs-kept">{t('flows.runs.kept')}</p>
    </div>
  );
}
