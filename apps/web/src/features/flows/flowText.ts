import type { AgentSummary } from '../../domain/agents';
import type { Box, FlowProblem } from '../../domain/flows';
import type { Source } from '../../domain/model';
import type { Translate } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';

/** What the canvas knows about the workspace to name what each box points at. */
export interface FlowContext {
  agents: AgentSummary[];
  sources: Source[];
}

/** A box's three lines on the canvas: what kind it is, what it does, and a detail. */
export interface BoxText {
  kind: string;
  title: string;
  sub: string;
}

export function boxText(box: Box, context: FlowContext, t: Translate): BoxText {
  if (box.kind === 'START' && box.start) {
    const start = box.start;
    let sub = '';
    if (start.on === 'MEETING_KEPT') {
      sub = start.sourceId ? context.sources.find((source) => source.id === start.sourceId)?.name ?? t('flows.box.sourceGone')
        : t('flows.box.anySource');
    } else if (start.on === 'FILE_LANDS') {
      sub = start.folder ?? t('flows.box.pickFolder');
    } else if (start.on === 'SCHEDULE' && start.schedule) {
      sub = t(`flows.repeats.short.${start.schedule.repeats}` as MessageKey, { at: start.schedule.at });
    }
    if (start.until) sub = sub ? `${sub} · ${t('flows.box.until', { date: start.until })}` : t('flows.box.until', { date: start.until });
    return { kind: t('flows.box.start'), title: t(`flows.start.${start.on}` as MessageKey), sub };
  }
  if (box.kind === 'AGENT' && box.agent) {
    const step = box.agent;
    if (!step.agentId) return { kind: t('flows.box.agent'), title: t('flows.box.pickAgent'), sub: '' };
    const agent = context.agents.find((each) => each.id === step.agentId);
    const newer = agent && agent.status === 'ACTIVE' && agent.publishedVersion > step.version;
    return {
      kind: `${t('flows.box.agent')} · v${step.version}`,
      title: agent?.name ?? t('flows.box.agentGone'),
      sub: newer ? t('flows.box.newer', { version: agent.publishedVersion }) : '',
    };
  }
  const save = box.save;
  return { kind: t('flows.box.save'), title: save?.folder ?? t('flows.box.pickFolder'), sub: save?.fileName ?? '' };
}

/** A box's name in sentences, such as in "Meeting summarizer has nothing coming in". */
export function boxName(box: Box | undefined, context: FlowContext, t: Translate): string {
  if (!box) return '';
  const text = boxText(box, context, t);
  return box.kind === 'SAVE' ? t('flows.box.saveNamed', { folder: text.title }) : text.title;
}

/** A problem in the person's language, naming its box. */
export function problemLine(problem: FlowProblem, box: Box | undefined, context: FlowContext, t: Translate): string {
  return t(`flows.problem.${problem.code}` as MessageKey, { box: boxName(box, context, t) });
}
