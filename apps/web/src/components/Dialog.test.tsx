import { fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Dialog } from './Dialog';

// jsdom has no PointerEvent: without one, a pointer event carries no position.
if (!('PointerEvent' in window)) {
  class PointerEvent extends MouseEvent {
    readonly pointerId: number;
    constructor(type: string, init: PointerEventInit = {}) {
      super(type, init);
      this.pointerId = init.pointerId ?? 0;
    }
  }
  Object.assign(window, { PointerEvent });
}

function renderDialog({ closable = true, step = 'one', onClose = vi.fn() } = {}) {
  const view = render(
    <Dialog title="Title" subtitle="Subtitle" icon={null} closeLabel="Close" onClose={onClose} step={step} closable={closable}
      footer={<button type="button">Next</button>}>
      <div className="m-body"><h3>{`Heading ${step}`}</h3></div>
    </Dialog>,
  );
  return { ...view, onClose };
}

describe('Dialog', () => {
  it('moves focus to the heading of each new step', () => {
    const { rerender, onClose } = renderDialog();
    expect(screen.getByRole('heading', { name: 'Heading one' })).toHaveFocus();

    rerender(
      <Dialog title="Title" subtitle="Subtitle" icon={null} closeLabel="Close" onClose={onClose} step="two"
        footer={<button type="button">Next</button>}>
        <div className="m-body"><h3>Heading two</h3></div>
      </Dialog>,
    );
    expect(screen.getByRole('heading', { name: 'Heading two' })).toHaveFocus();
  });

  it('closes on Escape but not on a click outside', () => {
    const { onClose, container } = renderDialog();
    fireEvent.click(container.querySelector('.scrim')!);
    expect(onClose).not.toHaveBeenCalled();

    fireEvent.keyDown(document, { key: 'Escape' });
    expect(onClose).toHaveBeenCalledOnce();
  });

  it('cannot be closed while work is running', () => {
    const { onClose } = renderDialog({ closable: false });
    fireEvent.keyDown(document, { key: 'Escape' });
    expect(onClose).not.toHaveBeenCalled();
    expect(screen.getByRole('button', { name: 'Close' })).toBeDisabled();
  });

  it('keeps Tab inside the dialog', async () => {
    renderDialog();
    screen.getByRole('button', { name: 'Next' }).focus();
    await userEvent.tab();
    expect(screen.getByRole('button', { name: 'Close' })).toHaveFocus();
  });

  it('is described by its subtitle', () => {
    renderDialog();
    expect(screen.getByRole('dialog', { name: 'Title' })).toHaveAccessibleDescription('Subtitle');
  });

  it('moves when its title bar is dragged', () => {
    renderDialog();
    const dialog = screen.getByRole('dialog');
    const bar = screen.getByRole('heading', { name: 'Title' }).closest('header')!;

    fireEvent.pointerDown(bar, { button: 0, clientX: 300, clientY: 200, pointerId: 1 });
    fireEvent.pointerMove(bar, { clientX: 400, clientY: 250, pointerId: 1 });
    fireEvent.pointerUp(bar, { clientX: 400, clientY: 250, pointerId: 1 });
    fireEvent.pointerMove(bar, { clientX: 600, clientY: 400, pointerId: 1 });

    expect(dialog.style.transform).toBe('translate(100px, 50px)');
  });

  it('does not move when the close button is pressed', () => {
    renderDialog();
    const dialog = screen.getByRole('dialog');
    const close = screen.getByRole('button', { name: 'Close' });

    fireEvent.pointerDown(close, { button: 0, clientX: 300, clientY: 200, pointerId: 1 });
    fireEvent.pointerMove(close, { clientX: 400, clientY: 250, pointerId: 1 });

    expect(dialog.style.transform).toBe('');
  });
});
