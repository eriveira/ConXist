import { render, screen } from '@testing-library/react';
import { accessibilityViolations } from '../../a11y';
import { HomePage } from './HomePage';

describe('HomePage', () => {
  it('is empty until Flows: only its title shows', async () => {
    const { container } = render(<HomePage />);

    expect(screen.getByRole('heading', { level: 1, name: 'Home' })).toBeInTheDocument();
    expect(container.querySelector('section')!.children).toHaveLength(1);
    expect(screen.queryByRole('heading', { level: 2 })).not.toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
  });
});
