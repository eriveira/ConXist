import { useState } from 'react';
import { api } from '../../api/client';
import type { FlowView } from '../../domain/flows';
import type { VersionView } from '../../domain/flowVersions';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';

/**
 * A flow page's versions (ADR 0057): one opened read-only on the canvas, and Restore, which puts a version's drawing
 * into the draft at the revision on screen. `onRestored` gets the flow as it is then.
 */
export function useFlowVersions(flowId: string, onRestored: (view: FlowView, notice: string) => void) {
  const t = useT();
  const [viewing, setViewing] = useState<VersionView | null>(null);
  const [restoring, setRestoring] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);

  const open = (version: number) => {
    setProblem(null);
    api.flowVersion(flowId, version).then(setViewing)
      .catch((error: unknown) => setProblem(problemMessage(error, t)));
  };

  const restore = (version: number, revision: number, notice: string) => {
    setRestoring(true);
    setProblem(null);
    api.restoreFlowVersion(flowId, version, revision)
      .then((restored) => { setViewing(null); onRestored(restored, notice); })
      .catch((error: unknown) => setProblem(problemMessage(error, t)))
      .finally(() => setRestoring(false));
  };

  return { viewing, close: () => setViewing(null), open, restore, restoring, problem };
}
