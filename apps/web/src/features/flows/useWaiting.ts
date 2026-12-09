import { useEffect, useState } from 'react';
import { api } from '../../api/client';
import type { WaitingGate } from '../../domain/flowRuns';

/** How often what waits for approval is read again while a page shows it. */
export const WAITING_MS = 30_000;
const CHANGED = 'conxist:waiting-changed';

/** Tells every list and count of what waits for approval to read it again, after a person answered a gate. */
export function waitingChanged(): void {
  window.dispatchEvent(new Event(CHANGED));
}

/**
 * The workspace's gates asking a person, oldest first (ADR 0059): read on open, every 30 seconds, and after a person
 * answers one. Null until read, or when it can't be read: the menu then shows no count rather than a wrong one.
 */
export function useWaiting(): WaitingGate[] | null {
  const [waiting, setWaiting] = useState<WaitingGate[] | null>(null);

  useEffect(() => {
    let live = true;
    const read = () => {
      api.waitingForApproval().then((list) => { if (live) setWaiting(Array.isArray(list) ? list : null); })
        .catch(() => { if (live) setWaiting(null); });
    };
    read();
    const timer = window.setInterval(read, WAITING_MS);
    window.addEventListener(CHANGED, read);
    return () => {
      live = false;
      window.clearInterval(timer);
      window.removeEventListener(CHANGED, read);
    };
  }, []);

  return waiting;
}
