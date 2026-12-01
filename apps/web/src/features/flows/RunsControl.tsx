import { useEffect, useId } from 'react';
import { Icon } from '../../components/Icon';
import { usePopover } from '../../components/usePopover';
import { type FlowRuns, type Repeats, type RunOn, REPEATS, RUN_ONS, runsOf } from '../../domain/flows';
import { useT } from '../../i18n/i18n';
import type { MessageKey } from '../../i18n/messages';
import { runsText } from './flowText';

interface RunsControlProps {
  runs: FlowRuns;
  disabled: boolean;
  onChange: (runs: FlowRuns) => void;
}

/**
 * When the flow runs, set once for the whole flow next to its name (owner, 2026-12-01): on each new meeting or file
 * of its sources, on a schedule, or only when someone presses Run, and until when. Each change applies at once.
 */
export function RunsControl({ runs, disabled, onChange }: RunsControlProps) {
  const t = useT();
  const popover = usePopover();
  const ids = { title: useId(), on: useId(), repeats: useId(), at: useId(), until: useId(), untilHint: useId() };
  useEffect(() => {
    if (popover.open) popover.root.current?.querySelector<HTMLElement>('[data-popover] input:checked')?.focus();
  }, [popover.open, popover.root]);
  const set = (change: Partial<FlowRuns>) => onChange({ ...runs, ...change });

  return (
    <div className="flow-runs" ref={popover.root} onKeyDown={popover.onKeyDown} onBlur={popover.onBlur}>
      <button ref={popover.button} type="button" className={popover.open ? 'flow-runs-btn on' : 'flow-runs-btn'}
        aria-haspopup="dialog" aria-expanded={popover.open} disabled={disabled} onClick={popover.toggle}>
        {t('flows.runs.button', { when: runsText(runs, t) })}
        <Icon name={popover.open ? 'up' : 'down'} size={16} />
      </button>
      {popover.open && (
        <div className="flow-card flow-runs-card" role="dialog" aria-labelledby={ids.title} data-popover>
          <h2 id={ids.title}>{t('flows.runs.title')}</h2>
          <fieldset className="field radio-group">
            <legend>{t('flows.runs.legend')}</legend>
            {RUN_ONS.map((on) => (
              <label key={on} className="radio">
                <input type="radio" name={ids.on} value={on} checked={runs.on === on}
                  onChange={() => onChange(runsOf(on as RunOn, runs.until))} />
                <span>{t(`flows.runs.choice.${on}` as MessageKey)}</span>
              </label>
            ))}
          </fieldset>
          {runs.on === 'SCHEDULE' && runs.schedule && (
            <div className="field-row">
              <div className="field">
                <label htmlFor={ids.repeats}>{t('flows.panel.repeats')}</label>
                <select id={ids.repeats} value={runs.schedule.repeats}
                  onChange={(event) => set({ schedule: { ...runs.schedule!, repeats: event.target.value as Repeats } })}>
                  {REPEATS.map((each) => <option key={each} value={each}>{t(`flows.repeats.${each}` as MessageKey)}</option>)}
                </select>
              </div>
              <div className="field">
                <label htmlFor={ids.at}>{runs.schedule.repeats === 'HOURLY' ? t('flows.panel.from') : t('flows.panel.at')}</label>
                <input id={ids.at} type="time" value={runs.schedule.at} required
                  onChange={(event) => { if (event.target.value) set({ schedule: { ...runs.schedule!, at: event.target.value } }); }} />
              </div>
            </div>
          )}
          <div className="field">
            <label htmlFor={ids.until}>{t('flows.panel.until')}</label>
            <div className="until">
              <input id={ids.until} type="date" value={runs.until ?? ''} aria-describedby={ids.untilHint}
                onChange={(event) => set({ until: event.target.value || null })} />
              {runs.until && (
                <button type="button" className="btn ghost small" onClick={() => set({ until: null })}>{t('flows.panel.noEnd')}</button>
              )}
            </div>
            <span id={ids.untilHint} className="hint">
              {runs.until ? t('flows.panel.untilHint', { date: runs.until }) : t('flows.panel.untilNone')}
            </span>
          </div>
          <div className="flow-card-foot end">
            <button type="button" className="btn primary"
              onClick={() => { popover.setOpen(false); popover.button.current?.focus(); }}>
              {t('flows.panel.done')}
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
