import { useCallback, useEffect, useRef, useState } from 'react';
import { knowledgeApi } from '../../api/knowledge';
import { indexing, type KnowledgeStatus } from '../../domain/knowledge';

/** How often the page asks again while meetings are being indexed, and when nothing is. */
const BUSY_MS = 3_000;
const IDLE_MS = 30_000;

export type StatusState = { status: 'loading' } | { status: 'error' } | { status: 'ready'; value: KnowledgeStatus };

/**
 * Where the workspace's index stands, asked again every few seconds while meetings are being indexed so the pop-up
 * follows, and now and then otherwise, so new meetings show up.
 */
export function useKnowledgeStatus(): { state: StatusState; reload: () => void } {
  const [state, setState] = useState<StatusState>({ status: 'loading' });
  const loads = useRef(0);
  const timer = useRef<number | undefined>(undefined);

  const load = useCallback(() => {
    const count = ++loads.current;
    window.clearTimeout(timer.current);
    knowledgeApi.status()
      .then((value) => {
        if (count !== loads.current) return;
        setState({ status: 'ready', value });
        timer.current = window.setTimeout(load, indexing(value) ? BUSY_MS : IDLE_MS);
      })
      .catch(() => {
        if (count !== loads.current) return;
        setState((current) => (current.status === 'ready' ? current : { status: 'error' }));
        timer.current = window.setTimeout(load, IDLE_MS);
      });
  }, []);

  useEffect(() => {
    load();
    return () => {
      loads.current++;
      window.clearTimeout(timer.current);
    };
  }, [load]);

  return { state, reload: () => { setState({ status: 'loading' }); load(); } };
}
