import { type KeyboardEvent, useEffect, useId, useLayoutEffect, useRef, useState } from 'react';
import { Icon } from './Icon';

export interface SelectOption<V extends string | number> {
  value: V;
  label: string;
  disabled?: boolean;
  /** Options with the same group show together under its name, in the order they come. */
  group?: string;
}

interface SelectProps<V extends string | number> {
  value: V;
  options: readonly SelectOption<V>[];
  onChange: (value: V) => void;
  id?: string;
  disabled?: boolean;
  /** Shown when the value is none of the options, such as "Choose a folder" or a model that is gone. */
  placeholder?: string;
  className?: string;
  'aria-label'?: string;
  'aria-describedby'?: string;
  'aria-invalid'?: boolean;
}

interface Place { left: number; width: number; top?: number; bottom?: number; maxHeight: number }

const GAP = 6;
const MOST = 320;

/**
 * Picks one value from a short list: ConXist's own drop-down, in the same panel as its menus, so every list looks and
 * behaves alike on every computer (ADR 0052). It follows the select-only combobox of the WAI-ARIA practices: focus
 * stays on the button; arrows, Home, End and typing move through the options; Enter or Space picks; Escape and Tab
 * close. The panel is placed on the page itself, so a dialog or card that scrolls never cuts it off, and it closes when
 * the page scrolls under it.
 */
export function Select<V extends string | number>({
  value, options, onChange, id, disabled, placeholder, className, ...aria
}: SelectProps<V>) {
  const ownId = useId();
  const buttonId = id ?? `${ownId}-button`;
  const listId = `${ownId}-list`;
  const optionId = (index: number) => `${ownId}-option-${index}`;
  const button = useRef<HTMLButtonElement>(null);
  const list = useRef<HTMLUListElement>(null);
  const typed = useRef({ text: '', at: 0 });
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  const [place, setPlace] = useState<Place | null>(null);
  const selected = options.findIndex((option) => option.value === value);
  const shown = selected >= 0 ? options[selected].label : (placeholder ?? '');

  useLayoutEffect(() => {
    if (!open || !button.current) return;
    const box = button.current.getBoundingClientRect();
    const below = window.innerHeight - box.bottom - GAP * 2;
    const above = box.top - GAP * 2;
    const up = below < Math.min(MOST, 160) && above > below;
    setPlace({
      left: box.left, width: box.width, maxHeight: Math.max(120, Math.min(MOST, up ? above : below)),
      ...(up ? { bottom: window.innerHeight - box.top + GAP } : { top: box.bottom + GAP }),
    });
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const close = (event: Event) => {
      if (event.type === 'scroll' && list.current?.contains(event.target as Node)) return;
      if (event.type === 'mousedown' && (button.current?.contains(event.target as Node) || list.current?.contains(event.target as Node))) return;
      setOpen(false);
    };
    document.addEventListener('mousedown', close);
    window.addEventListener('scroll', close, true);
    window.addEventListener('resize', close);
    return () => {
      document.removeEventListener('mousedown', close);
      window.removeEventListener('scroll', close, true);
      window.removeEventListener('resize', close);
    };
  }, [open]);

  useEffect(() => {
    if (open && active >= 0) document.getElementById(optionId(active))?.scrollIntoView?.({ block: 'nearest' });
  });

  const usable = (index: number) => index >= 0 && index < options.length && !options[index].disabled;

  function step(from: number, by: 1 | -1): number {
    for (let index = from + by; index >= 0 && index < options.length; index += by) if (usable(index)) return index;
    return from;
  }

  function show(at: number) {
    typed.current = { text: '', at: 0 };
    setActive(usable(at) ? at : step(-1, 1));
    setOpen(true);
  }

  function pick(index: number) {
    if (!usable(index)) return;
    setOpen(false);
    if (options[index].value !== value) onChange(options[index].value);
  }

  /** Typing a few letters moves to the next option that starts with them, as a browser's list does. */
  function find(key: string): number {
    const now = Date.now();
    typed.current = { text: (now - typed.current.at < 700 ? typed.current.text : '') + key.toLowerCase(), at: now };
    const from = open ? active : selected;
    const order = [...options.keys()].map((n) => (n + Math.max(from, 0) + (typed.current.text.length === 1 ? 1 : 0)) % options.length);
    return order.find((index) => usable(index) && options[index].label.toLowerCase().startsWith(typed.current.text)) ?? -1;
  }

  function onKeyDown(event: KeyboardEvent<HTMLButtonElement>) {
    const { key } = event;
    if (!open) {
      if (['ArrowDown', 'ArrowUp', 'Enter', ' '].includes(key)) {
        event.preventDefault();
        show(selected >= 0 ? selected : step(-1, 1));
      } else if (key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey) {
        const found = find(key);
        if (found >= 0 && options[found].value !== value) onChange(options[found].value);
      }
      return;
    }
    const moves: Record<string, () => number> = {
      ArrowDown: () => step(active, 1), ArrowUp: () => step(active, -1),
      Home: () => step(-1, 1), End: () => step(options.length, -1),
      PageDown: () => Math.min(options.length - 1, active + 8), PageUp: () => Math.max(0, active - 8),
    };
    if (moves[key]) {
      event.preventDefault();
      const next = moves[key]();
      setActive(usable(next) ? next : active);
    } else if (key === 'Enter' || key === ' ') {
      event.preventDefault();
      pick(active);
    } else if (key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      setOpen(false);
    } else if (key === 'Tab') {
      setOpen(false);
    } else if (key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey) {
      const found = find(key);
      if (found >= 0) setActive(found);
    }
  }

  const groups = options.reduce<{ name?: string; items: number[] }[]>((all, option, index) => {
    const last = all[all.length - 1];
    if (last && last.name === option.group) last.items.push(index);
    else all.push({ name: option.group, items: [index] });
    return all;
  }, []);

  const item = (index: number) => {
    const option = options[index];
    return (
      <li key={index} id={optionId(index)} role="option" aria-selected={index === selected}
        aria-disabled={option.disabled || undefined}
        className={['select-option', index === active ? 'active' : ''].join(' ').trim()}
        onMouseDown={(event) => event.preventDefault()} onMouseMove={() => { if (usable(index)) setActive(index); }}
        onClick={() => pick(index)}>
        <span className="select-check" aria-hidden="true">{index === selected && <Icon name="check" size={16} />}</span>
        <span className="select-label">{option.label}</span>
      </li>
    );
  };

  return (
    <span className={['select', className].filter(Boolean).join(' ')}>
      <button ref={button} id={buttonId} type="button" role="combobox" className="select-button" disabled={disabled}
        aria-haspopup="listbox" aria-expanded={open} aria-controls={open ? listId : undefined}
        aria-activedescendant={open && active >= 0 ? optionId(active) : undefined}
        aria-label={aria['aria-label']} aria-describedby={aria['aria-describedby']} aria-invalid={aria['aria-invalid'] || undefined}
        onClick={() => (open ? setOpen(false) : show(selected))} onKeyDown={onKeyDown} onBlur={() => setOpen(false)}>
        <span className={selected >= 0 ? 'select-value' : 'select-value placeholder'}>{shown}</span>
        <Icon name="down" size={16} />
      </button>
      {open && (
        <ul ref={list} id={listId} role="listbox" tabIndex={-1} className="select-panel"
          aria-labelledby={aria['aria-label'] ? undefined : buttonId} aria-label={aria['aria-label']}
          style={place ? { left: place.left, minWidth: place.width, top: place.top, bottom: place.bottom, maxHeight: place.maxHeight }
            : { visibility: 'hidden' }}>
          {groups.map((group, index) => (group.name === undefined ? group.items.map(item) : (
            <li key={`group-${index}`} role="presentation">
              <div className="select-group" id={`${ownId}-group-${index}`}>{group.name}</div>
              <ul role="group" aria-labelledby={`${ownId}-group-${index}`}>{group.items.map(item)}</ul>
            </li>
          )))}
        </ul>
      )}
    </span>
  );
}
