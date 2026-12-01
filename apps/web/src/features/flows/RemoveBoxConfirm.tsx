import { useEffect, useId, useRef, type CSSProperties, type FocusEvent, type KeyboardEvent } from 'react';
import { Icon } from '../../components/Icon';
import type { BoxKind } from '../../domain/flows';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';

interface RemoveBoxConfirmProps {
  /** The box's name, as the canvas shows it. */
  name: string;
  kind: BoxKind;
  /** How many lines go with it. */
  lines: number;
  style: CSSProperties;
  onRemove: () => void;
  /** Keep it or Escape (focus goes back to the box), or a click or Tab elsewhere (`stay`: focus stays there). */
  onKeep: (stay?: boolean) => void;
}

/**
 * Asks before a box leaves the flow (owner, 2026-12-01), from its remove button, its card or the Delete key. Only the
 * box and its lines go: the agent, source or folder it points at stays where it is.
 */
export function RemoveBoxConfirm({ name, kind, lines, style, onRemove, onKeep }: RemoveBoxConfirmProps) {
  const t = useT();
  const root = useRef<HTMLDivElement>(null);
  const titleId = useId();
  const bodyId = useId();

  useEffect(() => {
    root.current?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
    root.current?.querySelector<HTMLElement>('[data-keep]')?.focus({ preventScroll: true });
    const keepOnOutsideClick = (event: MouseEvent) => {
      if (!root.current?.contains(event.target as Node)) onKeep(true);
    };
    document.addEventListener('mousedown', keepOnOutsideClick);
    return () => document.removeEventListener('mousedown', keepOnOutsideClick);
  }, [onKeep]);

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    if (event.key !== 'Escape') return;
    event.stopPropagation();
    onKeep();
  }

  // Tabbing out of it keeps the box, like a click elsewhere.
  function onBlur(event: FocusEvent<HTMLDivElement>) {
    if (event.relatedTarget && !root.current?.contains(event.relatedTarget as Node)) onKeep(true);
  }

  return (
    <div ref={root} className="flow-card fbox-confirm" role="alertdialog" aria-labelledby={titleId}
      aria-describedby={bodyId} style={style} onKeyDown={onKeyDown} onBlur={onBlur}>
      <h2 id={titleId}>{t('flows.remove.title', { box: name })}</h2>
      <p id={bodyId} className="muted">
        {t(`flows.remove.body.${kind}` as MessageKey)}{' '}
        {lines > 0 && t('flows.remove.lines', { count: lines })}
      </p>
      <div className="flow-card-foot end">
        <button type="button" className="btn" data-keep onClick={() => onKeep()}>{t('flows.remove.keep')}</button>
        <button type="button" className="btn danger" onClick={onRemove}>
          <Icon name="trash" size={16} /> {t('flows.remove.confirm')}
        </button>
      </div>
    </div>
  );
}
