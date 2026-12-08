import { type KeyboardEvent, useLayoutEffect, useRef } from 'react';
import { useT } from '../../i18n/i18n';
import { AgentPage } from '../agents/AgentPage';

/** How long the agent takes to grow out of its box, or back into it (ADR 0050). */
const DURATION = 300;

function animates(element: HTMLElement | null): element is HTMLElement {
  return element !== null && typeof element.animate === 'function' && typeof window.matchMedia === 'function'
    && !window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

/** The movement from the box's place and size to the card's, as a transform on the card. */
function fromBox(card: HTMLElement, box: HTMLElement): string {
  const to = card.getBoundingClientRect();
  const from = box.getBoundingClientRect();
  if (to.width === 0 || to.height === 0) return 'none';
  return `translate(${from.left - to.left}px, ${from.top - to.top}px) scale(${from.width / to.width}, ${from.height / to.height})`;
}

interface FlowAgentProps {
  agentId: string;
  name: string;
  /** The version the box pins, which the flow keeps whatever is changed here. */
  version: number;
  /** The agent's box on the canvas, which the agent grows out of and goes back into. */
  box: () => HTMLElement | null;
  onClose: () => void;
}

/**
 * An agent opened from its box in a flow (ADR 0050, owner 2026-12-07: "The box grows into the agent"): the box grows
 * into a large card over the faded flow that holds the whole agent, one part at a time in tabs, and Back to the flow
 * (or Escape) shrinks it back into its box. Edits go to the agent's draft, as on its own page; the flow keeps the
 * version its box pins.
 */
export function FlowAgent({ agentId, name, version, box, onClose }: FlowAgentProps) {
  const t = useT();
  const root = useRef<HTMLDivElement>(null);
  const closing = useRef(false);

  useLayoutEffect(() => {
    const card = root.current;
    const from = box();
    card?.scrollIntoView?.({ block: 'nearest' });
    if (!animates(card) || !from) return;
    card.animate([{ transform: fromBox(card, from), opacity: 0.5 }, { transform: 'none', opacity: 1 }],
      { duration: DURATION, easing: 'cubic-bezier(.2, .8, .2, 1)' });
    // Grows once, when it opens.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  function close() {
    const card = root.current;
    const to = box();
    if (closing.current) return;
    if (!animates(card) || !to) {
      onClose();
      return;
    }
    closing.current = true;
    card.animate([{ transform: 'none', opacity: 1 }, { transform: fromBox(card, to), opacity: 0.4 }],
      { duration: DURATION, easing: 'cubic-bezier(.4, 0, .2, 1)', fill: 'forwards' }).onfinish = onClose;
  }

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    // A dialog of the agent's own (History, Delete) closes first and keeps the Escape to itself.
    if (event.key !== 'Escape' || event.defaultPrevented) return;
    event.stopPropagation();
    close();
  }

  return (
    <div ref={root} className="flow-agent" role="dialog" aria-label={t('flows.agent.label', { name })} onKeyDown={onKeyDown}>
      <AgentPage agentId={agentId} inFlow={{ onClose: close, version }} />
    </div>
  );
}
