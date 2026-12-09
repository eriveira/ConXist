import { useSyncExternalStore } from 'react';
import { api, requestWorkspace } from '../../api/client';
import type { WaitingGate } from '../../domain/flowRuns';

/** How often what waits for approval is read again while a page shows it. */
export const WAITING_MS = 30_000;

/**
 * One copy of the workspace's gates asking a person, shared by the menu's count and the Flows list, so the two never
 * disagree and only one timer reads it. Null until read, or when it can't be read.
 */
let waiting: WaitingGate[] | null = null;
/** The workspace {@link waiting} was read for: a switch never shows another workspace's count. */
let readFor: string | null = null;
let timer: number | undefined;
const listeners = new Set<() => void>();

function publish(next: WaitingGate[] | null): void {
  waiting = next;
  listeners.forEach((listener) => listener());
}

function read(): void {
  const workspace = requestWorkspace();
  if (workspace !== readFor) {
    readFor = workspace;
    publish(null);
  }
  api.waitingForApproval()
    .then((list) => { if (requestWorkspace() === workspace) publish(Array.isArray(list) ? list : null); })
    .catch(() => { if (requestWorkspace() === workspace) publish(null); });
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  if (listeners.size === 1) {
    read();
    timer = window.setInterval(read, WAITING_MS);
  }
  return () => {
    listeners.delete(listener);
    if (listeners.size === 0) {
      window.clearInterval(timer);
      timer = undefined;
      // Nothing shows it: read it afresh when something does again.
      waiting = null;
    }
  };
}

/** Reads what waits for approval again: after a person answered a gate or stopped a run, or switched workspace. */
export function waitingChanged(): void {
  if (listeners.size > 0) read();
}

/**
 * The workspace's gates asking a person, oldest first (ADR 0059): read on open, every 30 seconds, and after a person
 * answers one. Null until read, or when it can't be read: the menu then shows no count rather than a wrong one.
 */
export function useWaiting(): WaitingGate[] | null {
  return useSyncExternalStore(subscribe, () => waiting, () => null);
}
