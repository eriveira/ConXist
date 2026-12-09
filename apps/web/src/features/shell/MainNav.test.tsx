import { render, screen, waitFor } from '@testing-library/react';
import { accessibilityViolations } from '../../a11y';
import type { WaitingGate } from '../../domain/flowRuns';
import { stubApi } from '../../testing';
import { MainNav } from './MainNav';

const gate = (runId: string): WaitingGate => ({ flowId: '33333333-3333-3333-3333-333333333333',
  flowName: 'Client requirements', runId, version: 5, ranOn: 'Sprint 14 planning', boxId: 'gate',
  gateName: 'Check the requirements', askedAt: '2026-12-08T10:42:38Z', waitsUntil: '2026-12-10T10:42:38Z' });

describe('MainNav', () => {
  it('counts what waits for approval on Flows, said in words to a screen reader', async () => {
    stubApi({ 'GET /api/flows/waiting': () => ({ body: [gate('r1'), gate('r2')] }) });
    const { container } = render(<MainNav page="agents" />);

    const flows = await screen.findByRole('link', { name: /Flows.*2 waiting for approval/ });
    expect(flows).toHaveTextContent('2');
    expect(await accessibilityViolations(container)).toEqual([]);
  });

  it('shows no count when nothing waits, or when it can’t be read', async () => {
    const calls = stubApi({ 'GET /api/flows/waiting': () => ({ status: 500, body: {} }) });
    render(<MainNav page="agents" />);

    await waitFor(() => expect(calls.some((call) => call.key === 'GET /api/flows/waiting')).toBe(true));
    expect(screen.getByRole('link', { name: 'Flows' })).toBeInTheDocument();
    expect(document.querySelector('.nav-badge')).toBeNull();
  });
});
