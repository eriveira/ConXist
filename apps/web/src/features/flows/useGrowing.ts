import { useEffect, useRef, useState } from 'react';

/** How long a box takes to open in place or close (ADR 0049). */
const DURATION = 260;

export interface Growing {
  /** The box opening, open or closing; null once it has closed. */
  id: string | null;
  /** How far it has opened, from 0 (closed) to 1 (open). */
  progress: number;
}

const easeOut = (time: number) => 1 - (1 - time) ** 3;

function animates(): boolean {
  return typeof window.matchMedia === 'function' && !window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

/**
 * Animates the box picked on the canvas opening in place, and closing again, so the box widens and the boxes after it
 * slide aside together (ADR 0049). Picking another box closes the first at once and opens the new one. Without
 * animation (reduced motion, or where the browser can't tell) it opens and closes at once.
 */
export function useGrowing(openId: string | null): Growing {
  const [growing, setGrowing] = useState<Growing>({ id: openId, progress: openId === null ? 0 : 1 });
  const frame = useRef<number | null>(null);

  useEffect(() => {
    const stop = () => { if (frame.current !== null) cancelAnimationFrame(frame.current); frame.current = null; };
    stop();
    const target = openId === null ? 0 : 1;
    let from = growing.progress;
    const id = openId ?? growing.id;
    if (openId !== null && growing.id !== openId) from = 0;
    if (!animates() || id === null) {
      setGrowing({ id: openId, progress: target });
      return stop;
    }
    const start = performance.now();
    const step = (now: number) => {
      const time = Math.min(1, (now - start) / DURATION);
      const progress = from + (target - from) * easeOut(time);
      if (time < 1) {
        setGrowing({ id, progress });
        frame.current = requestAnimationFrame(step);
      } else {
        setGrowing({ id: openId, progress: target });
        frame.current = null;
      }
    };
    setGrowing({ id, progress: from });
    frame.current = requestAnimationFrame(step);
    return stop;
    // Only a new box to open, or none, starts a movement; where it is now is read once, at that moment.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [openId]);

  return growing;
}
