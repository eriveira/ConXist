/**
 * An on or off switch: a button with role "switch", its state in words beside it, so it reads the same with or
 * without colour.
 */
export function Switch({ on, label, name, onLabel, offLabel, disabled = false, onChange }: {
  on: boolean;
  /** What it switches, for screen readers; the visible text is its state. */
  label: string;
  /** A short visible name before the track, inside the button so it is part of what can be pressed. */
  name?: string;
  onLabel: string;
  offLabel: string;
  disabled?: boolean;
  onChange: (on: boolean) => void;
}) {
  return (
    <button type="button" role="switch" aria-checked={on} aria-label={label} className={on ? 'switch on' : 'switch'}
      disabled={disabled} onClick={() => onChange(!on)}>
      {name && <span className="switch-name" aria-hidden="true">{name}</span>}
      <span className="track" aria-hidden="true"><span className="knob" /></span>
      <span className="state" aria-hidden="true">{on ? onLabel : offLabel}</span>
    </button>
  );
}
