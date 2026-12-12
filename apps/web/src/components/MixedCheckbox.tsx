import { useEffect, useRef, type InputHTMLAttributes } from 'react';

/**
 * A checkbox that can also show "some picked", for a box that picks a whole list. The browser has no attribute for
 * that state, so it is set on the element.
 */
export function MixedCheckbox({ checked, mixed, onChange, ...rest }: {
  checked: boolean; mixed: boolean; onChange: (on: boolean) => void;
} & Omit<InputHTMLAttributes<HTMLInputElement>, 'type' | 'checked' | 'onChange'>) {
  const ref = useRef<HTMLInputElement>(null);
  useEffect(() => {
    if (ref.current) ref.current.indeterminate = mixed;
  }, [mixed]);
  return <input ref={ref} type="checkbox" checked={checked} onChange={(event) => onChange(event.target.checked)} {...rest} />;
}
