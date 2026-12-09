import { type RunView, gateOf, hoursLeft } from '../../domain/flowRuns';
import type { Translate } from '../../i18n/i18n';

/** "2 days left", "5 h left", "Less than an hour left". */
export function leftText(hours: number, t: Translate): string {
  if (hours <= 1) return t('flows.gate.left.hour');
  if (hours >= 48) return t('flows.gate.left.days', { count: Math.floor(hours / 24) });
  return t('flows.gate.left.hours', { count: hours });
}

/**
 * The line under a gate on a run's canvas (ADR 0059): asking with how long is left, approved (with edits), rejected,
 * or not answered in time. Null when the gate did not ask.
 */
export function gateStateText(view: RunView, boxId: string, now: number, t: Translate): string | null {
  const gate = gateOf(view, boxId);
  if (!gate) return null;
  switch (gate.decision) {
    case null:
      return t('flows.gate.state.asking', { left: leftText(hoursLeft(gate.waitsUntil, now), t) });
    case 'APPROVED':
      return t(gate.edited ? 'flows.gate.state.approvedEdited' : 'flows.gate.state.approved');
    case 'REJECTED':
      return t('flows.gate.state.rejected');
    case 'EXPIRED':
      return t('flows.gate.state.expired');
    default:
      return null;
  }
}
