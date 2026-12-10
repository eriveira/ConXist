import { useCallback, useEffect, useState } from 'react';
import { ApiError, api, whenSignedOut } from '../../api/client';
import { refusalIn, type Me, type SignInReason } from '../../domain/session';

const SIGN_IN_OFF = 'sign-in.off';

export type SessionState =
  | { status: 'loading' }
  | { status: 'error' }
  | { status: 'signed-out'; reason: SignInReason | null }
  /** {@code me} is null while sign-in is turned off on this ConXist (ADR 0064): the app opens as before. */
  | { status: 'signed-in'; me: Me | null };

/**
 * Who is signed in (ADR 0063). A refused sign-in comes back as `#/sign-in/{why}`: the reason is read once and the
 * address cleared. Any request the API refuses for want of a session shows the sign-in page again.
 */
export function useSession() {
  const [state, setState] = useState<SessionState>({ status: 'loading' });
  // Read once: effects may run twice, and the first run clears the address.
  const [refusal] = useState(() => refusalIn(window.location.hash));

  const load = useCallback(async (reason: SignInReason | null) => {
    try {
      setState({ status: 'signed-in', me: await api.me() });
    } catch (error) {
      if (error instanceof ApiError && error.code === SIGN_IN_OFF) setState({ status: 'signed-in', me: null });
      else setState(error instanceof ApiError && error.status === 401 ? { status: 'signed-out', reason } : { status: 'error' });
    }
  }, []);

  useEffect(() => {
    if (refusalIn(window.location.hash)) {
      window.history.replaceState(null, '', window.location.pathname + window.location.search);
    }
    void load(refusal);
  }, [load, refusal]);

  useEffect(() => {
    whenSignedOut(() => setState((now) => (now.status === 'signed-in' ? { status: 'signed-out', reason: 'ended' } : now)));
    return () => whenSignedOut(() => {});
  }, []);

  const retry = useCallback(() => {
    setState({ status: 'loading' });
    void load(null);
  }, [load]);

  /** Shows the sign-in page only once the API has ended the session; false when it couldn't. */
  const signOut = useCallback(async (): Promise<boolean> => {
    try {
      await api.signOut();
    } catch (error) {
      // No session left to end is signed out too.
      if (!(error instanceof ApiError && error.status === 401)) return false;
    }
    setState({ status: 'signed-out', reason: 'signed-out' });
    return true;
  }, []);

  /** Leaves the reason behind, for "Use another account". */
  const dismiss = useCallback(() => setState({ status: 'signed-out', reason: null }), []);

  return { state, retry, signOut, dismiss };
}
