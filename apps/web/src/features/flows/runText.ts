import { boxOf } from '../../domain/flows';
import {
  type BoxRun, type RunEvent, type RunView, seconds, stateOf, toolsSoFar, waitingFor, wasRunning,
} from '../../domain/flowRuns';
import type { Translate } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { MESSAGES } from '../../i18n/messages';
import { type FlowContext, boxName } from './flowText';
import { gateStateText } from './gateText';

/** What a box of a run is called: its agent's name and version as it ran, else what the canvas calls it now. */
export function runBoxName(view: RunView, boxId: string, context: FlowContext, t: Translate): string {
  return view.labels[boxId] ?? boxName(boxOf(view.graph, boxId), context, t);
}

/** A time a box or a run took: "36 s", "2 min 5 s", or "3 h 10 min" for a run that waited for a person. */
export function tookText(total: number, t: Translate): string {
  if (total >= 3600) return t('flows.time.hours', { hours: Math.floor(total / 3600), minutes: Math.floor((total % 3600) / 60) });
  return total < 60 ? t('flows.time.seconds', { count: total })
    : t('flows.time.minutes', { minutes: Math.floor(total / 60), seconds: total % 60 });
}

/** The line under a box on the canvas while a run shows: Waiting for X, Running with its tools so far, Done in 36 s. */
export function stateText(view: RunView, boxId: string, name: (id: string) => string, t: Translate): string {
  const box = view.boxes.find((each) => each.boxId === boxId);
  const state = stateOf(view, boxId);
  // A gate that asked says how it was answered, or how long it still waits (ADR 0059).
  const gate = state === 'WAITING' ? null : gateStateText(view, boxId, Date.now(), t);
  if (gate) return gate;
  switch (state) {
    case 'WAITING': {
      const still = waitingFor(view, boxId);
      return still.length > 0 ? t('flows.state.waitingFor', { boxes: names(still, name, t) }) : t('flows.state.WAITING');
    }
    case 'RUNNING': {
      const tools = toolsSoFar(view, boxId);
      return tools > 0 ? t('flows.state.tools', { count: tools }) : t('flows.state.RUNNING');
    }
    case 'DONE': {
      const took = box ? seconds(box.startedAt, box.endedAt) : null;
      return took === null ? t('flows.state.DONE') : t('flows.state.doneIn', { time: tookText(took, t) });
    }
    case 'FAILED':
      return t('flows.state.FAILED');
    default:
      return wasRunning(view, boxId) ? t('flows.state.wasRunning') : t('flows.state.NOT_RUN');
  }
}

/** Why a box failed, in the person's language when ConXist knows the reason, else in the API's own words. */
export function failureText(box: Pick<BoxRun, 'failure' | 'message'>, t: Translate): string {
  const key = `api.${box.failure ?? ''}` as MessageKey;
  return key in MESSAGES.en ? t(key) : (box.message ?? t('error.generic'));
}

/** One log line, worded from what ConXist did; never from what a model said. */
export function eventText(event: RunEvent, name: (id: string) => string, t: Translate, language = 'en'): string {
  const detail = event.detail;
  switch (event.kind) {
    case 'RUN_STARTED':
      return t('flows.log.RUN_STARTED');
    case 'RUN_CUT_SHORT':
      return t('flows.log.RUN_CUT_SHORT');
    case 'RUN_CONTINUED': {
      const from = strings(detail.from);
      return from.length > 0 ? t('flows.log.RUN_CONTINUED.from', { boxes: names(from, name, t) })
        : t('flows.log.RUN_CONTINUED');
    }
    case 'SOURCE_READ':
      return t(detail.again === true ? 'flows.log.SOURCE_READ.again' : 'flows.log.SOURCE_READ',
        { count: number(detail.characters) });
    case 'BOX_STARTED': {
      const alongside = strings(detail.alongside);
      return alongside.length > 0 ? t('flows.log.BOX_STARTED.alongside', { boxes: names(alongside, name, t) })
        : t('flows.log.BOX_STARTED');
    }
    case 'BOX_WAITING':
      return t('flows.log.BOX_WAITING', { boxes: names(strings(detail.for), name, t) });
    case 'TOOLS_LEFT_OUT':
      return t('flows.log.TOOLS_LEFT_OUT', { tools: strings(detail.tools).join(', ') });
    case 'TOOL_CALLED': {
      const tool = String(detail.name ?? '');
      if (detail.refused === 'COPIES_SOURCE' || detail.refused === 'TOO_LONG') {
        return t(`flows.log.TOOL_CALLED.${detail.refused}`, { tool });
      }
      return detail.ok === false ? t('flows.log.TOOL_CALLED.failed', { tool }) : t('flows.log.TOOL_CALLED', { tool });
    }
    case 'REQUESTS_FOUND':
      return t('flows.log.REQUESTS_FOUND', { count: number(detail.count) });
    case 'FILE_SAVED':
      return t('flows.log.FILE_SAVED', { path: String(detail.path ?? '') });
    case 'BOX_DONE':
      return t('flows.log.BOX_DONE', { time: tookText(Math.round(number(detail.millis) / 1000), t) });
    case 'BOX_FAILED':
      return t('flows.log.BOX_FAILED', { why: failureText({ failure: stringOrNull(detail.code),
        message: stringOrNull(detail.message) }, t) });
    case 'BOX_NOT_RUN':
      if (typeof detail.after === 'string') return t('flows.log.BOX_NOT_RUN.after', { box: name(detail.after) });
      return detail.stopped ? t('flows.log.BOX_NOT_RUN.stopped') : t('flows.log.BOX_NOT_RUN');
    case 'STOP_ASKED':
      return t('flows.log.STOP_ASKED');
    case 'GATE_ASKED':
      return t('flows.log.GATE_ASKED', { until: untilText(detail.until, language) });
    case 'RUN_WAITING':
      return t('flows.log.RUN_WAITING');
    case 'GATE_APPROVED':
      return t(detail.edited === true ? 'flows.log.GATE_APPROVED.edited' : 'flows.log.GATE_APPROVED');
    case 'GATE_REJECTED':
      return t('flows.log.GATE_REJECTED');
    case 'GATE_EXPIRED':
      return t('flows.log.GATE_EXPIRED');
    case 'RUN_ENDED': {
      const status = detail.status === 'FAILED' || detail.status === 'STOPPED' ? detail.status : 'DONE';
      return t(`flows.log.RUN_ENDED.${status}`);
    }
    default:
      return '';
  }
}

/** "Writer" or "Writer and Reader" or "Writer, Reader and Joiner". */
export function names(ids: string[], name: (id: string) => string, t: Translate): string {
  const all = ids.map(name);
  if (all.length <= 1) return all.join('');
  return `${all.slice(0, -1).join(', ')} ${t('flows.order.and')} ${all[all.length - 1]}`;
}

/** When a gate stops waiting, as a date and time in the person's language. */
function untilText(value: unknown, language: string): string {
  const at = typeof value === 'string' ? Date.parse(value) : Number.NaN;
  return Number.isNaN(at) ? '' : new Intl.DateTimeFormat(language, { weekday: 'short', month: 'short', day: 'numeric',
    hour: 'numeric', minute: '2-digit' }).format(new Date(at));
}

function strings(value: unknown): string[] {
  return Array.isArray(value) ? value.filter((each): each is string => typeof each === 'string') : [];
}

function stringOrNull(value: unknown): string | null {
  return typeof value === 'string' ? value : null;
}

function number(value: unknown): number {
  return typeof value === 'number' && Number.isFinite(value) ? value : 0;
}
