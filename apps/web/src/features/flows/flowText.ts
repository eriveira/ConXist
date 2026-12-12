import { lastName } from '../../domain/computer';
import type { AgentSummary } from '../../domain/agents';
import { type Box, DEFAULT_GATE, type FlowProblem, type FlowRuns, type OrderStep } from '../../domain/flows';
import type { Source } from '../../domain/model';
import type { Translate } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';

/** What the canvas knows about the workspace to name what each box points at. */
export interface FlowContext {
  agents: AgentSummary[];
  /** The sources ConXist keeps (upload sources are read as their folders). */
  sources: Source[];
  /** The connections that play Source, read live (ADR 0045), such as a Plaud connection, with their logo; null when
   * they could not load. */
  connections: { id: string; name: string; icon: string | null }[] | null;
  /** The connections that play Repository (ADR 0068), such as GitHub, with their logo; null when they could not load. */
  repositories?: { id: string; name: string; icon: string | null; through?: string | null }[] | null;
  /** The folders of the workspace's storage agents can read, each ending in "/", with the name people know them by
   * (ADR 0046); null when they could not load. */
  readingFolders: { folder: string; name: string }[] | null;
}

/** A box's three lines on the canvas: what kind it is, what it does, and a detail. */
export interface BoxText {
  kind: string;
  title: string;
  sub: string;
}

export function boxText(box: Box, context: FlowContext, t: Translate): BoxText {
  if (box.kind === 'SOURCE' && box.source) {
    const { sourceId, folder, connectionId, repository } = box.source;
    if (repository) {
      const connection = context.repositories?.find((each) => each.id === connectionId);
      const kind = connection ? t('flows.box.sourceFrom', { name: connection.name }) : t('flows.box.source');
      const sub = repository.reads === 'PULL_REQUESTS' ? t('flows.box.pulls')
        : repository.branch ? t('flows.box.commitsOn', { branch: repository.branch }) : t('flows.box.commits');
      return { kind, title: repository.name ?? t('flows.box.pickRepository'), sub };
    }
    if (folder) {
      const named = context.readingFolders?.find((each) => each.folder === folder);
      return { kind: t('flows.box.source'), title: named?.name ?? folder, sub: t('flows.box.files') };
    }
    if (connectionId) {
      // Unknown while the connections could not load: not called gone.
      const connection = context.connections?.find((each) => each.id === connectionId);
      const title = connection?.name ?? t(context.connections ? 'flows.box.sourceGone' : 'flows.box.liveSource');
      return { kind: t('flows.box.source'), title, sub: t('flows.box.live') };
    }
    const source = context.sources.find((each) => each.id === sourceId);
    return { kind: t('flows.box.source'), title: source?.name ?? t('flows.box.sourceGone'), sub: t('flows.box.meetings') };
  }
  if (box.kind === 'AGENT' && box.agent) {
    const step = box.agent;
    if (!step.agentId) return { kind: t('flows.box.agent'), title: t('flows.box.pickAgent'), sub: '' };
    const agent = context.agents.find((each) => each.id === step.agentId);
    return { kind: t('flows.box.agent'), title: agent?.name ?? t('flows.box.agentGone'), sub: '' };
  }
  if (box.kind === 'GATE') {
    const gate = box.gate ?? DEFAULT_GATE;
    return { kind: t('flows.box.gate'), title: gate.name, sub: t('flows.box.gateSub', { wait: waitText(gate.waitHours, t) }) };
  }
  const save = box.save;
  // The file name is ConXist's (ADR 0046), so the box says what it keeps rather than a pattern.
  const onComputer = save?.place === 'COMPUTER';
  return {
    kind: t('flows.box.save'),
    title: save?.folder ? (onComputer ? lastName(save.folder) : save.folder) : t('flows.box.pickFolder'),
    sub: t(onComputer ? 'flows.box.saveSubComputer' : 'flows.box.saveSub'),
  };
}

/** How long a gate waits, as "4 hours" or "2 days". */
export function waitText(hours: number, t: Translate): string {
  if (hours % 24 === 0) return t(hours === 24 ? 'flows.gate.day' : 'flows.gate.days', { count: hours / 24 });
  return t(hours === 1 ? 'flows.gate.hour' : 'flows.gate.hours', { count: hours });
}

/** A box's name in sentences, such as in "Meeting summarizer has nothing coming in". */
export function boxName(box: Box | undefined, context: FlowContext, t: Translate): string {
  if (!box) return '';
  // A repository box waiting for its repository is named after its connection, such as "GitHub added."
  const repository = box.source?.repository;
  if (repository && !repository.name) {
    const connection = context.repositories?.find((each) => each.id === box.source?.connectionId);
    if (connection) return connection.name;
  }
  const text = boxText(box, context, t);
  if (box.kind !== 'SAVE') return text.title;
  return box.save?.folder ? t('flows.box.saveNamed', { folder: text.title }) : t('flows.box.saveTitle');
}

/** A problem in the person's language, naming its box. */
export function problemLine(problem: FlowProblem, box: Box | undefined, context: FlowContext, t: Translate): string {
  return t(`flows.problem.${problem.code}` as MessageKey, { box: boxName(box, context, t) });
}

/** When the flow runs, in a few words, as the button next to its name and the list say it. */
export function runsText(runs: FlowRuns, t: Translate): string {
  const when = runs.on === 'SCHEDULE' && runs.schedule
    ? t(`flows.repeats.short.${runs.schedule.repeats}` as MessageKey, { at: runs.schedule.at })
    : t(`flows.runs.${runs.on}` as MessageKey);
  return runs.until ? t('flows.runs.until', { when, date: runs.until }) : when;
}

/** What Show order says under a box (ADR 0053): its step, and what runs beside it or what it waits for. */
export function orderText(box: Box, step: OrderStep | undefined, name: (id: string) => string, t: Translate): string {
  if (!step) return t('flows.order.never');
  const list = (ids: string[]) => (ids.length <= 2 ? ids.map(name).join(t('flows.order.and')) : t('flows.order.boxes', { count: ids.length }));
  const head = `${step.step} · `;
  if (box.kind === 'SOURCE') return head + t('flows.order.starts');
  if (step.after.length > 1) return head + t('flows.order.waits', { boxes: list(step.after) });
  if (box.kind === 'GATE') return head + t('flows.order.gate', { box: name(step.after[0]) });
  if (step.alongside.length > 0) return head + t('flows.order.alongside', { boxes: list(step.alongside) });
  return head + t('flows.order.after', { box: name(step.after[0]) });
}
