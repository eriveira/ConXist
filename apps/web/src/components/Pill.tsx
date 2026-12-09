import type { ReactNode } from 'react';

/** `ask`: waiting for a person (ADR 0059). */
export type PillTone = 'live' | 'soon' | 'preview' | 'busy' | 'info' | 'error' | 'ask';

export function Pill({ tone, children }: { tone: PillTone; children: ReactNode }) {
  return <span className={`pill ${tone}`}>{children}</span>;
}
