import { type KeyboardEvent, useEffect, useRef, useState } from 'react';

/**
 * A button that opens a menu of `role="menuitem"` entries. Focus moves to the first entry on open, arrow keys, Home and
 * End move through them, Escape closes it with focus back on the button, and a click or tab outside closes it.
 */
export function useMenu() {
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const button = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!open) return;
    root.current?.querySelector<HTMLElement>('[role="menuitem"]')?.focus();
    const closeOnOutsideClick = (event: MouseEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener('mousedown', closeOnOutsideClick);
    return () => document.removeEventListener('mousedown', closeOnOutsideClick);
  }, [open]);

  /** Closes the menu, then does what the entry says. */
  const choose = (action: () => void) => () => {
    setOpen(false);
    action();
  };

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (!open) return;
    if (event.key === 'Escape') {
      event.stopPropagation();
      setOpen(false);
      button.current?.focus();
      return;
    }
    const items = [...(root.current?.querySelectorAll<HTMLElement>('[role="menuitem"]') ?? [])];
    const at = items.indexOf(document.activeElement as HTMLElement);
    const moves: Record<string, number> = { ArrowDown: at + 1, ArrowUp: at - 1 + items.length, Home: 0, End: items.length - 1 };
    if (event.key in moves) {
      event.preventDefault();
      items[moves[event.key] % items.length]?.focus();
    }
  }

  function onBlur(event: React.FocusEvent) {
    if (open && !root.current?.contains(event.relatedTarget as Node | null)) setOpen(false);
  }

  return { open, toggle: () => setOpen((value) => !value), choose, root, button, onKeyDown, onBlur };
}
