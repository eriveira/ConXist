import { useState } from 'react';
import { ApiError } from '../../api/client';
import { Icon } from '../../components/Icon';
import { useT } from '../../i18n/i18n';
import { problemMessage } from '../../i18n/problems';

/** Saving one settings card: busy, a problem to show, whether another tab changed it first, and "Saved". */
export function useCardSave<S, C>(send: (change: C) => Promise<S>, onSaved: (next: S) => void) {
  const t = useT();
  const [busy, setBusy] = useState(false);
  const [saved, setSaved] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const [stale, setStale] = useState(false);
  return {
    busy, saved, problem, stale,
    reset: () => { setSaved(false); setProblem(null); setStale(false); },
    /** Saves the change; true when it went through. */
    run: async (change: C): Promise<boolean> => {
      if (busy) return false;
      setBusy(true);
      setProblem(null);
      setStale(false);
      try {
        onSaved(await send(change));
        setSaved(true);
        return true;
      } catch (error) {
        setProblem(problemMessage(error, t));
        setStale(error instanceof ApiError && error.status === 409);
        return false;
      } finally {
        setBusy(false);
      }
    },
  };
}

/** Why a save failed; when another tab changed the settings, a way to load them again. */
export function SaveProblem({ save, onReload }: { save: { problem: string | null; stale: boolean }; onReload: () => void }) {
  const t = useT();
  if (!save.problem) return null;
  return (
    <p className="alert error" role="alert">
      <Icon name="alert" /> {save.problem}
      {save.stale && <button type="button" className="btn sm" onClick={onReload}>{t('settings.tuga.reload')}</button>}
    </p>
  );
}
