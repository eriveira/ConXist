import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import type { Variable } from '../domain/variables';
import { VariableTextarea } from './VariableTextarea';

const VARIABLES: Variable[] = [
  { id: '1', name: 'company', value: 'Acme Corp' },
  { id: '2', name: 'competitors', value: 'Stripe, Paddle' },
  { id: '3', name: 'product_area', value: 'Billing' },
];

function Field({ variables = VARIABLES }: { variables?: Variable[] | null }) {
  const [value, setValue] = useState('');
  return <VariableTextarea aria-label="Instructions" value={value} onChange={setValue} variables={variables} />;
}

describe('VariableTextarea', () => {
  it('suggests the workspace’s variables once {{ is typed, narrowed by the letters after it', async () => {
    render(<Field />);
    const area = screen.getByRole('textbox', { name: 'Instructions' });
    await userEvent.type(area, 'Write for ');
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
    await userEvent.type(area, '{{{{co');
    const options = screen.getAllByRole('option');
    expect(options.map((option) => option.querySelector('code')?.textContent)).toEqual(['company', 'competitors']);
    expect(area).toHaveAttribute('aria-activedescendant', options[0].id);
  });

  it('puts the picked {{name}} in with the keyboard, then closes', async () => {
    render(<Field />);
    const area = screen.getByRole('textbox', { name: 'Instructions' });
    await userEvent.type(area, 'At {{{{co');
    await userEvent.keyboard('{ArrowDown}{Enter}');
    expect(area).toHaveValue('At {{competitors}}');
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
  });

  it('puts a name in with a click, and Escape closes the list without picking', async () => {
    render(<Field />);
    const area = screen.getByRole('textbox', { name: 'Instructions' });
    await userEvent.type(area, '{{{{pro');
    await userEvent.click(screen.getByRole('option', { name: /product_area/ }));
    expect(area).toHaveValue('{{product_area}}');
    await userEvent.type(area, ' and {{{{');
    expect(screen.getByRole('listbox')).toBeInTheDocument();
    await userEvent.keyboard('{Escape}');
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
    expect(area).toHaveValue('{{product_area}} and {{');
  });

  it('points to Settings when the workspace has no variables', async () => {
    render(<Field variables={[]} />);
    await userEvent.type(screen.getByRole('textbox', { name: 'Instructions' }), '{{{{');
    expect(screen.getByText('No variables yet.')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Add one in Settings' })).toHaveAttribute('href', '#/settings/variables');
  });
});
