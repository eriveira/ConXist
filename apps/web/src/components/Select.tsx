import { type KeyboardEvent, useCallback, useEffect, useId, useRef, useState } from 'react';
import { Icon } from './Icon';
import { first, last, match, page, step, TypeAhead, usable } from './listbox';
import { useAnchoredPanel } from './useAnchoredPanel';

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

/** A letter, digit or other printable key with no modifier: it searches the list. */
const searches = (event: KeyboardEvent) => event.key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey;

/**
 * Picks one value from a short list: ConXist's own drop-down, in the same panel as its menus, so every list looks and
 * behaves alike on every computer (ADR 0052). It follows the select-only combobox of the WAI-ARIA practices: focus
 * stays on the button; arrows, Page Up, Page Down, Home, End and typing move through the options; Enter or Space picks;
 * Escape and Tab close. Escape closes only the list, never a dialog around it.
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
  const typed = useRef(new TypeAhead());
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  /** True when the keyboard, not the pointer, moved to the active option: it then shows an outline too. */
  const [keyed, setKeyed] = useState(false);
  const close = useCallback(() => setOpen(false), []);
  const place = useAnchoredPanel(open, close, button, list);
  const selected = options.findIndex((option) => option.value === value);
  const shown = selected >= 0 ? options[selected].label : (placeholder ?? '');

  useEffect(() => {
    if (open && active >= 0) document.getElementById(`${ownId}-option-${active}`)?.scrollIntoView?.({ block: 'nearest' });
  }, [open, active, ownId]);

  function show(at: number, byKeys: boolean) {
    if (options.length === 0) return;
    setKeyed(byKeys);
    setActive(usable(options, at) ? at : first(options));
    setOpen(true);
  }

  function move(index: number) {
    setKeyed(true);
    setActive(index);
  }

  function pick(index: number) {
    if (!usable(options, index)) return;
    setOpen(false);
    if (options[index].value !== value) onChange(options[index].value);
  }

  /** Typing a few letters moves to the next option that starts with them, as a browser's list does. */
  function find(key: string): number {
    return match(options, open ? active : selected, typed.current.add(key));
  }

  function onKeyDown(event: KeyboardEvent<HTMLButtonElement>) {
    const { key } = event;
    if (!open) {
      // Opening never changes the value: typing opens the list on the option found, and Enter or Space picks it.
      const opens: Record<string, () => number> = {
        ArrowDown: () => selected, ArrowUp: () => selected, Enter: () => selected, ' ': () => selected,
        Home: () => first(options), End: () => last(options),
      };
      if (opens[key]) {
        event.preventDefault();
        typed.current.reset();
        show(opens[key](), true);
      } else if (searches(event)) {
        event.preventDefault();
        typed.current.reset();
        const found = find(key);
        show(found >= 0 ? found : selected, true);
      }
      return;
    }
    const moves: Record<string, () => number> = {
      ArrowDown: () => step(options, active, 1), ArrowUp: () => step(options, active, -1),
      Home: () => first(options), End: () => last(options),
      PageDown: () => page(options, active, 1), PageUp: () => page(options, active, -1),
    };
    if (moves[key]) {
      event.preventDefault();
      move(moves[key]());
    } else if (key === 'Enter' || (key === ' ' && !typed.current.typing())) {
      event.preventDefault();
      pick(active);
    } else if (key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      setOpen(false);
    } else if (key === 'Tab') {
      setOpen(false);
    } else if (searches(event)) {
      event.preventDefault();
      const found = find(key);
      if (found >= 0) move(found);
    }
  }

  const groups = options.reduce<{ name?: string; items: number[] }[]>((all, option, index) => {
    const end = all[all.length - 1];
    if (end && end.name === option.group) end.items.push(index);
    else all.push({ name: option.group, items: [index] });
    return all;
  }, []);

  const item = (index: number) => (
    <li key={index} id={optionId(index)} role="option" aria-selected={index === selected}
      aria-disabled={options[index].disabled || undefined}
      className={index !== active ? 'select-option' : keyed ? 'select-option active keyed' : 'select-option active'}
      onMouseMove={() => { if (usable(options, index)) { setKeyed(false); setActive(index); } }} onClick={() => pick(index)}>
      <span className="select-check" aria-hidden="true">{index === selected && <Icon name="check" size={16} />}</span>
      <span className="select-label">{options[index].label}</span>
    </li>
  );

  return (
    // While the list is open, Escape is its own: a dialog around it stays open (useFocusTrap).
    <span className={['select', className].filter(Boolean).join(' ')} data-own-escape={open || undefined}>
      <button ref={button} id={buttonId} type="button" role="combobox" className="select-button" disabled={disabled}
        aria-haspopup="listbox" aria-expanded={open} aria-controls={open ? listId : undefined}
        aria-activedescendant={open && active >= 0 ? optionId(active) : undefined}
        aria-label={aria['aria-label']} aria-describedby={aria['aria-describedby']} aria-invalid={aria['aria-invalid'] || undefined}
        onClick={() => {
          // Safari leaves a clicked button without focus; the keys and the close on blur need it there.
          button.current?.focus();
          if (open) setOpen(false); else show(selected, false);
        }} onKeyDown={onKeyDown} onBlur={close}>
        <span className={selected >= 0 ? 'select-value' : 'select-value placeholder'}>{shown}</span>
        <Icon name="down" size={16} />
      </button>
      {open && (
        // Focus stays on the button: a press anywhere in the list (an option, a heading, the scroll bar) keeps it there.
        // A click in it is never a label's click either, so a label around the Select can't open the list again.
        <ul ref={list} id={listId} role="listbox" className="select-panel"
          aria-labelledby={aria['aria-label'] ? undefined : buttonId} aria-label={aria['aria-label']}
          onMouseDown={(event) => event.preventDefault()} onClick={(event) => event.preventDefault()}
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
