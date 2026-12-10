import { type KeyboardEvent, type TextareaHTMLAttributes, useId, useLayoutEffect, useRef, useState } from 'react';
import { type TypedVariable, type Variable, suggestedVariables, typedVariable, withVariable } from '../domain/variables';
import { useT } from '../i18n/i18n';
import { settingsHref } from '../navigation';
import { type CaretPlace, caretPlace } from './caretPlace';

interface VariableTextareaProps extends Omit<TextareaHTMLAttributes<HTMLTextAreaElement>, 'value' | 'onChange'> {
  value: string;
  onChange: (value: string) => void;
  /** The workspace's variables from Settings › Variables; null while they load or when they could not be read. */
  variables: readonly Variable[] | null;
}

/** The most names the list shows at once; typing more letters narrows it. */
const SHOWN = 8;

/**
 * A textarea for instructions that suggests the workspace's variables, like a code editor (owner, 2026-12-09): typing
 * {{ opens the names from Settings › Variables, narrowed as letters follow. Up and Down move, Enter or Tab put {{name}}
 * in, Escape closes. The focus stays in the textarea; the list is its popup (aria-activedescendant).
 */
export function VariableTextarea({ value, onChange, variables, ...textarea }: VariableTextareaProps) {
  const t = useT();
  const listId = useId();
  const area = useRef<HTMLTextAreaElement>(null);
  const [typed, setTyped] = useState<TypedVariable | null>(null);
  const [active, setActive] = useState(0);
  const [place, setPlace] = useState<CaretPlace | null>(null);
  const [closedAt, setClosedAt] = useState<number | null>(null);
  /** Where the caret goes once the picked name is in the text, set right after React writes it. */
  const caretAfterPick = useRef<number | null>(null);

  useLayoutEffect(() => {
    const caret = caretAfterPick.current;
    if (caret === null || !area.current) return;
    caretAfterPick.current = null;
    area.current.focus();
    area.current.setSelectionRange(caret, caret);
  }, [value]);

  const open = typed !== null && variables !== null && closedAt !== typed.start;
  const shown = open ? suggestedVariables(variables, typed.query).slice(0, SHOWN) : [];
  const empty = open && variables.length === 0;
  const listed = open && (shown.length > 0 || empty);

  useLayoutEffect(() => {
    if (listed && area.current) setPlace(caretPlace(area.current, area.current.selectionStart));
  }, [listed, value, typed?.start]);

  function follow(element: HTMLTextAreaElement) {
    const caret = element.selectionStart;
    const next = element.selectionEnd === caret ? typedVariable(element.value, caret) : null;
    if (next?.start !== typed?.start || next?.query !== typed?.query) setActive(0);
    setTyped(next);
  }

  function pick(variable: Variable) {
    const element = area.current;
    if (!element || !typed) return;
    const next = withVariable(element.value, typed, element.selectionStart, variable.name);
    caretAfterPick.current = next.caret;
    onChange(next.text);
    setTyped(null);
  }

  function onKeyDown(event: KeyboardEvent<HTMLTextAreaElement>) {
    if (!listed) return;
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      setClosedAt(typed.start);
    } else if (shown.length === 0) {
      return;
    } else if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault();
      setActive((current) => (current + (event.key === 'ArrowDown' ? 1 : shown.length - 1)) % shown.length);
    } else if (event.key === 'Enter' || event.key === 'Tab') {
      event.preventDefault();
      pick(shown[Math.min(active, shown.length - 1)]);
    }
  }

  const optionId = (index: number) => `${listId}-${index}`;
  return (
    <div className="variable-field" data-own-escape={listed || undefined}>
      <textarea ref={area} {...textarea} value={value} aria-autocomplete="list"
        aria-controls={listed ? listId : undefined}
        aria-activedescendant={listed && shown.length > 0 ? optionId(Math.min(active, shown.length - 1)) : undefined}
        onChange={(event) => { onChange(event.target.value); follow(event.target); }}
        onSelect={(event) => follow(event.currentTarget)} onKeyDown={onKeyDown}
        onBlur={() => setTyped(null)} />
      {listed && place && (
        <ul id={listId} role="listbox" aria-label={t('variables.suggest.label')} className="variable-suggest"
          style={{ left: Math.max(0, place.left), top: place.top + place.height + 4 }}>
          {empty ? (
            <li className="variable-none" role="presentation">
              {t('variables.suggest.none')}{' '}
              <a href={settingsHref('variables')} onMouseDown={(event) => event.preventDefault()}>{t('variables.suggest.add')}</a>
            </li>
          ) : shown.map((variable, index) => (
            <li key={variable.id} id={optionId(index)} role="option" aria-selected={index === active}
              className={index === active ? 'select-option active' : 'select-option'}
              onMouseDown={(event) => { event.preventDefault(); pick(variable); }} onMouseEnter={() => setActive(index)}>
              <code>{variable.name}</code>
              <span className="variable-value">{variable.value}</span>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
