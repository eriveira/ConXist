import { useCallback, useRef, useState, type PointerEvent as ReactPointerEvent } from 'react';

/** How much of a dragged panel stays on screen, so its title bar can always be caught again. */
const KEEP_VISIBLE = 80;
const NOT_A_HANDLE = 'button, a, input, textarea, select, [role="button"], [contenteditable="true"]';

export interface Offset {
  x: number;
  y: number;
}

/**
 * Lets a person move a panel by dragging its handle (a dialog's title bar). Only the pointer moves it: the panel
 * stays fully usable from a keyboard where it opened. Buttons in the handle keep their clicks, and narrow screens,
 * where a dialog fills the screen, do not move it. The panel is kept on screen.
 */
export function useDraggable(panel: React.RefObject<HTMLElement | null>, fillsScreenBelow = 700) {
  const [offset, setOffset] = useState<Offset>({ x: 0, y: 0 });
  const start = useRef<{ pointer: Offset; offset: Offset; rect: DOMRect } | null>(null);

  const onPointerDown = useCallback((event: ReactPointerEvent<HTMLElement>) => {
    if (event.button !== 0 || !panel.current) return;
    if ((event.target as Element).closest(NOT_A_HANDLE)) return;
    if (typeof window.matchMedia === 'function' && window.matchMedia(`(max-width: ${fillsScreenBelow}px)`).matches) return;
    event.preventDefault();
    event.currentTarget.setPointerCapture?.(event.pointerId);
    start.current = { pointer: { x: event.clientX, y: event.clientY }, offset, rect: panel.current.getBoundingClientRect() };
  }, [panel, offset, fillsScreenBelow]);

  const onPointerMove = useCallback((event: ReactPointerEvent<HTMLElement>) => {
    const from = start.current;
    if (!from) return;
    const dx = event.clientX - from.pointer.x;
    const dy = event.clientY - from.pointer.y;
    const left = clamp(from.rect.left + dx, KEEP_VISIBLE - from.rect.width, window.innerWidth - KEEP_VISIBLE);
    const top = clamp(from.rect.top + dy, 0, window.innerHeight - KEEP_VISIBLE);
    setOffset({ x: from.offset.x + left - from.rect.left, y: from.offset.y + top - from.rect.top });
  }, []);

  const onPointerUp = useCallback((event: ReactPointerEvent<HTMLElement>) => {
    if (!start.current) return;
    start.current = null;
    event.currentTarget.releasePointerCapture?.(event.pointerId);
  }, []);

  return { offset, handle: { onPointerDown, onPointerMove, onPointerUp, onPointerCancel: onPointerUp } };
}

function clamp(value: number, min: number, max: number) {
  return Math.min(Math.max(value, min), Math.max(min, max));
}
