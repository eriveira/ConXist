import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { accessibilityViolations } from '../a11y';
import { Dialog } from './Dialog';
import { Select, type SelectOption } from './Select';

const OPTIONS: SelectOption<string>[] = [
  { value: 'fast', label: 'Fast' },
  { value: 'balanced', label: 'Balanced' },
  { value: 'slow', label: 'Slow', disabled: true },
  { value: 'thorough', label: 'Thorough' },
];

function Picker({ onChange = () => {}, start = 'balanced', options = OPTIONS }: {
  onChange?: (value: string) => void; start?: string; options?: SelectOption<string>[];
}) {
  const [value, setValue] = useState(start);
  return (
    <>
      <label htmlFor="effort">Effort</label>
      <Select id="effort" value={value} options={options} placeholder="Pick one"
        onChange={(next) => { setValue(next); onChange(next); }} />
      <button type="button">Elsewhere</button>
    </>
  );
}

describe('Select', () => {
  it('shows the value, opens its list with the current one marked, and picks with a click', async () => {
    const changed = vi.fn();
    const { container } = render(<Picker onChange={changed} />);
    const select = screen.getByRole('combobox', { name: 'Effort' });
    expect(select).toHaveTextContent('Balanced');
    expect(select).toHaveAttribute('aria-expanded', 'false');

    await userEvent.click(select);
    expect(select).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByRole('option', { name: 'Balanced' })).toHaveAttribute('aria-selected', 'true');
    expect(screen.getByRole('option', { name: 'Slow' })).toHaveAttribute('aria-disabled', 'true');
    expect(await accessibilityViolations(container)).toEqual([]);

    await userEvent.click(screen.getByRole('option', { name: 'Thorough' }));
    expect(changed).toHaveBeenCalledWith('thorough');
    expect(select).toHaveTextContent('Thorough');
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
    expect(select).toHaveFocus();
  });

  it('moves with the arrows past a disabled option, picks with Enter and closes with Escape', async () => {
    const changed = vi.fn();
    render(<Picker onChange={changed} />);
    const select = screen.getByRole('combobox', { name: 'Effort' });
    select.focus();

    await userEvent.keyboard('{ArrowDown}');
    expect(select).toHaveAttribute('aria-activedescendant', screen.getByRole('option', { name: 'Balanced' }).id);
    await userEvent.keyboard('{ArrowDown}');
    expect(select).toHaveAttribute('aria-activedescendant', screen.getByRole('option', { name: 'Thorough' }).id);
    await userEvent.keyboard('{Home}{Enter}');
    expect(changed).toHaveBeenLastCalledWith('fast');

    await userEvent.keyboard('{ArrowDown}{End}{Escape}');
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
    expect(changed).toHaveBeenCalledTimes(1);
  });

  it('opens on the option its first letters name, and changes nothing until one is picked', async () => {
    const changed = vi.fn();
    render(<Picker onChange={changed} />);
    const select = screen.getByRole('combobox', { name: 'Effort' });
    select.focus();

    await userEvent.keyboard('t');
    expect(changed).not.toHaveBeenCalled();
    expect(select).toHaveAttribute('aria-activedescendant', screen.getByRole('option', { name: 'Thorough' }).id);
    expect(screen.getByRole('option', { name: 'Thorough' })).toHaveClass('keyed');
    await userEvent.keyboard('{Escape}f{Enter}');
    expect(changed).toHaveBeenLastCalledWith('fast');
    await userEvent.keyboard('{End}');
    expect(select).toHaveAttribute('aria-activedescendant', screen.getByRole('option', { name: 'Thorough' }).id);
  });

  it('closes when focus or a click goes elsewhere, without picking', async () => {
    const changed = vi.fn();
    render(<Picker onChange={changed} />);
    await userEvent.click(screen.getByRole('combobox', { name: 'Effort' }));

    await userEvent.click(screen.getByRole('button', { name: 'Elsewhere' }));
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('combobox', { name: 'Effort' }));
    await userEvent.tab();
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
    expect(changed).not.toHaveBeenCalled();
  });

  it('says what to pick when the value is none of the options, and shows groups by name', async () => {
    render(<Picker start="" options={[
      { value: 'a', label: 'Kickoff', group: 'Plaud' }, { value: 'b', label: 'Review', group: 'Plaud' },
      { value: 'c', label: 'Notes', group: 'Uploads' },
    ]} />);
    const select = screen.getByRole('combobox', { name: 'Effort' });
    expect(select).toHaveTextContent('Pick one');

    await userEvent.click(select);
    expect(screen.getByRole('group', { name: 'Plaud' })).toHaveTextContent('KickoffReview');
    expect(screen.getByRole('group', { name: 'Uploads' })).toHaveTextContent('Notes');
  });

  it('closes only its list on Escape inside a dialog, and the dialog stays open', async () => {
    const closed = vi.fn();
    render(
      <Dialog title="Edit" subtitle="A tool" icon={null} closeLabel="Close" onClose={closed} step="one" footer={null}>
        <Picker />
      </Dialog>,
    );
    const select = screen.getByRole('combobox', { name: 'Effort' });
    await userEvent.click(select);
    await userEvent.keyboard('{Escape}');
    expect(screen.queryByRole('listbox')).toBeNull();
    expect(closed).not.toHaveBeenCalled();
    await userEvent.keyboard('{Escape}');
    expect(closed).toHaveBeenCalledOnce();
  });

  it('stays closed after a pick when a label wraps it', async () => {
    const changed = vi.fn();
    function Wrapped() {
      const [value, setValue] = useState('balanced');
      return (
        <label htmlFor="sort">Sort
          <Select id="sort" value={value} options={OPTIONS} onChange={(next) => { setValue(next); changed(next); }} />
        </label>
      );
    }
    render(<Wrapped />);
    await userEvent.click(screen.getByRole('combobox', { name: /Sort/ }));
    await userEvent.click(screen.getByRole('option', { name: 'Fast' }));
    expect(changed).toHaveBeenCalledWith('fast');
    expect(screen.queryByRole('listbox')).toBeNull();
  });

  it('does not open an empty list', async () => {
    render(<Picker options={[]} start="" />);
    await userEvent.click(screen.getByRole('combobox', { name: 'Effort' }));
    expect(screen.queryByRole('listbox')).toBeNull();
  });
});
