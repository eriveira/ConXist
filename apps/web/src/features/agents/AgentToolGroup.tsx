import { useId, useState, type ReactNode } from 'react';
import { Icon } from '../../components/Icon';
import { MixedCheckbox } from '../../components/MixedCheckbox';
import { useT } from '../../i18n/i18n';

/**
 * One group of tools that folds, like the model lists in Settings (ADR 0023): its heading sums up how many are picked
 * and how many of those change things. The caller says whether it starts open (it has picks, or it is the only group).
 * On a locked page (an archived agent, a save conflict) its button is off with the rest of the form, so every group
 * shows open and offers no Show or Hide. A group of two tools or more starts with Select all, which picks every tool in it
 * (the workspace already allowed each, those that change things after a warning) or, once all are picked, none.
 */
export function AgentToolGroup({ title, mark, picked, total, changing, startOpen, locked, onAll, allBlocked, children }: {
  title: ReactNode;
  /** A logo or a label shown before the title. */
  mark?: ReactNode;
  picked: number;
  total: number;
  /** How many of the picked tools change things. */
  changing: number;
  startOpen: boolean;
  locked: boolean;
  /** Picks every tool of the group, or none. */
  onAll?: (all: boolean) => void;
  /** Why every tool can't be picked, when that is so (a limit per agent). */
  allBlocked?: string;
  children: ReactNode;
}) {
  const t = useT();
  const [chosen, setOpen] = useState(startOpen);
  const open = chosen || locked;
  const body = useId();
  const titleId = useId();
  const blockedId = useId();
  const all = picked === total;
  const blocked = !all && allBlocked ? allBlocked : null;
  const sum = picked === 0 ? t('agent.tools.noneOf', { total })
    : t('agent.tools.picked', { picked, total });

  return (
    <section className="tool-fold">
      <h3>
        <button type="button" className="disclosure" aria-expanded={open} aria-controls={body}
          onClick={() => setOpen(!open)}>
          <Icon name={open ? 'down' : 'chevron'} size={16} />
          {mark}
          <span id={titleId} className="tool-fold-title">{title}</span>
          <span className="tool-fold-sum">
            {sum}{changing > 0 && <> · {t('agent.tools.changing', { count: changing })}</>}
          </span>
          {!locked && (
            <span className="tool-fold-toggle" aria-hidden="true">{t(open ? 'agent.tools.hide' : 'agent.tools.show')}</span>
          )}
        </button>
      </h3>
      <div id={body} role="group" aria-labelledby={titleId} className="choice" hidden={!open}>
        {onAll && total > 1 && (
          <>
            <label className="tool-all">
              <MixedCheckbox checked={all} mixed={picked > 0 && !all} disabled={blocked !== null}
                aria-describedby={blocked ? blockedId : undefined} onChange={() => onAll(!all)} />
              <b className="grow">{t('agent.tools.all')}</b>
            </label>
            {blocked && <p id={blockedId} className="hint">{blocked}</p>}
          </>
        )}
        {children}
      </div>
    </section>
  );
}
