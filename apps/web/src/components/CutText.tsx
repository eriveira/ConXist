import { type KeyboardEvent, useCallback, useEffect, useId, useLayoutEffect, useRef, useState } from 'react';

/**
 * One line of text that ends in "…" when it doesn't fit. Only when it is cut, the whole line shows in a popup on hover,
 * on focus (it joins the tab order) and on click or tap; Escape or a click elsewhere closes it. Screen readers read
 * the whole line either way, so the popup is for eyes only.
 */
export function CutText({ text, className = '' }: { text: string; className?: string }) {
  const line = useRef<HTMLSpanElement>(null);
  const tipId = useId();
  const [cut, setCut] = useState(false);
  // How it opened: a hover closes on mouse-leave; a click, tap or focus stays until Escape, blur or a click elsewhere.
  const [open, setOpen] = useState<'hover' | 'held' | null>(null);

  const measure = useCallback(() => {
    const element = line.current;
    setCut(!!element && element.scrollWidth > element.clientWidth);
  }, []);

  useLayoutEffect(measure, [measure, text]);
  useEffect(() => {
    const element = line.current;
    if (!element || typeof ResizeObserver === 'undefined') return undefined;
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, [measure]);

  useEffect(() => {
    if (!open) return undefined;
    const closeOutside = (event: MouseEvent) => {
      if (!line.current?.parentElement?.contains(event.target as Node)) setOpen(null);
    };
    document.addEventListener('mousedown', closeOutside);
    return () => document.removeEventListener('mousedown', closeOutside);
  }, [open]);

  const shown = cut && open;
  const onKeyDown = (event: KeyboardEvent) => {
    if (event.key === 'Escape' && shown) {
      event.stopPropagation();
      setOpen(null);
    }
    if ((event.key === 'Enter' || event.key === ' ') && cut) {
      event.preventDefault();
      setOpen((value) => (value ? null : 'held'));
    }
  };

  return (
    <span className={`cut-wrap ${className}`.trim()}>
      <span ref={line} className={`cut${cut ? ' is-cut' : ''}`} tabIndex={cut ? 0 : undefined}
        onMouseEnter={() => cut && setOpen((value) => value ?? 'hover')}
        onMouseLeave={() => setOpen((value) => (value === 'hover' ? null : value))}
        onFocus={() => cut && setOpen('held')} onBlur={() => setOpen(null)}
        onClick={() => cut && setOpen('held')} onKeyDown={onKeyDown}>
        {text}
      </span>
      {shown && <span id={tipId} role="tooltip" className="cut-tip">{text}</span>}
    </span>
  );
}
