import { Pill } from '../../components/Pill';
import type { AgentStatus } from '../../domain/agents';
import { useT } from '../../i18n/i18n';

/**
 * Archived, or Needs attention when something stops it from running; nothing when it is ready (ADR 0066: what is
 * saved is what runs, so there is no draft or live to tell apart).
 */
export function AgentStatePill({ agent, kind = 'agent' }: {
  agent: { status: AgentStatus; ready: boolean };
  /** Skills have their own words: in Spanish a skill is feminine. */
  kind?: 'agent' | 'skill';
}) {
  const t = useT();
  if (agent.status === 'ARCHIVED') return <Pill tone="soon">{t(`${kind}.state.archived`)}</Pill>;
  if (!agent.ready) return <Pill tone="info">{t(`${kind}.state.attention`)}</Pill>;
  return null;
}
