import { type RefObject, useEffect, useLayoutEffect, useState } from 'react';

export interface PanelPlace { left: number; width: number; top?: number; bottom?: number; maxHeight: number }

/** Space between the button and its panel. */
const GAP = 6;
/** The panel is never taller than this. */
const TALLEST = 320;
/** Below this much room under the button, the panel opens above it when there is more room there. */
const ROOM_BELOW = 160;
/** The panel is never shorter than this, even on a small window. */
const SHORTEST = 120;

/**
 * Places a panel on the page, fixed under (or over) its button, so a dialog or card that scrolls never cuts it off, and
 * closes it when the page scrolls or resizes under it or a press lands outside both (ADR 0052). Scrolling inside the
 * panel keeps it open.
 */
export function useAnchoredPanel(open: boolean, close: () => void,
  button: RefObject<HTMLElement | null>, panel: RefObject<HTMLElement | null>): PanelPlace | null {
  const [place, setPlace] = useState<PanelPlace | null>(null);

  useLayoutEffect(() => {
    if (!open || !button.current) return;
    const box = button.current.getBoundingClientRect();
    const below = window.innerHeight - box.bottom - GAP * 2;
    const above = box.top - GAP * 2;
    const up = below < ROOM_BELOW && above > below;
    setPlace({
      left: box.left, width: box.width, maxHeight: Math.max(SHORTEST, Math.min(TALLEST, up ? above : below)),
      ...(up ? { bottom: window.innerHeight - box.top + GAP } : { top: box.bottom + GAP }),
    });
  }, [open, button]);

  useEffect(() => {
    if (!open) return;
    const inside = (target: EventTarget | null) =>
      button.current?.contains(target as Node) || panel.current?.contains(target as Node);
    const onPress = (event: Event) => { if (!inside(event.target)) close(); };
    const onScroll = (event: Event) => { if (!panel.current?.contains(event.target as Node)) close(); };
    document.addEventListener('mousedown', onPress);
    window.addEventListener('scroll', onScroll, true);
    window.addEventListener('resize', close);
    return () => {
      document.removeEventListener('mousedown', onPress);
      window.removeEventListener('scroll', onScroll, true);
      window.removeEventListener('resize', close);
    };
  }, [open, close, button, panel]);

  return open ? place : null;
}
