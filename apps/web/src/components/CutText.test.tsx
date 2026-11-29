import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { accessibilityViolations } from '../a11y';
import { CutText } from './CutText';

const LINE = 'Agents can use it. ConXist has no view for it.';

function widths(scroll: number, client: number) {
  vi.spyOn(HTMLElement.prototype, 'scrollWidth', 'get').mockReturnValue(scroll);
  vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockReturnValue(client);
}

describe('CutText', () => {
  afterEach(() => vi.restoreAllMocks());

  it('leaves a line that fits alone: no popup, not in the tab order', async () => {
    widths(100, 200);
    render(<CutText text={LINE} />);

    await userEvent.hover(screen.getByText(LINE));
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument();
    expect(screen.getByText(LINE)).not.toHaveAttribute('tabindex');
  });

  it('opens a cut line whole on hover, focus and tap, and closes it with Escape or a click elsewhere', async () => {
    widths(400, 200);
    const { container } = render(<><CutText text={LINE} /><button type="button">Elsewhere</button></>);
    const line = screen.getByText(LINE, { selector: '.cut' });

    await userEvent.hover(line);
    expect(screen.getByRole('tooltip')).toHaveTextContent(LINE);
    expect(line).not.toHaveAttribute('aria-describedby');
    await userEvent.unhover(line);
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument();

    await userEvent.tab();
    expect(line).toHaveFocus();
    expect(screen.getByRole('tooltip')).toBeInTheDocument();
    expect(await accessibilityViolations(container)).toEqual([]);
    await userEvent.keyboard('{Escape}');
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument();

    await userEvent.click(line);
    expect(screen.getByRole('tooltip')).toBeInTheDocument();
    await userEvent.unhover(line);
    expect(screen.getByRole('tooltip')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Elsewhere' }));
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument();
  });
});
