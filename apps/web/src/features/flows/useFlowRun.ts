import { useCallback, useEffect, useRef, useState } from 'react';
import { api } from '../../api/client';
import { type RunView, lastSeq, mergeRun } from '../../domain/flowRuns';

/** How often a running run is read again. */
export const FOLLOW_MS = 1000;
/** How often a run waiting for a person is read again, in case someone answers elsewhere (ADR 0059). */
export const WAITING_FOLLOW_MS = 10_000;

export type FollowedRun = { status: 'none' } | { status: 'loading' } | { status: 'error' }
  | { status: 'ready'; view: RunView };

/**
 * Follows one run of a flow (ADR 0054): read once, then, while it runs, read again every second for the log lines after
 * the last one, until it ends; while it waits at a gate, every ten seconds. A run first seen from Run now, or continued, starts from what that answered.
 */
export function useFlowRun(flowId: string, runId: string | null, started: RunView | null) {
  const [run, setRun] = useState<FollowedRun>({ status: 'none' });
  const current = useRef<RunView | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    if (!runId) {
      current.current = null;
      setRun({ status: 'none' });
      return undefined;
    }
    let live = true;
    let timer: number | undefined;
    const seed = started && started.run.id === runId ? started : null;
    current.current = seed;
    setRun(seed ? { status: 'ready', view: seed } : { status: 'loading' });
    const read = () => {
      const before = current.current?.run.id === runId ? current.current : null;
      api.flowRun(flowId, runId, lastSeq(before)).then((next) => {
        if (!live) return;
        const merged = mergeRun(before, next);
        current.current = merged;
        setRun({ status: 'ready', view: merged });
        if (merged.run.status === 'RUNNING') timer = window.setTimeout(read, FOLLOW_MS);
        else if (merged.run.status === 'WAITING') timer = window.setTimeout(read, WAITING_FOLLOW_MS);
      }).catch(() => {
        if (!live) return;
        // A run already showing keeps showing; reading it again is tried a little later.
        if (current.current) timer = window.setTimeout(read, FOLLOW_MS * 3);
        else setRun({ status: 'error' });
      });
    };
    if (seed) timer = window.setTimeout(read, FOLLOW_MS / 2);
    else read();
    return () => { live = false; window.clearTimeout(timer); };
    // A new seed (Run now, or Continue on the same run) follows the run again from what it answered.
  }, [flowId, runId, started, attempt]);

  const retry = useCallback(() => setAttempt((n) => n + 1), []);
  return { run, retry };
}
