import { Icon } from '../../components/Icon';
import { type WaitingGate, hoursLeft } from '../../domain/flowRuns';
import { useT } from '../../i18n/i18n';
import { flowRunHref } from '../../navigation';
import { leftText } from './gateText';
import { tookText } from './runText';

/**
 * Waiting for approval, at the top of Flows (ADR 0059): every gate asking a person, across the workspace's flows,
 * oldest first, with how long it has waited and how long is left. Check opens the run with its gate. Nothing waits:
 * nothing shows.
 */
export function WaitingList({ waiting, now }: { waiting: WaitingGate[]; now: number }) {
  const t = useT();
  if (waiting.length === 0) return null;
  return (
    <section className="waiting" aria-labelledby="waiting-title">
      <h2 id="waiting-title">{t('flows.waiting.title')} <span className="nav-badge" aria-hidden="true">{waiting.length}</span></h2>
      <ul>
        {waiting.map((gate) => {
          const waited = Math.max(0, Math.round((now - Date.parse(gate.askedAt)) / 1000));
          const meta = [gate.flowName,
            gate.ranOn ? t('flows.gate.check.on', { title: gate.ranOn }) : null,
            gate.version === null ? t('flows.run.ofDraft') : t('flows.run.versionOf', { version: gate.version }),
            t('flows.waiting.for', { time: tookText(waited, t) }),
            leftText(hoursLeft(gate.waitsUntil, now), t)].filter(Boolean).join(' · ');
          return (
            <li key={`${gate.runId}:${gate.boxId}`}>
              <span className="t">
                <b>{gate.gateName}</b>
                <span className="m">{meta}</span>
              </span>
              <a className="btn primary" href={flowRunHref(gate.flowId, gate.runId)}
                aria-label={t('flows.waiting.check.label', { gate: gate.gateName, flow: gate.flowName })}>
                <Icon name="check" size={16} /> {t('flows.waiting.check')}
              </a>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
